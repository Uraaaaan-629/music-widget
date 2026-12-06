package com.musicwidget.app

import android.content.Context
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * v3.1-beta9（2026-12-02 の指摘）の検証。
 *
 *  1. 2×2（標準・ぼかしV1・2色）が本人の選んだ案3:
 *     左上に大きなジャケ写、右に縦一列の ⏮ ▶ ⏭、下に大きめの曲名（＋アーティスト名）。
 *  2. アーティスト名は曲名の**横**（M3 1×3 / 1×4・One UI の広いサイズ）。
 *     狭い 1×2（と One UI 2×2）は曲名の下に小さく。
 *  3. **アーティスト名の ON / OFF でボタン列が動かない**（左右位置が完全一致）。
 *
 * 3 は実際に本番と同じ RemoteViews を inflate して測るので、XML の構造が
 * 崩れたらここで落ちる。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetBeta9Test {

    private val title = "ギターと孤独と蒼い惑星"
    private val artist = "結束バンド"

    // ------------------------------------------------------------ helpers --

    private fun layoutDir(): File {
        val candidates = listOf(File("src/main/res/layout"), File("app/src/main/res/layout"))
        return candidates.firstOrNull { it.isDirectory }
            ?: throw IllegalStateException("レイアウトのフォルダが見つからない")
    }

    private fun element(name: String, idSuffix: String): Element {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(layoutDir(), name))
        val nodes = doc.getElementsByTagName("*")
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as? Element ?: continue
            if (e.getAttribute("android:id").endsWith(idSuffix)) return e
        }
        throw IllegalStateException("$name に $idSuffix が無い")
    }

    private fun attr(name: String, idSuffix: String, attribute: String): String =
        element(name, idSuffix).getAttribute(attribute)

    private fun parentId(name: String, idSuffix: String): String? {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(layoutDir(), name))
        fun walk(e: Element): Element? {
            if (e.getAttribute("android:id").endsWith(idSuffix)) return e
            for (i in 0 until e.childNodes.length) {
                val c = e.childNodes.item(i) as? Element ?: continue
                walk(c)?.let { return it }
            }
            return null
        }
        val node = walk(doc.documentElement) ?: return null
        return (node.parentNode as? Element)?.getAttribute("android:id")
    }

    /** もっとも近い「id 付き」の親。 */
    private fun nearestNamedAncestor(name: String, idSuffix: String): String? {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(layoutDir(), name))
        fun walk(e: Element): Element? {
            if (e.getAttribute("android:id").endsWith(idSuffix)) return e
            for (i in 0 until e.childNodes.length) {
                val c = e.childNodes.item(i) as? Element ?: continue
                walk(c)?.let { return it }
            }
            return null
        }
        var node = walk(doc.documentElement)?.parentNode as? Element
        while (node != null) {
            if (node.getAttribute("android:id").isNotEmpty()) {
                return node.getAttribute("android:id")
            }
            node = node.parentNode as? Element
        }
        return null
    }

    private fun prepareNowPlaying() {
        val context = RuntimeEnvironment.getApplication()
        WidgetPrefs.reset(context)
        WidgetPrefs.setM3Color(context, M3Style.COLOR_ALBUM)
        WidgetPrefs.setM3Container(context, M3Style.CONTAINER_CARD)
        WidgetPrefs.setTitleLines(context, 1)
        WidgetPrefs.setM3Design(context, M3Design.CLASSIC)
        val meta = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, 213_000L)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, SampleArt.bitmap())
            .build()
        NowPlaying.isPlaying = true
        NowPlaying.applyMetadata(meta)
        NowPlaying.applyPlaybackState(
            PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 78_000L, 1f).build()
        )
    }

    /** 本番と同じ RemoteViews を実際の View にして、幅・高さを確定させる。 */
    private fun inflate(style: WidgetUpdater.Style, index: Int): View {
        val context = RuntimeEnvironment.getApplication()
        val spec = WidgetUpdater.previewSpec(context, style, index)
        val density = context.resources.displayMetrics.density
        val w = (spec.widthDp * density).toInt()
        val h = (spec.heightDp * density).toInt()
        val parent = FrameLayout(context)
        val view = WidgetUpdater.previewRemoteViews(context, style, index).apply(context, parent)
        parent.addView(view, FrameLayout.LayoutParams(w, h))
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        parent.layout(0, 0, w, h)
        return parent
    }

    private fun absLeft(view: View): Int {
        var x = 0
        var v: View? = view
        while (v != null && v !is FrameLayout) {
            x += v.left
            v = v.parent as? View
        }
        return x
    }

    private fun absTop(view: View): Int {
        var y = 0
        var v: View? = view
        while (v != null && v !is FrameLayout) {
            y += v.top
            v = v.parent as? View
        }
        return y
    }

    private fun playCenterX(style: WidgetUpdater.Style, index: Int): Float {
        val root = inflate(style, index)
        val play = root.findViewById<View>(R.id.widget_play)
        return absLeft(play) + play.width / 2f
    }

    // ---------------------------------------------------------------- 2×2 --

    @Test
    fun theTwoByTwoUsesIdeaThreeWithAVerticalButtonColumn() {
        // 上段（ジャケ写 + ボタン列）と、下段（曲名）に分かれている。
        // v3.1.3: ジャケ写は更新ドットを重ねるための枠（widget_art_box）に入れた。
        assertEquals("@+id/widget_art_box", parentId("widget_m3_2x2.xml", "widget_art"))
        assertEquals("@+id/widget_top", parentId("widget_m3_2x2.xml", "widget_art_box"))
        assertEquals("@+id/widget_top", parentId("widget_m3_2x2.xml", "widget_controls"))
        assertEquals("@+id/widget_root", parentId("widget_m3_2x2.xml", "widget_title_row"))
        // v3.1-beta10: アーティスト名は曲名の右横（同じ title_row の中）。
        assertEquals("@+id/widget_title_row", parentId("widget_m3_2x2.xml", "widget_title"))
        assertEquals("@+id/widget_title_row", parentId("widget_m3_2x2.xml", "widget_artist"))
        // ボタンは縦一列（上から ⏮ ▶ ⏭）。
        for (id in listOf("widget_prev", "widget_play", "widget_next")) {
            assertEquals("@+id/widget_controls", parentId("widget_m3_2x2.xml", id))
        }
        // ボタン列の幅は固定（曲名・アーティスト名の長さに左右されない）。
        // v3.1-beta11: ▶ の 52dp に合わせて 44 → 52dp。
        assertEquals("52dp", attr("widget_m3_2x2.xml", "widget_controls", "android:layout_width"))
        // 中身を縦中央に置き、下だけ余らないようにしている。
        assertEquals("center_vertical", attr("widget_m3_2x2.xml", "widget_root", "android:gravity"))
        // 曲名の行はジャケ写の下（7dp）、アーティスト名はその行の右。
        assertEquals("7dp", attr("widget_m3_2x2.xml", "widget_title_row", "android:layout_marginTop"))
        assertEquals("@+id/widget_title_row", parentId("widget_m3_2x2.xml", "widget_artist"))
        // 左余白 6dp（v3.1: ジャケ写を少し右へ寄せる。右は 3dp のまま）。
        assertEquals("6dp", attr("widget_m3_2x2.xml", "widget_root", "android:paddingStart"))
        assertEquals("3dp", attr("widget_m3_2x2.xml", "widget_root", "android:paddingBottom"))
    }

    @Test
    fun theTwoByTwoArtIsLargeAndThePlaySitsInTheMiddleOfItsColumn() {
        prepareNowPlaying()
        WidgetPrefs.setShowArtist(RuntimeEnvironment.getApplication(), true)
        val m = WidgetUpdater.metrics(
            WidgetUpdater.Variant(160f, 184f, R.layout.widget_m3_2x2, false, 17f),
            m3 = true, lines = 1, container = M3Style.CONTAINER_CARD, withArtist = true
        )
        // 目安 96〜104dp に対して、曲名2行＋アーティスト名を確保した実寸。
        assertTrue("art=${m.artDp}", m.artDp >= 88f)
        assertTrue("art=${m.artDp}", m.artDp <= 104f)
        // ▶ はジャケ写の縦中央（= ボタン列の中央）に来る。
        assertEquals(m.artDp, m.controlsDp, 0.001f)
        val buttons = m.skipDp * 2f + m.playDp +
            WidgetUpdater.M3_SQUARE_PLAY_MARGIN_DP * 2f
        assertTrue("buttons=$buttons art=${m.artDp}", buttons <= m.artDp)
    }

    // ------------------------------------------------- アーティスト名の位置 --

    @Test
    fun threeAndFourColumnArtistsSitBesideTheTitle() {
        // M3 1×3 / 1×4
        assertEquals("@+id/widget_title_row", parentId("widget_m3_1row.xml", "widget_artist"))
        // v3.1: 曲名は wrap_content（短い曲名でアーティスト名がすぐ右隣に詰まる）。
        assertEquals("wrap_content", attr("widget_m3_1row.xml", "widget_title", "android:layout_width"))
        assertEquals("", attr("widget_m3_1row.xml", "widget_title", "android:layout_weight"))
        // ボタン列は曲名の行とは別（アーティスト名に押されない）。
        assertTrue(parentId("widget_m3_1row.xml", "widget_controls") != "@+id/widget_title_row")
        // One UI 1×3 / 1×4（2行の 2×2〜2×4 は文字欄が狭いので曲名の下に置く）
        for (name in listOf("widget_1x3.xml", "widget_1x4.xml")) {
            assertEquals(name, "@+id/widget_title_row", nearestNamedAncestor(name, "widget_artist"))
            assertEquals(name, "@+id/widget_title_row", nearestNamedAncestor(name, "widget_artist_halo"))
            assertEquals(name, "@+id/widget_title_row", nearestNamedAncestor(name, "widget_title"))
        }
    }

    @Test
    fun narrowOneByTwoPutsTheArtistUnderTheTitle() {
        // M3 1×2: 曲名（下に小さくアーティスト名）/ ボタン列。
        // 曲名とアーティスト名は同じ縦の列、ボタン列はその下の別の行。
        assertEquals(
            parentId("widget_m3_1row_narrow.xml", "widget_title"),
            parentId("widget_m3_1row_narrow.xml", "widget_artist")
        )
        assertEquals(
            parentId("widget_m3_1row_narrow.xml", "widget_title"),
            parentId("widget_m3_1row_narrow.xml", "widget_controls")
        )
        // アーティスト名は曲名の下（曲名が親より先に現れる）。
        assertTrue(
            File(layoutDir(), "widget_m3_1row_narrow.xml").readText().indexOf("@+id/widget_title\"")
                < File(layoutDir(), "widget_m3_1row_narrow.xml").readText()
                    .indexOf("@+id/widget_artist\"")
        )
        // One UI 1×2 は従来どおり曲名の下（ボタン列は別の行なので動かない）。
        assertTrue(parentId("widget_1x2.xml", "widget_controls") != null)
    }

    @Test
    fun theArtistIsShownInEverySizeWhenTheSettingIsOn() {
        prepareNowPlaying()
        val context = RuntimeEnvironment.getApplication()
        WidgetPrefs.setShowArtist(context, true)
        for (style in WidgetUpdater.Style.values()) {
            for (index in 0..5) {
                val spec = WidgetUpdater.previewSpec(context, style, index)
                val m = WidgetUpdater.metrics(
                    WidgetUpdater.Variant(spec.widthDp, spec.heightDp, spec.layout, spec.capsule, spec.titleSp),
                    m3 = style == WidgetUpdater.Style.M3,
                    lines = 1,
                    container = WidgetPrefs.m3Container(context),
                    withArtist = true
                )
                assertEquals("style=$style index=$index", true, m.showArtist)
            }
        }
    }

    @Test
    fun inlineArtistWidthLeavesRoomForTheTitle() {
        // テキスト列の 45% まで。曲名（weight=1）が必ず半分以上残る。
        val m3 = WidgetUpdater.inlineArtistMaxDp(340f, false, true, 66f, 6f)
        val column = 340f - 12f - 66f - 8f
        assertEquals(column * 0.45f, m3, 0.01f)
        val oneUi = WidgetUpdater.inlineArtistMaxDp(255f, false, false, 62f, 0f)
        assertTrue("oneUi=$oneUi", oneUi in 30f..120f)
        // 極端に狭いテキスト列でも 30dp は確保し、0 にはしない。
        assertTrue(WidgetUpdater.inlineArtistMaxDp(170f, false, true, 58f, 6f) >= 30f)
    }

    // ------------------------------------------------- ボタンは動かない --

    @Test
    fun thePlayButtonStaysPutWhenTheArtistIsTurnedOn() {
        prepareNowPlaying()
        val context = RuntimeEnvironment.getApplication()
        for (style in WidgetUpdater.Style.values()) {
            for (index in 0..5) {
                WidgetPrefs.setShowArtist(context, false)
                val off = playCenterX(style, index)
                WidgetPrefs.setShowArtist(context, true)
                val on = playCenterX(style, index)
                assertEquals(
                    "style=$style index=$index でアーティスト名の ON/OFF によりボタンが動いた",
                    off, on, 0.51f
                )
            }
        }
    }

    @Test
    fun thePlayButtonSitsInTheMiddleOfTheTextColumn() {
        prepareNowPlaying()
        val context = RuntimeEnvironment.getApplication()
        WidgetPrefs.setShowArtist(context, true)
        for (index in listOf(1, 2)) { // 1×3, 1×4
            val spec = WidgetUpdater.previewSpec(context, WidgetUpdater.Style.M3, index)
            val metrics = WidgetUpdater.metrics(
                WidgetUpdater.Variant(spec.widthDp, spec.heightDp, spec.layout, spec.capsule, spec.titleSp),
                m3 = true, lines = 1, container = WidgetPrefs.m3Container(context), withArtist = true
            )
            val density = context.resources.displayMetrics.density
            val columnCenter = (metrics.paddingDp + metrics.startExtraDp + metrics.artDp + 8f +
                (spec.widthDp - metrics.paddingDp - metrics.artDp - 8f - metrics.paddingDp) / 2f) * density
            val play = playCenterX(WidgetUpdater.Style.M3, index)
            assertEquals("index=$index", columnCenter, play, 3f * density)
        }
    }

    @Test
    fun oneByTwoKeepsTheTitleToASingleLineWhileTheArtistIsShown() {
        prepareNowPlaying()
        val context = RuntimeEnvironment.getApplication()
        WidgetPrefs.setTitleLines(context, 2)
        val m = WidgetUpdater.metrics(
            WidgetUpdater.Variant(170f, 78f, R.layout.widget_m3_1row_narrow, true, 18f),
            m3 = true, lines = 2, container = M3Style.CONTAINER_CARD, withArtist = true
        )
        // 縦 66dp に 曲名1行 + アーティスト名 + ボタン を収める。
        assertEquals(1, m.titleLines)
        val used = m.titleSp * 1.45f + 1f + m.artistSp * 1.45f + 2f + m.controlsDp
        assertTrue("used=$used", used <= 66f)
    }
}
