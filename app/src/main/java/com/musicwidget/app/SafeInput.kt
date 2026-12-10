package com.musicwidget.app

import java.io.Reader
import java.net.URL

/**
 * v3.2: 外部から来たデータを、アプリを壊さない大きさ・形に整えるための小さな道具。
 *
 * 過剰な暗号化や独自の認証を足すためではなく、
 *  - 通信の応答が異常に大きいときにメモリを使い切らない（サイズ上限）
 *  - 外部URLを無条件に開かない（https と決めたホストだけ）
 *  - 画面に出す文字列を暴走させない（長さ上限）
 * の3点だけを受け持つ。
 */
internal object SafeInput {

    /** LRCLIB の応答の上限（文字数）。歌詞1曲ぶんには十分な余裕がある。 */
    const val MAX_LYRICS_CHARS = 512 * 1024

    /** GitHub Releases の応答の上限（文字数）。 */
    const val MAX_RELEASE_CHARS = 256 * 1024

    /** リリースノートとして画面・通知に載せる最大文字数。 */
    const val MAX_RELEASE_BODY_CHARS = 64 * 1024

    /** 診断情報として画面に出す最大文字数。 */
    const val MAX_CRASH_CHARS = 64 * 1024

    /** 読みすぎずに本文を読む（上限を超えた分は捨てる）。 */
    fun readLimited(reader: Reader, maxChars: Int): String {
        val buffer = CharArray(8 * 1024)
        val out = StringBuilder(minOf(maxChars, 8 * 1024))
        var total = 0
        while (true) {
            val read = try {
                reader.read(buffer)
            } catch (t: Throwable) {
                break
            }
            if (read <= 0) break
            val room = maxChars - total
            if (room <= 0) break
            val take = minOf(read, room)
            out.append(buffer, 0, take)
            total += take
        }
        return out.toString()
    }

    /**
     * 外部ブラウザで開いてよいURLか。
     *
     *  - `https` だけ（平文の `http` は開かない）
     *  - ホストは [allowedHosts] のいずれか（サブドメインは許可しない）
     *
     * 許可しなかったときは null を返す。呼び出し側は決め打ちのURLへ落とす。
     */
    fun safeHttpsUrl(raw: String?, allowedHosts: Set<String>): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        return try {
            val url = URL(text)
            if (!url.protocol.equals("https", ignoreCase = true)) return null
            val host = url.host?.lowercase() ?: return null
            if (host !in allowedHosts) return null
            if (url.userInfo != null) return null
            text
        } catch (t: Throwable) {
            null
        }
    }
}
