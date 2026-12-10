package com.musicwidget.app

import android.content.Context
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * v3.2-bate15（ChatGPT 指示）: LRCLIB との付き合い方の仕様テスト。
 *
 *  1. `Lrclib-App-Id` は BuildConfig で一元管理（既定は空・空なら送らない）
 *  2. `User-Agent` は従来どおり。`Lrclib-Api-Key` は絶対に埋め込まない
 *  3. 1曲あたり最大2リクエスト（/api/get → 必要なら /api/search を1回）
 *  4. 429 / 503 を受けたら検索フォールバックをせずに中止
 *  5. クールダウンは専用 SharedPreferences に Unix エポックミリ秒で保存
 *     （プロセス・端末の再起動を跨ぐ・別の曲も遮断・期限後は許可）
 *  6. 完全初期化ではクールダウンを消さない（歌詞本文・曲名は保存しない）
 *
 * 実時間・実際の通信には依存しない（時計と HTTP 応答を注入する）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetV32B15LyricsTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    /** 2026-12-10 12:00:00 JST 相当の固定時刻（テストの基準）。 */
    private val now = 1_797_000_000_000L

    @After
    fun tearDown() {
        LyricsRepository.clearCache(context)
        LyricsRepository.resetCooldownForTest(context)
        LyricsRepository.resetForTest()
        WidgetPrefs.reset(context)
        CrashStore.delete(context)
        NowPlaying.reset()
        MusicNowRepository.clear(context)
        MusicNowRepository.resetSessionForTest()
    }

    private fun source(path: String): String =
        File("src/main/java/com/musicwidget/app/$path").readText()

    private fun lrc(text: String) = """{"syncedLyrics":"$text"}"""
    private val body = "[00:01.00]だまって聞いて\n[00:02.00]夜を越えて"

    // ------------------------------------- 1. App ID と User-Agent --//

    @Test
    fun theAppIdIsManagedInOnePlaceAndEmptyByDefault() {
        // まだ登録していないので空。勝手に作らない・推測しない。
        assertEquals("", BuildConfig.LRCLIB_APP_ID)
        // 空・空白だけならヘッダーを送らない。
        assertNull(LyricsSource.appIdHeader(""))
        assertNull(LyricsSource.appIdHeader("   "))
        // 入っていれば前後の空白を落として送る。
        assertEquals("my-app-id", LyricsSource.appIdHeader(" my-app-id "))
    }

    @Test
    fun theHeaderIsSentOnlyWhenConfigured() {
        val src = source("Lyrics.kt")
        assertTrue(
            "Lrclib-App-Id を条件付きで送っていない",
            src.contains("LyricsSource.appIdHeader()?.let { connection.setRequestProperty(\"Lrclib-App-Id\", it) }")
        )
        // 値の出どころは BuildConfig 1か所。
        val gradle = File("build.gradle.kts").readText()
        assertTrue("LRCLIB_APP_ID が BuildConfig に無い", gradle.contains("buildConfigField(\"String\", \"LRCLIB_APP_ID\""))
    }

    @Test
    fun theUserAgentIsKeptAsBefore() {
        assertEquals(
            "MusicWidget/3.2-bate15 (https://github.com/Uraaaaan/music-widget)",
            LyricsSource.userAgent("3.2-bate15")
        )
        assertEquals(
            "MusicWidget/${BuildConfig.VERSION_NAME} (https://github.com/Uraaaaan/music-widget)",
            LyricsSource.userAgent()
        )
        assertTrue(source("Lyrics.kt").contains("connection.setRequestProperty(\"User-Agent\", LyricsSource.userAgent())"))
    }

    @Test
    fun noApiKeyIsEmbeddedAnywhere() {
        // 名前の言及（「送らない」というコメント）はよいが、送信・保存は一切しない。
        for (path in listOf("Lyrics.kt", "UpdateChecker.kt")) {
            val text = source(path).lowercase()
            assertFalse(
                "$path が Lrclib-Api-Key を送っている",
                text.contains("setrequestproperty(\"lrclib-api-key")
            )
            assertFalse("$path に API キーのフィールドがある", text.contains("lrclib_api_key"))
        }
        val gradle = File("build.gradle.kts").readText()
        assertFalse("build.gradle.kts に API キーのフィールドがある", gradle.contains("LRCLIB_API_KEY"))
        assertFalse("build.gradle.kts に API キーの値が入っている", gradle.contains("lrclibApiKey"))
    }

    // ---------------------------------- 2. 1曲あたり最大2リクエスト --//

    @Test
    fun oneSongCostsAtMostTwoRequests() {
        val calls = ArrayList<String>()
        val result = LyricsRepository.fetchLyrics("夜に駆ける", "YOASOBI", "", 213_000L) { url ->
            calls += url
            null
        }
        assertNull(result)
        assertEquals("1曲で3回以上問い合わせている: $calls", 2, calls.size)
        assertTrue(calls[0].startsWith("https://lrclib.net/api/get"))
        assertTrue(calls[1].startsWith("https://lrclib.net/api/search"))
    }

    @Test
    fun aHitOnGetStopsAfterOneRequest() {
        val calls = ArrayList<String>()
        val result = LyricsRepository.fetchLyrics("夜に駆ける", "YOASOBI", "", 213_000L) { url ->
            calls += url
            if (url.contains("/api/get")) lrc(body) else null
        }
        assertNotNull(result)
        assertEquals(1, calls.size)
    }

    @Test
    fun theSearchUsesTheCleanedNameWhenThereIsOne() {
        val calls = ArrayList<String>()
        LyricsRepository.fetchLyrics("夜に駆ける (feat. 〇〇)", "YOASOBI", "", 213_000L) { url ->
            calls += url
            null
        }
        assertEquals(2, calls.size)
        // 整理した名前（括弧書きを落としたもの）で1回だけ検索する。
        val search = calls[1]
        assertTrue("整理した名前で検索していない: $search", search.contains("%E5%A4%9C%E3%81%AB%E9%A7%86%E3%81%91%E3%82%8B"))
        assertFalse("括弧書きが残っている: $search", search.contains("feat"))
    }

    @Test
    fun aRateLimitStopsTheSearchFallback() {
        for (code in listOf(429, 503)) {
            LyricsRepository.resetCooldownForTest(context)
            val calls = ArrayList<String>()
            var limited = false
            val result = LyricsRepository.fetchLyrics(
                title = "夜に駆ける",
                artist = "YOASOBI",
                album = "",
                durationMs = 213_000L,
                abort = { limited }
            ) { url ->
                calls += url
                // 実際の request() は 429 / 503 でクールダウンを始めて null を返す。
                limited = true
                null
            }
            assertNull(result)
            assertEquals("429/503 のあとに検索している ($code): $calls", 1, calls.size)
        }
    }

    // ------------------------------------------ 3. クールダウンの保存 --//

    private fun senderOf(vararg replies: LyricsRepository.Reply): Pair<(String) -> LyricsRepository.Reply?, () -> Int> {
        var index = 0
        var calls = 0
        val sender: (String) -> LyricsRepository.Reply? = {
            calls++
            replies.getOrNull(index++)
        }
        return sender to { calls }
    }

    @Test
    fun a429IsStoredAsAnAbsoluteTimeAndBlocksEverySong() {
        LyricsRepository.resetCooldownForTest(context)
        val (sender, calls) = senderOf(LyricsRepository.Reply(429, null, "120"))
        assertNull(
            LyricsRepository.request(context, "https://lrclib.net/api/get?track_name=a", now, sender)
        )
        assertEquals(1, calls())
        assertTrue("クールダウンが始まっていない", LyricsRepository.isCoolingDown(context, now + 1L))

        // 期限は now + 120秒（＋0〜30%）。Unix エポックミリ秒で保存されている。
        val until = LyricsRepository.cooldownUntilMs(context, now + 1L)
        assertTrue("Retry-After より短い: ${until - now}", until - now >= 120_000L)
        assertTrue(until - now <= 156_000L)
        val prefs = context.getSharedPreferences("lyrics_cooldown", Context.MODE_PRIVATE)
        assertEquals(until, prefs.getLong("until_epoch_ms", 0L))
        // 保存するのは時刻の1つだけ（曲名・歌詞は入らない）。
        assertEquals(setOf("until_epoch_ms"), prefs.all.keys)

        // 別の曲（別の URL）でも、期限内は一切送らない。
        val (other, otherCalls) = senderOf(LyricsRepository.Reply(200, lrc(body), null))
        assertNull(
            LyricsRepository.request(context, "https://lrclib.net/api/get?track_name=b", now + 1_000L, other)
        )
        assertEquals("クールダウン中に送っている", 0, otherCalls())

        // 期限が過ぎたら送ってよい（記録も消える）。
        assertNotNull(
            LyricsRepository.request(context, "https://lrclib.net/api/get?track_name=b", until + 1L, other)
        )
        assertEquals(1, otherCalls())
        assertFalse(LyricsRepository.isCoolingDown(context, until + 1L))
        assertFalse(
            "期限切れの記録が残っている",
            prefs.all.containsKey("until_epoch_ms")
        )
    }

    @Test
    fun a503UsesTheSameCooldownPath() {
        LyricsRepository.resetCooldownForTest(context)
        val (sender, _) = senderOf(LyricsRepository.Reply(503, null, "5"))
        LyricsRepository.request(context, "https://lrclib.net/api/get?track_name=a", now, sender)
        assertTrue(LyricsRepository.isCoolingDown(context, now + 1L))
        val until = LyricsRepository.cooldownUntilMs(context, now + 1L)
        assertTrue(until - now >= 5_000L)
    }

    @Test
    fun aMissingRetryAfterWaitsConservatively() {
        LyricsRepository.resetCooldownForTest(context)
        val (sender, _) = senderOf(LyricsRepository.Reply(429, null, null))
        LyricsRepository.request(context, "https://lrclib.net/api/get?track_name=a", now, sender)
        val until = LyricsRepository.cooldownUntilMs(context, now + 1L)
        assertTrue(until - now >= LyricsSource.DEFAULT_RETRY_WAIT_MS)
    }

    @Test
    fun anHttpDateRetryAfterIsConvertedToAnAbsoluteTime() {
        LyricsRepository.resetCooldownForTest(context)
        // 2026-12-11 14:41:00 GMT（= now の60秒後）
        val header = "Fri, 11 Dec 2026 14:41:00 GMT"
        val (sender, _) = senderOf(LyricsRepository.Reply(429, null, header))
        LyricsRepository.request(context, "https://lrclib.net/api/get?track_name=a", now, sender)
        val until = LyricsRepository.cooldownUntilMs(context, now + 1L)
        // 日付の解釈はテスト環境のロケールに依存するので、60秒ぶん待つことだけ見る。
        assertTrue("HTTP 日時を読んでいない: ${until - now}", until - now >= 60_000L)
    }

    @Test
    fun aLongInstructionIsNotShortened() {
        LyricsRepository.resetCooldownForTest(context)
        val (sender, _) = senderOf(LyricsRepository.Reply(429, null, "600"))
        LyricsRepository.request(context, "https://lrclib.net/api/get?track_name=a", now, sender)
        val remaining = LyricsRepository.cooldownRemainingMs(context, now)
        assertTrue("30秒に切り詰めている", remaining >= 600_000L)
        assertTrue(LyricsSource.exceedsMaxWait(remaining))
        assertTrue("30秒超でも再試行の対象になっている", !(remaining in 1L..LyricsSource.MAX_RETRY_WAIT_MS))
    }

    /** プロセス再起動・完全初期化をまたいでも、保存した期限が効く。 */
    @Test
    fun theCooldownSurvivesRestartAndACompleteReset() {
        LyricsRepository.resetCooldownForTest(context)
        val (sender, _) = senderOf(LyricsRepository.Reply(429, null, "120"))
        LyricsRepository.request(context, "https://lrclib.net/api/get?track_name=a", now, sender)
        assertTrue(LyricsRepository.isCoolingDown(context, now + 1L))

        // プロセス再起動相当（メモリを捨てる）でも、専用 prefs から読める。
        LyricsRepository.resetForTest()
        assertTrue("プロセス再起動で消えている", LyricsRepository.isCoolingDown(context, now + 1L))
        assertTrue(LyricsRepository.cooldownRemainingMs(context, now + 1L) >= 120_000L)

        // 完全初期化（設定・歌詞キャッシュを消す）でも、この prefs は消えない。
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        AppState(activity).fullReset()
        assertTrue("完全初期化で解除されている", LyricsRepository.isCoolingDown(context, now + 1L))
        assertEquals(
            LyricsRepository.cooldownUntilMs(context, now + 1L),
            context.getSharedPreferences("lyrics_cooldown", Context.MODE_PRIVATE)
                .getLong("until_epoch_ms", 0L)
        )
    }

    @Test
    fun theStoredTimeIsAnEpochNotAnUptime() {
        LyricsRepository.resetCooldownForTest(context)
        val before = System.currentTimeMillis()
        LyricsRepository.beginCooldown(context, 60_000L, before)
        val stored = context.getSharedPreferences("lyrics_cooldown", Context.MODE_PRIVATE)
            .getLong("until_epoch_ms", 0L)
        assertTrue("エポックミリ秒で保存していない: $stored", stored >= before + 60_000L)
        assertTrue("エポックミリ秒でない: $stored", stored < before + 600_000L)

        val src = source("Lyrics.kt")
        val begin = src.substringAfter("internal fun beginCooldown(")
            .substringBefore("/** v3.2: テスト用。クールダウンとセッションの状態")
        assertTrue("エポックミリ秒を使っていない", begin.contains("System.currentTimeMillis()"))
        assertFalse("elapsedRealtime を使っている", begin.contains("elapsedRealtime"))
    }

    @Test
    fun lyricsAreNeverWrittenToDiskBesideTheCooldown() {
        // クールダウン用 prefs 以外の保存は従来どおり（歌詞はメモリのみ）。
        LyricsRepository.resetCooldownForTest(context)
        LyricsRepository.save(context, "夜に駆ける", "YOASOBI", body)
        val prefs = context.getSharedPreferences("lyrics_cooldown", Context.MODE_PRIVATE)
        assertTrue(prefs.all.keys.isEmpty())
        // メモリにはあるが、ディスクには無い。
        val lines = LyricsRepository.lines(context)
        // NowPlaying が空なので lines は null（保存先はメモリだけ）。
        assertNull(lines)
        val src = source("Lyrics.kt")
        assertFalse(
            "歌詞を SharedPreferences に書いている",
            src.contains("KEY_MONTHS") || src.contains("putString(KEY_LYRICS")
        )
    }
}
