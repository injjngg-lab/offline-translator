package com.offlinetranslator.app

import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.mt.ContextScorer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 看上下文的打分小模型的纯逻辑部分（D-009）：读 ft-meta.json、校准、只带最后 2 句上文、出错时不影响入口 */
class ContextScorerTest {
    private val meta = """
        {"model": "intimacy-ft-q8_0.gguf",
         "head": {"w": [0.5, -1.25, 2.0], "b": 0.125},
         "langs": {"zh": {"q2": 1.0, "q4": 3.0, "off": 0.4},
                   "en": {"q2": -2.0, "q4": 2.0, "off": 0.25}}}
    """.trimIndent()

    private fun scorer(raw: ContextScorer.RawScorer) = ContextScorer(raw, ContextScorer.parseMeta(meta).langs)

    @Test
    fun parseMeta() {
        val m = ContextScorer.parseMeta(meta)
        assertEquals("intimacy-ft-q8_0.gguf", m.modelFile)
        assertArrayEquals(floatArrayOf(0.5f, -1.25f, 2.0f), m.w, 0f)
        assertEquals(0.125f, m.b, 0f)
        assertEquals(setOf("zh", "en"), m.langs.keys)
        assertEquals(ContextScorer.LangCal(1.0, 3.0, 0.4), m.langs["zh"])
        assertEquals(0.25, m.langs["en"]!!.off, 0.0)
    }

    @Test
    fun bundledMetaMatchesCatalog() {
        // App 里带的 ft-meta.json：能读、文件名和模型包一致、线性头维度 = e5-small 输出维度
        val f = listOf(File("src/main/assets/intimacy/ft-meta.json"), File("app/src/main/assets/intimacy/ft-meta.json")).first { it.exists() }
        val m = ContextScorer.parseMeta(f.readText())
        assertEquals(ModelCatalog.INTIMACY_FT.files.single().fileName, m.modelFile)
        assertEquals(384, m.w.size)
        for ((lang, cal) in m.langs) assertTrue("$lang 的 q4 要大于 q2", cal.q4 > cal.q2)
    }

    @Test
    fun calibration() {
        // c = (原始分 − q2) / (q4 − q2)
        val s = scorer { _, _ -> 2.0f }
        assertEquals(0.5, s.score("这句", "zh", emptyList())!!, 1e-9)
        assertEquals(1.0, s.score("x", "en", emptyList())!!, 1e-9)
        assertEquals(0.0, scorer { _, _ -> 1.0f }.score("这句", "zh", emptyList())!!, 1e-9)
        assertEquals(-0.5, scorer { _, _ -> 0.0f }.score("这句", "zh", emptyList())!!, 1e-9)
        assertEquals(0.4, s.off("zh")!!, 0.0)
        assertTrue(s.enabled("zh"))
    }

    @Test
    fun onlyLastTwoContextTurns() {
        var seenText = ""
        var seen: List<String> = listOf("没调用")
        val s = scorer { t, c -> seenText = t; seen = c; 1f }
        s.score("这句", "zh", listOf("一", "二", "三", "四"))
        assertEquals("这句", seenText)
        assertEquals(listOf("三", "四"), seen)
        s.score("这句", "zh", listOf("只有一句"))
        assertEquals(listOf("只有一句"), seen)
        s.score("这句", "zh", emptyList())
        assertEquals(emptyList<String>(), seen)
        assertEquals(2, ContextScorer.CTX_TURNS)
    }

    @Test
    fun otherScriptGivesNull() {
        // D-009：老挝语还用泰语识别模型（出泰文），老挝的校准不能套在泰文上；和 intimacy_ft.py 的 script_ok 一致
        assertTrue(ContextScorer.scriptOk("ຂ້ອຍຄິດຮອດເຈົ້າ", "lo"))
        assertFalse("泰文当老挝语", ContextScorer.scriptOk("ฉันคิดถึงเธอ", "lo"))
        assertTrue(ContextScorer.scriptOk("ฉันคิดถึงเธอ", "th"))
        assertTrue("中文夹一个英文词", ContextScorer.scriptOk("我们去 KTV 唱歌吧", "zh"))
        assertFalse("没有字母", ContextScorer.scriptOk("123 ？！", "zh"))
        assertTrue(ContextScorer.scriptOk("Right there, don't stop.", "en"))
        assertTrue("没登记文字的语言不拦", ContextScorer.scriptOk("नमस्ते", "hi"))
        val s = ContextScorer({ _, _ -> 2.0f }, mapOf("lo" to ContextScorer.LangCal(1.0, 3.0, 0.3)))
        assertNull("识别结果是泰文：不用老挝的分", s.score("ฉันคิดถึงเธอ", "lo", emptyList()))
        assertEquals(0.5, s.score("ຂ້ອຍຄິດຮອດເຈົ້າ", "lo", emptyList())!!, 1e-9)
    }

    @Test
    fun errorsGiveNull() {
        assertNull("原始分 NaN（C++ 出错）", scorer { _, _ -> Float.NaN }.score("这句", "zh", emptyList()))
        assertNull("原始分抛异常", scorer { _, _ -> throw IllegalStateException("坏了") }.score("这句", "zh", emptyList()))
        assertNull("原生库出错", scorer { _, _ -> throw UnsatisfiedLinkError("没有库") }.score("这句", "zh", emptyList()))
    }

    @Test
    fun unconnectedLanguageGivesNullWithoutScoring() {
        var called = false
        val s = scorer { _, _ -> called = true; 5f }
        assertNull(s.score("x", "ja", emptyList()))
        assertNull(s.off("ja"))
        assertFalse(s.enabled("ja"))
        assertFalse("没接的语言不该跑模型（省时间）", called)
        // langs 为空（占位的 ft-meta.json）= 哪种语言都不起作用
        val empty = ContextScorer({ _, _ -> 5f }, emptyMap())
        for (l in listOf("zh", "en", "ja", "th", "vi", "lo")) assertNull(empty.score("x", l, emptyList()))
    }

    @Test
    fun installAndCurrent() {
        val before = ContextScorer.current
        try {
            val s = scorer { _, _ -> 1f }
            ContextScorer.install(s)
            assertTrue(ContextScorer.current === s)
            ContextScorer.install(null)
            assertNull(ContextScorer.current)
        } finally {
            ContextScorer.install(before)
        }
    }
}
