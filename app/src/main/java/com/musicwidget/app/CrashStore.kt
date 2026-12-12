package com.musicwidget.app

import android.content.Context
import android.util.Log
import java.io.File

/**
 * v2.1-beta3.0.1: 落ちたときのエラー文を端末に残しておく入れもの。
 *
 * `Thread.setDefaultUncaughtExceptionHandler` から呼ばれるので、**絶対に例外を
 * 外へ出さない**（ここで投げるとエラー表示そのものが消える）。ファイルは
 * files/crash/ の下に置き、次の起動でまだ見ていなければ [CrashActivity] が
 * 自動で開く。
 *
 * 1行目に `APP_VERSION=` でバージョンを書いておき、**別のバージョンの古い
 * クラッシュは出さない**（直したあとに前のエラーが毎回出ると紛らわしいため）。
 *
 * v3.2.1（最終レビュー）: 保存・読み込みの大きさに上限を設けた。例外メッセージが
 * 極端に長い・ファイルが壊れている場合でも、メモリを使い切らず、1行目の
 * バージョン行は切らない。
 */
object CrashStore {

    private const val TAG = "CrashStore"
    private const val DIR = "crash"
    private const val FILE_CRASH = "last-crash.txt"
    private const val FILE_SEEN = "seen"
    private const val VERSION_PREFIX = "APP_VERSION="

    /**
     * 保存するファイルの上限（64KB）。例外のスタックトレースは数KB〜十数KBなので、
     * 通常のクラッシュは全部残り、暴走したメッセージだけが切られる。
     */
    internal const val MAX_SAVE_BYTES = 64 * 1024

    /** 読み込みの上限（文字数）。[MAX_SAVE_BYTES] と同程度にしておく。 */
    internal const val MAX_READ_CHARS = 64 * 1024

    /** バージョン行を読むときの上限（文字数。バージョン名は数文字〜十数文字）。 */
    internal const val MAX_VERSION_CHARS = 256

    /** 切ったときに付ける印。 */
    private const val CUT_MARK = "\n…（長いため省略）"

    /**
     * v3.2-bate14: 診断情報を残しておく期間（30日）。
     *
     * 古いエラーは、いまの版を直すのに役立たないうえ、端末に残し続ける理由も
     * ない。起動時にこれを過ぎたファイルは自動で消す（[prune]）。
     */
    internal const val KEEP_MS = 30L * 24L * 60L * 60L * 1000L

    private fun dirOf(context: Context) = File(context.filesDir, DIR)
    private fun crashFile(context: Context) = File(dirOf(context), FILE_CRASH)
    private fun seenFile(context: Context) = File(dirOf(context), FILE_SEEN)

    /**
     * エラー文を保存する（前回の「見た」印は消す）。保存できたら true。
     *
     * v3.2.1: 全体を [MAX_SAVE_BYTES] に収める。1行目のバージョン行は必ず残し、
     * 本文だけを切る（切った印を末尾に付ける）。
     */
    fun save(context: Context, version: String, text: String): Boolean = try {
        val dir = dirOf(context)
        if (!dir.isDirectory) dir.mkdirs()
        val header = VERSION_PREFIX + version.take(200) + "\n"
        val headerBytes = header.toByteArray(Charsets.UTF_8).size
        val body = clipToBytes(text, (MAX_SAVE_BYTES - headerBytes).coerceAtLeast(0))
        crashFile(context).writeText(header + body)
        seenFile(context).delete()
        true
    } catch (t: Throwable) {
        Log.e(TAG, "could not write the crash file", t)
        false
    }

    /**
     * 保存されているエラー文（上限 [maxChars] 文字まで）。無ければ null。
     *
     * ファイル全体を無条件に読まない（壊れた・巨大なファイルでもメモリを
     * 使い切らない）。先頭から読むので、1行目のバージョン行は必ず入る。
     */
    fun read(context: Context, maxChars: Int = MAX_READ_CHARS): String? = try {
        val file = crashFile(context)
        if (!file.isFile) {
            null
        } else {
            file.bufferedReader(Charsets.UTF_8).use { reader ->
                when (val result = SafeInput.read(reader, maxChars)) {
                    is SafeInput.ReadResult.Ok -> result.text
                    // 読み込みに失敗したら「無い」と同じ扱い（画面は案内文を出す）。
                    is SafeInput.ReadResult.Failed -> null
                }
            }
        }
    } catch (t: Throwable) {
        Log.e(TAG, "could not read the crash file", t)
        null
    }

    /**
     * まだ画面に出していない、いまのバージョンのクラッシュがあるか。
     * 別バージョンのものは「無い」とみなす。
     *
     * v3.2.1: バージョン行だけを読む（設定画面の確認で巨大なファイルを
     * 読み込まない）。
     */
    fun hasPending(context: Context, version: String): Boolean {
        val fileVersion = readVersion(context) ?: return false
        if (fileVersion != version) return false
        return try {
            !seenFile(context).exists()
        } catch (t: Throwable) {
            false
        }
    }

    /** 画面に出した印。これで次の起動はふつうにアプリが開く。 */
    fun markSeen(context: Context) {
        try {
            val dir = dirOf(context)
            if (!dir.isDirectory) dir.mkdirs()
            seenFile(context).writeText("1")
        } catch (t: Throwable) {
            Log.e(TAG, "could not mark the crash as seen", t)
        }
    }

    /**
     * v3.2-bate14: 保存した診断情報（`last-crash.txt`）を消す。
     *
     * エラー画面の「診断情報を削除」から呼ぶ。利用者が内容を確認・コピーしたあと、
     * 端末に残したくないときに自分で消せるようにするため（端末の設定からアプリの
     * 保存データを消さなくてもよい）。ファイルが無ければ true（消えている）。
     */
    fun delete(context: Context): Boolean = try {
        val file = crashFile(context)
        val removed = !file.exists() || file.delete()
        // 「見た」印も一緒に消す（次回の起動で古い画面を出さない）。
        try {
            seenFile(context).delete()
        } catch (ignored: Throwable) {
            // 印が残っていても、本体が無ければ画面は出ない。
        }
        // v3.2-bate14: 中身が空になった crash/ フォルダも消す
        // （端末に空のフォルダだけ残さない）。
        try {
            val dir = dirOf(context)
            if (dir.isDirectory && (dir.listFiles()?.isEmpty() != false)) dir.delete()
        } catch (ignored: Throwable) {
            // 消せなくても、診断情報そのものは消えている。
        }
        removed
    } catch (t: Throwable) {
        Log.e(TAG, "could not delete the crash file", t)
        false
    }

    /**
     * v3.2-bate14: [KEEP_MS]（30日）より古い診断情報を自動で消す。
     *
     * アプリの起動時（[WidgetApp.onCreate]）に呼ぶ。消したら true。
     * 保存時刻はファイルの更新時刻（書いた時刻）で見る。
     */
    fun prune(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean = try {
        val file = crashFile(context)
        if (!file.isFile) {
            false
        } else if (nowMs - file.lastModified() > KEEP_MS) {
            delete(context)
        } else {
            false
        }
    } catch (t: Throwable) {
        Log.e(TAG, "could not prune the crash file", t)
        false
    }

    /** 画面に出す本文（1行目のバージョン行を落としたもの）。 */
    fun body(text: String): String {
        val index = text.indexOf('\n')
        if (index < 0) return text
        val first = text.substring(0, index)
        return if (first.startsWith(VERSION_PREFIX)) text.substring(index + 1) else text
    }

    private fun versionOf(text: String): String? {
        val first = text.substringBefore('\n')
        return if (first.startsWith(VERSION_PREFIX)) first.removePrefix(VERSION_PREFIX).trim() else null
    }

    /**
     * 1行目（バージョン行）だけを読む。最大 [MAX_VERSION_CHARS] 文字で止める。
     */
    private fun readVersion(context: Context): String? = try {
        val file = crashFile(context)
        if (!file.isFile) {
            null
        } else {
            file.bufferedReader(Charsets.UTF_8).use { reader ->
                val line = StringBuilder()
                while (line.length < MAX_VERSION_CHARS) {
                    val code = reader.read()
                    if (code < 0 || code == '\n'.code) break
                    line.append(code.toChar())
                }
                versionOf(line.toString())
            }
        }
    } catch (t: Throwable) {
        Log.e(TAG, "could not read the crash version", t)
        null
    }

    /**
     * UTF-8 で [maxBytes] バイトに収まる範囲へ切る（文字の途中では切らない）。
     * 切ったときは [CUT_MARK] を付ける。上限が小さすぎるときは空。
     */
    private fun clipToBytes(text: String, maxBytes: Int): String {
        if (maxBytes <= 0) return ""
        if (text.length <= maxBytes && text.toByteArray(Charsets.UTF_8).size <= maxBytes) {
            return text
        }
        val markBytes = CUT_MARK.toByteArray(Charsets.UTF_8).size
        if (maxBytes <= markBytes + 8) return ""
        val budget = maxBytes - markBytes
        val out = StringBuilder()
        var bytes = 0
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val piece = String(Character.toChars(codePoint))
            val pieceBytes = piece.toByteArray(Charsets.UTF_8).size
            if (bytes + pieceBytes > budget) break
            out.append(piece)
            bytes += pieceBytes
            index += Character.charCount(codePoint)
        }
        return out.toString() + CUT_MARK
    }
}
