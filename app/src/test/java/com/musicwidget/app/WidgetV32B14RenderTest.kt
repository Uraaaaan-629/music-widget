package com.musicwidget.app

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.Looper
import android.provider.Settings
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
 * v3.2-bate14 の実レンダープレビュー。
 *
 *  - Material 3 デザインタブ: 4枚（デザイン → 形 → 表示 → アニメーション）
 *  - One UI デザインタブ
 *  - at Music（右側のジャケ写なし・曲名は横幅いっぱい）
 *  - Material 3 2×2（歌詞は現在行だけ・次の行なし）
 *  - 共有カード（ジャケットなし）
 *
 * `-Dwidget.render.out=/workspace/previews/v3.2-bate14` で出力先を指定できる。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WidgetV32B14RenderTest {

    private val out = File(
        System.getProperty("widget.render.out") ?: "/workspace/previews/v3.2-bate14"
    ).apply { mkdirs() }

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun designTabOneUi() {
        RuntimeEnvironment.setQualifiers("w411dp-h3400dp-xxhdpi")
        val activity = app()
        prepare(activity)
        val state = AppState(activity)
        state.refresh()
        state.chooseStyle(WidgetUpdater.Style.ONE_UI)
        state.setSize(3)
        state.expandedCards = setOf("design", "glass", "text", "transition")
        renderCompose(activity, "design-oneui.png", cropToContent = true) { AppRoot(state) }
    }

    @Test
    fun designTabM3() {
        RuntimeEnvironment.setQualifiers("w411dp-h3000dp-xxhdpi")
        val activity = app()
        prepare(activity)
        val state = AppState(activity)
        state.refresh()
        state.chooseStyle(WidgetUpdater.Style.M3)
        state.setSize(3)
        // v3.2-bate14: 「アニメーション」が独立したカードになった。
        state.expandedCards = setOf("m3design", "m3shape", "text", "m3transition")
        renderCompose(activity, "design-m3.png", cropToContent = true) { AppRoot(state) }
    }

    @Test
    fun atMusicTab() {
        val activity = app()
        prepare(activity)
        // v3.2-bate14: at Music の初期値は OFF。集計を見せるため ON にする。
        WidgetPrefs.setAtMusicEnabled(activity, true)
        seedMusicNow(activity)
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.MUSIC_NOW)
        renderCompose(activity, "at-music.png") { AppRoot(state) }
    }

    @Test
    fun shareCard() {
        // v3.2-bate13: アルバムアートを描かない新しい共有カード（PNG）。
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
    fun atMusicTabWhenAggregationIsOff() {
        val activity = app()
        prepare(activity)
        seedMusicNow(activity)
        WidgetPrefs.setAtMusicEnabled(activity, false)
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.MUSIC_NOW)
        renderCompose(activity, "at-music-off.png") { AppRoot(state) }
    }

    @Test
    fun settingsTop() {
        val activity = app()
        prepare(activity)
        grantNotificationAccess(activity)
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.SETTINGS)
        renderCompose(activity, "settings-top.png") { AppRoot(state) }
    }

    @Test
    fun settingsAtMusic() {
        val activity = app()
        prepare(activity)
        grantNotificationAccess(activity)
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.SETTINGS)
        state.open(Route.AT_MUSIC)
        renderCompose(activity, "settings-at-music.png") { AppRoot(state) }
    }

    @Test
    fun settingsOther() {
        val activity = app()
        prepare(activity)
        // 許可済みなので「準備」の行は出ない。
        grantNotificationAccess(activity)
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.SETTINGS)
        state.open(Route.MISC)
        renderCompose(activity, "settings-other.png") { AppRoot(state) }
    }

    @Test
    fun settingsReset() {
        val activity = app()
        prepare(activity)
        grantNotificationAccess(activity)
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.SETTINGS)
        state.open(Route.MISC)
        state.open(Route.RESET)
        renderCompose(activity, "settings-reset.png") { AppRoot(state) }
    }

    @Test
    fun oneUiStockTwoByTwo() {
        prepare(context)
        WidgetPrefs.setShowLyrics(context, false)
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
        // 角の外側が分かるよう市松模様を敷く。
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
        parent.draw(canvas)
        save(bitmap, "oneui-2x2.png")
    }

    /**
     * v3.2-bate14: Material 3 の 2×2。歌詞は **現在の行だけ**（次の行は出さない）。
     */
    @Test
    fun material3TwoByTwoLyrics() {
        prepare(context)
        WidgetPrefs.setShowLyrics(context, true)
        WidgetPrefs.setM3Design(context, M3Design.CLASSIC)
        val spec = WidgetUpdater.previewSpec(context, WidgetUpdater.Style.M3, 3)
        val density = context.resources.displayMetrics.density
        val w = (spec.widthDp * density).toInt()
        val h = (spec.heightDp * density).toInt()
        val remote = WidgetUpdater.previewRemoteViews(context, WidgetUpdater.Style.M3, 3)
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
        // 角の外側が分かるよう市松模様を敷く。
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
        parent.draw(canvas)
        // 歌詞の「次の行」が隠れていることも確かめる。
        val next = parent.findViewById<View>(R.id.widget_lyric_next)
        org.junit.Assert.assertTrue(
            "M3 で次の歌詞が出ている",
            next == null || next.visibility != View.VISIBLE
        )
        save(bitmap, "m3-2x2-lyrics.png")
    }

    // ---------------------------------------------------------------- helpers --//

    private fun app(): MainActivity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        WidgetPrefs.setLastSeenVersionCode(activity, BuildConfig.VERSION_CODE)
        return activity
    }

    private fun grantNotificationAccess(activity: MainActivity) {
        val component = ComponentName(activity, MusicNotificationListener::class.java)
        Settings.Secure.putString(
            activity.contentResolver,
            "enabled_notification_listeners",
            component.flattenToString()
        )
    }

    private fun prepare(target: android.content.Context) {
        WidgetPrefs.reset(target)
        WidgetPrefs.setAlphaPercent(target, 100)
        WidgetPrefs.setOneUiTexture(target, GlassStyle.TEXTURE_GLASS)
        WidgetPrefs.setOneUiTone(target, GlassStyle.TONE_BLACK)
        WidgetPrefs.setShowLyrics(target, true)
        WidgetPrefs.setShowProgress(target, true)
        WidgetPrefs.setTitleLines(target, 2)
        WidgetPrefs.setShowArtist(target, true)
        val meta = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, "No.7")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "Mrs. GREEN APPLE")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, 213_000L)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, SampleArt.bitmap())
            .build()
        NowPlaying.isPlaying = true
        NowPlaying.applyMetadata(meta)
        LyricsRepository.save(
            target, "No.7", "Mrs. GREEN APPLE",
            "[00:00.00]僕らの世界は鳴り響く\n[00:02.00]止まらないメロディが今夜\n[00:06.00]夜を越えて"
        )
        NowPlaying.applyPlaybackState(
            PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 3_000L, 1f).build()
        )
    }

    /** 直近7日に少しずつ聴いたことにして、at Music のグラフを実データで描く。 */
    private fun seedMusicNow(activity: MainActivity) {
        MusicNowRepository.clear(activity)
        MusicNowRepository.resetSessionForTest()
        val now = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, Calendar.DECEMBER)
            set(Calendar.DAY_OF_MONTH, 8)
            set(Calendar.HOUR_OF_DAY, 21)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val songs = listOf(
            "ニュー・マイ・ノーマル" to "Mrs. GREEN APPLE",
            "ツキマシテハ" to "Mrs. GREEN APPLE",
            "不純喫茶" to "なるみや",
            "ドロップレット" to "涮上舞 & いよわ",
            "リスキーゲーム" to "Mrs. GREEN APPLE"
        )
        val goes = listOf(2, 2, 2, 2, 1)
        for ((index, song) in songs.withIndex()) {
            for (play in 0 until goes[index]) {
                val start = now - (index * 3 + play) * 60_000L - 3_600_000L
                for (step in 0..25) {
                    MusicNowRepository.observe(
                        activity, song.first, song.second, 240_000L, true,
                        step * 1_000L,
                        art = SampleArt.bitmap(),
                        nowMs = start + step * 1_000L,
                        elapsedMs = step * 1_000L
                    )
                }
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
