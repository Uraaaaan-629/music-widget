package com.musicwidget.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * v3.2-bate13: 歌詞（同期歌詞・LRC）。
 *
 * ウィジェットには「前の行・現在の行（強調）・次の行」の3行を出す。
 *
 * v3.2-bate13（コンプライアンス対応）: 歌詞の取得先は **LRCLIB のみ**。
 * KuGou・NetEase の実装（検索・歌詞パーサー・専用の User-Agent / Referer・
 * フォールバック）はすべて削除した。
 *
 * LRCLIB 公式（https://lrclib.net/docs）の作法に合わせて、
 *  - `User-Agent` にアプリ名・バージョン・プロジェクトURL を入れる
 *  - リクエストは **直列**（同時に複数投げない）
 *  - リクエストの間を 300ms あける（スロットリング）
 *  - 429 / 503 は `Retry-After` を尊重して 1〜2 回だけ待って再試行する
 * ようにした。
 *
 * このファイルは「取ってきた文字列をどう扱うか」だけを持ち、ネットワークと
 * メモリ保持は [LyricsRepository] が受け持つ。パーサは Android に依存しないので
 * 単体テストで時刻の境目まで確かめられる。
 */
data class LyricLine(val timeMs: Long, val text: String)

/** 表示する3行（前・現在・次）。無い行は空文字。 */
class LyricWindow(val prev: String, val current: String, val next: String) {
    val isEmpty: Boolean get() = current.isBlank() && next.isBlank()
}

object Lrc {

    /** `[mm:ss]` / `[mm:ss.xx]` / `[mm:ss.xxx]`（複数タグ可）。 */
    private val STAMP = Regex("\\[(\\d{1,4}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")

    /** `[offset:+500]`（ミリ秒）。 */
    private val OFFSET = Regex("\\[offset:([+-]?\\d+)]", RegexOption.IGNORE_CASE)

    /**
     * LRC を時刻順の行へ。時刻の無い行・空行は捨てる。
     *
     * v3.2-bate13: クレジット行（作詞・作曲・編曲など）は **意図的に落とさない**。
     * LRCLIB が返す歌詞をそのまま尊重し、時刻タグの付いた行は表示する。
     *
     * @param raw LRC 本文（`[00:12.34]歌詞` の行の集まり）
     */
    fun parse(raw: String?): List<LyricLine> {
        if (raw.isNullOrBlank()) return emptyList()
        val offset = OFFSET.find(raw)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
        val lines = ArrayList<LyricLine>()
        for (line in raw.lineSequence()) {
            val stamps = STAMP.findAll(line).toList()
            if (stamps.isEmpty()) continue
            val text = STAMP.replace(line, "").trim()
            for (stamp in stamps) {
                val minute = stamp.groupValues[1].toLongOrNull() ?: continue
                val second = stamp.groupValues[2].toLongOrNull() ?: continue
                val fraction = stamp.groupValues.getOrNull(3).orEmpty()
                val millis = when (fraction.length) {
                    0 -> 0L
                    1 -> fraction.toLong() * 100L
                    2 -> fraction.toLong() * 10L
                    else -> fraction.take(3).toLong()
                }
                val time = minute * 60_000L + second * 1_000L + millis - offset
                lines += LyricLine(time.coerceAtLeast(0L), text)
            }
        }
        lines.sortBy { it.timeMs }
        return lines
    }

    /**
     * いまの再生位置に出る行の番号。最初の行より前なら -1。
     */
    fun indexAt(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var low = 0
        var high = lines.lastIndex
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return found
    }

    /**
     * 表示する3行。再生位置が最初の行より前なら、最初の行を「これから」として
     * 現在の行に置く（歌い出しの直前に歌詞が消えないように）。
     *
     * @param shown 使う行数（2 = 現在と次のみ、3 = 前・現在・次）
     */
    fun window(lines: List<LyricLine>, positionMs: Long, shown: Int = 3): LyricWindow? {
        if (lines.isEmpty()) return null
        val index = indexAt(lines, positionMs)
        if (index < 0) {
            val current = lines.first().text
            val next = lines.getOrNull(1)?.text.orEmpty()
            return LyricWindow("", current, if (shown >= 2) next else "")
        }
        // v3.2: shown=1 は「現在の行だけ」。前も次も返さない（One UI の
        // 2×3 / 2×4 を Material 3 と同じ1行表示にするため）。
        val current = lines[index].text
        if (current.isBlank()) {
            // 間奏などで空の行が来たら、直前の歌詞を残す（一瞬消えない）。
            val previous = (index downTo 0).firstOrNull { lines[it].text.isNotBlank() }
            val keep = previous?.let { lines[it].text }.orEmpty()
            val next = if (shown >= 2) lines.getOrNull(index + 1)?.text.orEmpty() else ""
            return LyricWindow("", keep, next)
        }
        val prev = if (shown >= 3) {
            (index - 1 downTo 0).firstOrNull { lines[it].text.isNotBlank() }
                ?.let { lines[it].text }.orEmpty()
        } else {
            ""
        }
        val next = if (shown >= 2) lines.getOrNull(index + 1)?.text.orEmpty() else ""
        return LyricWindow(prev, current, next)
    }
}

/**
 * v3.2-bate13: 歌詞の取得先は **LRCLIB だけ**。
 *
 * URL の組み立てと、返ってきた本文の解釈だけを行う。LRCLIB は
 * `syncedLyrics` を持つ JSON か、LRC のベタ書きを返す。
 */
object LyricsSource {

    /** LRCLIB の API。 */
    const val LRCLIB_BASE = WidgetPrefs.LRCLIB_BASE

    /** LRCLIB のドキュメントで案内されている、このアプリの在りか。 */
    const val PROJECT_URL = "https://github.com/Uraaaaan/music-widget"

    /** リクエストの間隔（LRCLIB への負荷を抑える。200〜500ms の範囲）。 */
    const val THROTTLE_MS = 300L

    /**
     * v3.2: 同じ曲の連続した再生セッションで送ってよい HTTP リクエストの上限。
     *
     * `/api/get` を1回、取れなかったときだけ `/api/search` を1回。
     * 429 / 503 を受けたらその場で終了し、クールダウンが明けても同じ曲では
     * 自動再試行しない（[LyricsRepository] がセッション単位で数える）。
     */
    const val MAX_REQUESTS_PER_SESSION = 2

    /** `Retry-After` が読めないときの待ち時間。 */
    const val DEFAULT_RETRY_WAIT_MS = 1_000L

    /**
     * アプリ側が待ってよい上限（ミリ秒）。
     *
     * v3.2-bate14: 以前は「Retry-After がこれより長くても、30秒に丸めて早すぎる
     * 再試行をする」動きだった。いまは **上限を超える指示が来たら、短縮せずに
     * 再試行を中止する**（サーバーが「30秒後に来て」と言っているのに 30秒で
     * 叩き直すのは、むしろ負荷をかけるため）。[MAX_RETRY_WAIT_MS] 以下なら、
     * 指定時間 **以上** 待ってから再試行する。
     */
    const val MAX_RETRY_WAIT_MS = 30_000L

    /**
     * v3.2-bate14: 再試行の待ち時間に足すばらつき（最大 30%）。
     *
     * 429 / 503 が続いたとき、アプリの利用者が同じタイミングで一斉に叩き直さない
     * よう、待ち時間を [wait, wait * 1.30] の範囲に散らす。
     */
    const val RETRY_JITTER_RATIO = 0.30

    /**
     * LRCLIB 公式の作法に合わせた `User-Agent`。
     * `MusicWidget/3.2-bate15 (https://github.com/Uraaaaan/music-widget)`
     */
    fun userAgent(versionName: String = BuildConfig.VERSION_NAME): String =
        "MusicWidget/$versionName ($PROJECT_URL)"

    /**
     * v3.2-bate15: LRCLIB の正式なアプリ登録で発行される `Lrclib-App-Id`。
     *
     * `BuildConfig.LRCLIB_APP_ID` 1か所で管理し、**空なら送らない**（null）。
     * 値を勝手に作ったり推測したりしない。`Lrclib-Api-Key` は使わない
     * （APK・ソースに埋め込まない）。
     */
    fun appIdHeader(appId: String = BuildConfig.LRCLIB_APP_ID): String? =
        appId.trim().takeIf { it.isNotEmpty() }

    /**
     * 取得先の URL。組み立てられない（曲名が空）ときは null。
     *
     * @param durationMs 分かっているときだけ `duration`（秒）を付ける。
     */
    fun lrclibGetUrl(
        baseUrl: String = LRCLIB_BASE,
        title: String,
        artist: String,
        album: String,
        durationMs: Long
    ): String? {
        if (title.isBlank()) return null
        val seconds = if (durationMs > 0L) (durationMs / 1000L).toString() else ""
        val query = buildString {
            append("track_name=").append(encode(title))
            append("&artist_name=").append(encode(artist))
            if (album.isNotBlank()) append("&album_name=").append(encode(album))
            if (seconds.isNotEmpty()) append("&duration=").append(seconds)
        }
        return sanitize(baseUrl.ifBlank { LRCLIB_BASE }.trimEnd('/') + "/api/get?" + query)
    }

    /** LRCLIB の検索 URL（`/api/get` が見つからないときの2段目）。 */
    fun lrclibSearchUrl(baseUrl: String = LRCLIB_BASE, title: String, artist: String): String? {
        if (title.isBlank()) return null
        val base = baseUrl.ifBlank { LRCLIB_BASE }.trimEnd('/')
        val url = buildString {
            append(base).append("/api/search?track_name=").append(encode(title))
            if (artist.isNotBlank()) append("&artist_name=").append(encode(artist))
        }
        return sanitize(url)
    }

    /**
     * v3.2-bate11: 歌詞本文の日本語判定は **かな（ひらがな・カタカナ・半角カナ）** だけ。
     *
     * bate9〜bate10 は漢字も日本語に含めていたため、漢字だけの中国語の歌詞
     * （実機の「オトモノガタリ」で `请各位后退然后闭好嘴` がヒット）まで
     * 「日本語」とみなして採用してしまっていた。
     */
    private val KANA = Regex("[\\u3040-\\u309F\\u30A0-\\u30FF\\uFF66-\\uFF9D]")

    /** 漢字（CJK統合漢字）。中国語の本文と、漢字だけの日本語の曲名の両方に含まれる。 */
    private val HAN = Regex("[\\u3400-\\u4DBF\\u4E00-\\u9FFF]")

    /**
     * v3.2-bate11: 歌詞本文にかな（ひらがな・カタカナ）が入っているか。
     * 「日本語の本文か」は必ずこれで見る（漢字だけの中国語を弾く）。
     */
    fun hasKana(text: String?): Boolean =
        !text.isNullOrBlank() && KANA.containsMatchIn(text)

    /** 漢字を含むか（中国語の判定用）。 */
    fun hasHan(text: String?): Boolean =
        !text.isNullOrBlank() && HAN.containsMatchIn(text)

    /**
     * v3.2-bate11: 漢字だけで、かなを含まない本文か（＝中国語の歌詞）。
     * 日本語の曲に対しては採用しない。
     */
    fun isChineseOnly(text: String?): Boolean = hasHan(text) && !hasKana(text)

    /**
     * v3.2-bate9: 曲名・アーティスト名が日本語か（ひらがな・カタカナ・漢字）。
     *
     * こちらは曲名の表記だけを見るので漢字も含める（「花」のような漢字だけの
     * 曲名も日本語の曲）。
     */
    private val JAPANESE = Regex(
        "[\\u3040-\\u309F\\u30A0-\\u30FF\\u3400-\\u4DBF\\u4E00-\\u9FFF\\uFF66-\\uFF9D]"
    )

    fun hasJapanese(text: String?): Boolean =
        !text.isNullOrBlank() && JAPANESE.containsMatchIn(text)

    /** この曲は日本語の曲か（曲名かアーティスト名に日本語が入っている）。 */
    fun isJapaneseSong(title: String, artist: String): Boolean =
        hasJapanese(title) || hasJapanese(artist)

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    /** http / https だけを通す（`file:` などを叩かない）。 */
    private fun sanitize(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
        return trimmed
    }

    // ------------------------------------------------------- レート制限 --//

    /** 429 / 503 は「待ってからもう一度」の対象。 */
    fun isRetryable(code: Int): Boolean = code == 429 || code == 503

    /**
     * `Retry-After` ヘッダーを待ち時間（ミリ秒）へ。
     *
     * 秒数（`120`）と HTTP 日時（`Wed, 21 Oct 2015 07:28:00 GMT`）の
     * どちらも受ける。読めないときは null（呼び出し側が [DEFAULT_RETRY_WAIT_MS]）。
     *
     * v3.2-bate14: **ここでは上限に丸めない。** サーバーが「10分後に来て」と
     * 言っているのか「5秒後に来て」と言っているのかを、呼び出し側が区別できる
     * ようにするため（[exceedsMaxWait] で判定し、超えていたら諦める）。
     *
     * @param nowMs 現在時刻（HTTP 日時との差を出すため。エポックミリ秒）
     */
    fun retryAfterMs(header: String?, nowMs: Long): Long? {
        val value = header?.trim().orEmpty()
        if (value.isEmpty()) return null
        value.toLongOrNull()?.let { seconds ->
            return (seconds.coerceAtLeast(0L) * 1_000L)
        }
        return try {
            val format = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT")
            }
            val at = format.parse(value)?.time ?: return null
            (at - nowMs).coerceAtLeast(0L)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * v3.2-bate14: 待機の指示が、アプリの許容上限（[MAX_RETRY_WAIT_MS]）を
     * 超えているか。
     *
     * 超えているときは **短縮して再試行しない**（[request] が null を返して
     * 諦める）。「30秒に丸めて早すぎる再試行」は v3.2-bate13 までで廃止。
     */
    fun exceedsMaxWait(waitMs: Long): Boolean = waitMs > MAX_RETRY_WAIT_MS

    /**
     * v3.2-bate14: 実際に待つ時間（指定時間＋最大 [RETRY_JITTER_RATIO] の
     * ばらつき）。
     *
     * 「指定時間 **以上** 待つ」を守りつつ、同時に再試行が集中しないよう
     * 少しだけ散らす。[random] はテストから固定できる（0.0〜1.0）。
     */
    fun jitteredWaitMs(waitMs: Long, random: Double = Math.random()): Long {
        if (waitMs <= 0L) return 0L
        val spread = (waitMs * RETRY_JITTER_RATIO * random.coerceIn(0.0, 1.0)).toLong()
        return waitMs + spread
    }

    // ------------------------------------------------------------- LRCLIB --//

    /**
     * 検索結果（JSON 配列）から `syncedLyrics` 付きの歌詞を取る。
     *
     * v3.2-bate3: [durationMs] が分かるときは、**曲の長さがいちばん近い候補** を選ぶ。
     * 以前は配列の先頭を使っていたため、同じ曲名の別バージョン（live / remix /
     * 別アルバム）の歌詞を拾って、行のタイミングがずれることがあった。
     */
    fun parseSearchResponse(
        body: String?,
        durationMs: Long = 0L,
        title: String = "",
        artist: String = ""
    ): String? {
        if (body.isNullOrBlank()) return null
        val text = body.trim()
        if (!text.startsWith("[")) return parseResponse(text)
        // v3.2-bate9: 曲名・アーティスト名が日本語なら、歌詞本文に日本語を含む
        // 候補を **圧倒的に優先** する（ローマ字・英訳版は最後の手段）。
        val wantJapanese = isJapaneseSong(title, artist)
        return try {
            val array = JSONArray(text)
            var best: String? = null
            var bestScore = Long.MAX_VALUE
            var fallback: String? = null
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val synced = item.optString("syncedLyrics", "")
                if (synced.isBlank() || synced == "null") continue
                if (fallback == null) fallback = synced
                var score = 0L
                // v3.2-bate11: 本文は「かな」で判定する（漢字だけの中国語を
                // 日本語として選ばない）。中国語は日本語の曲ではさらに劣後。
                if (wantJapanese && !hasKana(synced)) score += 10_000_000L
                if (wantJapanese && isChineseOnly(synced)) score += 5_000_000L
                if (durationMs > 0L) {
                    val candidate = (item.optDouble("duration", -1.0) * 1000.0).toLong()
                    if (candidate <= 0L) continue
                    score += kotlin.math.abs(candidate - durationMs)
                }
                if (score < bestScore) {
                    bestScore = score
                    best = synced
                }
            }
            // 長さを持つ候補が1つも無くても、日本語優先で選んだものは返す。
            best ?: fallback
        } catch (e: Exception) {
            null
        }
    }

    /**
     * レスポンス本文 → LRC テキスト。
     *
     * - `{ "syncedLyrics": "[00:12.00]…" }` → その中身
     * - `[00:12.00]…` のベタ書き → そのまま
     * - それ以外（同期歌詞なし・プレーン歌詞のみ）→ null
     */
    fun parseResponse(body: String?): String? {
        if (body.isNullOrBlank()) return null
        val text = body.trim()
        if (text.startsWith("{")) {
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                return null
            }
            val synced = json.optString("syncedLyrics", "")
            if (synced.isNotBlank() && synced != "null") return synced
            // `lyrics` という名前で LRC を返す互換サーバーも受ける。
            val alt = json.optString("lyrics", "")
            if (alt.isNotBlank() && alt.contains("[")) return alt
            return null
        }
        return if (text.contains("[")) text else null
    }

    // ------------------------------------------------------- 表記ゆれの検索 --//

    /** `(...)` `（...）` `[...]` `【...】` の括弧書き。 */
    private val BRACKETED = Regex("[\\(\\[（【][^\\)\\]）】]*[\\)\\]）】]")

    /** `feat.` / `ft.` / `featuring` 以降。 */
    private val FEATURING = Regex("(?i)\\s+(feat\\.?|ft\\.?|featuring)\\s+.*$")

    /** ` - 副題`（スペースで区切ったハイフン以降）。 */
    private val HYPHEN_SUBTITLE = Regex("\\s+[-–—]\\s+.*$")

    /** `-Reloaded-` のような、詰めたハイフンで始まる既知の副題。 */
    private val TIGHT_SUBTITLE = Regex(
        "(?i)\\s*[-–—]\\s*(reloaded|remaster(ed)?|remaster|live|acoustic|ver\\.?|version|edit|mix|instrumental|off\\s*vocal|demo|short|extended|sped\\s*up|slowed).*$"
    )

    /**
     * v3.2-bate3: 括弧書き・feat.・副題を落とした「探しやすい名前」。
     * 空になったら元の文字列を返す（全部括弧の曲名など）。
     */
    fun cleanName(raw: String): String {
        var text = raw
        text = BRACKETED.replace(text, " ")
        text = FEATURING.replace(text, " ")
        text = HYPHEN_SUBTITLE.replace(text, " ")
        text = TIGHT_SUBTITLE.replace(text, " ")
        text = text.replace(Regex("\\s+"), " ").trim()
        text = text.trim('-', '–', '—', '・', ',', '.', '　')
        return text.ifBlank { raw.trim() }
    }

    /** 曲名とアーティスト名の両方を整える（変わっていなければ null）。 */
    fun cleanedQuery(title: String, artist: String): Pair<String, String>? {
        val t = cleanName(title)
        val a = cleanName(artist)
        return if (t != title.trim() || a != artist.trim()) t to a else null
    }

    /**
     * v3.2-bate5: 歌詞として使えるか（タイムスタンプ付きの行が1つ以上ある）。
     * クレジットだけ・メタ情報だけの応答を「取得済み」にしないための判定。
     */
    fun hasSyncedLyrics(raw: String?): Boolean =
        Lrc.parse(raw).any { it.text.isNotBlank() }
}

/**
 * v3.2-bate13: 歌詞取得のリクエストを **1本ずつ** にし、間隔をあけるための門。
 *
 * LRCLIB のドキュメントは「同時にたくさん投げない」ことを求めているので、
 *  - synchronized で直列化（並列実行しない）
 *  - 前のリクエストから [minGapMs] 以上あける
 * の2つをここだけで受け持つ。テストでは時計と sleep を差し替えられる。
 */
internal class RequestGate(
    private val minGapMs: Long,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
    private val sleep: (Long) -> Unit = { ms -> if (ms > 0L) Thread.sleep(ms) }
) {
    private val lock = Any()

    /** 前のリクエストを **始めた** 時刻（間隔は開始どうしで測る）。 */
    private var startedAt: Long? = null

    fun <T> run(block: () -> T): T = synchronized(lock) {
        val now = clock()
        val last = startedAt
        if (last != null) {
            val wait = minGapMs - (now - last)
            if (wait > 0L) sleep(wait)
        }
        // 待ったあとの「本当の開始」を覚える（リクエスト自体の所要時間は間隔に含めない）。
        startedAt = clock()
        block()
    }
}

/**
 * v3.2: 歌詞の取得とメモリ保持。
 *
 * - キーは「曲名 + アーティスト」。同じ曲は二度取りに行かない。
 * - 取得は裏スレッド（**1本**）。終わったらウィジェットを塗り直す。
 * - 「歌詞が無かった」も覚えておく（毎回 404 を叩かない）。失敗は10分だけ記憶し、通信が戻れば次の曲でまた試す。
 *
 * v3.2-bate13: 取得先は LRCLIB のみ。ディスクには保存せず、再生中の1曲ぶん
 * だけをメモリに持つ。
 */
object LyricsRepository {

    /**
     * v3.2-bate13: 歌詞はディスクへ保存しない（本人の「一応歌詞は保存しない設定に
     * して」）。
     *
     * 以前の版が作ったディスクキャッシュ（v1 / v2 / v3）は、起動後の最初の
     * アクセスでまとめて消す。残っていても読みには使わない。
     */
    private val LEGACY_PREFS = listOf("lyric_cache", "lyric_cache_v2", "lyric_cache_v3")

    /** 歌詞が見つからなかった曲を、同じ曲のあいだだけ再試行しない時間。 */
    private const val FAIL_RETRY_MS = 10 * 60 * 1000L

    /** 1曲ぶんの取得にかける上限（これ以上は粘らない）。 */
    private const val FETCH_BUDGET_MS = 20_000L

    /**
     * v3.2-bate13: LRCLIB へは同時に1本しか投げない。
     * テスト用にも公開している。
     */
    internal fun maxConcurrentFetches(): Int = 1

    private val executor by lazy {
        java.util.concurrent.Executors.newFixedThreadPool(maxConcurrentFetches()) { runnable ->
            Thread(runnable, "lyrics-fetch").apply { isDaemon = true }
        }
    }
    private val inflight = java.util.Collections.synchronizedSet(HashSet<String>())

    /**
     * v3.2-bate13: リクエストの直列化と 300ms の間隔。
     * どのスレッドから呼ばれても同じ門を通る。
     */
    private val gate = RequestGate(LyricsSource.THROTTLE_MS)

    /**
     * いま画面に出ている曲のキー。古い曲の通信結果でウィジェットを塗り替えない
     * ためのもの。
     */
    @Volatile
    private var currentKey: String? = null

    /** v3.2-bate3: テスト用。いま取得対象になっている曲のキー。 */
    internal fun currentKeyForTest(): String? = currentKey
    private val main = Handler(Looper.getMainLooper())

    /**
     * v3.2-bate13: いま再生中の1曲ぶんだけをメモリに保持する。
     *
     * - [inMemoryKey] が「いまの曲」のキー、[inMemoryLines] がその歌詞
     *   （null = まだ取得していない、空リスト = 歌詞なし）。
     * - 曲が変わったら、次の取得で上書きし、古い曲の結果は捨てる。
     * - アプリを終了すると消える（ディスクには書かない）。
     */
    @Volatile
    private var inMemoryKey: String? = null

    @Volatile
    private var inMemoryLines: List<LyricLine>? = null

    /** 歌詞なしだった曲と時刻（同じ曲のあいだだけ、10分は再試行しない）。 */
    @Volatile
    private var failedKey: String? = null

    @Volatile
    private var failedAt: Long = 0L

    /** 旧ディスクキャッシュを消したか（プロセスごとに1回）。 */
    @Volatile
    private var legacyCleaned = false

    /**
     * v3.2-bate14: LRCLIB から 429 / 503 を受けたあと、次にリクエストしてよい
     * 時刻（0 は制限なし）。
     *
     * v3.2-bate15: **端末内の専用 SharedPreferences に Unix エポックミリ秒で保存**
     * するようにした（プロセス・端末の再起動をまたいでも効く）。
     * 保存するのはこの1つの数値だけで、歌詞本文・曲名・アーティスト名は保存しない。
     * 完全初期化（[AppState.fullReset]）でもこのファイルは消さない。
     */
    private const val COOLDOWN_PREFS = "lyrics_cooldown"
    internal const val KEY_COOLDOWN_UNTIL = "until_epoch_ms"

    // ------------------------------------------------- 再生セッションの状態 --

    /**
     * v3.2: いま歌詞を取りに行っている曲のセッション。
     *
     * 曲が切り替わったら新しいセッションとして扱い、それまでの「試行済み」
     * 「送った回数」「429 / 503 を受けたか」をリセットする。曲名・アーティスト名を
     * 保存して試行回数を管理することはしない（メモリ上のセッションだけ）。
     */
    @Volatile
    private var sessionKey: String? = null

    /** この曲のセッションで、もう取得処理を始めたか（自動の繰り返しを止める）。 */
    @Volatile
    private var sessionAttempted = false

    /** この曲のセッションで実際に送った HTTP リクエストの数（最大 2）。 */
    private val sessionRequests = java.util.concurrent.atomic.AtomicInteger(0)

    /** この曲のセッションで 429 / 503 を受けたか（受けたら再取得しない）。 */
    @Volatile
    private var sessionRateLimited = false

    /** [request] が直前のリクエストで 429 / 503 を受けたか（セッション管理用）。 */
    @Volatile
    private var lastReplyRateLimited = false

    private fun cooldownPrefs(context: Context) =
        context.applicationContext.getSharedPreferences(COOLDOWN_PREFS, Context.MODE_PRIVATE)

    /**
     * v3.2-bate15: クールダウンの期限（Unix エポックミリ秒）。0 なら送ってよい。
     *
     * 期限を過ぎていたら保存も消す（次からは読むだけで 0）。
     * [nowMs] はテストから渡せる（実時間に依存しない）。
     */
    internal fun cooldownUntilMs(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val store = cooldownPrefs(context)
        val until = try {
            store.getLong(KEY_COOLDOWN_UNTIL, 0L)
        } catch (t: Throwable) {
            0L
        }
        if (until <= nowMs) {
            if (until != 0L) store.edit().remove(KEY_COOLDOWN_UNTIL).apply()
            return 0L
        }
        return until
    }

    /** v3.2-bate15: クールダウンの残り（ミリ秒）。0 なら送ってよい。 */
    internal fun cooldownRemainingMs(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): Long = (cooldownUntilMs(context, nowMs) - nowMs).coerceAtLeast(0L)

    internal fun isCoolingDown(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean = cooldownUntilMs(context, nowMs) > 0L

    /**
     * v3.2-bate14: 429 / 503 を受けたときのクールダウン開始。
     *
     * 指定された待ち時間（読めない・不正なら [LyricsSource.DEFAULT_RETRY_WAIT_MS]）
     * に、0〜30% のランダムなばらつきを足した時刻まで、新しいリクエストを送らない。
     * **上限で切り詰めない**（「30秒に丸めて早く叩き直す」はしない）。
     *
     * v3.2-bate15: 期限は **Unix エポックミリ秒の絶対時刻** で保存する（再起動でも効く）。
     */
    internal fun beginCooldown(
        context: Context,
        waitMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val due = nowMs + LyricsSource.jitteredWaitMs(waitMs)
        val store = cooldownPrefs(context)
        val current = try {
            store.getLong(KEY_COOLDOWN_UNTIL, 0L)
        } catch (t: Throwable) {
            0L
        }
        if (due > current) store.edit().putLong(KEY_COOLDOWN_UNTIL, due).apply()
        return maxOf(due, current)
    }

    /** v3.2: テスト用。クールダウンとセッションの状態を初期状態へ。 */
    internal fun resetCooldownForTest(context: Context) {
        cooldownPrefs(context).edit().clear().apply()
        resetSessionForTest()
    }

    /** v3.2: テスト用。曲のセッションの数え直し。 */
    internal fun resetSessionForTest() {
        sessionKey = null
        sessionAttempted = false
        sessionRequests.set(0)
        sessionRateLimited = false
        lastReplyRateLimited = false
    }

    /** v3.2: テスト用。この曲のセッションで送ったリクエスト数。 */
    internal fun sessionRequestCountForTest(): Int = sessionRequests.get()

    fun key(title: String, artist: String): String {
        val raw = (title.trim().lowercase() + "\u0000" + artist.trim().lowercase()).toByteArray()
        return MessageDigest.getInstance("SHA-1").digest(raw)
            .joinToString("") { "%02x".format(it) }
    }

    /** 旧バージョンが残したディスクキャッシュを消す。 */
    private fun purgeLegacy(context: Context) {
        val app = context.applicationContext
        for (name in LEGACY_PREFS) {
            try {
                app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().apply()
            } catch (ignored: Throwable) {
                // 消せなくても、読みには使わない。
            }
        }
    }

    /**
     * 旧バージョンが残したディスクキャッシュを、プロセスごとに一度だけ消す。
     *
     * v3.2-bate14: 歌詞表示の ON / OFF に関係なく、アプリ起動時（[WidgetApp]）から
     * 必ず呼ぶ。以前は「歌詞を読むとき」だけだったため、歌詞を出さない設定の
     * 端末に古い歌詞ファイルが残り続けていた。
     */
    fun cleanLegacy(context: Context) {
        if (legacyCleaned) return
        legacyCleaned = true
        purgeLegacy(context)
    }

    /**
     * メモリに保持している歌詞。（null = まだ取りに行っていない / 失敗した）
     * 取得済みで歌詞が無い曲は、空のリストを返す（[isEmpty] で判定）。
     */
    fun cached(context: Context, title: String, artist: String): List<LyricLine>? {
        if (title.isBlank()) return null
        cleanLegacy(context)
        val k = key(title, artist)
        return if (k == inMemoryKey) inMemoryLines else null
    }

    /** いまの曲の歌詞をメモリに持っているか（空でも「取得済み」）。 */
    fun hasEntry(context: Context, title: String, artist: String): Boolean {
        if (title.isBlank()) return false
        cleanLegacy(context)
        return key(title, artist) == inMemoryKey && inMemoryLines != null
    }

    /**
     * v3.2-bate14: 歌詞 ON で、いまの曲の歌詞をまだ持っていなければ取りに行く。
     *
     * プロセスが休止・再起動すると、メモリに持っていた歌詞は消える。以前は
     * 曲が変わるまで取り直さなかったため、ウィジェットを置き直したときや
     * 端末がメモリを回収したあとに「歌詞が出ない」ままになっていた。
     * ウィジェットの onUpdate / onEnabled から呼ぶ。
     */
    fun ensure(context: Context) {
        if (!WidgetPrefs.showLyrics(context)) return
        if (lines(context) == null) maybeFetch(context)
    }

    /** 取得を始める（いまの曲の歌詞を既にメモリに持っていれば何もしない）。 */
    fun maybeFetch(context: Context, force: Boolean = false) {
        if (!WidgetPrefs.showLyrics(context)) return
        cleanLegacy(context)
        val title = NowPlaying.title
        val artist = NowPlaying.artist
        val album = NowPlaying.album
        if (title.isBlank()) return
        val k = key(title, artist)
        // v3.2: 曲が変わったら新しいセッション。それまでの「試行済み」「送った回数」
        // 「429 / 503 を受けたか」をリセットする（同じ曲に戻ってきたときも新しい
        // セッションとして扱う）。
        if (sessionKey != k) {
            sessionKey = k
            sessionAttempted = false
            sessionRequests.set(0)
            sessionRateLimited = false
        }
        // 新しい曲を「いまの曲」にする。曲が変わったら、前の曲のメモリは捨てる。
        currentKey = k
        if (inMemoryKey != null && inMemoryKey != k) {
            inMemoryKey = null
            inMemoryLines = null
            failedKey = null
            failedAt = 0L
        }
        // v3.2: 同じ曲の再生セッション中は、自動では同じ取得処理を繰り返さない。
        // 手動の「この曲の歌詞を取り直す」（force）だけは、まだ1回も試していないか
        // 1リクエストで終わっていて 429 / 503 も受けていないときに限り1回だけ許す
        // （合計は必ず1曲2リクエスト以内）。
        if (!force && sessionAttempted) return
        if (force) {
            if (hasEntry(context, title, artist)) return
            if (sessionRateLimited) return
            if (sessionAttempted && sessionRequests.get() >= LyricsSource.MAX_REQUESTS_PER_SESSION) return
        }
        // クールダウン中は、別の曲でも新しい HTTP リクエストを送らない。
        if (isCoolingDown(context)) return
        if (!force && failedKey == k && SystemClock.elapsedRealtime() - failedAt < FAIL_RETRY_MS) return
        if (!inflight.add(k)) return

        sessionAttempted = true
        lastReplyRateLimited = false
        val app = context.applicationContext
        // 曲の長さは「この曲」の値を先に控える（待っている間に曲が変わっても、
        // 検索候補はこの曲の長さに近いものを選ぶ）。
        val duration = NowPlaying.durationMs
        executor.execute {
            // 曲送りが重なったとき用: メモリに残すのは「まだいまの曲」のときだけ。
            fun stale(): Boolean = currentKey != k
            // セッションごとの上限。fetchLyrics は /api/get → 必要時のみ
            // /api/search の順に呼ぶので、ここで数えれば必ず2回以内に収まる。
            val countedFetch: (String) -> String? = { url ->
                if (sessionKey == k &&
                    sessionRequests.get() >= LyricsSource.MAX_REQUESTS_PER_SESSION
                ) {
                    null
                } else {
                    sessionRequests.incrementAndGet()
                    request(app, url)
                }
            }
            val text = try {
                fetchLyrics(
                    title = title,
                    artist = artist,
                    album = album,
                    durationMs = duration,
                    // 429 / 503 を受けたら、検索フォールバックをせずに諦める。
                    abort = { sessionRateLimited || lastReplyRateLimited || isCoolingDown(app) }
                ) { url -> countedFetch(url) }
            } catch (e: Exception) {
                null
            }
            // 429 / 503 を受けた曲は、クールダウンが明けてもこのセッションでは
            // 自動再試行しない。
            if (lastReplyRateLimited || isCoolingDown(app)) sessionRateLimited = true
            try {
                // v3.2-bate13: 日本語の曲は **かなを含む歌詞だけ** を使う。
                // 英訳・ローマ字しか無い曲は「歌詞なし」として扱う。
                val japaneseSong = LyricsSource.isJapaneseSong(title, artist)
                val usable = shouldStoreLyrics(text) && !(
                    japaneseSong && !LyricsSource.hasKana(text)
                    )
                if (!stale()) {
                    if (usable) {
                        inMemoryKey = k
                        inMemoryLines = Lrc.parse(text!!)
                        failedKey = null
                        failedAt = 0L
                    } else if (sessionRateLimited || isCoolingDown(app)) {
                        // 429 / 503 で「待ってから」と言われただけ。歌詞なしで
                        // 確定させず、メモリも上書きしない。ただし同じ曲の再生
                        // セッション中は自動で取り直さない（[sessionAttempted]）。
                        inMemoryKey = k
                        inMemoryLines = null
                    } else {
                        // 歌詞なし。同じ曲のあいだは10分だけ再試行を止める。
                        inMemoryKey = k
                        inMemoryLines = null
                        failedKey = k
                        failedAt = SystemClock.elapsedRealtime()
                    }
                }
            } finally {
                inflight.remove(k)
            }
            // v3.2: 429 / 503 のあとの自動再試行は廃止した（同じ曲の
            // 再生セッションでは最大2リクエスト）。クールダウン期限は保存し、
            // 別の曲・次の再生セッションで使う。
            // 古い曲の通信結果で、いま鳴っている曲の歌詞を上書きしない。
            if (!stale()) main.post { WidgetUpdater.updateAllAsync(app) }
        }
    }

    /**
     * v3.2-bate13: LRCLIB だけを順に試し、最初に見つかった同期歌詞を返す。
     *
     * v3.2-bate15: リクエストは **1曲あたり最大2回** に減らした。
     *   1) /api/get（曲名・アーティスト・アルバム・長さ）
     *   2) /api/get で取れなかったときだけ /api/search を **1回**
     *      （括弧書き・feat.・副題を整理した名前が作れればそれ、
     *        変わらなければ元の曲名）
     * 429 / 503 を受けたら（[abort] が true）、検索フォールバックをせずに諦める。
     *
     * [fetch] は URL を渡すと本文（失敗は null）を返す関数。テストでは
     * URL → 本文の地図を渡して、ネットワーク無しで順番を確かめられる。
     */
    internal fun fetchLyrics(
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        fetch: (String) -> String?
    ): String? = fetchLyrics(title, artist, album, durationMs, { false }, fetch)

    /** v3.2-bate15: 429 / 503 で中止するかを渡せる版（テスト・実機の両方から）。 */
    internal fun fetchLyrics(
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        /** 429 / 503 を受けたか。true なら次の検索を送らない。 */
        abort: () -> Boolean,
        fetch: (String) -> String?
    ): String? {
        if (title.isBlank()) return null
        val deadline = SystemClock.elapsedRealtime() + FETCH_BUDGET_MS
        fun outOfTime() = SystemClock.elapsedRealtime() > deadline
        fun valid(text: String?): String? =
            if (LyricsSource.hasSyncedLyrics(text)) text else null

        // v3.2-bate9: 曲名かアーティスト名が日本語なら、**本文にかなを含む
        // 候補が見つかるまで** 探し続ける。ローマ字・英訳版は
        // 「日本語のものが1つも無かったとき」だけ使う（実機の「ラブソングが
        // 歌えない」で Suwaipu sa reru … がヒットしていた問題）。
        val wantJapanese = LyricsSource.isJapaneseSong(title, artist)
        var fallback: String? = null
        /**
         * 使える歌詞なら返す。日本語を探している最中に日本語なしの候補が来たら、
         * とっておいて次へ進む（最後まで見つからなければそれを使う）。
         */
        fun accept(text: String?): String? {
            val hit = valid(text) ?: return null
            if (!wantJapanese) return hit
            // v3.2-bate11: 本文のかなで判定する。漢字だけの中国語の歌詞は、
            // 日本語の曲には使わない（次の候補を探す）。
            if (LyricsSource.hasKana(hit)) return hit
            if (LyricsSource.isChineseOnly(hit)) return null
            if (fallback == null) fallback = hit
            return null
        }

        // 1回目: /api/get（曲名・アーティスト・アルバム・長さ）。
        val getUrl = LyricsSource.lrclibGetUrl(
            title = title, artist = artist, album = album, durationMs = durationMs
        )
        if (getUrl != null && !outOfTime()) {
            accept(fetch(getUrl)?.let { LyricsSource.parseResponse(it) })?.let { return it }
            // v3.2-bate15: 429 / 503 は「待ってから」と言われている。
            // すぐ別のエンドポイントを叩かず、この曲はここで諦める。
            if (abort()) return null
        }

        // 2回目（最後）: /api/search を1回だけ。整理した名前があればそれを使う。
        if (!outOfTime() && !abort()) {
            val cleaned = LyricsSource.cleanedQuery(title, artist)
            val searchTitle = cleaned?.first ?: title
            val searchArtist = cleaned?.second ?: artist
            val searchUrl = LyricsSource.lrclibSearchUrl(title = searchTitle, artist = searchArtist)
            if (searchUrl != null) {
                accept(
                    fetch(searchUrl)?.let {
                        LyricsSource.parseSearchResponse(it, durationMs, title, artist)
                    }
                )?.let { return it }
            }
        }

        // v3.2-bate13: 日本語の曲では、かなを含む歌詞が見つからなければ
        // 英訳・ローマ字の fallback を返さない（歌詞なし扱い）。
        return if (wantJapanese) null else fallback
    }

    /** テスト用: メモリと「旧キャッシュを消したか」の印を初期状態へ戻す。 */
    internal fun resetForTest() {
        inMemoryKey = null
        inMemoryLines = null
        failedKey = null
        failedAt = 0L
        currentKey = null
        legacyCleaned = false
        resetSessionForTest()
    }

    /**
     * v3.2-bate13: 完全初期化用。メモリの歌詞と、旧バージョンが残した
     * ディスクキャッシュをすべて消す。次に歌詞を ON にしたとき、もう一度
     * 取りに行く。
     */
    fun clearCache(context: Context) {
        purgeLegacy(context)
        inMemoryKey = null
        inMemoryLines = null
        failedKey = null
        failedAt = 0L
        currentKey = null
        resetSessionForTest()
    }

    /**
     * v3.2-bate3: 取得結果を「取得済み」として保存してよいか。
     * 空・空白だけの応答は保存しない（永久キャッシュ防止）。テスト用にも公開。
     */
    internal fun shouldStoreLyrics(text: String?): Boolean = !text.isNullOrBlank()

    /**
     * 歌詞をメモリに置く（ディスクには書かない）。
     *
     * 取得処理と、プレビュー・テストの下ごしらえが使う。次に曲が変わると
     * 上書き・破棄される。歌詞が無ければ空文字で「取得済み」を表す。
     */
    fun save(context: Context, title: String, artist: String, lrc: String?) {
        cleanLegacy(context)
        val k = key(title, artist)
        inMemoryKey = k
        inMemoryLines = Lrc.parse(lrc.orEmpty())
        if (!lrc.isNullOrBlank()) {
            failedKey = null
            failedAt = 0L
        }
    }

    /**
     * v3.2-bate2: いまの曲の歌詞（パース済み）。無い／取得前は null。
     *
     * v3.2-bate13: ディスクには書かず、再生中の1曲ぶんだけをメモリに持つ。
     * 曲が変われば前の曲の歌詞は使わない。
     */
    fun lines(context: Context): List<LyricLine>? {
        val title = NowPlaying.title
        if (title.isBlank()) return null
        cleanLegacy(context)
        val k = key(title, artist = NowPlaying.artist)
        return if (k == inMemoryKey) inMemoryLines else null
    }

    /**
     * v3.2-bate2: いまの曲の歌詞で「位置 → 行」に効くオフセット（ミリ秒）。
     *
     * 「タイミング微調整」は ＋ で歌詞が遅く（後から）、− で早く出る。
     * 行を選ぶ位置を `再生位置 − オフセット` で見ることで、＋ のときに
     * 同じ行が遅れて切り替わる。
     */
    fun offsetMs(context: Context): Long = WidgetPrefs.lyricOffsetMs(context)

    private fun lyricPosition(context: Context): Long =
        (NowPlaying.positionNow() - offsetMs(context)).coerceAtLeast(0L)

    /**
     * v3.2-bate2: いま出ている行を見分けるための短いキー。
     * 曲・オフセット・行番号を含むので、行が変わった瞬間だけ反応できる。
     * 歌詞が無いときは null（何も起きない）。
     */
    fun lineKey(context: Context): String? {
        val lines = lines(context) ?: return null
        if (lines.isEmpty()) return null
        val index = Lrc.indexAt(lines, lyricPosition(context))
        return NowPlaying.title + "\u0000" + NowPlaying.artist + "\u0000" + index
    }

    /** いまの曲の表示用3行。歌詞が無ければ null。 */
    fun currentWindow(context: Context, shown: Int = 3): LyricWindow? {
        if (!WidgetPrefs.showLyrics(context)) return null
        val lines = lines(context) ?: return null
        if (lines.isEmpty()) return null
        return Lrc.window(lines, lyricPosition(context), shown)
    }

    /**
     * v3.2-bate8: いちばん最近の「前の行」。
     *
     * 歌詞の切り替えアニメで、上へ抜ける側に置く文字。いまの行より前で、
     * 空白でない最後の行を返す（無ければ空）。
     */
    fun previousLine(context: Context): String {
        val lines = lines(context) ?: return ""
        if (lines.isEmpty()) return ""
        val index = Lrc.indexAt(lines, lyricPosition(context))
        if (index <= 0) return ""
        return (index - 1 downTo 0).firstOrNull { lines[it].text.isNotBlank() }
            ?.let { lines[it].text }.orEmpty()
    }

    /** 1回ぶんの応答（v3.2-bate15: テストからも作れるよう internal）。 */
    internal data class Reply(val code: Int, val body: String?, val retryAfter: String?)

    /**
     * v3.2-bate13: LRCLIB への1リクエスト。
     *
     * - `User-Agent` はアプリ名・バージョン・プロジェクトURL（公式の作法）
     * - v3.2-bate15: `Lrclib-App-Id` は [LyricsSource.appIdHeader] が非 null の
     *   ときだけ送る（未登録なら送らない）。`Lrclib-Api-Key` は送らない。
     * - 429 / 503 は `Retry-After` の秒数（または日時）を読み、
     *   **待ち時間をクールダウンとして記録して、この場では諦める**。
     *   スレッドを寝かせない（ウィジェットの更新を止めない）。v3.2 では同じ曲の
     *   再生セッション中の自動再試行を行わない（[LyricsRepository] の
     *   `sessionAttempted` / `sessionRateLimited`）。クールダウン中は別の曲でも
     *   送らない。上限（30秒）を超える指示も切り詰めない。
     * - 例外はすべて握って null（ウィジェットを絶対に落とさない）
     *
     * @param nowMs テスト用の現在時刻（クールダウンの保存はエポックミリ秒）
     * @param sender 実際の HTTP（テストでは差し替える）
     */
    internal fun request(
        context: Context,
        url: String,
        nowMs: Long = System.currentTimeMillis(),
        sender: (String) -> Reply? = ::send
    ): String? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        // クールダウン中は、そもそも送らない（曲が変わっても遮断する）。
        if (isCoolingDown(context, nowMs)) return null
        val reply = try {
            gate.run { sender(url) }
        } catch (e: Exception) {
            null
        } ?: return null
        if (reply.code in 200..299) return reply.body
        if (!LyricsSource.isRetryable(reply.code)) return null
        // v3.2: 429 / 503 を受けたことをセッション側へ伝える（自動再試行を止める）。
        lastReplyRateLimited = true
        // 429 / 503: 指定された待ち時間（読めないときは保守的に1秒）で
        // クールダウンを開始し、この取得はいったん諦める。
        val wait = LyricsSource.retryAfterMs(reply.retryAfter, nowMs)
            ?: LyricsSource.DEFAULT_RETRY_WAIT_MS
        beginCooldown(context, wait, nowMs)
        return null
    }

    /** 1回だけ投げる（リトライ・スロットリングは [request] が受け持つ）。 */
    private fun send(url: String): Reply? {
        val connection = try {
            URL(url).openConnection() as? HttpURLConnection
        } catch (e: Exception) {
            null
        } ?: return null
        return try {
            connection.connectTimeout = 4_000
            connection.readTimeout = 5_000
            connection.requestMethod = "GET"
            connection.instanceFollowRedirects = true
            // v3.2-bate13: LRCLIB 公式の作法（アプリ名・バージョン・URL）。
            connection.setRequestProperty("User-Agent", LyricsSource.userAgent())
            // v3.2-bate15: 正式登録のアプリ ID（未設定なら送らない）。
            // `Lrclib-Api-Key` は送らない（APK・ソースに埋め込まない）。
            LyricsSource.appIdHeader()?.let { connection.setRequestProperty("Lrclib-App-Id", it) }
            connection.setRequestProperty("Accept", "application/json, text/plain, */*")
            val code = connection.responseCode
            val body = if (code in 200..299) {
                // v3.2: 応答が異常に大きくてもメモリを使い切らない（上限つき）。
                connection.inputStream.bufferedReader().use {
                    SafeInput.readLimited(it, SafeInput.MAX_LYRICS_CHARS)
                }
            } else {
                null
            }
            Reply(code, body, connection.getHeaderField("Retry-After"))
        } catch (e: Exception) {
            null
        } finally {
            try {
                connection.disconnect()
            } catch (ignored: Throwable) {
                // 切断できなくても結果は変わらない。
            }
        }
    }
}
