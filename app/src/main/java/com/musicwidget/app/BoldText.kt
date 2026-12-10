package com.musicwidget.app

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/**
 * v3.2: 更新ダイアログ・リリースノートの `**太字**` だけを、安全に太字表示にする。
 *
 * - HTML・WebView・スクリプトは一切使わない。`**` で囲んだ範囲を
 *   [SpanStyle]（太字）にするだけの、単純な文字列処理。
 * - 入れ子は扱わない（最初の `**` から次の `**` まで）。
 * - 閉じていない `**`・空の `****` は、そのままの文字として表示する。
 * - 入力は [MAX_INPUT_CHARS] で切る（外部のリリースノートが異常に長くても固まらない）。
 */
object BoldText {

    /** 太字として解釈する入力の上限（文字数）。 */
    const val MAX_INPUT_CHARS = 20_000

    /**
     * `**...**` を太字にした [AnnotatedString]。プレーンな文字列はそのまま返す。
     */
    fun annotated(raw: String?): AnnotatedString {
        if (raw.isNullOrEmpty()) return AnnotatedString("")
        val text = if (raw.length > MAX_INPUT_CHARS) raw.take(MAX_INPUT_CHARS) else raw
        return buildAnnotatedString {
            var index = 0
            while (index < text.length) {
                val open = text.indexOf("**", index)
                if (open < 0) {
                    append(text.substring(index))
                    return@buildAnnotatedString
                }
                val close = text.indexOf("**", open + 2)
                if (close < 0) {
                    // 閉じていない ** は、記号のまま表示する。
                    append(text.substring(index))
                    return@buildAnnotatedString
                }
                // 太字の前の通常文字。
                if (open > index) append(text.substring(index, open))
                val bold = text.substring(open + 2, close)
                if (bold.isEmpty()) {
                    // `****` は空の太字にせず、そのままの記号として残す。
                    append("****")
                } else {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(bold) }
                }
                index = close + 2
            }
        }
    }

    /**
     * 太字の範囲（開始・終了の文字位置）。テストと、必要な画面での確認用。
     * `[start, end)` の範囲が太字になる。
     */
    fun boldRanges(raw: String?): List<IntRange> {
        if (raw.isNullOrEmpty()) return emptyList()
        val text = if (raw.length > MAX_INPUT_CHARS) raw.take(MAX_INPUT_CHARS) else raw
        val ranges = ArrayList<IntRange>()
        var index = 0
        var outIndex = 0
        while (index < text.length) {
            val open = text.indexOf("**", index)
            if (open < 0) break
            val close = text.indexOf("**", open + 2)
            if (close < 0) break
            val before = if (open > index) open - index else 0
            outIndex += before
            val bold = text.substring(open + 2, close)
            if (bold.isEmpty()) {
                outIndex += 4
            } else {
                ranges += outIndex until (outIndex + bold.length)
                outIndex += bold.length
            }
            index = close + 2
        }
        return ranges
    }
}
