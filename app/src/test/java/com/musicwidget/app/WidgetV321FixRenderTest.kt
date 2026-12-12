package com.musicwidget.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
 * v3.2.1（追加修正）の実レンダープレビュー。
 *
 *  - One UI 2×2 の下部グラデーション: 「ジャケット」「黒」「白」と、強さ 70% / 0%
 *  - at Music の「4時間 35分」のベースライン
 *
 * `-Dwidget.render.out=/workspace/previews/v3.2.1-fix` で出力先を指定できる。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WidgetV321FixRenderTest {

    private val out = File(
        System.getProperty("widget.render.out") ?: "/workspace/previews/v3.2.1-fix"
    ).apply { mkdirs() }

    private val context get() = RuntimeEnvironment.getApplication()

    private fun prepare(mode: String, strength: Int) {
        WidgetPrefs.setAlphaPercent(context, 100)
        WidgetPrefs.setOneUiTexture(context, GlassStyle.TEXTURE_FLAT)
        WidgetPrefs.setOneUiTone(context, GlassStyle.TONE_BLACK)
        WidgetPrefs.setShowLyrics(context, true)
        WidgetPrefs.setShowProgress(context, true)
        WidgetPrefs.setTitleLines(context, 2)
        WidgetPrefs.setShowArtist(context, true)
        WidgetPrefs.setTextInk(context, WidgetPrefs.INK_AUTO)
        WidgetPrefs.setStockGradient(context, mode)
        WidgetPrefs.setStockGradientStrength(context, strength)
        val meta = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, "No.7")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "Mrs. GREEN APPLE")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, 213_000L)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover())
            .build()
        NowPlaying.isPlaying = true
        NowPlaying.applyMetadata(meta)
        LyricsRepository.save(
            context, "No.7", "Mrs. GREEN APPLE",
            "[00:00.00]僕らの世界は鳴り響く\n[00:02.00]止まらないメロディ\n[00:06.00]夜を越えて"
        )
        NowPlaying.applyPlaybackState(
            PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 3_000L, 1f).build()
        )
    }

    /**
     * 明るい空と濃い地面のジャケ写（グラデーションの効きが見える絵）。
     * 単色だと下半分の幕が分からないので、上下で明るさを変える。
     */
    private fun cover(): Bitmap {
        val size = 320
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        for (y in 0 until size) {
            val t = y.toFloat() / (size - 1)
            val r = (250 * (1f - t) + 24 * t).toInt()
            val g = (206 * (1f - t) + 26 * t).toInt()
            val b = (120 * (1f - t) + 34 * t).toInt()
            for (x in 0 until size) bitmap.setPixel(x, y, Color.rgb(r, g, b))
        }
        return bitmap
    }

    @Test
    fun stockTwoByTwoAlbumGradient() {
        prepare(WidgetPrefs.STOCK_GRADIENT_ALBUM, 70)
        renderWidget("oneui-2x2-album-70.png")
    }

    @Test
    fun stockTwoByTwoBlackGradient() {
        prepare(WidgetPrefs.STOCK_GRADIENT_BLACK, 70)
        renderWidget("oneui-2x2-black-70.png")
    }

    @Test
    fun stockTwoByTwoWhiteGradient() {
        prepare(WidgetPrefs.STOCK_GRADIENT_WHITE, 70)
        renderWidget("oneui-2x2-white-70.png")
    }

    @Test
    fun stockTwoByTwoGradientOff() {
        prepare(WidgetPrefs.STOCK_GRADIENT_ALBUM, 0)
        renderWidget("oneui-2x2-album-0.png")
    }

    @Test
    fun designTabStockGradientCard() {
        RuntimeEnvironment.setQualifiers("w411dp-h2100dp-xxhdpi")
        val activity = app()
        WidgetPrefs.setStockGradient(activity, WidgetPrefs.STOCK_GRADIENT_ALBUM)
        WidgetPrefs.setStockGradientStrength(activity, 40)
        val state = AppState(activity)
        state.refresh()
        state.chooseStyle(WidgetUpdater.Style.ONE_UI)
        state.setSize(3)
        state.expandedCards = setOf("stockgrad")
        renderCompose(activity, "design-tab-stockgrad.png") { AppRoot(state) }
    }

    @Test
    fun musicNowHeroBaseline() {
        RuntimeEnvironment.setQualifiers("w411dp-h2100dp-xxhdpi")
        val activity = app()
        WidgetPrefs.setAtMusicEnabled(activity, true)
        MusicNowRepository.clear(activity)
        MusicNowRepository.resetSessionForTest()
        val now = System.currentTimeMillis()
        // 「4時間35分」相当（＝4*3600 + 35*60 秒）を作る。
        // 曲の長さは長めにしておく（240秒で頭打ちになり、位置が進まなくなるため）。
        val seconds = 4 * 3600 + 35 * 60
        val durationMs = 24L * 3600L * 1000L
        val art = cover()
        // 5秒ずつ進めて観測回数を抑える（描画結果は同じ）。
        var step = 0
        while (step <= seconds) {
            MusicNowRepository.observe(
                activity, "No.7", "Mrs. GREEN APPLE", durationMs, true,
                step * 1_000L,
                art = art,
                nowMs = now + step * 1_000L,
                elapsedMs = step * 1_000L
            )
            step += 5
        }
        MusicNowRepository.resetSessionForTest()
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.MUSIC_NOW)
        renderCompose(activity, "at-music-hero.png") { AppRoot(state) }
    }

    private fun app(): MainActivity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        WidgetPrefs.setLastSeenVersionCode(activity, BuildConfig.VERSION_CODE)
        return activity
    }

    private fun renderWidget(name: String) {
        val spec = WidgetUpdater.previewSpec(context, WidgetUpdater.Style.ONE_UI, 3)
        val density = context.resources.displayMetrics.density
        val w = (spec.widthDp * density).toInt()
        val h = (spec.heightDp * density).toInt()
        val remote = WidgetUpdater.previewRemoteViews(context, WidgetUpdater.Style.ONE_UI, 3)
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
        canvas.drawColor(Color.rgb(52, 58, 68))
        parent.draw(canvas)
        save(bitmap, name)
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
        save(bitmap, name)
    }

    private fun save(bitmap: Bitmap, name: String) {
        FileOutputStream(File(out, name)).use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
