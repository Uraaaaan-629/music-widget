package com.musicwidget.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.1-beta1 の曲名サイズと再生ボタンの寸法（実機なしで確かめられる純粋な計算）。
 *
 * 1行は右エリアを「上: 曲名 / 下: 操作列」の2段にしたので、文字に使える高さは
 * ジャケ写の一辺から操作列とアーティスト名を引いた分。再生ボタンは操作列の
 * 高さいっぱい（＝ひと回り大きく）なる。
 */
class TitleSizeTest {

    private val bases = listOf(16f, 17f, 18f)

    @Test
    fun oneRowOneLineWithoutArtistKeepsTheBaseSize() {
        assertEquals(17f, WidgetUpdater.titleSize(17f, false, 1, false), 0.001f)
        assertEquals(18f, WidgetUpdater.titleSize(18f, false, 1, false), 0.001f)
    }

    @Test
    fun titleAlwaysFitsTheOneRowContentHeight() {
        for (base in bases) {
            for (art in listOf(50f, 56f, 62f)) {
                for (lines in 1..2) {
                    for (artist in listOf(false, true)) {
                        val sp = WidgetUpdater.titleSize(base, false, lines, artist, art)
                        val controls = WidgetUpdater.controlsHeightDp(
                            false, false, lines, true, artist, art
                        )!!
                        // 2行の曲名でアーティスト名が入らない場合は、そもそも出さない。
                        if (artist && !WidgetUpdater.artistFitsOneRow(art, controls, lines)) continue
                        val artistDp = if (artist) 11f else 0f
                        val used = sp * lines * 1.18f + controls + artistDp
                        assertTrue(
                            "base=$base art=$art lines=$lines artist=$artist sp=$sp -> $used",
                            used <= art + 0.6f
                        )
                    }
                }
            }
        }
    }

    @Test
    fun artistOnOneRowStillGetsAReadableTitle() {
        for (base in bases) {
            val sp = WidgetUpdater.titleSize(base, false, 1, true, 62f)
            assertTrue("base=$base sp=$sp", sp >= 14f)
        }
    }

    @Test
    fun twoRowTitlesKeepTheirBaseSize() {
        for (base in listOf(19.5f, 22f, 24f)) {
            assertEquals(base, WidgetUpdater.titleSize(base, true, 1, false), 0.001f)
            assertEquals(base, WidgetUpdater.titleSize(base, true, 2, true), 0.001f)
        }
    }

    @Test
    fun oneRowPlayButtonFillsTheControlsRow() {
        // v3.1-beta1: 再生ボタンは操作列の高さいっぱい（26〜34dp）。
        for (art in listOf(50f, 56f, 62f)) {
            val controls = WidgetUpdater.oneRowControlsDp(art)
            assertEquals(controls, WidgetUpdater.playSizeDp(false, false, 1, true, true, art), 0.001f)
            assertTrue("art=$art controls=$controls", controls in 26f..34f)
        }
        // 2行はこれまでどおり大きい（2×2 は 46dp、2×3/2×4 は 48dp）。
        assertEquals(46f, WidgetUpdater.playSizeDp(true, true, 1, true), 0.001f)
        assertEquals(48f, WidgetUpdater.playSizeDp(true, false, 1, true), 0.001f)
    }

    @Test
    fun twoLinesKeepTheControlsRowSlim() {
        assertEquals(26f, WidgetUpdater.controlsHeightDp(false, false, 2, true, true, 62f)!!, 0.001f)
    }

    @Test
    fun artistSizeStaysBelowTheTitle() {
        for (base in bases) {
            for (lines in 1..2) {
                val title = WidgetUpdater.titleSize(base, false, lines, true)
                val artist = WidgetUpdater.artistSize(title, oneRow = true)
                assertTrue("$title / $artist", artist <= title)
                assertTrue(artist in 8.4f..10.1f)
            }
        }
    }
}

/** v3.1-beta1: 底辺のバーが枠の角丸からはみ出さないこと。 */
class ProgressInsetTest {

    @Test
    fun barStartsInsideTheRoundedCorner() {
        // 角丸 r・バーの高さ 4dp のとき、y = h-4 で枠の内側になる x から始める。
        for (r in listOf(28f, 39f, 44f)) {
            val inset = WidgetUpdater.progressInsetDp(r)
            val inside = r - kotlin.math.sqrt(2f * r * 4f - 16f)
            assertTrue("r=$r inset=$inset inside=$inside", inset >= inside)
            assertTrue("r=$r inset=$inset", inset <= r)
        }
    }

    @Test
    fun widerCornersPushTheBarFurtherIn() {
        assertTrue(WidgetUpdater.progressInsetDp(28f) < WidgetUpdater.progressInsetDp(44f))
    }
}
