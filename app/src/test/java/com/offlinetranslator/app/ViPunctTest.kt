package com.offlinetranslator.app

import com.offlinetranslator.app.asr.ViPunct
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 越南语补标点（D-001VN）：切词、音节哈希、4 个特征、按模型给的类别拼回句子，必须和 tests/punct/cuncapu.py 逐条一致。
 * vi_punct_expected.json 由 tests/punct/gen_vi_punct_expected.py 用真模型生成（每个词的标点类别、大小写类别记在里面，这里不跑模型）。
 */
class ViPunctTest {
    private val exp = JSONObject(javaClass.classLoader!!.getResource("vi_punct_expected.json")!!.readText())

    @Test
    fun tokensAndComposeMatchPython() {
        val cases = exp.getJSONArray("cases")
        val bad = mutableListOf<String>()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val text = c.getString("text")
            val toks = ViPunct.tokens(text.lowercase())
            val want = c.getJSONArray("tokens").let { a -> List(a.length()) { a.getString(it) } }
            if (toks != want) { bad += "切词 $text"; continue }
            if (toks.isEmpty()) continue
            fun ints(k: String) = c.getJSONArray(k).let { a -> IntArray(a.length()) { a.getInt(it) } }
            val got = ViPunct.compose(toks, ints("punct"), ints("case"))
            if (got != c.getString("out")) bad += "$text 期望 ${c.getString("out")} 实际 $got"
        }
        assertTrue("共 ${cases.length()} 句，不一致 ${bad.size} 句：\n" + bad.take(20).joinToString("\n"), bad.isEmpty())
        assertTrue("样本不能太少", cases.length() >= 100)
    }

    @Test
    fun hashMatchesBlake2b() {
        val hs = exp.getJSONArray("hash")
        for (i in 0 until hs.length()) {
            val h = hs.getJSONObject(i)
            assertEquals(h.getString("s").take(20), h.getString("h"), java.lang.Long.toUnsignedString(ViPunct.blake2b8(h.getString("s").toByteArray())))
        }
        // 表里没有的音节：表大小 + 1 + 哈希对桶数取余；表里有的直接用表里的编号
        val n = exp.getInt("syll_size")
        val buckets = exp.getInt("buckets")
        val table = HashMap<String, Int>().apply { for (k in 1..n) put("#$k", k) }
        table["anh"] = 7
        assertEquals(7, ViPunct.syllId("anh", table, buckets))
        val id = ViPunct.syllId("xyzzy", table, buckets)
        assertTrue(id > table.size && id <= table.size + buckets)
    }

    @Test
    fun featsMatchPython() {
        val fs = exp.getJSONArray("feats")
        for (i in 0 until fs.length()) {
            val f = fs.getJSONObject(i)
            val want = f.getJSONArray("f").let { a -> List(a.length()) { a.getInt(it) } }
            assertEquals(f.getString("t"), want, ViPunct.feats(f.getString("t")).map { it.toInt() })
        }
    }

    @Test
    fun keyExamples() {
        // 问号、句号后面首字母大写；人名大写（类别 1）；不改字
        assertEquals("Anh ơi, tối nay ăn gì? Em đói.", ViPunct.compose(
            listOf("anh", "ơi", "tối", "nay", "ăn", "gì", "em", "đói"), intArrayOf(0, 1, 0, 0, 0, 4, 0, 2), IntArray(8)))
        assertEquals("Chị Hoa lại kẹt", ViPunct.compose(listOf("chị", "hoa", "lại", "kẹt"), IntArray(4), intArrayOf(0, 1, 0, 0)))
        assertEquals(listOf("alo", "lễ", "tân"), ViPunct.tokens("\"alo\" (lễ tân) ..."))
    }
}
