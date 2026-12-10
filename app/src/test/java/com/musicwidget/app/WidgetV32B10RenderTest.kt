package com.musicwidget.app

import android.graphics.Bitmap
import android.graphics.Canvas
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar

/**
 * v3.2-bate10 の実レンダープレビュー。
 *
 *  - 設定タブ（4項目に整理）と「設定 > その他」（準備・使い方・リセット・
 *    プライバシー・更新履歴）
 *  - デザインタブの「切り替えアニメ」（ON / OFF だけ）
 *  - Music Now の右下（56dp の正円 FAB・アイコンのみ）
 *  - 生成した共有カード
 *
 * `-Dwidget.render.out=/workspace/previews/v3.2-bate10` で出力先を指定できる。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WidgetV32B10RenderTest {

    private val out = File(
        System.getProperty("widget.render.out") ?: "/workspace/previews/v3.2-bate10"
    ).apply { mkdirs() }

    @Test
    fun settingsTabWithFourItems() {
        val activity = app()
        prepare(activity)
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.SETTINGS)
        renderCompose(activity, "settings-tab.png") { AppRoot(state) }
    }

    @Test
    fun settingsOtherScreen() {
        RuntimeEnvironment.setQualifiers("w411dp-h1500dp-xxhdpi")
        val activity = app()
        prepare(activity)
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.SETTINGS)
        state.open(Route.MISC)
        renderCompose(activity, "settings-other.png", cropToContent = true) { AppRoot(state) }
    }

    @Test
    fun resetScreenFromOther() {
        RuntimeEnvironment.setQualifiers("w411dp-h1500dp-xxhdpi")
        val activity = app()
        prepare(activity)
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.SETTINGS)
        state.open(Route.MISC)
        state.open(Route.RESET)
        renderCompose(activity, "settings-reset.png", cropToContent = true) { AppRoot(state) }
    }

    @Test
    fun designTabWithFadeOn() {
        RuntimeEnvironment.setQualifiers("w411dp-h2100dp-xxhdpi")
        val activity = app()
        prepare(activity)
        WidgetPrefs.setFadeEnabled(activity, true)
        val state = AppState(activity)
        state.refresh()
        state.chooseStyle(WidgetUpdater.Style.ONE_UI)
        state.setSize(3)
        state.expandedCards = setOf("transition")
        renderCompose(activity, "design-tab-fade-on.png", cropToContent = true) { AppRoot(state) }
    }

    @Test
    fun musicNowShareButton() {
        val activity = app()
        prepare(activity)
        seedMusicNow(activity)
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.MUSIC_NOW)
        renderCompose(activity, "music-now-share.png") { AppRoot(state) }
    }

    @Test
    fun generatedShareCard() {
        val activity = app()
        prepare(activity)
        seedMusicNow(activity)
        val period = MusicNowRepository.Period.Month(MusicNowRepository.monthKey())
        val snapshot = MusicNowRepository.snapshot(activity, period)
        val bitmap = ShareCard.render(
            activity, snapshot, period, MusicNowRepository.recentDays(activity)
        )
        save(bitmap, "share-card.png")
    }

    // ---------------------------------------------------------------- helpers --//

    private fun app(): MainActivity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        WidgetPrefs.setLastSeenVersionCode(activity, BuildConfig.VERSION_CODE)
        return activity
    }

    private fun prepare(activity: MainActivity) {
        WidgetPrefs.setAlphaPercent(activity, 100)
        WidgetPrefs.setOneUiTexture(activity, GlassStyle.TEXTURE_FLAT)
        WidgetPrefs.setOneUiTone(activity, GlassStyle.TONE_BLACK)
        WidgetPrefs.setShowLyrics(activity, true)
        val meta = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, "ラブソングが歌えない")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "結束バンド")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, 213_000L)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, SampleArt.bitmap())
            .build()
        NowPlaying.isPlaying = true
        NowPlaying.applyMetadata(meta)
        LyricsRepository.save(
            activity, "ラブソングが歌えない", "結束バンド",
            "[00:00.00]スワイプされる日常\n[00:02.00]スクロールして また今日が過ぎる\n[00:06.00]君の声だけが残ってる"
        )
        NowPlaying.applyPlaybackState(
            PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 3_000L, 1f).build()
        )
    }

    private fun seedMusicNow(activity: MainActivity) {
        MusicNowRepository.clear(activity)
        MusicNowRepository.resetSessionForTest()
        val now = System.currentTimeMillis()
        val songs = listOf(
            "ラブソングが歌えない" to "結束バンド",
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
                if (Math.abs(android.graphics.Color.red(c) - android.graphics.Color.red(bg)) > 3 ||
                    Math.abs(android.graphics.Color.green(c) - android.graphics.Color.green(bg)) > 3 ||
                    Math.abs(android.graphics.Color.blue(c) - android.graphics.Color.blue(bg)) > 3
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
