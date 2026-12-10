package com.musicwidget.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaMetadata
import android.widget.FrameLayout
import android.widget.RemoteViews
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * v3.2-bate3（2026-12-06 の実機スクショ・動画）で直したものの回帰テスト。
 *
 *  - 標準フェード用のキャプチャが **実寸でレイアウトしてから縮小** すること
 *    （0.35 倍の枠で measure してジャケ写・文字・ボタンが切れるバグ）
 *  - 円形 1 / 円形 2 / レコードで歌詞の余白が確保されること・実際に描かれること
 *  - 段階クロスフェードを「同じ曲の更新」で止めないこと（止めるのは曲が変わった時だけ）
 *  - One UI 2×2＋歌詞の専用レイアウト、キャンバスの当たり判定補正、ほか小物
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class WidgetV32B3Test {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun reset() {
        WidgetPrefs.reset(context)
        NowPlaying.reset()
    }

    // -------------------------------------- A: キャプチャは実寸でレイアウトする --//

    @Test
    fun captureMeasuresAtFullSizeAndOnlyShrinksTheBitmap() {
        // 80dp の赤いジャケ写を、2×2（170×165dp）のレイアウトに置く。
        val views = RemoteViews(context.packageName, R.layout.widget_2x2)
        views.setImageViewBitmap(R.id.widget_art, solid(240, Color.RED))
        val frame = WidgetTransition.capture(context, views, 170f, 165f)
        assertNotNull(frame)

        val density = context.resources.displayMetrics.density
        val scale = WidgetTransition.captureScale()
        // Bitmap は実寸 × 0.6。
        assertTrue(abs(frame!!.width - (170f * density * scale).toInt()) <= 2)
        assertTrue(abs(frame.height - (165f * density * scale).toInt()) <= 2)

        // 赤いジャケ写が 80dp 分の高さで残っていること。bate2 は 0.35 倍の
        // 57dp の枠で measure していたため、ジャケ写が 50px ほどに潰れていた。
        val redRows = (0 until frame.height).count { y ->
            (0 until frame.width).any { x ->
                val c = frame.getPixel(x, y)
                Color.red(c) > 200 && Color.green(c) < 90 && Color.blue(c) < 90
            }
        }
        val expected = 80f * density * scale
        assertTrue(
            "ジャケ写の高さが足りない（$redRows px / 期待 $expected px）",
            redRows >= (expected * 0.85f).toInt()
        )
    }

    @Test
    fun captureUsesASharperScaleThanBate2() {
        assertEquals(0.60f, WidgetTransition.captureScale(), 0.001f)
        assertTrue(WidgetTransition.captureLayoutWidthPx(context, 170f) >= 8)
    }

    // --------------------------------- B: 円形・レコードの歌詞の余白と描画 --//

    @Test
    fun circleDesignsReserveRoomForLyrics() {
        for (design in listOf(M3Design.CIRCLE, M3Design.CIRCLE_ART)) {
            val withLyrics = inputs(design, "夢の中で君と", "手をつないで歩いた")
            val room = M3Canvas.lyricRoomDp(withLyrics)
            assertTrue("$design の歌詞の余白が 20dp 未満（$room）", room >= 20f)
            val without = inputs(design, "", "")
            assertTrue(
                "$design は歌詞 ON のほうが余白が広いはず",
                room > M3Canvas.lyricRoomDp(without)
            )
        }
    }

    @Test
    fun vinylReservesRoomForOneLyricLine() {
        val withLyrics = inputs(M3Design.VINYL, "夢の中で君と", "")
        assertTrue(M3Canvas.lyricRoomDp(withLyrics) >= 10f)
    }

    @Test
    fun allThreeCanvasDesignsDrawTheCurrentLyric() {
        for (design in listOf(M3Design.CIRCLE, M3Design.CIRCLE_ART, M3Design.VINYL)) {
            val blank = M3Canvas.render(context, inputs(design, "", ""), 1f)
            val lyric = M3Canvas.render(context, inputs(design, "夢の中で君と", "手をつないで歩いた"), 1f)
            assertFalse("$design に歌詞が描かれていない", blank.sameAs(lyric))
        }
    }

    @Test
    fun canvasHitsFollowTheFitCenterLetterbox() {
        val hit = M3Canvas.Hit(M3Canvas.ACTION_TOGGLE, 10f, 20f, 60f, 80f)
        // 同じ寸法なら、そのまま（左右上下の余白になる）。
        val same = M3Canvas.hitInsetsDp(hit, 160f, 184f, 160f, 184f)
        assertEquals(10f, same[0], 0.01f)
        assertEquals(20f, same[1], 0.01f)
        assertEquals(100f, same[2], 0.01f)
        assertEquals(104f, same[3], 0.01f)
        // 横に広いセル（170×184）では、fitCenter で左右に 5dp ずつ余白ができる。
        val wide = M3Canvas.hitInsetsDp(hit, 160f, 184f, 170f, 184f)
        assertEquals(15f, wide[0], 0.01f)
        assertEquals(105f, wide[2], 0.01f)
        assertTrue(abs(wide[1] - 20f) < 0.01f)
    }

    // v3.2-bate5: 段階クロスフェードは廃止。
    // --------------------------------------------------------- 小物の修正 --//

    @Test
    fun surfaceScaleNeverExceeds520PxOnTheLongSide() {
        assertEquals(2f, M3Canvas.surfaceScale(160f, 184f), 0.001f)
        val wide = M3Canvas.surfaceScale(340f, 165f)
        assertTrue(wide * 340f <= 521f)
        assertEquals(1f, M3Canvas.surfaceScale(900f, 100f), 0.001f)
    }

    @Test
    fun emptyLyricsAreNotStoredAsFetchedForever() {
        assertFalse(LyricsRepository.shouldStoreLyrics(null))
        assertFalse(LyricsRepository.shouldStoreLyrics(""))
        assertFalse(LyricsRepository.shouldStoreLyrics("   \n "))
        assertTrue(LyricsRepository.shouldStoreLyrics("[00:00.00]歌詞"))
    }

    // ------------------------------------ Steering: 表記ゆれの再検索と並列取得 --//

    @Test
    fun bracketAndFeatSuffixesAreRemovedForTheSecondSearch() {
        assertEquals("夜に駆ける", LyricsSource.cleanName("夜に駆ける (feat. 〇〇)"))
        assertEquals("群青", LyricsSource.cleanName("群青（Live）"))
        assertEquals("ハルジオン", LyricsSource.cleanName("ハルジオン [Remix]"))
        assertEquals("タイトル", LyricsSource.cleanName("タイトル -Reloaded-"))
        assertEquals("Song", LyricsSource.cleanName("Song (feat. X) - Remastered"))
        assertEquals("結束バンド", LyricsSource.cleanName("結束バンド feat. 喜多"))
        // 括弧も副題も無い名前は変えない。
        assertEquals("ハルジオン", LyricsSource.cleanName("ハルジオン"))
        // 全部括弧の曲名は、空にせず元の文字列へ戻す。
        assertEquals("(Instrumental)", LyricsSource.cleanName("(Instrumental)"))
    }

    @Test
    fun cleanedQueryIsOnlyReturnedWhenSomethingChanged() {
        assertNull(LyricsSource.cleanedQuery("ハルジオン", "結束バンド"))
        val cleaned = LyricsSource.cleanedQuery("夜に駆ける (feat. 〇〇)", "YOASOBI")
        assertNotNull(cleaned)
        assertEquals("夜に駆ける", cleaned!!.first)
        assertEquals("YOASOBI", cleaned.second)
    }

    @Test
    fun searchPicksTheCandidateWithTheClosestDuration() {
        val body = """[
            {"duration": 200.0, "syncedLyrics": "[00:00.00]別バージョン"},
            {"duration": 213.0, "syncedLyrics": "[00:00.00]ぴったり"},
            {"duration": 250.0, "syncedLyrics": "[00:00.00]長い版"}
        ]""".trimIndent()
        assertEquals(
            "[00:00.00]ぴったり",
            LyricsSource.parseSearchResponse(body, durationMs = 213_000L)
        )
        // 長さが無い応答は、これまでどおり最初の同期歌詞。
        val noDuration = """[{"syncedLyrics":"[00:00.00]先頭"},{"syncedLyrics":"[00:00.00]次"}]""".trimIndent()
        assertEquals("[00:00.00]先頭", LyricsSource.parseSearchResponse(noDuration, 213_000L))
    }

    @Test
    fun fetchingANewTrackUpdatesTheCurrentKeyImmediately() {
        WidgetPrefs.setShowLyrics(context, true)
        val meta = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, "キー更新テスト")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "テスト歌手")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, 180_000L)
            .build()
        NowPlaying.applyMetadata(meta)
        LyricsRepository.maybeFetch(context)
        assertEquals(
            LyricsRepository.key("キー更新テスト", "テスト歌手"),
            LyricsRepository.currentKeyForTest()
        )
    }

    @Test
    fun sliderCommitsTheLatestValueAfterAQuickRelease() {
        val buffer = SliderValueBuffer(50)
        buffer.onChanged(57)
        // 素早く離すと state は 55 のまま届くことがある。最新の 57 を保存する。
        assertEquals(57, buffer.commit(55))
        buffer.syncExternal(80, dragging = false)
        assertEquals(80, buffer.commit(55))
        buffer.syncExternal(10, dragging = true)
        assertEquals(80, buffer.commit(55))
    }

    @Test
    fun oneUi2x2UsesTheStockLayoutWithOrWithoutLyricsOnEveryApi() {
        // v3.2-bate11: One UI の 2×2 は、歌詞の有無にかかわらず純正寄りの
        // 専用レイアウト（全面ジャケ写）を使う。
        WidgetPrefs.setShowLyrics(context, false)
        assertEquals(
            R.layout.widget_2x2_stock,
            WidgetUpdater.previewSpec(context, WidgetUpdater.Style.ONE_UI, 3).layout
        )
        WidgetPrefs.setShowLyrics(context, true)
        assertEquals(
            R.layout.widget_2x2_stock,
            WidgetUpdater.previewSpec(context, WidgetUpdater.Style.ONE_UI, 3).layout
        )
    }

    @Test
    fun updateAllAsyncEndsUpOnTheSamePicture() {
        // ワーカー経由でも落ちず、最後に本物の状態で描けること（例外を出さない）。
        WidgetPrefs.setM3Design(context, M3Design.CLASSIC)
        WidgetUpdater.updateAllAsync(context)
        Thread.sleep(300)
    }

    // ------------------------------------------------------------ helpers --//

    private fun solid(size: Int, color: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawColor(color)
        return bitmap
    }

    private fun inputs(design: String, lyricNow: String, lyricNext: String): M3Canvas.Inputs =
        M3Canvas.Inputs(
            design = design,
            widthDp = 160f,
            heightDp = 184f,
            twoRows = true,
            palette = M3Style.Palette(
                0xFFE7DDF6.toInt(), 0xFF201D24.toInt(), 0xFF7A4BC4.toInt(),
                0xFFFFFFFF.toInt(), 0xFFD8C8F0.toInt()
            ),
            bgSource = M3Background.DYNAMIC,
            manualColor = 0xFF3355AA.toInt(),
            container = M3Style.CONTAINER_CARD,
            artShape = M3Style.ART_SQUIRCLE,
            buttonShape = M3Style.BUTTON_CIRCLE,
            art = null,
            title = "ハルジオン",
            artist = "結束バンド",
            showArtist = false,
            playing = true,
            saturation = 1f,
            inkOverride = null,
            lyricNow = lyricNow,
            lyricNext = lyricNext
        )
}
