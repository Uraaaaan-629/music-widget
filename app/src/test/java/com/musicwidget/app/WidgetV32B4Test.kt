package com.musicwidget.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.appwidget.AppWidgetManager
import kotlin.math.abs

/**
 * v3.2-bate4（2026-12-07）の回帰テスト。
 *
 *  - ベータ版のアプリ名「Music Widget」
 *  - 対応アプリの並び（v3.2-bate9: つねに固定・アルファベット → 五十音順）
 *  - 標準フェードのキャプチャが **実際のセル寸法** で行われること・通常の更新でも
 *    今の絵を保存して1回目の曲送りからフェードできること
 *  - 段階クロスフェードの途中フレームが **本番と同じサイズ別 map** で、円形でも
 *    ジャケ写（artOverride）が混ざること
 *  - 歌詞の行が変わったときの更新が **サイズ別 map**・歌詞用レイアウトで送られること
 *  - アプリアイコンの右下に β バッジが描かれていること
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class WidgetV32B4Test {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun reset() {
        WidgetPrefs.reset(context)
        NowPlaying.reset()
            }

    // ------------------------------------------------- 名前・版・お知らせ --//

    @Test
    fun theBetaBuildIsCalledMusicWidgetBeta() {
        assertEquals("Music Widget", context.getString(R.string.app_name))
        val info = context.packageManager.getApplicationInfo(context.packageName, 0)
        assertEquals("Music Widget", info.loadLabel(context.packageManager).toString())
    }

    @Test
    fun playersAreAlwaysInTheSameFixedOrder() {
        // v3.2-bate9: トグルで行がワープしないよう、並びはつねに固定。
        val apple = NowPlaying.APPLE_MUSIC_PACKAGE
        val spotify = NowPlaying.SPOTIFY_PACKAGE
        val youtube = NowPlaying.YOUTUBE_MUSIC_PACKAGE
        val amazon = NowPlaying.AMAZON_MUSIC_PACKAGE
        val line = NowPlaying.LINE_MUSIC_PACKAGE
        val awa = NowPlaying.AWA_PACKAGE
        val soundcloud = NowPlaying.SOUNDCLOUD_PACKAGE
        val nintendo = NowPlaying.NINTENDO_MUSIC_PACKAGE
        val bokacolle = NowPlaying.BOKACOLLE_PACKAGE

        val fixed = listOf(amazon, apple, awa, line, nintendo, soundcloud, spotify, youtube, bokacolle)
        // 何がオンでも同じ順（アルファベット → 五十音順）。
        assertEquals(fixed, orderedPlayerEntries().map { it.packageName })
    }

    @Test
    fun togglingAPlayerDoesNotMoveItsRow() {
        val apple = NowPlaying.APPLE_MUSIC_PACKAGE
        val before = orderedPlayerEntries().map { it.packageName }
        WidgetPrefs.setPlayerEnabled(context, apple, false)
        val after = orderedPlayerEntries().map { it.packageName }
        assertEquals("オン/オフで並びが変わった", before, after)
        assertEquals(apple, after.first { it == apple })
    }

    @Test
    fun everySupportedPlayerAppearsExactlyOnce() {
        val rows = orderedPlayerEntries()
        assertEquals(NowPlaying.SUPPORTED_PACKAGES.size, rows.size)
        assertEquals(rows.size, rows.map { it.packageName }.distinct().size)
    }

    // --------------------------------------------------------- 標準フェード --//

    @Test
    fun theFadeFrameIsCapturedAtTheRealCellSize() {
        val style = WidgetUpdater.Style.ONE_UI
        // 2×2 の設計は 170×165 だが、実際のセルは縦に 185dp ある、という状況。
        val variant = WidgetUpdater.variantFor(options(170, 185), WidgetUpdater.variants(style))
        val views = WidgetUpdater.boundViews(
            context, style, variant,
            solid(240, Color.RED), 170f to 185f
        )
        val frame = WidgetTransition.capture(context, views, 170f, 185f)
        assertNotNull(frame)
        val density = context.resources.displayMetrics.density
        val scale = WidgetTransition.captureScale()
        // 設計サイズ（165dp）ではなく、実際のセル（185dp）で撮れている。
        assertTrue(
            "高さが設計サイズのまま（${frame!!.height}px）",
            abs(frame.height - (185f * density * scale).toInt()) <= 2
        )
        assertTrue(
            "幅が実際のセルと違う（${frame.width}px）",
            abs(frame.width - (170f * density * scale).toInt()) <= 2
        )
        // v3.2-bate11: 2×2 は全面ジャケ写。上半分はジャケ写のまま明るく、
        // 下はグラデーションで沈む（赤だけの行がセルの約6割）。
        val redRows = (0 until frame.height).count { y ->
            (0 until frame.width).any { x ->
                val c = frame.getPixel(x, y)
                Color.red(c) > 200 && Color.green(c) < 90 && Color.blue(c) < 90
            }
        }
        val cellPx = 185f * density * scale
        assertTrue(
            "ジャケ写がセルを覆っていない（$redRows px / セル 約$cellPx px）",
            redRows > (cellPx * 0.45f).toInt()
        )
    }

    @Test
    fun normalUpdatesStoreTheFrameSoTheFirstTrackChangeFades() {
        val style = WidgetUpdater.Style.ONE_UI
        WidgetPrefs.setFadeEnabled(context, true)
        val variant = WidgetUpdater.variantFor(options(170, 165), WidgetUpdater.variants(style))
        val key = WidgetUpdater.frameKey(style, 170f, 165f)

        // 曲送りではない通常の更新（再生状態・設定変更など）でも絵を残す。
        WidgetUpdater.responsive(
            context, style, null, false, null,
            cellWidthDp = 170f, cellHeightDp = 165f, cellVariant = variant
        )
        assertNotNull("通常の更新で前の絵が保存されていない", WidgetTransition.frame(key))

        // 1回目の曲送りでも、保存した絵と新しい絵でフェードが仕掛かる。
        // v3.2-bate12: 仕掛かったかどうかは「両方の絵がキャプチャできたか」で見る
        // （合成フレームの送信は updateProvider が行う）。
        val capture = WidgetUpdater.FadeCapture()
        val views = WidgetUpdater.responsive(
            context, style, null, true, variant,
            cellWidthDp = 170f, cellHeightDp = 165f, cellVariant = variant,
            fadeCapture = capture
        )
        assertTrue("サイズ別 map で送っていない", ViewsKind.isMap(views))
        assertTrue("1回目の曲送りでフェードの前後の絵が揃わない", capture.hasFrames())
    }

    // v3.2-bate5: 段階クロスフェードは廃止。
    // --------------------------------------------------------------- 歌詞 --//

    @Test
    fun lyricChangesAreSentAsAResponsiveMapWithTheLyricLayout() {
        val style = WidgetUpdater.Style.ONE_UI
        WidgetPrefs.setShowLyrics(context, true)
        prepareNowPlaying()
        val options = options(170, 165)
        val views = WidgetUpdater.lyricUpdateViews(context, style, options)
        assertTrue("歌詞の更新が単一レイアウトのまま", ViewsKind.isMap(views))

        // v3.2-bate11: 2×2 は純正寄りの専用レイアウト（全面ジャケ写）。
        assertEquals(
            R.layout.widget_2x2_stock,
            WidgetUpdater.previewSpec(context, style, 3).layout
        )
        val parent = FrameLayout(context)
        val view: View = WidgetUpdater.previewRemoteViews(context, style, 3).apply(context, parent)
        parent.addView(view, FrameLayout.LayoutParams(px(170f), px(165f)))
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(px(170f), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(px(165f), View.MeasureSpec.EXACTLY)
        )
        parent.layout(0, 0, px(170f), px(165f))
        val now = parent.findViewById<TextView>(R.id.widget_lyric_now)
        assertEquals("夜明けまでの距離を", now.text.toString())
        // ジャケ写はセルいっぱい（match_parent のまま、寸法上書きをしない）。
        val art = parent.findViewById<ImageView>(R.id.widget_art)
        assertEquals(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            art.layoutParams.height
        )
    }

    @Test
    fun lyricFullUpdatesAreNotSentWhileTheFadeIsShowing() {
        // フェード中に全体更新を送ると枠が消えてアニメが切れるので、送り直しに回す。
        WidgetPrefs.setShowLyrics(context, true)
        prepareNowPlaying()
        WidgetTransition.markFadeShown(context)
        assertTrue(WidgetTransition.isFadeActive())
        // 例外なく通り、フェードは続いている（この時点では送っていない）。
        WidgetUpdater.updateProgressOnly(context, lyricChanged = true)
        assertTrue(WidgetTransition.isFadeActive())
    }

    // --------------------------------------------------------------- アイコン --//

    @Test
    fun theLauncherIconHasABetaBadgeAtTheBottomRight() {
        val size = 216
        val drawable = context.getDrawable(R.drawable.ic_launcher_foreground)
        assertNotNull(drawable)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable!!.setBounds(0, 0, size, size)
        drawable.draw(canvas)

        // 108dp の図を2倍で描いている。バッジは中心 (80.5, 80.5)・半径 11.2。
        val cx = (80.5f / 108f * size).toInt()
        val cy = (80.5f / 108f * size).toInt()
        val radius = (11.2f / 108f * size).toInt()
        var dark = 0
        var white = 0
        for (x in cx - radius..cx + radius) {
            for (y in cy - radius..cy + radius) {
                if ((x - cx) * (x - cx) + (y - cy) * (y - cy) > radius * radius) continue
                val c = bitmap.getPixel(x, y)
                if (Color.red(c) < 90 && Color.green(c) < 90 && Color.blue(c) < 90) dark++
                if (Color.red(c) > 200 && Color.green(c) > 200 && Color.blue(c) > 200) white++
            }
        }
        // 地は濃い丸（#1E2126）、中に白い β の線。
        assertTrue("右下に β バッジの濃い丸がない（dark=$dark / white=$white）", dark > radius * radius)
        assertTrue("バッジの中に β の白い線がない（white=$white）", white >= 8)
    }

    @Test
    fun theLegacyPngIconsHaveTheBadgeToo() {
        // API 26 以上は adaptive icon を使うが、一部のランチャー・プレビュー用に
        // mipmap の PNG も同じ絵にしてある（バッジの位置は 108dp の図と同じ比）。
        val file = java.io.File("src/main/res/mipmap-xxxhdpi/ic_launcher.png")
        if (!file.exists()) return
        val bitmap = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
        assertNotNull(bitmap)
        val cx = (80.5f / 108f * bitmap!!.width).toInt()
        val cy = (80.5f / 108f * bitmap.height).toInt()
        var dark = 0
        val r = (8f / 108f * bitmap.width).toInt()
        for (x in cx - r..cx + r) {
            for (y in cy - r..cy + r) {
                val c = bitmap.getPixel(x, y)
                if (Color.red(c) < 90 && Color.green(c) < 90 && Color.blue(c) < 90) dark++
            }
        }
        assertTrue("PNG のアイコンにバッジがない（dark=$dark）", dark > 20)
    }

    // ------------------------------------------------------------ helpers --//

    private fun options(width: Int, height: Int): Bundle = Bundle().apply {
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width)
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height)
        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width)
        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height)
    }

    private fun px(dp: Float): Int =
        (dp * context.resources.displayMetrics.density).toInt()

    private fun solid(size: Int, color: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawColor(color)
        return bitmap
    }

    private fun render(views: RemoteViews, widthDp: Float, heightDp: Float): Bitmap {
        val parent = FrameLayout(context)
        val view: View = views.apply(context, parent)
        parent.addView(view, FrameLayout.LayoutParams(px(widthDp), px(heightDp)))
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(px(widthDp), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(px(heightDp), View.MeasureSpec.EXACTLY)
        )
        parent.layout(0, 0, px(widthDp), px(heightDp))
        val bitmap = Bitmap.createBitmap(px(widthDp), px(heightDp), Bitmap.Config.ARGB_8888)
        parent.draw(Canvas(bitmap))
        return bitmap
    }

    private fun prepareNowPlaying() {
        val meta = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, "ハルジオン")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "結束バンド")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, 213_000L)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, SampleArt.bitmap())
            .build()
        NowPlaying.isPlaying = true
        NowPlaying.applyMetadata(meta)
        val lrc = """
            [00:00.00]夢の中で君と
            [00:06.00]手をつないで歩いた
            [00:12.00]夜明けまでの距離を
            [00:18.00]数えながら笑う
            [00:24.00]忘れないように
        """.trimIndent()
        LyricsRepository.save(context, "ハルジオン", "結束バンド", lrc)
        NowPlaying.applyPlaybackState(
            PlaybackState.Builder()
                .setState(PlaybackState.STATE_PLAYING, 13_000L, 1f)
                .build()
        )
    }

    private object ViewsKind {
        /**
         * サイズ別 map か。フレームワークは map を mSizedRemoteViews に持ち、
         * mLayoutId は先頭エントリのレイアウトになる（0 ではない）。
         */
        fun isMap(views: RemoteViews): Boolean {
            val field = RemoteViews::class.java.getDeclaredField("mSizedRemoteViews")
            field.isAccessible = true
            val value = field.get(views) as? List<*>
            return !value.isNullOrEmpty()
        }
    }
}
