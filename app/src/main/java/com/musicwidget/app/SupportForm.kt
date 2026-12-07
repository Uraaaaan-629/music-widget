package com.musicwidget.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import java.io.UnsupportedEncodingException
import java.net.URLEncoder

/**
 * v3.1.4: 設定の「バグ報告・お問い合わせ」。Google フォームをブラウザで開く。
 *
 * フォームには、答えてもらう欄とは別に「環境」の欄（`entry.955151478`）があり、
 * `v3.1.4 / samsung SM-S901B / Android 14` の形で開いた時点で埋めておく。
 * 端末の情報はこのアプリが組み立てて URL に載せるだけで、フォームを開くのは
 * 本人がボタンを押したとき。送信するかどうか（と本文）はフォーム側で決められる。
 *
 *  - 送るのはアプリのバージョン・端末の製造元と型番・Android の版だけ。
 *  - 曲名・設定・通知の中身などは入れない。
 */
object SupportForm {

    /** フォーム本体。`usp=pp_url` は「URL のパラメータで事前入力する」の指定。 */
    const val FORM_URL =
        "https://docs.google.com/forms/d/e/1FAIpQLSdtTevh3ZQK3loVg1bBM6EMDW9ldraga1OeDzlydY57enFkIw/viewform"

    /** フォームの「環境」欄の ID。 */
    const val ENTRY_ID = "entry.955151478"

    /**
     * 事前入力する値（`v3.1.4 / samsung SM-S901B / Android 14`）。
     *
     * 見た目は半角スペース区切り。端末名が空のときは、その区切りを残さない。
     */
    internal fun environment(versionName: String, manufacturer: String, model: String, release: String): String {
        val device = listOf(manufacturer.trim(), model.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        val head = "v" + versionName.trim()
        val tail = "Android " + release.trim().ifEmpty { "?" }
        return if (device.isEmpty()) "$head / $tail" else "$head / $device / $tail"
    }

    /** いまの端末の値。 */
    fun environment(): String = environment(
        BuildConfig.VERSION_NAME,
        Build.MANUFACTURER ?: "",
        Build.MODEL ?: "",
        Build.VERSION.RELEASE ?: ""
    )

    /**
     * 開く URL。値を URL エンコードして `entry.955151478` に付ける。
     *
     * 空白は `+` ではなく `%20` にする（フォーム側でも確実に空白として読まれる）。
     */
    fun url(value: String = environment()): String =
        "$FORM_URL?usp=pp_url&$ENTRY_ID=" + encode(value)

    internal fun encode(value: String): String = try {
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    } catch (e: UnsupportedEncodingException) {
        // UTF-8 が無い環境は現実にはないが、落とさずに済ませる。
        value
    }

    /**
     * ブラウザでフォームを開く。開けなければトーストで知らせるだけで、
     * アプリの動作は止めない。
     */
    fun open(context: Context) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url()))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opened = try {
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            false
        }
        if (!opened) {
            Toast.makeText(context, R.string.inquiry_open_failed, Toast.LENGTH_SHORT).show()
        }
    }
}
