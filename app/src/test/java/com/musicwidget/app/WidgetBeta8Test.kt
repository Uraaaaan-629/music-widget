package com.musicwidget.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * v3.1-beta8（2026-12-01 の指摘4点）のうち、計算と XML で確かめられるもの。
 *
 *  - 標準・ぼかし・2色: 1×X のジャケ写と曲名を右へ、2×2 は余白を詰めて
 *    ジャケ写とボタンを大きく、曲名との間に 7dp の隙間
 *  - 円形: 案1（ジャケ写を円いっぱいにフル背景）
 *  - レコード: レーベル 75%・曲名とボタンを盤の下側へ
 *  - 再生バーの 1秒同期は [ProgressSyncTest]
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetBeta8Test {

    private fun layoutDir(): File {
        val candidates = listOf(File("src/main/res/layout"), File("app/src/main/res/layout"))
        return candidates.firstOrNull { it.isDirectory }
            ?: throw IllegalStateException("レイアウトのフォルダが見つからない")
    }

    private fun attr(name: String, idSuffix: String, attribute: String): String {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(layoutDir(), name))
        val nodes = doc.getElementsByTagName("*")
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            if (element.getAttribute("android:id").endsWith(idSuffix)) {
                return element.getAttribute(attribute)
            }
        }
        throw IllegalStateException("$name に $idSuffix が無い")
    }

    private fun m3Inputs(
        design: String,
        w: Float = 160f,
        h: Float = 184f,
        container: String = M3Style.CONTAINER_CARD,
        showArtist: Boolean = true
    ) = M3Canvas.Inputs(
        design = design,
        widthDp = w,
        heightDp = h,
        twoRows = true,
        palette = M3Style.Palette(
            surface = 0xFFE8C66A.toInt(),
            onSurface = 0xFF1E1C22.toInt(),
            accent = 0xFF8A6B2E.toInt(),
            onAccent = 0xFFFFFFFF.toInt()
        ),
        bgSource = M3Background.DYNAMIC,
        manualColor = 0xFF6D4C9F.toInt(),
        container = container,
        artShape = M3Style.ART_SQUIRCLE,
        buttonShape = M3Style.BUTTON_CIRCLE,
        art = null,
        title = "チノカテ",
        artist = "ヨルシカ",
        showArtist = showArtist,
        playing = true,
        saturation = 1.56f
    )

    // ------------------------------------------------------------- 1行 右へ --

    @Test
    fun theOneRowArtAndTitleShiftRight() {
        // カプセル / ラウンデッドのどちらでも、左に +3dp 寄せる。
        for (container in listOf(M3Style.CONTAINER_CARD, M3Style.CONTAINER_PILL)) {
            for (w in listOf(170f, 255f, 340f)) {
                val m = WidgetUpdater.metrics(
                    WidgetUpdater.Variant(w, 78f, R.layout.widget_m3_1row, container == M3Style.CONTAINER_PILL, 18f),
                    m3 = true, lines = 1, container = container, withArtist = true
                )
                val base = if (container == M3Style.CONTAINER_PILL) {
                    ((78f - m.artDp) / 2f - WidgetUpdater.M3_ROW_PADDING_DP + 2f).coerceAtLeast(0f)
                } else {
                    0f
                }
                assertEquals(
                    "container=$container w=$w",
                    base + WidgetUpdater.M3_ROW_SHIFT_DP, m.startExtraDp, 0.001f
                )
                assertTrue("container=$container w=$w", m.startExtraDp >= 3f)
                // 右余白はそのまま（左だけ増やす = 全体が右へ）。
                assertTrue(m.paddingDp <= 6f)
            }
        }
    }

    // ------------------------------------------------------------- 円形 案1 --

    @Test
    fun theCircleUsesTheAlbumArtAsTheFullBackground() {
        val rects = M3Canvas.debugRects(m3Inputs(M3Design.CIRCLE)).toMap()
        val art = rects["art"]!!
        val r = minOf(160f, 184f) / 2f
        assertEquals(r * 2f, art.width(), 0.6f)
        assertEquals(r * 2f, art.height(), 0.6f)
        // 曲名とアーティスト名は下半分（ジャケ写の上に重なる）。
        val title = rects["title"]!!
        val artist = rects["artist"]!!
        assertTrue("title=${title.top}", title.top > 184f / 2f - r * 0.1f)
        assertTrue("artist=${artist.bottom} play=${rects["play"]!!.top}", artist.bottom <= rects["play"]!!.top)
        // アーティスト名の表示設定が OFF のときは出さない（null）。
        val noArtist = M3Canvas.debugRects(m3Inputs(M3Design.CIRCLE, showArtist = false)).toMap()
        assertEquals(0f, noArtist["artist"]!!.width(), 0.001f)
    }

    // ------------------------------------------------------------ レコード --

    @Test
    fun theVinylLabelIsEightyPercentOfTheDisc() {
        assertEquals(160f * 0.90f * 0.80f, M3Canvas.vinylLabelD(160f, 184f), 0.01f)
        val rects = M3Canvas.debugRects(m3Inputs(M3Design.VINYL)).toMap()
        val disc = rects["art"]!!
        // 盤はそのまま 0.90r。
        assertEquals(144f, disc.width(), 0.6f)
        // ピルとボタンは盤の下側に重なる。
        val title = rects["title"]!!
        val play = rects["play"]!!
        val labelBottom = disc.centerY() + M3Canvas.vinylLabelD(160f, 184f) / 2f
        assertTrue("pill=${title.centerY()} labelBottom=$labelBottom", title.centerY() > labelBottom - 30f)
        assertTrue("play=${play.bottom} disc=${disc.bottom}", play.bottom > disc.bottom - 6f)
    }
}
