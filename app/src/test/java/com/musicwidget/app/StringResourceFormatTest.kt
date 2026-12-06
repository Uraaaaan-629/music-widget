package com.musicwidget.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.IllegalFormatException
import java.util.Locale
import java.util.UnknownFormatConversionException
import javax.xml.parsers.DocumentBuilderFactory

/**
 * v2.1-beta3.0.2: stringRes が引数なしのときにも書式つきの getString を呼んでいたため、
 * "%" を含む文字列（bg_hint など）で
 * UnknownFormatConversionException: Conversion = 'で' で即クラッシュした件の再発防止。
 *
 *  - 引数なしで読むときは、書式を一切かけずに文字列をそのまま返すこと
 *  - 引数ありで読む文字列は、宣言している書式（%1$s / %1$d%% など）が壊れていないこと
 * を strings.xml 全体に対して確かめる。Android の Resources は使わず、
 * getString(id, args) と同じ String.format 相当をテスト側で再現している。
 */
class StringResourceFormatTest {

    private data class Res(val name: String, val text: String, val declaredUnformatted: Boolean)

    /** "%1\$s" / "%1\$d" のような位置指定つき書式だけを拾う（裸の "%" は拾わない）。 */
    private val positional = Regex("""%(\d+)\$[-#+ 0,(<]*\d*(?:\.\d+)?([a-zA-Z])""")

    private val strings: List<Res> by lazy { loadStrings() }

    // ---------------------------------------------------------------- 本題 --

    @Test
    fun barePercentHintIsReadVerbatimWithoutFormatting() {
        val hint = strings.single { it.name == "bg_hint" }

        // これまでの壊れ方そのもの: 書式つきで読むと UnknownFormatConversionException で落ちる。
        assertThrows(UnknownFormatConversionException::class.java) {
            String.format(Locale.ROOT, hint.text)
        }
        // 引数つきで読む前提の書式（%1$s など）は持っていない。
        assertFalse(positional.containsMatchIn(hint.text))
        assertTrue(hint.text.contains('%'))

        // 引数なしで読むときは、書式つきの読み取りを一度も呼ばない。
        var formattedCalled = false
        val value = resolveStringRes(
            id = R.string.bg_hint,
            args = emptyArray(),
            raw = { hint.text },
            formatted = { _, _ ->
                formattedCalled = true
                error("引数が無いのに書式つきで読もうとした")
            }
        )

        assertEquals(hint.text, value)
        assertFalse(formattedCalled)
    }

    @Test
    fun argumentsPathIsUsedOnlyWhenArgumentsExist() {
        val value = resolveStringRes(
            id = 42,
            args = arrayOf<Any>("x"),
            raw = { error("引数があるのに書式なしで読もうとした") },
            formatted = { id, args -> "id=$id args=${args.joinToString()}" }
        )
        assertEquals("id=42 args=x", value)
    }

    @Test
    fun everyStringIsReadableWithoutArguments() {
        // 引数なしで読む = 文字列そのまま。ここで書式が走ったら % 入りの文字列は落ちる。
        for (res in strings) {
            val value = resolveStringRes(
                id = 0,
                args = emptyArray(),
                raw = { res.text },
                formatted = { _, _ ->
                    error("${res.name}: 引数なしなのに書式つきの読み取りが呼ばれた")
                }
            )
            assertEquals(res.name, res.text, value)
        }
    }

    // ------------------------------------------------------- 書式の総点検 --

    @Test
    fun formatStringsFormatCleanlyWithTheirArguments() {
        var checked = 0
        for (res in strings) {
            if (!positional.containsMatchIn(res.text)) continue
            checked++

            val formatted = try {
                String.format(Locale.ROOT, res.text, *dummyArgs(res.text))
            } catch (e: IllegalFormatException) {
                throw AssertionError(
                    "${res.name}: 書式が壊れている（${e.javaClass.simpleName}: ${e.message}）: ${res.text}",
                    e
                )
            }

            assertFalse(
                "${res.name}: 置き換えられていない書式が残っている: $formatted",
                positional.containsMatchIn(formatted)
            )
        }
        assertTrue("引数つきの文字列がほとんど無いのはおかしい（$checked 件）", checked >= 5)
    }

    @Test
    fun stringsDeclaredUnformattedHaveNoPositionalSpecifiers() {
        for (res in strings) {
            if (!res.declaredUnformatted) continue
            assertFalse(
                "${res.name}: formatted=\"false\" なのに引数つきの書式を持っている: ${res.text}",
                positional.containsMatchIn(res.text)
            )
        }
    }

    @Test
    fun barePercentStringsAreNeverMeantToBeFormatted() {
        // 引数なしで書式をかけても「変換子が不正」にならない文字列（= % が正しく書かれている）。
        // 裸の % を持つ文字列だけが UnknownFormatConversionException になる。
        val bare = strings.filter {
            try {
                String.format(Locale.ROOT, it.text)
                false
            } catch (_: UnknownFormatConversionException) {
                true
            } catch (_: IllegalFormatException) {
                false // 引数不足などはここでは対象外
            }
        }
        assertTrue("bg_hint が裸の % として検出されていない", bare.any { it.name == "bg_hint" })
        for (res in bare) {
            assertFalse(
                "${res.name}: 裸の % と引数つき書式が混ざっている: ${res.text}",
                positional.containsMatchIn(res.text)
            )
        }
    }

    // ------------------------------------------------------------- 道具箱 --

    /** 書式指定子の種類に合うダミー引数（型違いの例外を出さないため）。 */
    private fun dummyArgs(text: String): Array<Any> {
        val byIndex = mutableMapOf<Int, Char>()
        for (m in positional.findAll(text)) {
            byIndex[m.groupValues[1].toInt()] = m.groupValues[2][0]
        }
        val size = (byIndex.keys.maxOrNull() ?: 0)
        return Array(size) { i ->
            when (byIndex[i + 1]) {
                's', 'S' -> "x" as Any
                'd', 'o', 'x', 'X', 'h', 'H' -> 1 as Any
                'f', 'e', 'E', 'g', 'G', 'a', 'A' -> 1.0 as Any
                'c', 'C' -> 'a' as Any
                'b', 'B' -> true as Any
                else -> "x" as Any
            }
        }
    }

    private fun loadStrings(): List<Res> {
        val file = stringsXml()
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val out = mutableListOf<Res>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            out += Res(
                name = el.getAttribute("name"),
                text = el.textContent,
                declaredUnformatted = el.getAttribute("formatted") == "false"
            )
        }
        assertTrue("strings.xml を読めていない", out.size > 100)
        return out
    }

    private fun stringsXml(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            for (candidate in listOf(
                File(dir, "src/main/res/values/strings.xml"),
                File(dir, "app/src/main/res/values/strings.xml")
            )) {
                if (candidate.isFile) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("strings.xml が見つからない（user.dir=${File("").absolutePath}）")
    }
}
