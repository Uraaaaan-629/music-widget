package com.musicwidget.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * v3.2-bate12 の実レンダープレビュー。
 *
 *  - One UI 2×2（歌詞オフ / オン）: 濃くなったグラデ・現在行だけ・ボタンの欠けなし
 *  - 四隅が透明（チェッカー背景が角から見える）
 *  - 下部ドック（Music Now 選択時でも歯車が小さいくない）
 *  - クロスフェードの合成フレーム3枚（拡大・移動ではなく混色）
 *
 * `-Dwidget.render.out=/workspace/previews/v3.2-bate12` で出力先を指定できる。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WidgetV32B12RenderTest {

    private val out = File(
        System.getProperty("widget.render.out") ?: "/workspace/previews/v3.2-bate12"
    ).apply { mkdirs() }

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun oneUiStockTwoByTwoWithoutLyrics() {
        prepare()
        WidgetPrefs.setShowLyrics(context, false)
        renderWidget(3, "oneui-2x2-stock.png")
    }

    @Test
    fun oneUiStockTwoByTwoWithLyrics() {
        prepare()
        WidgetPrefs.setShowLyrics(context, true)
        renderWidget(3, "oneui-2x2-stock-lyrics.png")
    }

    @Test
    fun oneUiStockTwoByTwoOnACheckerboard() {
        prepare()
        WidgetPrefs.setShowLyrics(context, true)
        renderWidget(3, "oneui-2x2-corners.png", checkerboard = true)
    }

    @Test
    fun theCornerOfTheWidgetIsTransparent() {
        prepare()
        WidgetPrefs.setShowLyrics(context, false)
        val spec = WidgetUpdater.previewSpec(context, WidgetUpdater.Style.ONE_UI, 3)
        val bitmap = render(WidgetUpdater.Style.ONE_UI, 3, checkerboard = false)
        // 左上の角は透明（＝ジャケ写の1枚絵の外側）。
        assertEquals(0, Color.alpha(bitmap.getPixel(0, 0)))
        assertEquals(0, Color.alpha(bitmap.getPixel(bitmap.width - 1, 0)))
        assertEquals(0, Color.alpha(bitmap.getPixel(0, bitmap.height - 1)))
        assertEquals(0, Color.alpha(bitmap.getPixel(bitmap.width - 1, bitmap.height - 1)))
        assertTrue(spec.widthDp > 0f)
    }

    @Test
    fun designDockWithMusicNowSelected() {
        RuntimeEnvironment.setQualifiers("w360dp-h780dp-xxhdpi")
        val activity = app()
        prepare()
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.MUSIC_NOW)
        renderCompose(activity, "design-dock.png") { AppRoot(state) }
    }

    @Test
    fun designDockWithDesignSelected() {
        RuntimeEnvironment.setQualifiers("w360dp-h780dp-xxhdpi")
        val activity = app()
        prepare()
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.DESIGN)
        renderCompose(activity, "design-dock-design.png") { AppRoot(state) }
    }

    @Test
    fun fadeFramesAreOnlyMixedPictures() {
        prepare()
        WidgetPrefs.setShowLyrics(context, false)
        val style = WidgetUpdater.Style.ONE_UI
        // 前の曲（別ジャケ写・別タイトル）。
        NowPlaying.applyMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "前の曲")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "前のアーティスト")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, 200_000L)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, solidArt(Color.rgb(36, 64, 120)))
                .build()
        )
        val previous = captureWidget(style, 3)
        // 新しい曲。
        prepare()
        val fresh = captureWidget(style, 3)
        val fade = WidgetTransition.crossFadeFrames(previous, fresh, 700)

        val sheet = Bitmap.createBitmap(
            previous.width * (fade.bitmaps.size + 2) + 12 * (fade.bitmaps.size + 1),
            previous.height + 16,
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.rgb(24, 26, 30))
        var x = 12f
        for (bitmap in listOf(previous) + fade.bitmaps + listOf(fresh)) {
            canvas.drawBitmap(bitmap, x, 8f, Paint(Paint.FILTER_BITMAP_FLAG))
            x += bitmap.width + 12f
        }
        save(sheet, "fade-frames.png")
    }

    // ---------------------------------------------------------------- helpers --//

    private fun prepare() {
        WidgetPrefs.reset(context)
        WidgetPrefs.setAlphaPercent(context, 100)
        WidgetPrefs.setOneUiTexture(context, GlassStyle.TEXTURE_GLASS)
        WidgetPrefs.setOneUiTone(context, GlassStyle.TONE_BLACK)
        WidgetPrefs.setShowLyrics(context, true)
        WidgetPrefs.setShowProgress(context, true)
        WidgetPrefs.setTitleLines(context, 2)
        WidgetPrefs.setShowArtist(context, true)
        val meta = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, "No.7")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "Mrs. GREEN APPLE")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, 213_000L)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, SampleArt.bitmap())
            .build()
        NowPlaying.isPlaying = true
        NowPlaying.applyMetadata(meta)
        LyricsRepository.save(
            context, "No.7", "Mrs. GREEN APPLE",
            "[00:00.00]僕らの世界は鳴り響く\n[00:02.00]止まらないメロディが今夜\n[00:06.00]夜を越えて"
        )
        NowPlaying.applyPlaybackState(
            PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 3_000L, 1f).build()
        )
    }

    private fun solidArt(color: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(color)
        canvas.drawCircle(160f, 160f, 90f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.rgb(240, 200, 80) })
        return bitmap
    }

    private fun captureWidget(style: WidgetUpdater.Style, index: Int): Bitmap {
        val spec = WidgetUpdater.previewSpec(context, style, index)
        val density = context.resources.displayMetrics.density
        val w = (spec.widthDp * density).toInt()
        val h = (spec.heightDp * density).toInt()
        val remote = WidgetUpdater.previewRemoteViews(context, style, index)
        val parent = FrameLayout(context)
        val view: View = remote.apply(context, parent)
        parent.addView(view, FrameLayout.LayoutParams(w, h))
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        parent.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        parent.draw(canvas)
        return bitmap
    }

    private fun renderWidget(index: Int, name: String, checkerboard: Boolean = false) {
        save(render(WidgetUpdater.Style.ONE_UI, index, checkerboard), name)
    }

    private fun render(style: WidgetUpdater.Style, index: Int, checkerboard: Boolean): Bitmap {
        val spec = WidgetUpdater.previewSpec(context, style, index)
        val density = context.resources.displayMetrics.density
        val w = (spec.widthDp * density).toInt()
        val h = (spec.heightDp * density).toInt()
        val remote = WidgetUpdater.previewRemoteViews(context, style, index)
        val parent = FrameLayout(context)
        val view: View = remote.apply(context, parent)
        parent.addView(view, FrameLayout.LayoutParams(w, h))
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        parent.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        if (checkerboard) {
            // 角の外側が透明であることが分かるよう、市松模様を敷く。
            val cell = 18
            val paint = Paint()
            var y = 0
            while (y < h) {
                var x = 0
                while (x < w) {
                    val odd = ((x / cell) + (y / cell)) % 2 == 0
                    paint.color = if (odd) Color.rgb(255, 96, 160) else Color.rgb(64, 208, 176)
                    canvas.drawRect(
                        x.toFloat(), y.toFloat(),
                        (x + cell).toFloat(), (y + cell).toFloat(), paint
                    )
                    x += cell
                }
                y += cell
            }
        }
        parent.draw(canvas)
        return bitmap
    }

    private fun app(): MainActivity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        WidgetPrefs.setLastSeenVersionCode(activity, BuildConfig.VERSION_CODE)
        return activity
    }

    private fun renderCompose(
        activity: ComponentActivity,
        name: String,
        content: @androidx.compose.runtime.Composable () -> Unit
    ) {
        val compose = ComposeView(activity)
        compose.setContent {
            WidgetAppTheme(themeVersion = 0) {
                Surface(Modifier.fillMaxSize()) { content() }
            }
        }
        activity.setContentView(compose)
        repeat(3) { shadowOf(Looper.getMainLooper()).idle() }
        val decor = activity.window.decorView
        val dm = activity.resources.displayMetrics
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY)
        )
        decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
        shadowOf(Looper.getMainLooper()).idle()
        val bitmap = Bitmap.createBitmap(
            decor.measuredWidth, decor.measuredHeight, Bitmap.Config.ARGB_8888
        )
        decor.draw(Canvas(bitmap))
        save(trimBottom(bitmap), name)
    }

    private fun trimBottom(source: Bitmap): Bitmap {
        val bg = source.getPixel(2, 2)
        var bottom = source.height - 1
        while (bottom > 0) {
            var differs = false
            var x = 0
            while (x < source.width) {
                val c = source.getPixel(x, bottom)
                if (Math.abs(Color.red(c) - Color.red(bg)) > 3 ||
                    Math.abs(Color.green(c) - Color.green(bg)) > 3 ||
                    Math.abs(Color.blue(c) - Color.blue(bg)) > 3
                ) {
                    differs = true
                    break
                }
                x += 3
            }
            if (differs) break
            bottom--
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, bottom + 1)
    }

    private fun save(bitmap: Bitmap, name: String) {
        val file = File(out, name)
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun assertEquals(expected: Int, actual: Int) {
        org.junit.Assert.assertEquals(expected.toLong(), actual.toLong())
    }

    private fun assertTrue(value: Boolean) {
        org.junit.Assert.assertTrue(value)
    }
}
