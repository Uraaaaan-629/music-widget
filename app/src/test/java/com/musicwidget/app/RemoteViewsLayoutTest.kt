package com.musicwidget.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * v3.1-beta2: ウィジェットのレイアウトが RemoteViews で必ず inflate できること。
 *
 * ホーム画面の「ウィジェットを追加できませんでした。」は、RemoteViews の
 * レイアウトに **許可リスト外のクラス**（`<Space>`・`<View>` など）が入っていると
 * `InflateException: Class not allowed to be inflated ...` で起きる。
 * エミュレータ無しで気づけるよう、全レイアウトを XML として読み、要素名を検査する。
 */
class RemoteViewsLayoutTest {

    /** AppWidgetHostView が inflate を許すクラス（framework の許可リスト）。 */
    private val allowed = setOf(
        "FrameLayout",
        "LinearLayout",
        "RelativeLayout",
        "GridLayout",
        "AnalogClock",
        "Button",
        "Chronometer",
        "ImageButton",
        "ImageView",
        "ProgressBar",
        "TextView",
        "ViewFlipper",
        "ListView",
        "GridView",
        "StackView",
        "AdapterViewFlipper",
        "TextClock",
        "ViewStub"
    )

    private fun layoutDir(): File {
        val candidates = listOf(
            File("src/main/res/layout"),
            File("app/src/main/res/layout")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: throw IllegalStateException("レイアウトのフォルダが見つからない: ${File(".").absolutePath}")
    }

    /** ウィジェットのレイアウト（設定画面用のものは含めない）。 */
    private fun widgetLayouts(): List<File> =
        layoutDir().listFiles { f -> f.name.matches(Regex("widget_.*\\.xml")) }
            ?.sortedBy { it.name }
            ?: emptyList()

    @Test
    fun everyWidgetLayoutOnlyUsesRemoteViewsClasses() {
        val layouts = widgetLayouts()
        assertTrue("ウィジェットのレイアウトが見つからない", layouts.size >= 6)

        val problems = mutableListOf<String>()
        for (file in layouts) {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val nodes = doc.getElementsByTagName("*")
            for (i in 0 until nodes.length) {
                val element = nodes.item(i) as? Element ?: continue
                val name = element.tagName
                if (!allowed.contains(name)) {
                    problems += "${file.name}: <$name> は RemoteViews で inflate できない"
                }
            }
        }
        assertEquals("RemoteViews の許可クラス外のビューがある:\n" + problems.joinToString("\n"), 0, problems.size)
    }

    @Test
    fun oneRowAndTwoRowLayoutsKeepTheirSizeTiers() {
        // 1行（1×2〜1×4）は M3 だけ共通レイアウト、One UI は v3.0 のサイズ別。
        val files = widgetLayouts().map { it.name }.toSet()
        assertTrue(files.contains("widget_m3_1row.xml"))
        assertTrue(files.contains("widget_1x2.xml"))
        assertTrue(files.contains("widget_1x3.xml"))
        assertTrue(files.contains("widget_1x4.xml"))
        assertTrue(files.contains("widget_m3_2x2.xml"))
        assertTrue(files.contains("widget_m3_canvas.xml"))
        assertTrue(files.contains("widget_m3_canvas_round.xml"))
        // v3.1-beta5: One UI を巻き込んだ共通1行レイアウトは撤去した。
        assertTrue(!files.contains("widget_1row.xml"))
        // 旧・カプセル専用レイアウトや、サイズ別の M3 1行レイアウトは残っていないこと。
        assertTrue(!files.contains("widget_m3_1x4_pill.xml"))
        assertTrue(!files.contains("widget_m3_1x2.xml"))
    }

    @Test
    fun canvasLayoutsHaveTheTapTargetsTheCodeBinds() {
        for (name in listOf("widget_m3_canvas.xml", "widget_m3_canvas_round.xml")) {
            val file = widgetLayouts().first { it.name == name }
            val text = file.readText()
            for (id in listOf(
                "widget_canvas",
                "widget_hit_wrap_prev",
                "widget_hit_wrap_play",
                "widget_hit_wrap_next",
                "widget_prev",
                "widget_play",
                "widget_next",
                "widget_progress"
            )) {
                assertTrue("$name に @+id/$id が無い", text.contains("@+id/$id"))
            }
        }
        // 円形・レコードは正円を保つため、ジャケ写のビットマップは均等スケール（fitCenter）で置く。
        // （進捗バーだけは横いっぱいに伸ばすので fitXY でよい。）
        val circle = widgetLayouts().first { it.name == "widget_m3_canvas_round.xml" }.readText()
        assertTrue(circle.contains("scaleType=\"fitCenter\""))
        val canvasBlock = circle.substringAfter("@+id/widget_canvas").substringBefore("/>")
        assertTrue(!canvasBlock.contains("scaleType=\"fitXY\""))
    }
}

/**
 * v3.1-beta2: ウィジェットの寸法（One UI を v3.0 に戻したこと・2×2 の作り直し）。
 */
class WidgetMetricsV32Test {

    private fun variant(w: Float, h: Float, titleSp: Float) =
        WidgetUpdater.Variant(w, h, 0, w < 200f && h < 120f, titleSp)

    @Test
    fun oneUiKeepsTheVersion30TitleSize() {
        // One UI 1×4 は 20sp（v3.1-beta1 では 16.1sp まで縮んでいた）。
        val m = WidgetUpdater.metrics(variant(340f, 78f, 20f), m3 = false, lines = 1, container = M3Style.CONTAINER_CARD, withArtist = false)
        assertEquals(20f, m.titleSp, 0.001f)
        // v3.0 と同じく、1行は ジャケ写を触らず、操作列だけ高さを逆算して入れる。
        assertEquals(0f, m.artDp, 0.001f)
        assertEquals(WidgetUpdater.oneRowControlsDp(62f), m.controlsDp, 0.001f)
    }

    @Test
    fun oneUiOneByTwoDoesNotShrinkTheTitleAnyMore() {
        // v3.1-beta4 の 11.5sp・2行は共通1行レイアウト用だった。v3.0 の 17sp に戻す。
        val m = WidgetUpdater.metrics(variant(170f, 78f, 17f), m3 = false, lines = 1, container = M3Style.CONTAINER_CARD, withArtist = false)
        assertEquals(17f, m.titleSp, 0.001f)
        assertEquals(1, m.titleLines)
        assertEquals(0f, m.artDp, 0.001f)
    }

    @Test
    fun oneUiTwoByTwoKeepsItsOwnOverrides() {
        // v3.2-bate11: 2×2 は「全面ジャケ写＋下グラデーション＋下段に白丸の▶」。
        // ジャケ写・ボタンの寸法はレイアウト（widget_2x2_stock）が持ち、metrics は
        // 実行時の上書きをしない（0）。曲名は 17sp・2行。
        val m = WidgetUpdater.metrics(variant(170f, 165f, 19.5f), m3 = false, lines = 2, container = M3Style.CONTAINER_CARD, withArtist = true)
        assertEquals(0f, m.artDp, 0.001f)
        assertEquals(0f, m.controlsDp, 0.001f)
        assertEquals(0f, m.playDp, 0.001f)
        assertEquals(17f, m.titleSp, 0.001f)
        // v3.2-bate12: 歌詞 ON のときは曲名を1行に詰めて、現在行（2行）の場所を作る。
        val withLyrics = WidgetUpdater.metrics(
            variant(170f, 165f, 19.5f), m3 = false, lines = 2,
            container = M3Style.CONTAINER_CARD, withArtist = true, lyrics = true
        )
        assertEquals(1, withLyrics.titleLines)
        assertEquals(15.5f, withLyrics.titleSp, 0.001f)
    }

    @Test
    fun m3TwoByTwoPutsTheTitleFullWidthUnderTheArt() {
        // v3.1-beta9: 2×2 の実セルは 160×184、案3（左上ジャケ写 + 右の縦一列 + 下の曲名）。
        val m = WidgetUpdater.metrics(
            WidgetUpdater.Variant(160f, 184f, R.layout.widget_m3_2x2, false, 17f),
            m3 = true, lines = 2, container = M3Style.CONTAINER_CARD, withArtist = true
        )
        // ジャケ写は 96dp 前後、ボタン列の高さはジャケ写に合わせる。
        assertTrue("art=${m.artDp}", m.artDp >= 88f)
        assertEquals(m.artDp, m.controlsDp, 0.001f)
        // ▶ は 52dp（v3.1-beta11 で 44 → 52dp）、⏮ ⏭ はそれより小さい。
        assertTrue("play=${m.playDp}", m.playDp in 51f..54f)
        assertTrue("skip=${m.skipDp} play=${m.playDp}", m.skipDp < m.playDp)
        // ボタン3つ（＋▶ の上下の余白）がジャケ写の高さに収まる。
        val buttons = m.skipDp * 2f + m.playDp + WidgetUpdater.M3_SQUARE_PLAY_MARGIN_DP * 2f
        assertTrue("buttons=$buttons art=${m.artDp}", buttons <= m.artDp)
        // 下の全幅に2行が収まる（実測の行高 1.45 倍）。アーティスト名は横並びなので
        // 縦の1行分を食わない。
        assertTrue("title=${m.titleSp}", m.titleSp >= 15f)
        val used = WidgetUpdater.M3_SQUARE_PADDING_DP + m.artDp + 7f +
            m.titleSp * 2f * 1.45f + WidgetUpdater.M3_SQUARE_PADDING_DP
        assertTrue("used=$used", used <= 184f)
    }

    @Test
    fun m3OneRowUsesAFixedPaddingAndALargerPlayButton() {
        for (w in listOf(170f, 255f, 340f)) {
            val m = WidgetUpdater.metrics(variant(w, 78f, 18f), m3 = true, lines = 1, container = M3Style.CONTAINER_CARD, withArtist = false)
            // v3.1-beta6: 余白は上下左右とも 6dp。▶ は 30〜37dp で 1行の中では大きめ。
            assertEquals(WidgetUpdater.M3_ROW_PADDING_DP, m.paddingDp, 0.001f)
            assertTrue("w=$w play=${m.playDp}", m.playDp >= 30f)
        }
    }

    @Test
    fun m3OneByTwoKeepsTheOneLineSetting() {
        // v3.1-beta7: 1×2 でも「1行」設定を守る（beta6 までは強制的に2行だった）。
        for (container in M3Style.CONTAINERS) {
            val one = WidgetUpdater.metrics(
                variant(170f, 78f, 18f), m3 = true, lines = 1, container = container, withArtist = false
            )
            assertEquals("container=$container", 1, one.titleLines)
            val two = WidgetUpdater.metrics(
                variant(170f, 78f, 18f), m3 = true, lines = 2, container = container, withArtist = false
            )
            assertEquals("container=$container", 2, two.titleLines)
            // 2行のほうが1行あたりの文字は小さい（はみ出さない）。
            assertTrue("container=$container", two.titleSp <= one.titleSp)
        }
        // 1×3 / 1×4 も同じ規則（1行設定なら1行）。
        for (w in listOf(255f, 340f)) {
            val m = WidgetUpdater.metrics(
                variant(w, 78f, 19f), m3 = true, lines = 1, container = M3Style.CONTAINER_CARD, withArtist = false
            )
            assertEquals(1, m.titleLines)
        }
    }

    @Test
    fun canvasScaleKeepsTheLongEdgeUnder520Px() {
        val density = 2.8f
        for ((w, h) in listOf(340f to 78f, 255f to 78f, 170f to 78f, 170f to 165f, 255f to 165f, 340f to 165f)) {
            val scale = minOf(minOf(density, 2f), 520f / maxOf(w, h)).coerceAtLeast(1f)
            val longEdge = maxOf(w, h) * scale
            assertTrue("${w}x${h} scale=$scale long=$longEdge", longEdge <= 520.1f)
        }
    }
}
