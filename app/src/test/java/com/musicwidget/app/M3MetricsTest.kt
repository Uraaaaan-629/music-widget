package com.musicwidget.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.1-beta1: M3 ウィジェットの寸法。
 *
 * 成実の依頼（2026-11-29）:
 *  - 1行（1×2〜1×4）は 上・下・左の余白を同じにして、ジャケ写を縦いっぱいに
 *  - 1行の再生ボタンをひと回り大きく（⏮⏭ との間隔は詰める）
 *  - 2×2 はジャケ写を左上に大きく、右に曲名、下に大きめの操作列
 *
 * 実機なしで確かめられる純粋な計算として固定しておく。
 */
class M3MetricsTest {

    private val widths = listOf(170f, 255f, 340f)

    @Test
    fun oneRowArtFitsInsideTheCellHeight() {
        // v3.1-beta7: 上下の余白 6dp を引いた 66dp、カプセルは丸の内側（0.70）まで。
        for (width in widths) {
            for (container in M3Style.CONTAINERS) {
                val art = WidgetUpdater.m3ArtDp(width, false, container)
                assertTrue("width=$width container=$container art=$art", art <= 66f)
                assertTrue("width=$width container=$container art=$art", art >= 44f)
            }
        }
    }

    @Test
    fun oneRowContentIsCentredWithTheSamePadding() {
        // v3.1-beta6: 上下左右とも 6dp。beta5 の「下だけ +4dp」で上に寄っていたのを直した。
        for (width in widths) {
            for (container in M3Style.CONTAINERS) {
                val m = WidgetUpdater.metrics(
                    WidgetUpdater.Variant(width, 78f, R.layout.widget_m3_1row, true, 18f),
                    m3 = true, lines = 1, container = container, withArtist = false
                )
                assertEquals(6f, m.paddingDp, 0.001f)
                assertTrue("width=$width container=$container", m.artDp + m.paddingDp * 2f <= 78.01f)
                // カプセルは丸の内側に収まる（高さの 0.70 以下。v3.1-beta7: 0.64 → 0.70）。
                if (container == M3Style.CONTAINER_PILL) {
                    assertTrue("art=${m.artDp}", m.artDp <= 78f * 0.70f + 0.01f)
                }
                // ▶ は操作列いっぱい、⏮ ⏭ はその 78%。
                assertEquals(m.controlsDp, m.playDp, 0.001f)
                assertEquals(m.playDp * 0.78f, m.skipDp, 0.001f)
            }
        }
    }

    @Test
    fun capsuleIsSmallerThanCardAndSquare() {
        for (width in widths) {
            for (rows in listOf(false, true)) {
                val pill = WidgetUpdater.m3ArtDp(width, rows, M3Style.CONTAINER_PILL)
                val card = WidgetUpdater.m3ArtDp(width, rows, M3Style.CONTAINER_CARD)
                val square = WidgetUpdater.m3ArtDp(width, rows, M3Style.CONTAINER_SQUARE)
                assertTrue("width=$width rows=$rows pill=$pill card=$card", pill < card)
                // 1行はカプセル以外は同じ大きさ（縦いっぱい）、2行はスクエアが一番大きい。
                if (rows) {
                    assertTrue("width=$width card=$card square=$square", card < square)
                } else {
                    assertEquals(card, square, 0.001f)
                }
            }
        }
    }

    @Test
    fun widerCellsGetBiggerOrEqualArt() {
        for (container in M3Style.CONTAINERS) {
            val small = WidgetUpdater.m3ArtDp(widths[0], false, container)
            val medium = WidgetUpdater.m3ArtDp(widths[1], false, container)
            val large = WidgetUpdater.m3ArtDp(widths[2], false, container)
            // v3.1-beta6: カプセルは高さの 0.64 で頭打ちになるので、広いセルでも
            // 同じ値になることがある（狭い 1×2 だけはさらに小さい）。
            assertTrue("$small <= $medium", small <= medium)
            assertTrue("$medium <= $large", medium <= large)
            assertTrue("$small < $medium", small < medium || container == M3Style.CONTAINER_PILL)
        }
    }

    @Test
    fun twoByTwoArtIsLargeAndLeavesRoomForTheControlsRow() {
        // v3.1-beta9: 2×2 は案3（左上に大きなジャケ写・右に縦一列のボタン）。
        // 実セルは 160×184。ジャケ写は幅で決まり、上下（曲名＋アーティスト名）でも縮む。
        for (container in M3Style.CONTAINERS) {
            val art = WidgetUpdater.m3SquareArtDp(160f, 184f, container)
            val inset = WidgetUpdater.m3SquareCornerInsetDp(container)
            // v3.1: 左の余白 + 右寄せ分 3dp + ジャケ写 + すき間 2dp + ボタン列 52dp
            // + 右の余白 = 160dp。
            val used = WidgetUpdater.M3_SQUARE_PADDING_DP + inset +
                WidgetUpdater.M3_SQUARE_START_SHIFT_DP + art +
                WidgetUpdater.M3_SQUARE_ART_GAP_DP + WidgetUpdater.M3_SQUARE_CONTROLS_W_DP +
                WidgetUpdater.M3_SQUARE_PADDING_DP
            assertTrue("container=$container art=$art used=$used", used <= 160.01f)
            // 目安の 94〜100dp の下限に近い大きさ（v3.1 は右寄せで 3dp 小さい）。
            assertTrue("container=$container inset=$inset art=$art", art >= 85f)
            assertTrue("container=$container art=$art", art <= 104f)
        }
    }

    @Test
    fun artPixelsStaySmallForSmallWidgets() {
        val small = WidgetUpdater.artPixelSize(56f)
        val big = WidgetUpdater.artPixelSize(112f)
        assertTrue("small=$small", small >= 192)
        assertTrue("small=$small big=$big", small < big)
        assertTrue("big=$big", big <= 320)
    }

    @Test
    fun containerDrawableMatchesTheShape() {
        assertEquals(R.drawable.widget_bg_m3_pill, M3Style.containerDrawable(M3Style.CONTAINER_PILL))
        assertEquals(
            R.drawable.widget_bg_m3_pill_2row,
            M3Style.containerDrawable(M3Style.CONTAINER_PILL, twoRows = true)
        )
        assertEquals(R.drawable.widget_bg_m3_square, M3Style.containerDrawable(M3Style.CONTAINER_SQUARE))
        assertEquals(R.drawable.widget_bg_m3_card, M3Style.containerDrawable(M3Style.CONTAINER_CARD))
    }

    @Test
    fun vinylIsSquareOnly() {
        // レコードは 2×2 だけ。1×X では標準に落ちる。
        for (design in M3Design.SQUARE_ONLY) {
            assertTrue(M3Design.supports(design, 170f, twoRows = true))
            assertTrue(!M3Design.supports(design, 170f, twoRows = false))
            assertTrue(!M3Design.supports(design, 255f, twoRows = true))
            assertTrue(!M3Design.supports(design, 340f, twoRows = true))
            assertEquals(M3Design.CLASSIC, M3Design.resolve(design, 170f, twoRows = false))
            assertEquals(M3Design.CLASSIC, M3Design.resolve(design, 255f, twoRows = true))
            assertEquals(design, M3Design.resolve(design, 170f, twoRows = true))
        }
        // 残りの新スタイルは 1×X でもそのまま使える。
        for (design in M3Design.ONE_ROW_OK) {
            assertEquals(design, M3Design.resolve(design, 170f, twoRows = false))
            assertEquals(design, M3Design.resolve(design, 340f, twoRows = true))
        }
    }

    @Test
    fun unknownDesignOrBackgroundFallsBackToDefaults() {
        assertEquals(M3Design.CLASSIC, M3Design.normalize("nope"))
        assertEquals(M3Design.CLASSIC, M3Design.normalize(null))
        assertEquals(M3Background.DYNAMIC, M3Background.normalize("nope"))
        // v3.1-beta6: 削除した斜めピルが保存されていても標準で描く。
        assertEquals(M3Design.CLASSIC, M3Design.normalize("diagonal"))
        assertEquals(M3Design.CLASSIC, M3Design.resolve("diagonal", 170f, twoRows = true))
        assertTrue(!M3Design.ALL.contains("diagonal"))
    }
}
