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
 */
object CrashStore {

    private const val TAG = "CrashStore"
    private const val DIR = "crash"
    private const val FILE_CRASH = "last-crash.txt"
    private const val FILE_SEEN = "seen"
    private const val VERSION_PREFIX = "APP_VERSION="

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

    /** エラー文を保存する（前回の「見た」印は消す）。保存できたら true。 */
    fun save(context: Context, version: String, text: String): Boolean = try {
        val dir = dirOf(context)
        if (!dir.isDirectory) dir.mkdirs()
        crashFile(context).writeText(VERSION_PREFIX + version + "\n" + text)
        seenFile(context).delete()
        true
    } catch (t: Throwable) {
        Log.e(TAG, "could not write the crash file", t)
        false
    }

    /** 保存されているエラー文（全文）。無ければ null。 */
    fun read(context: Context): String? = try {
        val file = crashFile(context)
        if (file.isFile) file.readText() else null
    } catch (t: Throwable) {
        Log.e(TAG, "could not read the crash file", t)
        null
    }

    /**
     * まだ画面に出していない、いまのバージョンのクラッシュがあるか。
     * 別バージョンのものは「無い」とみなす。
     */
    fun hasPending(context: Context, version: String): Boolean {
        val text = read(context) ?: return false
        if (versionOf(text) != version) return false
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
}
