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
import java.util.Calendar

/**
 * v3.2-bate11 の実レンダープレビュー。
 *
 *  - One UI 2×2 の純正寄りデザイン（歌詞オフ / オン）
 *  - デザインタブ: M3 の「曲名・表示」の中にフェード切り替え、One UI の独立カード
 *  - 右下の丸ボタン（共有 / ＋）の位置
 *
 * `-Dwidget.render.out=/workspace/previews/v3.2-bate11` で出力先を指定できる。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WidgetV32B11RenderTest {

    private val out = File(
        System.getProperty("widget.render.out") ?: "/workspace/previews/v3.2-bate11"
    ).apply { mkdirs() }

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun oneUiStockTwoByTwoWithoutLyrics() {
        prepare(context)
        WidgetPrefs.setShowLyrics(context, false)
        WidgetPrefs.setShowProgress(context, true)
        WidgetPrefs.setAlphaPercent(context, 100)
        WidgetPrefs.setOneUiTone(context, GlassStyle.TONE_BLACK)
        WidgetPrefs.setOneUiTexture(context, GlassStyle.TEXTURE_GLASS)
        renderWidget(WidgetUpdater.Style.ONE_UI, 3, "oneui-2x2-stock.png")
    }

    @Test
    fun oneUiStockTwoByTwoWithLyrics() {
        prepare(context)
        WidgetPrefs.setShowLyrics(context, true)
        WidgetPrefs.setShowProgress(context, true)
        WidgetPrefs.setAlphaPercent(context, 100)
        WidgetPrefs.setOneUiTone(context, GlassStyle.TONE_BLACK)
        WidgetPrefs.setOneUiTexture(context, GlassStyle.TEXTURE_FLAT)
        renderWidget(WidgetUpdater.Style.ONE_UI, 3, "oneui-2x2-stock-lyrics.png")
    }

    @Test
    fun designTabMaterial3() {
        RuntimeEnvironment.setQualifiers("w411dp-h2100dp-xxhdpi")
        val activity = app()
        prepare(activity)
        val state = AppState(activity)
        state.refresh()
        state.chooseStyle(WidgetUpdater.Style.M3)
        state.setSize(3)
        state.expandedCards = setOf("text")
        renderCompose(activity, "design-tab-m3.png", cropToContent = true) { AppRoot(state) }
    }

    @Test
    fun designTabOneUi() {
        RuntimeEnvironment.setQualifiers("w411dp-h2100dp-xxhdpi")
        val activity = app()
        prepare(activity)
        val state = AppState(activity)
        state.refresh()
        state.chooseStyle(WidgetUpdater.Style.ONE_UI)
        state.setSize(3)
        state.expandedCards = setOf("transition")
        renderCompose(activity, "design-tab-oneui.png", cropToContent = true) { AppRoot(state) }
    }

    @Test
    fun musicNowDockButton() {
        val activity = app()
        prepare(activity)
        seedMusicNow(activity)
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.MUSIC_NOW)
        renderCompose(activity, "music-now-share.png") { AppRoot(state) }
    }

    @Test
    fun designTabDockButton() {
        val activity = app()
        prepare(activity)
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.DESIGN)
        renderCompose(activity, "design-dock.png") { AppRoot(state) }
    }

    // ---------------------------------------------------------------- helpers --//

    private fun app(): MainActivity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        WidgetPrefs.setLastSeenVersionCode(activity, BuildConfig.VERSION_CODE)
        return activity
    }

    private fun prepare(target: android.content.Context) {
        WidgetPrefs.setAlphaPercent(target, 100)
        WidgetPrefs.setOneUiTexture(target, GlassStyle.TEXTURE_FLAT)
        WidgetPrefs.setOneUiTone(target, GlassStyle.TONE_BLACK)
        WidgetPrefs.setShowLyrics(target, true)
        WidgetPrefs.setShowProgress(target, true)
        WidgetPrefs.setTitleLines(target, 2)
        WidgetPrefs.setShowArtist(target, true)
        val meta = MediaMetadata.Builder()
            // 実機スクショと同じ「No.7 - Mrs. GREEN APPLE」の曲名。
            .putString(MediaMetadata.METADATA_KEY_TITLE, "No.7")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "Mrs. GREEN APPLE")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, 213_000L)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, SampleArt.bitmap())
            .build()
        NowPlaying.isPlaying = true
        NowPlaying.applyMetadata(meta)
        LyricsRepository.save(
            target, "No.7", "Mrs. GREEN APPLE",
            "[00:00.00]僕らの世界は鳴り響く\n[00:02.00]止まらないメロディ\n[00:06.00]夜を越えて"
        )
        NowPlaying.applyPlaybackState(
            PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 3_000L, 1f).build()
        )
    }

    private fun renderWidget(style: WidgetUpdater.Style, index: Int, name: String) {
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
        canvas.drawColor(Color.rgb(52, 58, 68))
        parent.draw(canvas)
        save(bitmap, name)
    }

    private fun seedMusicNow(activity: MainActivity) {
        MusicNowRepository.clear(activity)
        MusicNowRepository.resetSessionForTest()
        val now = System.currentTimeMillis()
        val songs = listOf(
            "No.7" to "Mrs. GREEN APPLE",
            "ライラック" to "Mrs. GREEN APPLE",
            "晴る" to "ヨルシカ",
            "又三郎" to "ヨルシカ",
            "ハルジオン" to "結束バンド"
        )
        val perDay = listOf(40, 55, 35, 60, 50, 65, 80)
        for ((dayIndex, seconds) in perDay.withIndex()) {
            val day = Calendar.getInstance().apply {
                timeInMillis = now
                add(Calendar.DAY_OF_YEAR, dayIndex - (perDay.size - 1))
                set(Calendar.HOUR_OF_DAY, 21)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val start = day.timeInMillis
            val song = songs[dayIndex % songs.size]
            var step = 0
            while (step <= seconds) {
                MusicNowRepository.observe(
                    activity, song.first, song.second, 240_000L, true,
                    step * 1_000L,
                    art = SampleArt.bitmap(),
                    nowMs = start + step * 1_000L,
                    elapsedMs = step * 1_000L
                )
                step += 1
            }
        }
        MusicNowRepository.resetSessionForTest()
    }

    private fun renderCompose(
        activity: ComponentActivity,
        name: String,
        cropToContent: Boolean = false,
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
        save(if (cropToContent) trimBottom(bitmap) else bitmap, name)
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
        val h = (bottom + 40).coerceAtMost(source.height)
        return Bitmap.createBitmap(source, 0, 0, source.width, h)
    }

    private fun save(bitmap: Bitmap, name: String) {
        FileOutputStream(File(out, name)).use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
