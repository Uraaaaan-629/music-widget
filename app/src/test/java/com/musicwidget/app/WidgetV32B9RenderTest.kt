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
 * v3.2-bate9 の実レンダープレビュー。
 *
 *  - デザインタブの新しい並び（One UI / Material 3）
 *  - Music Now タブの「共有」ボタン
 *  - 実際に生成した共有カード（案B）
 *  - 設定タブ（リセット直下）と「設定 > リセット」画面
 *  - 静止した歌詞のバランス（2×2 / 2×3）
 *
 * `-Dwidget.render.out=/workspace/previews/v3.2-bate9` で出力先を指定できる。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WidgetV32B9RenderTest {

    private val out = File(
        System.getProperty("widget.render.out") ?: "/workspace/previews/v3.2-bate9"
    ).apply { mkdirs() }

    @Test
    fun designTabOrderMaterial3() {
        RuntimeEnvironment.setQualifiers("w411dp-h2100dp-xxhdpi")
        val activity = app()
        prepare(activity)
        val state = AppState(activity)
        state.refresh()
        state.chooseStyle(WidgetUpdater.Style.M3)
        state.setSize(3)
        state.expandedCards = setOf("m3design")
        renderCompose(activity, "design-tab-m3.png", cropToContent = true) { AppRoot(state) }
    }

    @Test
    fun designTabOrderOneUi() {
        RuntimeEnvironment.setQualifiers("w411dp-h2100dp-xxhdpi")
        val activity = app()
        prepare(activity)
        val state = AppState(activity)
        state.refresh()
        state.chooseStyle(WidgetUpdater.Style.ONE_UI)
        state.setSize(3)
        state.expandedCards = setOf("design")
        renderCompose(activity, "design-tab-oneui.png", cropToContent = true) { AppRoot(state) }
    }

    @Test
    fun musicNowWithShareButton() {
        val activity = app()
        prepare(activity)
        seedMusicNow(activity)
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.MUSIC_NOW)
        renderCompose(activity, "music-now-share.png") { AppRoot(state) }
    }

    @Test
    fun settingsTabWithReset() {
        val activity = app()
        prepare(activity)
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.SETTINGS)
        renderCompose(activity, "settings-tab.png") { AppRoot(state) }
    }

    @Test
    fun resetScreen() {
        RuntimeEnvironment.setQualifiers("w411dp-h1400dp-xxhdpi")
        val activity = app()
        prepare(activity)
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.SETTINGS)
        state.open(Route.RESET)
        renderCompose(activity, "settings-reset.png", cropToContent = true) { AppRoot(state) }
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

    @Test
    fun staticLyricBalance() {
        val activity = app()
        WidgetPrefs.reset(activity)
        WidgetPrefs.setAlphaPercent(activity, 100)
        WidgetPrefs.setOneUiTexture(activity, GlassStyle.TEXTURE_FLAT)
        WidgetPrefs.setOneUiTone(activity, GlassStyle.TONE_BLACK)
        WidgetPrefs.setShowLyrics(activity, true)
        prepare(activity)
        val m3 = WidgetUpdater.variants(WidgetUpdater.Style.M3)
        renderViews(activity, "lyrics-2x2-static.png", m3[3]) {
            WidgetUpdater.boundViews(activity, WidgetUpdater.Style.M3, m3[3])
        }
        renderViews(activity, "lyrics-2x3-static.png", m3[4]) {
            WidgetUpdater.boundViews(activity, WidgetUpdater.Style.M3, m3[4])
        }
        val oneUi = WidgetUpdater.variants(WidgetUpdater.Style.ONE_UI)[3]
        renderViews(activity, "lyrics-oneui-2x2-static.png", oneUi) {
            WidgetUpdater.boundViews(activity, WidgetUpdater.Style.ONE_UI, oneUi)
        }
        // 2×2 は横幅も狭いので、M3 の 160×184 でも同じ歌詞で確かめる。
        renderViews(activity, "lyrics-m3-2x2-static.png", m3[3]) {
            WidgetUpdater.boundViews(activity, WidgetUpdater.Style.M3, m3[3])
        }
    }

    // ---------------------------------------------------------------- helpers --//

    private fun app(): MainActivity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        WidgetPrefs.setLastSeenVersionCode(activity, BuildConfig.VERSION_CODE)
        return activity
    }

    private fun prepare(activity: MainActivity) {
        // プレビューが白い画面に埋もれないよう、One UI は濃いめの面にする。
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
        // 1秒ごとに observe するので、日ごとの秒数は小さく（合計で数分）。
        // 15秒を超えた時点で1回として数えられる。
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

    private fun renderViews(
        activity: MainActivity,
        name: String,
        variant: WidgetUpdater.Variant,
        build: () -> android.widget.RemoteViews
    ) {
        val density = activity.resources.displayMetrics.density
        val w = (variant.widthDp * density).toInt()
        val h = (variant.heightDp * density).toInt()
        val parent = FrameLayout(activity)
        val view = build().apply(activity, parent)
        parent.addView(view, FrameLayout.LayoutParams(w, h))
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        parent.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        parent.draw(Canvas(bitmap))
        save(bitmap, name)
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
