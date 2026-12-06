package com.musicwidget.app

import android.content.Context
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * v3.1.3（公開用）の要件のうち、計算・XML・実寸描画で確かめられるもの。
 *
 *  1. GitHub の新しいオーナー名（Uraaaaan）へ URL の更新
 *  2. ウィジェット右上の「更新あり」ドット（案D・直径22dp）＝ One UI / M3 とも
 *  3. 6〜12時間おきの裏の最新版チェック（保存値と失敗時の扱い）
 *  4. 対応アプリの並び（オンが上＋アルファベット → 五十音順）
 *  5. 更新のお知らせ・更新履歴の文面、versionCode 38 / versionName 3.1.3
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WidgetV313Test {

    private val title = "ハルジオン"
    private val artist = "結束バンド"

    // ------------------------------------------------- 1. 新しいオーナー名 ----

    @Test
    fun everyLinkPointsAtTheNewGithubOwner() {
        assertEquals("Uraaaaan/music-widget", UpdateChecker.REPO)
        assertTrue(UpdateChecker.API_URL.contains("api.github.com/repos/Uraaaaan/music-widget"))
        // 旧オーナー名が、配布物のどこにも残っていない。
        val roots = listOf(File("src/main"), File("app/src/main"))
        val javaRoot = roots.first { it.isDirectory }
        val leftovers = mutableListOf<String>()
        javaRoot.walkTopDown().filter { it.isFile }.forEach { file ->
            val text = runCatching { file.readText() }.getOrDefault("")
            if (text.contains("Uraaaaan-629")) leftovers += file.path
        }
        val readme = listOf(File("README.md"), File("../README.md"))
            .firstOrNull { it.isFile }
        readme?.let { if (it.readText().contains("Uraaaaan-629")) leftovers += it.path }
        assertTrue("旧オーナー名が残っている: $leftovers", leftovers.isEmpty())
    }

    // --------------------------------------------- 2. 更新ありドット（案D） ----

    @Test
    fun theDotIsTwentyTwoDpInEveryLayout() {
        // canvas の円形・レコードは M3Canvas が同じ寸法で描く（定数を共有）。
        assertEquals(22f, M3Canvas.UPDATE_DOT_DP, 0.01f)
        assertEquals(2f, M3Canvas.UPDATE_DOT_RING_DP, 0.01f)

        val drawn: List<String> = listOf(
            "widget_1x2", "widget_1x3", "widget_1x4", "widget_2x2", "widget_2x3", "widget_2x4",
            "widget_m3_1row", "widget_m3_1row_narrow", "widget_m3_2x2",
            "widget_m3_2x3", "widget_m3_2x4"
        )
        for (name in drawn) {
            val xml = layout(name)
            assertTrue("$name にドットが無い", xml.contains("@+id/widget_update_dot"))
            assertTrue("$name のドットが 22dp でない", xml.contains("android:layout_width=\"22dp\""))
            assertTrue("$name のドットが右上に無い", xml.contains("android:layout_gravity=\"top|end\""))
            assertTrue("$name のドットが既定で出ている", xml.contains("android:visibility=\"gone\""))
        }
        // 2×2 は ⏮ の位置を避けて、ジャケ写の右上に載せる。
        assertTrue(layout("widget_m3_2x2").contains("@+id/widget_art_box"))

        // canvas のスタイルも、ドットのタップ範囲を持つ。
        for (name in listOf("widget_m3_canvas", "widget_m3_canvas_round", "widget_m3_canvas_ring")) {
            assertTrue("$name にドットの当たり判定が無い", layout(name).contains("@+id/widget_hit_wrap_update"))
        }
    }

    @Test
    fun theDotAppearsOnlyWhenANewerVersionIsStored() {
        val context: Context = RuntimeEnvironment.getApplication()
        prepare(context)

        // 何も保存されていない → 出ない。
        assertFalse(UpdateState.hasUpdate(context))
        assertEquals(View.GONE, rendered(context, WidgetUpdater.Style.ONE_UI, 1)
            .findViewById<View>(R.id.widget_update_dot).visibility)

        // 新しい版を保存 → One UI 1×3 と M3 2×3 の両方に出る。
        UpdateState.save(
            context,
            UpdateCheckResult(
                UpdateInfo("v9.9.9", "9.9.9", "・テスト用の新しい版", "https://example.com/x"),
                false
            )
        )
        assertTrue(UpdateState.hasUpdate(context))
        for ((style, index) in listOf(
            WidgetUpdater.Style.ONE_UI to 1,
            WidgetUpdater.Style.ONE_UI to 3,
            WidgetUpdater.Style.M3 to 1,
            WidgetUpdater.Style.M3 to 4
        )) {
            val view = rendered(context, style, index)
            val dot = view.findViewById<View>(R.id.widget_update_dot)
            assertEquals("$style / $index でドットが出ていない", View.VISIBLE, dot.visibility)
            val density = context.resources.displayMetrics.density
            assertEquals("$style / $index のドットの大きさ", 22f, dot.width / density, 0.6f)
        }

        // 最新版に更新した（保存した版 = いまの版）→ 自動で消える。
        UpdateState.save(
            context,
            UpdateCheckResult(
                UpdateInfo("v${BuildConfig.VERSION_NAME}", BuildConfig.VERSION_NAME, "", "https://example.com/x"),
                false
            )
        )
        assertFalse(UpdateState.hasUpdate(context))
        assertEquals(View.GONE, rendered(context, WidgetUpdater.Style.ONE_UI, 1)
            .findViewById<View>(R.id.widget_update_dot).visibility)
    }

    @Test
    fun theCanvasStylesDrawTheDotOnTheCircleAndTheRecord() {
        val context: Context = RuntimeEnvironment.getApplication()
        prepare(context)

        for (design in listOf(M3Design.CIRCLE, M3Design.CIRCLE_ART, M3Design.VINYL)) {
            val inputs = WidgetUpdater.canvasInputs(
                context,
                WidgetUpdater.Variant(160f, 184f, R.layout.widget_m3_2x2, false, 17f),
                design,
                M3Style.palette(context, M3Style.COLOR_ALBUM, SampleArt.bitmap()),
                title,
                artist,
                true,
                2
            ).let { base ->
                // updateAvailable だけを立てた入力を作り直す。
                M3Canvas.Inputs(
                    design = base.design,
                    widthDp = base.widthDp,
                    heightDp = base.heightDp,
                    twoRows = base.twoRows,
                    palette = base.palette,
                    bgSource = base.bgSource,
                    manualColor = base.manualColor,
                    container = base.container,
                    artShape = base.artShape,
                    buttonShape = base.buttonShape,
                    art = base.art,
                    title = base.title,
                    artist = base.artist,
                    showArtist = base.showArtist,
                    playing = base.playing,
                    saturation = base.saturation,
                    updateAvailable = true
                )
            }
            val hits = M3Canvas.hits(inputs)
            assertTrue("$design にドットの当たり判定が無い", hits.any { it.action == M3Canvas.ACTION_UPDATE })

            // ドットの中心が赤い（白フチの内側）。
            val rect = M3Canvas.updateDotRect(inputs)
            assertNotNull(rect)
            val scale = 2f
            val bitmap = M3Canvas.render(context, inputs, scale)
            val cx = ((rect!!.left + rect.right) / 2f * scale).toInt()
            val cy = ((rect.top + rect.bottom) / 2f * scale).toInt()
            val pixel = bitmap.getPixel(cx, cy)
            val red = android.graphics.Color.red(pixel)
            val green = android.graphics.Color.green(pixel)
            val blue = android.graphics.Color.blue(pixel)
            assertTrue(
                "$design のドットが赤くない: #%08x".format(pixel),
                red > 180 && green < 90 && blue < 90
            )
            // 更新が無ければ描かない（同じ場所が赤くならない）。
            val plain = M3Canvas.render(context, withUpdate(inputs, false), scale)
            val plainPixel = plain.getPixel(cx, cy)
            assertFalse(
                "$design で更新が無いのに赤い",
                android.graphics.Color.red(plainPixel) > 180 &&
                    android.graphics.Color.green(plainPixel) < 90 &&
                    android.graphics.Color.blue(plainPixel) < 90
            )
        }
    }

    // ------------------------------------- 3. 裏の定期チェック（6〜12時間） ----

    @Test
    fun theBackgroundCheckRunsEverySixToTwelveHours() {
        assertTrue(
            "間隔が6時間より短い",
            UpdateState.CHECK_INTERVAL_MS >= 6L * 60L * 60L * 1000L
        )
        assertTrue(
            "間隔が12時間より長い",
            UpdateState.CHECK_INTERVAL_MS <= 12L * 60L * 60L * 1000L
        )
        // 通信できないときは、短め（1時間）に再挑戦する。
        assertTrue(UpdateState.RETRY_INTERVAL_MS < UpdateState.CHECK_INTERVAL_MS)
    }

    @Test
    fun aFailedCheckKeepsTheVersionItFoundBefore() {
        val context: Context = RuntimeEnvironment.getApplication()
        prepare(context)

        UpdateState.save(
            context,
            UpdateCheckResult(UpdateInfo("v9.9.9", "9.9.9", "note", "https://example.com/9"), false),
            now = 1_000L
        )
        assertEquals("9.9.9", UpdateState.latest(context)?.versionName)
        assertTrue(UpdateState.hasUpdate(context))
        assertEquals(1_000L, UpdateState.lastCheckAt(context))

        // 失敗: 前に見つけた版は残す（ドットが勝手に消えない）。
        UpdateState.save(context, UpdateCheckResult.FAILED, now = 2_000L)
        assertEquals("9.9.9", UpdateState.latest(context)?.versionName)
        assertTrue(UpdateState.hasUpdate(context))
        assertTrue(UpdateState.lastCheckFailed(context))
        assertEquals(2_000L, UpdateState.lastCheckAt(context))

        // 成功して最新版だった: 保存を消す。
        UpdateState.save(context, UpdateCheckResult.UP_TO_DATE, now = 3_000L)
        assertNull(UpdateState.latest(context))
        assertFalse(UpdateState.hasUpdate(context))
        assertFalse(UpdateState.lastCheckFailed(context))
    }

    // ---------------------------------------------- 4. 対応アプリの並び順 ----

    @Test
    fun enabledPlayersComeFirstThenAlphabeticalAndKana() {
        // 何もオンでない: アルファベット → 五十音順。
        assertEquals(
            listOf(
                NowPlaying.AMAZON_MUSIC_PACKAGE,
                NowPlaying.APPLE_MUSIC_PACKAGE,
                NowPlaying.AWA_PACKAGE,
                NowPlaying.LINE_MUSIC_PACKAGE,
                NowPlaying.NINTENDO_MUSIC_PACKAGE,
                NowPlaying.SOUNDCLOUD_PACKAGE,
                NowPlaying.SPOTIFY_PACKAGE,
                NowPlaying.YOUTUBE_MUSIC_PACKAGE,
                NowPlaying.BOKACOLLE_PACKAGE
            ),
            orderedPlayerPackages(emptyList())
        )
        // Spotify だけオン: Spotify が先頭、残りは同じ規則。
        assertEquals(
            listOf(
                NowPlaying.SPOTIFY_PACKAGE,
                NowPlaying.AMAZON_MUSIC_PACKAGE,
                NowPlaying.APPLE_MUSIC_PACKAGE,
                NowPlaying.AWA_PACKAGE,
                NowPlaying.LINE_MUSIC_PACKAGE,
                NowPlaying.NINTENDO_MUSIC_PACKAGE,
                NowPlaying.SOUNDCLOUD_PACKAGE,
                NowPlaying.YOUTUBE_MUSIC_PACKAGE,
                NowPlaying.BOKACOLLE_PACKAGE
            ),
            orderedPlayerPackages(listOf(NowPlaying.SPOTIFY_PACKAGE))
        )
        // オン同士の中もアルファベット → 五十音順（AWA → ボカコレ）。
        val mixed = orderedPlayerPackages(
            listOf(NowPlaying.BOKACOLLE_PACKAGE, NowPlaying.AWA_PACKAGE)
        )
        assertEquals(NowPlaying.AWA_PACKAGE, mixed[0])
        assertEquals(NowPlaying.BOKACOLLE_PACKAGE, mixed[1])
        assertEquals(NowPlaying.AMAZON_MUSIC_PACKAGE, mixed[2])
        assertEquals(9, mixed.size)
        assertEquals(mixed.size, mixed.toSet().size)
    }

    // ------------------------------------------- 5. 文面・版・お知らせ -------

    @Test
    fun theUpdateNotesDescribeThisRelease() {
        val changes = string("update_313_changes")
        for (word in listOf("ドット", "22dp", "並び", "8時間", "Uraaaaan/music-widget")) {
            assertTrue("更新内容に「$word」が無い", changes.contains(word))
        }
        assertEquals("v3.1.3 の変更点", string("updates_subtitle"))
        assertTrue(string("update_dialog_body").contains("v3.1.2"))
        assertTrue(string("cd_update").contains("新しいバージョン"))
        // プライバシーポリシーの「確認するタイミング」も実装に合わせる。
        val privacy = string("privacy_body")
        assertTrue(privacy.contains("6〜12時間"))
    }

    @Test
    fun theVersionIsTheDotRelease() {
        val gradle = File("build.gradle.kts").let {
            if (it.isFile) it else File("app/build.gradle.kts")
        }.readText()
        assertTrue(gradle.contains("versionCode = 38"))
        assertTrue(gradle.contains("versionName = \"3.1.3\""))
        assertEquals("3.1.3", BuildConfig.VERSION_NAME)
        assertEquals(38, BuildConfig.VERSION_CODE)
    }

    // ------------------------------------------------------ helpers ---------

    private fun prepare(context: Context) {
        WidgetPrefs.reset(context)
        // 保存を空にして、テストの前提をそろえる。
        UpdateState.save(context, UpdateCheckResult.UP_TO_DATE, now = 0L)
        val meta = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, 213_000L)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, SampleArt.bitmap())
            .build()
        NowPlaying.isPlaying = true
        NowPlaying.applyMetadata(meta)
        NowPlaying.applyPlaybackState(
            PlaybackState.Builder()
                .setState(PlaybackState.STATE_PLAYING, 78_000L, 1f)
                .build()
        )
    }

    private fun rendered(context: Context, style: WidgetUpdater.Style, index: Int): View {
        val spec = WidgetUpdater.previewSpec(context, style, index)
        val density = context.resources.displayMetrics.density
        val w = (spec.widthDp * density).toInt()
        val h = (spec.heightDp * density).toInt()
        val remote = WidgetUpdater.previewRemoteViews(context, style, index)
        val parent = FrameLayout(context)
        val view = remote.apply(context, parent)
        parent.addView(view, FrameLayout.LayoutParams(w, h))
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        parent.layout(0, 0, w, h)
        return view
    }

    private fun withUpdate(base: M3Canvas.Inputs, update: Boolean): M3Canvas.Inputs =
        M3Canvas.Inputs(
            design = base.design,
            widthDp = base.widthDp,
            heightDp = base.heightDp,
            twoRows = base.twoRows,
            palette = base.palette,
            bgSource = base.bgSource,
            manualColor = base.manualColor,
            container = base.container,
            artShape = base.artShape,
            buttonShape = base.buttonShape,
            art = base.art,
            title = base.title,
            artist = base.artist,
            showArtist = base.showArtist,
            playing = base.playing,
            saturation = base.saturation,
            updateAvailable = update
        )

    private fun layout(name: String): String {
        val dirs = listOf(File("src/main/res/layout"), File("app/src/main/res/layout"))
        val dir = dirs.firstOrNull { it.isDirectory }
            ?: throw IllegalStateException("layout のフォルダが見つからない")
        return File(dir, "$name.xml").readText()
    }

    private fun string(name: String): String {
        val dirs = listOf(File("src/main/res/values"), File("app/src/main/res/values"))
        val dir = dirs.firstOrNull { it.isDirectory }
            ?: throw IllegalStateException("values のフォルダが見つからない")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(dir, "strings.xml"))
        val nodes = doc.getElementsByTagName("string")
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            if (element.getAttribute("name") == name) return element.textContent
        }
        throw IllegalStateException("strings.xml に $name が無い")
    }
}
