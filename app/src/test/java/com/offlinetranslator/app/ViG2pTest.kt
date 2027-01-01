package com.offlinetranslator.app

import com.offlinetranslator.app.tts.ViG2p
import com.offlinetranslator.app.tts.VietTinyVoice
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.regex.Pattern

/**
 * 越南语朗读 VietTiny 的“文字 → 读音符号”（D-002R）：和电脑对照版 tests/bench/vi_g2p.py（直接加载模型仓库原版）逐句一致。
 * 期望值由 `python3 tests/bench/vi_g2p.py <模型仓库目录> --expected` 生成：10 句整机测试也核对的 + 32 句各种写法 + 固定 200 句。
 * 词典 src/test/resources/vi_lexicon.txt.gz 和手机上下载的是同一份（只给单元测试用，不进安装包）；
 * 按字母猜生词读音的小模型单元测试里跑不了，用期望值里记下的结果代替。
 */
class ViG2pTest {
    private val expected by lazy { JSONObject(File("src/test/resources/vi_g2p_expected.json").readText()) }
    private val g by lazy {
        val learned = expected.getJSONObject("learned")
        File("src/test/resources/vi_lexicon.txt.gz").inputStream().use { ViG2p(it) { w -> if (learned.has(w)) learned.getString(w) else null } }
    }

    @Test fun sentencesMatchOriginal() {
        val rows = expected.getJSONArray("sentences")
        assertTrue(rows.length() >= 240)
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val text = r.getString("text")
            assertEquals(text, r.getString("out"), g.normalize(text) + " ## " + g.phonemes(text).joinToString(" | "))
        }
    }

    @Test fun numbersInWords() {
        assertEquals("không", ViG2p.integer("0"))
        assertEquals("mười lăm", ViG2p.integer("15"))
        assertEquals("hai mươi mốt", ViG2p.integer("21"))
        assertEquals("một trăm lẻ năm", ViG2p.integer("105"))
        assertEquals("hai nghìn không trăm hai mươi sáu", ViG2p.integer("2026"))
        assertEquals("một triệu hai trăm năm mươi nghìn", ViG2p.number("1.250.000"))
        assertEquals("ba chấm một bốn", ViG2p.number("3.14"))
        assertEquals("không phẩy năm", ViG2p.number("0,5"))
        assertEquals("không chín một hai", ViG2p.number("0912"))
        assertEquals("one hundred twenty three", ViG2p.enInteger("123"))
        assertEquals("twenty first", ViG2p.enOrdinal("21"))
        assertEquals("nineteen ninety eight", ViG2p.enYear("1998"))
        assertEquals("two thousand five", ViG2p.enYear("2005"))
    }

    /** 原版正则按 JavaScript 的含义写；转完不能再有手机和电脑含义不同的 \b \w \d \s */
    @Test fun regexConvertedForAndroid() {
        val r = ViG2p.convert("""\b[\w.+-]+@[\d\s]\/(?=\d)""")
        assertTrue(listOf("\\b", "\\w", "\\d", "\\s").none { it in r })
        Pattern.compile(r)
        assertTrue(Pattern.compile(ViG2p.convert("""\bngày\s+\d{1,2}\b""")).matcher("ngày\u00A012").find())
        assertTrue(Pattern.compile(ViG2p.convert("""[;:()[\]{}]""")).matcher("[").matches())
    }

    @Test fun lettersModelOutputDecoded() {
        // 3 类：空、a、b；五步里依次最高的是 a a 空 b a → "aba"
        val steps = floatArrayOf(0f, 9f, 1f, 0f, 9f, 1f, 9f, 0f, 1f, 0f, 1f, 9f, 0f, 9f, 1f)
        assertEquals("aba", ViG2p.decodeLetters(steps, 5, 3, "ab"))
        assertEquals("dang", ViG2p.plainLetters("đặng"))
    }

    @Test fun shortSentencesJoinedIntoPassages() {
        val a = "a".repeat(200)
        // 200 + 1 + 1 ≤ 330 并进去；再加 200 就超了，另起一段
        assertEquals(listOf("$a b", a), VietTinyVoice.passages(listOf(a, "b", a)))
        assertEquals(listOf("x y z"), VietTinyVoice.passages(listOf("x", "y", "z")))
    }
}
