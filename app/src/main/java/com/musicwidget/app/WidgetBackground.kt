package com.musicwidget.app

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader

/**
 * ウィジェットの背景ビットマップ（ジャケ写ぼかし・ガラス）。
 *
 * v2.1-beta3.0.4 でグラデーションを廃止した。背景は「標準のベタ塗り
 * （widget_bg_image に色フィルターを乗せる）」と「ジャケ写ぼかし（写真を
 * 2枚目の層に敷く）」の2つだけになり、ここが作るのは
 *   - [albumBlur] : ジャケ写を形に切り抜いてぼかした写真
 *   - [glass]     : ミルク・霜の粒・ツヤ・フチ線のガラス層
 * の2種類になった。
 */
object WidgetBackground {

    /**
     * v2.0-beta3: ジャケ写ぼかしの先読み（6サイズ × 2種類）も抱えられるように
     * 少し大きめに持つ。
     */
    private const val CACHE_LIMIT = 40

    /** 480px keeps a 1dp rim sharp after the launcher scales it up. */
    private const val GLASS_WIDTH_PX = 480

    private val cache = HashMap<String, Bitmap>()

    /** 先読みスレッドと本番（メインスレッド）の両方から触るので、ロックして使う。 */
    private fun cacheGet(key: String): Bitmap? = synchronized(cache) { cache[key] }

    private fun cachePut(key: String, bitmap: Bitmap) {
        synchronized(cache) {
            if (cache.size >= CACHE_LIMIT) cache.clear()
            cache[key] = bitmap
        }
    }

    // ---------------------------------------------------------- v1.5 ガラス --

    /**
     * v1.5.1 ガラス: a real glass surface, built in layers on its own ImageView
     * above the base fill:
     *
     *  1. a milky 10% white veil — RemoteViews cannot blur the wallpaper, so the
     *     haze is what stops the surface reading as see-through cellophane,
     *  2. a fine frost grain (3–14/255 white speckle, twice softened), so the
     *     fill looks cloudy at any opacity instead of like flat paint,
     *  3. an ultra-subtle top-to-bottom sheen (light from above, gone by 45%),
     *  4. a specular フチ線: a *white* stroke that fades from a bright top edge
     *     to a faint bottom one, so the rim catches the light like beveled glass.
     *     There is no dark outline at all, even on 白ガラス.
     *
     * Separate from the base so the transparency slider can fade the surface
     * while the rim itself stays crisp — a real glass edge does not vanish when
     * the glass gets thinner.
     *
     * @param darkSurface true when the base is 黒/ジャケ写 (the sheen sits on a
     *        dark body, so the bottom gets a little extra weight)
     * @param rim false hides the border and keeps only the sheen
     */
    fun glass(
        widthDp: Float,
        heightDp: Float,
        radiusDp: Float?,
        darkSurface: Boolean,
        rim: Boolean,
        /**
         * ミルク（白いヴェール）の色。null で従来の濃さ。ジャケ写ぼかしの
         * 上では写真の彩度を起こすため、薄めの値を渡す（v2.1）。
         */
        milk: Int? = null
    ): Bitmap {
        val milkColor = milk ?: if (darkSurface) 0x1FFFFFFF else 0x1AFFFFFF
        val key = "g|$widthDp|$heightDp|$radiusDp|$darkSurface|$rim|$milkColor"
        cacheGet(key)?.let { return it }

        val width = GLASS_WIDTH_PX
        val perDp = width / widthDp
        val height = (width * (heightDp / widthDp)).toInt().coerceAtLeast(48)
        val w = width.toFloat()
        val h = height.toFloat()
        val radius = (radiusDp?.let { it * perDp } ?: (h / 2f)).coerceAtMost(h / 2f)

        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val shape = Path().apply {
            addRoundRect(RectF(0f, 0f, w, h), radius, radius, Path.Direction.CW)
        }
        canvas.clipPath(shape)

        // 1. ミルク: a faint white body veil. This is the frosted density that a
        //    plain alpha fill cannot give without a backdrop blur.
        val milkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = milkColor
        }
        canvas.drawRect(0f, 0f, w, h, milkPaint)

        // 2. 霜の粒: fine frost grain, drawn as a repeating soft speckle tile.
        val grain = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(frostGrain(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                .apply {
                    setLocalMatrix(
                        Matrix().apply { setScale(perDp * GRAIN_DP, perDp * GRAIN_DP) }
                    )
                }
        }
        canvas.drawRect(0f, 0f, w, h, grain)

        // 3. ツヤ: a soft highlight from the top edge, gone by 45% of the height.
        val sheen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h * 0.45f,
                intArrayOf(0x30FFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, sheen)

        // A little more body at the bottom of a dark surface, so the glass has
        // thickness instead of fading out flat.
        if (darkSurface) {
            val bottom = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, h, 0f, h * 0.55f,
                    0x14000000,
                    0x00000000,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w, h, bottom)
        }

        if (rim) {
            // 4. フチ線: a specular gradient stroke — bright white at the lit top
            //    edge, fading towards the bottom. Never a dark outline.
            val stroke = (perDp * 1f).coerceAtLeast(1.8f)
            val top = if (darkSurface) 0x59FFFFFF else 0x66FFFFFF
            val bottomRim = if (darkSurface) 0x1AFFFFFF else 0x1FFFFFFF
            val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke
                shader = LinearGradient(
                    0f, 0f, 0f, h, top, bottomRim, Shader.TileMode.CLAMP
                )
            }
            val inset = stroke / 2f
            val inner = (radius - inset).coerceAtLeast(0f)
            canvas.drawRoundRect(
                RectF(inset, inset, w - inset, h - inset),
                inner, inner, rimPaint
            )
        }

        cachePut(key, output)
        return output
    }

    // --------------------------------------------------- v2.0 ジャケ写ぼかし --

    /** Resolution the blurred cover is rasterised at (about 1dp = 1.4px on 340dp). */
    private const val BLUR_WIDTH_PX = 480

    /** Cover pixels the blur runs on: tiny on purpose, the upscale does the rest. */
    private const val BLUR_SOURCE_PX = 40

    /** Box-blur radius in source pixels, applied twice (~ a 24–32px Gaussian). */
    private const val BLUR_RADIUS = 7

    /**
     * v3.1-beta5: M3 「ぼかし V1」用の弱めのぼかし。
     *
     * 「ぼかしすぎなので割と細かく見えるくらいにしてほしい」との指定で、
     * 芯を 40 → 96px に細かくし、半径を 7 → 3 に落とした。仕上がりは
     * ジャケ写の形（丸や文字の塊）が分かる程度で、One UI の強いぼかしは
     * 従来のまま。
     */
    internal const val M3_BLUR_SOURCE_PX = 96
    internal const val M3_BLUR_RADIUS = 3

    /**
     * v2.1 彩度: ジャケ写をそのまま敷くと、壁紙の色に負けて「薄い」と見える。
     * 40×40 の芯を作るときに彩度を持ち上げ、コントラストも少しだけ足して、
     * 鮮やかな発色にする。
     *
     * v2.1-beta5: 彩度は設定のスライダー（0..300%）で決まる。倍率は
     * [WidgetPrefs.saturationFactor]（130% = 1.56 で、これまでの 1.55 と同じ）。
     */
    private const val DEFAULT_SATURATION = 1.56f

    private const val CONTRAST = 1.06f

    /**
     * ジャケ写ぼかし (v2.0): the now-playing cover as the widget's background.
     *
     * RemoteViews cannot blur anything at runtime, so the whole look is baked
     * into one bitmap here:
     *
     *  1. the cover is reduced to a 40×40 copy (centre-cropped to a square, so a
     *     non-square jacket does not skew),
     *  2. that copy is box-blurred twice — at this size the result is close to a
     *     24–32px Gaussian on the final bitmap,
     *  3. the blurred copy is **centre-cropped** (uniform scale, no stretching)
     *     onto the pill / card shape and clipped to its rounded outline,
     *  4. a light black scrim (v2.1: 18% → the photo keeps its colour) is laid
     *     over it, so the white title and the transport buttons stay legible
     *     over even a bright cover.
     *
     * v2.0-beta2: step 3 used to scale the square non-uniformly onto the wide
     * pill, which squashed the photo. It now fills by the *longer* side and
     * crops the rest, exactly like `CENTER_CROP` — the cover keeps its real
     * proportions and the middle band (top/bottom cropped symmetrically) is what
     * shows.
     *
     * @param fadeBottom true for One UI のグラデーション: adds a soft darkening
     *        towards the bottom edge, still using the photo's own colours
     */
    fun albumBlur(
        widthDp: Float,
        heightDp: Float,
        radiusDp: Float?,
        art: Bitmap,
        scrim: Int = 0x18000000,
        fadeBottom: Boolean = false,
        saturation: Float = DEFAULT_SATURATION,
        /**
         * v3.1-beta5: ぼかしの強さ。M3 の「ぼかし V1」は「ぼかしすぎ」との
         * 声で、ジャケ写のディテールが分かる程度まで弱めた値（[M3_BLUR_SOURCE_PX]
         * / [M3_BLUR_RADIUS]）を渡す。One UI は従来どおりの既定値。
         */
        sourcePx: Int = BLUR_SOURCE_PX,
        radius: Int = BLUR_RADIUS
    ): Bitmap {
        val sat = saturation.coerceIn(0f, 4f)
        val key = "a|${fingerprint(art)}|$widthDp|$heightDp|$radiusDp|$scrim|$fadeBottom|$sat|$sourcePx|$radius"
        cacheGet(key)?.let { return it }

        val width = BLUR_WIDTH_PX
        val height = (width * (heightDp / widthDp)).toInt().coerceAtLeast(48)
        val w = width.toFloat()
        val h = height.toFloat()
        val radiusPx = (radiusDp?.let { it * (width / widthDp) } ?: (h / 2f)).coerceAtMost(h / 2f)

        // 1-2. 小さく縮めて2回ぼかした「芯」はジャケ写ごとに1回だけ作る
        //      （v2.0-beta3。サイズごとに作り直していたのをやめた）。
        val blurred = blurBase(art, sat, sourcePx, radius)

        // 3. CENTER_CROP the square onto the shape: one uniform scale for both
        //    axes (no stretching), then centre it and clip to the rounded outline.
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val shape = Path().apply {
            addRoundRect(RectF(0f, 0f, w, h), radiusPx, radiusPx, Path.Direction.CW)
        }
        canvas.clipPath(shape)

        val scale = maxOf(w, h) / sourcePx.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = BitmapShader(blurred, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(
                Matrix().apply {
                    setScale(scale, scale)
                    postTranslate(
                        (w - sourcePx * scale) / 2f,
                        (h - sourcePx * scale) / 2f
                    )
                }
            )
        }
        canvas.drawRect(0f, 0f, w, h, paint)

        // 4. scrim + 明るいジャケ写のときだけ足す薄い幕。
        canvas.drawColor(scrim)
        try {
            val bright = averageLuminance(blurred)
            val veil = ((bright - 0.52f) * 190f).toInt().coerceIn(0, 84)
            if (veil > 0) canvas.drawColor(veil shl 24)
        } catch (ignored: Throwable) {
            // 平均が取れなくても見た目は成り立つ。
        }
        val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, h * 0.45f, 0f, h,
                0x00000000, 0x1A000000,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w, h, shade)

        // 5. One UI のグラデーション: 写真の色のまま、下側だけすっと沈める。
        if (fadeBottom) {
            val fade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, 0f, h,
                    0x00000000, 0x59000000,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w, h, fade)
        }

        cachePut(key, output)
        return output
    }

    // --------------------------------------------- v2.0-beta3 先読み --

    /** One UI ウィジェットの面の実寸（WidgetUpdater.surfaceSize と同じ値）。 */
    private val PREWARM_SIZES = listOf(
        Triple(162f, 68f, null as Float?),
        Triple(247f, 68f, null as Float?),
        Triple(332f, 68f, null as Float?),
        Triple(162f, 165f, 36f),
        Triple(247f, 165f, 36f),
        Triple(332f, 165f, 36f)
    )

    /** 先読み専用の1本のスレッド（アプリを閉じても残らないデーモン）。 */
    private val prewarmExecutor by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "album-blur-prewarm").apply { isDaemon = true }
        }
    }

    private val prewarmLock = Any()
    private var prewarmKey: String = ""

    /**
     * ジャケ写が変わったら、One UI の各サイズぶんの「ジャケ写ぼかし」を先に
     * 作っておく。本番の描画はキャッシュに当たるだけなので、曲送りの瞬間にも
     * 背景が追いついてくる。失敗しても本番側で同じものを作れるので、無害。
     */
    fun prewarmAlbumBlur(art: Bitmap?, saturation: Float = DEFAULT_SATURATION) {
        if (art == null) return
        val sat = saturation.coerceIn(0f, 4f)
        val key = fingerprint(art) + "|" + sat
        synchronized(prewarmLock) {
            if (key == prewarmKey) return
            prewarmKey = key
        }
        prewarmExecutor.execute {
            try {
                for ((width, height, radius) in PREWARM_SIZES) {
                    albumBlur(width, height, radius, art, saturation = sat)
                    albumBlur(width, height, radius, art, fadeBottom = true, saturation = sat)
                }
            } catch (ignored: Throwable) {
                // 先読みが進まなくても、本番で同じものを作れる。
            }
        }
    }

    /**
     * 40×40 に縮めて2回ぼかした「ぼかしの芯」。ジャケ写が変わったときだけ
     * 作り直すので、サイズごとの切り抜きは拡大するだけで済む。
     */
    private var blurBaseSource: Bitmap? = null
    private var blurBaseBitmap: Bitmap? = null
    private var blurBaseSaturation: Float = -1f
    private var blurBaseSourcePx: Int = -1
    private var blurBaseRadius: Int = -1

    @Synchronized
    private fun blurBase(art: Bitmap, saturation: Float, sourcePx: Int, radius: Int): Bitmap {
        blurBaseBitmap?.let {
            if (blurBaseSource === art && blurBaseSaturation == saturation &&
                blurBaseSourcePx == sourcePx && blurBaseRadius == radius
            ) {
                return it
            }
        }

        // a square, centre-cropped, tiny copy of the jacket.
        val side = minOf(art.width, art.height).coerceAtLeast(1)
        val left = (art.width - side) / 2
        val top = (art.height - side) / 2
        val square = Bitmap.createBitmap(art, left, top, side, side)
        val small = Bitmap.createScaledBitmap(square, sourcePx, sourcePx, true)
        if (square !== art) square.recycle()

        val blurred = boxBlurPixels(small, radius, 2)
        small.recycle()
        // v2.1: ぼかすと色が混ざって一段くすむので、芯の段階で彩度を持ち上げる。
        val vivid = vivid(blurred, saturation)
        blurred.recycle()
        blurBaseSource = art
        blurBaseBitmap = vivid
        blurBaseSaturation = saturation
        blurBaseSourcePx = sourcePx
        blurBaseRadius = radius
        return vivid
    }

    /** ビットマップの平均の明るさ（v3.1-beta4: 文字色を選ぶのにも使う）。 */
    internal fun averageLuminance(bitmap: Bitmap): Float {
        var sum = 0f
        var count = 0
        val step = (bitmap.width / 12).coerceAtLeast(1)
        val stepY = (bitmap.height / 8).coerceAtLeast(1)
        var y = stepY / 2
        while (y < bitmap.height) {
            var x = step / 2
            while (x < bitmap.width) {
                sum += AlbumColors.luminance(bitmap.getPixel(x, y))
                count++
                x += step
            }
            y += stepY
        }
        return if (count == 0) 0f else sum / count
    }

    /**
     * 彩度とコントラストを持ち上げた1枚。40×40 なのでコストは無視できる。
     * `ColorMatrix.setSaturation` は輝度を保ったまま色の差を広げるので、
     * 白文字の読みやすさ（明暗の差）はそのままに、色だけ鮮やかになる。
     */
    private fun vivid(source: Bitmap, saturation: Float): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val matrix = ColorMatrix().apply { setSaturation(saturation.coerceIn(0f, 4f)) }
        val shift = (1f - CONTRAST) * 127.5f
        matrix.postConcat(
            ColorMatrix(
                floatArrayOf(
                    CONTRAST, 0f, 0f, 0f, shift,
                    0f, CONTRAST, 0f, 0f, shift,
                    0f, 0f, CONTRAST, 0f, shift,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        paint.colorFilter = ColorMatrixColorFilter(matrix)
        canvas.drawBitmap(source, 0f, 0f, paint)
        return output
    }

    /**
     * ジャケ写の内容の指紋（大きさ + 40点の色）。同じ絵が別インスタンスで
     * 届いてもキャッシュを使い回せるようにする。取れない形式では identity に落とす。
     */
    private fun fingerprint(art: Bitmap): String {
        return try {
            val builder = StringBuilder(96)
            builder.append(art.width).append('x').append(art.height).append(':')
            val cols = 8
            val rows = 5
            for (row in 0 until rows) {
                for (col in 0 until cols) {
                    val x = ((col + 0.5f) / cols * art.width).toInt()
                        .coerceIn(0, art.width - 1)
                    val y = ((row + 0.5f) / rows * art.height).toInt()
                        .coerceIn(0, art.height - 1)
                    builder.append(Integer.toHexString(art.getPixel(x, y)))
                }
            }
            builder.toString()
        } catch (e: Throwable) {
            "id:${System.identityHashCode(art)}"
        }
    }

    /**
     * Separable box blur over an ARGB bitmap, repeated [passes] times.
     * Two or three passes of a box blur look like a Gaussian to the eye.
     */
    private fun boxBlurPixels(source: Bitmap, radius: Int, passes: Int): Bitmap {
        val w = source.width
        val h = source.height
        var pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        repeat(passes) {
            // horizontal
            val temp = IntArray(w * h)
            for (y in 0 until h) {
                val row = y * w
                for (x in 0 until w) {
                    var a = 0
                    var r = 0
                    var g = 0
                    var b = 0
                    var n = 0
                    for (dx in -radius..radius) {
                        val sx = (x + dx).coerceIn(0, w - 1)
                        val c = pixels[row + sx]
                        a += (c ushr 24) and 0xFF
                        r += (c ushr 16) and 0xFF
                        g += (c ushr 8) and 0xFF
                        b += c and 0xFF
                        n++
                    }
                    temp[row + x] = ((a / n) shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
                }
            }
            // vertical
            val out = IntArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    var a = 0
                    var r = 0
                    var g = 0
                    var b = 0
                    var n = 0
                    for (dy in -radius..radius) {
                        val sy = (y + dy).coerceIn(0, h - 1)
                        val c = temp[sy * w + x]
                        a += (c ushr 24) and 0xFF
                        r += (c ushr 16) and 0xFF
                        g += (c ushr 8) and 0xFF
                        b += c and 0xFF
                        n++
                    }
                    out[y * w + x] = ((a / n) shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
                }
            }
            pixels = out
        }

        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(pixels, 0, w, 0, 0, w, h)
        return result
    }

    // ------------------------------------------------------------- 霜の粒 --

    private const val GRAIN_TILE_PX = 48

    /** One grain pixel is about this many dp across: mist, not sandpaper. */
    private const val GRAIN_DP = 0.8f

    private var grain: Bitmap? = null

    /**
     * A deterministic frost speckle (3–14/255 white), softened twice with a
     * wrap-around 3×3 box blur so the tile repeats without a seam. Drawn through
     * a BitmapShader it reads as fine condensation rather than pixel noise.
     */
    private fun frostGrain(): Bitmap {
        grain?.let { return it }
        val n = GRAIN_TILE_PX
        val random = java.util.Random(11_251L)
        var alpha = IntArray(n * n) { 3 + random.nextInt(12) }
        repeat(2) { alpha = blur(alpha, n) }

        val pixels = IntArray(n * n) { (alpha[it] shl 24) or 0x00FFFFFF }
        val tile = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        tile.setPixels(pixels, 0, n, 0, 0, n, n)
        grain = tile
        return tile
    }

    private fun blur(src: IntArray, n: Int): IntArray {
        val out = IntArray(n * n)
        for (y in 0 until n) {
            for (x in 0 until n) {
                var sum = 0
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        sum += src[((y + dy + n) % n) * n + ((x + dx + n) % n)]
                    }
                }
                out[y * n + x] = sum / 9
            }
        }
        return out
    }
}
