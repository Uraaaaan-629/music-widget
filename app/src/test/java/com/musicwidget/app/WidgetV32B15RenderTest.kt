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
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
 * v3.2-bate15 の実レンダープレビュー。
 *
 *  - `m3-2x2-lyrics.png`: Material 3 2×2 の歌詞（12.5sp に上げても見切れない）
 *  - `settings-reset.png`: 「設定 > その他 > リセット」（クラッシュ診断情報の削除）
 *  - `design-closed.png`: タブ移動後にアコーディオンが閉じたデザイン画面
 *
 * `-Dwidget.render.out=/workspace/previews/v3.2-bate15` で出力先を指定できる。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WidgetV32B15RenderTest {

    private val out = File(
        System.getProperty("widget.render.out") ?: "/workspace/previews/v3.2-bate15"
    ).apply { mkdirs() }

    private val context get() = RuntimeEnvironment.getApplication()

    /**
     * Material 3 2×2 の歌詞。現在行だけを 12.5sp で2行まで。
     * 文字サイズと、歌詞ブロックがセルからはみ出していないことを確かめる。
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

        // 歌詞の現在行は 12.5sp（本番と同じ）。
        val now = parent.findViewById<TextView>(R.id.widget_lyric_now)
        assertTrue("歌詞の現在行が見つからない", now != null)
        assertEquals(
            "M3 2×2 の歌詞が 12.5sp になっていない",
            12.5f,
            now.textSize / (context.resources.displayMetrics.scaledDensity),
            0.6f
        )
        // 次の歌詞は出さない。
        val next = parent.findViewById<View>(R.id.widget_lyric_next)
        assertTrue("M3 で次の歌詞が出ている", next == null || next.visibility != View.VISIBLE)
        // 歌詞ブロックがセルからはみ出していない（見切れない）。
        val block = parent.findViewById<View>(R.id.widget_lyric_block)
        assertTrue("歌詞ブロックが下にはみ出している", block == null || block.bottom <= h)

        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        checker(canvas, w, h)
        parent.draw(canvas)
        save(bitmap, "m3-2x2-lyrics.png")
    }

    /** 「設定 > その他 > リセット」。クラッシュ診断情報の削除が並ぶ。 */
    @Test
    fun settingsReset() {
        RuntimeEnvironment.setQualifiers("w411dp-h1200dp-xxhdpi")
        val activity = app()
        prepare(activity)
        grantNotificationAccess(activity)
        val state = AppState(activity)
        state.refresh()
        state.selectTab(MainTab.SETTINGS)
        state.open(Route.MISC)
        state.open(Route.RESET)
        renderCompose(activity, "settings-reset.png", cropToContent = true) { AppRoot(state) }
    }

    /** デザインタブから離れたあと（アコーディオンは閉じている）。 */
    @Test
    fun designAfterLeavingTheTab() {
        RuntimeEnvironment.setQualifiers("w411dp-h1600dp-xxhdpi")
        val activity = app()
        prepare(activity)
        val state = AppState(activity)
        state.refresh()
        state.expandedCards = setOf("design", "text", "transition")
        state.selectTab(MainTab.MUSIC_NOW)
        state.selectTab(MainTab.DESIGN)
        renderCompose(activity, "design-closed.png", cropToContent = true) { AppRoot(state) }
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

    private fun checker(canvas: Canvas, w: Int, h: Int) {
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
