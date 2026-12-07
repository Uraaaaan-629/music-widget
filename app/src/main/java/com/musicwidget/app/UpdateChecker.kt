package com.musicwidget.app

import android.os.Build
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * v3.1.2: 見つかった新しい版。
 *
 * @param tagName リリースのタグ（例: `v3.1.3`）
 * @param versionName タグから `v` を外した版番号（例: `3.1.3`）
 * @param body リリースノート（Markdown のまま）
 * @param htmlUrl リリースページ（「GitHub を開く」で開く先）
 */
data class UpdateInfo(
    val tagName: String,
    val versionName: String,
    val body: String,
    val htmlUrl: String
)

/**
 * 1回の確認の結果。
 *
 * [info] が入るのは「いまより新しい版があった」ときだけ。
 * [failed] は「通信できなかった・リポジトリを読めなかった」ことを表す
 * （新しい版が無いこととは区別する。画面の文言を変えるため）。
 */
data class UpdateCheckResult(val info: UpdateInfo?, val failed: Boolean) {
    companion object {
        val UP_TO_DATE = UpdateCheckResult(null, false)
        val FAILED = UpdateCheckResult(null, true)
    }
}

/**
 * v3.1.2: 最新版チェック。
 *
 * GitHub Releases の `releases/latest` を裏のスレッドから1回だけ読み、
 * `tag_name`（例: `v3.1.3`）をいまの `versionName`（例: `3.1.2`）と
 * 数値で比べて、新しいときだけ [UpdateInfo] を返す。
 *
 *  - 端末から出るのは「最新版はどれか」を聞く GET だけ。曲名・設定などは
 *    一切送らない（送るものがない）。
 *  - connect / read のタイムアウトは 4 秒。圏外・機内モード・GitHub の
 *    障害・レート制限・非公開リポジトリ（404）は、すべて静かに
 *    「確認できなかった」として握りつぶす（アプリの起動や表示は止めない）。
 *  - 通信はアプリ起動時に一度と、右上のチップから手動で確認したときだけ。
 */
object UpdateChecker {

    /**
     * v3.1.3: GitHub のユーザー名が変わった（旧: `-629` 付きの名前）ので、
     * 問い合わせ先も新しいオーナー名 `Uraaaaan` に合わせる（旧URLは
     * リダイレクトされるが、リダイレクトに頼らず直接の宛先にしておく）。
     */
    const val REPO = "Uraaaaan/music-widget"
    const val API_URL = "https://api.github.com/repos/$REPO/releases/latest"
    const val USER_AGENT = "MusicWidget-Android"

    private const val TIMEOUT_MS = 4_000
    private const val TAG = "UpdateChecker"

    /** いまの版より新しいリリースがあるか調べる。通信はここだけで行う。 */
    fun check(currentVersion: String = BuildConfig.VERSION_NAME): UpdateCheckResult {
        val json = try {
            fetch(API_URL)
        } catch (t: Throwable) {
            Log.i(TAG, "latest release unavailable: ${t.javaClass.simpleName}")
            return UpdateCheckResult.FAILED
        } ?: return UpdateCheckResult.FAILED

        val info = try {
            parse(json, currentVersion)
        } catch (t: Throwable) {
            Log.i(TAG, "latest release unreadable: ${t.javaClass.simpleName}")
            null
        } ?: return UpdateCheckResult.UP_TO_DATE
        return UpdateCheckResult(info, false)
    }

    /** 200 のときだけ本文を返す。404（非公開・リリースなし）などは null。 */
    private fun fetch(url: String): String? {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        return try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                Log.i(TAG, "latest release HTTP ${connection.responseCode}")
                null
            } else {
                connection.inputStream.bufferedReader().use { it.readText() }
            }
        } finally {
            connection.disconnect()
        }
    }

    /**
     * `releases/latest` の JSON を読む。新しい版のときだけ [UpdateInfo]。
     *
     * `draft` / `prerelease` は対象外（`latest` には普通に出ないが、
     * JSON をそのまま渡されたときの保険）。`html_url` が空でも
     * リリース一覧の URL に落として、ボタンが無反応にならないようにする。
     */
    internal fun parse(
        json: String,
        currentVersion: String,
        deviceSdk: Int = Build.VERSION.SDK_INT
    ): UpdateInfo? {
        val root = JSONObject(json)
        if (root.optBoolean("draft", false) || root.optBoolean("prerelease", false)) return null

        val tag = root.optString("tag_name").trim()
        if (tag.isEmpty()) return null
        val version = tag.removePrefix("v").removePrefix("V").trim()
        if (version.isEmpty() || !isNewer(version, currentVersion)) return null

        val body = root.optString("body").trim()
        // v3.1.4: [min_sdk: N] は「この版が動く最低の Android」。端末がそれより
        // 古ければ、この版は非対応として **何もしない**（通知・赤ドット・強制ロックの
        // どれも出さない）。新しい版があること自体を知らせない。
        if (!supportedOn(minSdk(body), deviceSdk)) return null

        val html = root.optString("html_url").trim()
        return UpdateInfo(
            tagName = tag,
            versionName = version,
            body = body,
            htmlUrl = html.ifEmpty { "https://github.com/$REPO/releases" }
        )
    }

    // ------------------------------------------- v3.1.4 リリース本文の指定 --

    /**
     * リリースノートに書ける強制アップデートの指定（v3.1.4）。
     *
     *  - `[min: 3.1.5]` … この版より古いアプリは強制アップデート。
     *    「この版からは 3.1.5 以上が必要」という下限として読む。
     *  - `[必須]` … 新しい版がある限り強制アップデート。
     *  - `[min_sdk: 33]` … Android 13（API 33）未満の端末はこの版の対象外。
     *
     * どれも本文のどこに書いてもよい（行の途中でも拾う）。
     */
    internal val MIN_VERSION_TAG = Regex("""\[\s*min\s*:\s*v?([0-9][0-9A-Za-z.\-]*)\s*]""")
    internal val MIN_SDK_TAG = Regex("""\[\s*min_sdk\s*:\s*(\d+)\s*]""")
    internal val MANDATORY_TAG = Regex("""\[\s*必須\s*]""")

    /** `[min: 3.1.5]` の `3.1.5`。指定が無ければ null。 */
    internal fun minVersion(body: String): String? =
        MIN_VERSION_TAG.find(body)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }

    /** `[min_sdk: 33]` の `33`。指定が無ければ null。 */
    internal fun minSdk(body: String): Int? =
        MIN_SDK_TAG.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()

    /** `[必須]` が書かれているか。 */
    internal fun isMandatory(body: String): Boolean = MANDATORY_TAG.containsMatchIn(body)

    /**
     * この版が動く最低の Android（API レベル）。
     *
     * 指定が無い・読めないときは「すべての端末で動く」とみなす（null）。
     * 端末が対応していない版は、更新の知らせそのものを出さない。
     */
    internal fun supportedOn(minSdk: Int?, deviceSdk: Int = Build.VERSION.SDK_INT): Boolean =
        minSdk == null || deviceSdk >= minSdk

    /**
     * いまの版から、このリリースへ強制的に上げる必要があるか。
     *
     *  - `[必須]` があれば true。
     *  - `[min: X.Y.Z]` は「X.Y.Z 未満なら強制」。いまの版が X.Y.Z より
     *    古いときだけ true（`3.1.10` > `3.1.9` のような数値比較）。
     */
    internal fun forceRequired(body: String, currentVersion: String): Boolean {
        if (isMandatory(body)) return true
        val min = minVersion(body) ?: return false
        return isNewer(min, currentVersion)
    }

    /**
     * v3.1.4: 本文から `[min: ...]` `[必須]` `[min_sdk: ...]` を取り除いた文面。
     *
     * 通知やダイアログに出す要約に、制御用の記号がそのまま見えてしまわない
     * ようにする。取り除いたあと空になった行は [summary] が落とす。
     */
    internal fun withoutControlTags(body: String): String = body
        .replace(MIN_SDK_TAG, "")
        .replace(MIN_VERSION_TAG, "")
        .replace(MANDATORY_TAG, "")
        // 記号を抜いた跡の「二重の空白」と行末の空白を整える（行数は変えない）。
        .lineSequence()
        .joinToString("\n") { line -> line.replace(Regex("[ \\t]{2,}"), " ").trim() }

    /**
     * セマンティックバージョンの数値比較（`v` は外す）。
     *
     * `3.1.10` > `3.1.9`、`3.2` > `3.1.2`、`3.1.2` = `3.1.2`。
     * 足りない桁は 0 として比べる（`3.2` と `3.2.0` は同じ）。
     */
    internal fun isNewer(remote: String, current: String): Boolean {
        val a = versionParts(remote)
        if (a.isEmpty()) return false
        val b = versionParts(current)
        val size = maxOf(a.size, b.size)
        for (index in 0 until size) {
            val x = a.getOrElse(index) { 0 }
            val y = b.getOrElse(index) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** `v3.1.2` → `[3, 1, 2]`。数字だけを取り出して桁ごとに比べる。 */
    internal fun versionParts(version: String): List<Int> {
        val text = version.trim().removePrefix("v").removePrefix("V")
        return Regex("\\d+").findAll(text).mapNotNull { it.value.toIntOrNull() }.toList()
    }

    /**
     * ダイアログに出すリリースノートの概要。
     *
     * Markdown の見出し記号・強調・コード記号を落とし、表の行は省いて
     * 1行1項目の読みやすいテキストにする。長すぎるときは [maxChars] で切る
     * （全文は「GitHub を開く」で読める）。
     */
    internal fun summary(body: String, maxChars: Int = 900): String {
        val lines = withoutControlTags(body).lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filterNot { it.startsWith("|") }
            .map { line ->
                line.replace(Regex("^#+\\s*"), "")
                    .replace(Regex("^[-*+]\\s+"), "・")
                    .replace("**", "")
                    .replace("__", "")
                    .replace("`", "")
            }
            .toList()
        val text = lines.joinToString("\n")
        return if (text.length <= maxChars) text else text.take(maxChars).trimEnd() + "…"
    }
}
