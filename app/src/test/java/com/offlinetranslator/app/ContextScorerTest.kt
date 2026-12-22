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
        // D-010：越南语用越南语专用模型（e5-base，768 维）+ veto 0.2、扣分 0.55、统一写法；英泰老挝中仍用默认那份、没有 veto；日语不接
        val vi = m.langs.getValue("vi")
        assertEquals("javi", vi.model)
        val javi = m.models.getValue("javi")
        assertEquals(ModelCatalog.INTIMACY_FT_JAVI.files.single().fileName, javi.file)
        assertEquals(768, javi.w.size)
        assertEquals(0.2, vi.veto!!, 0.0)
        assertEquals(0.55, vi.off, 0.0)
        assertTrue("越南语识别结果没有标点：打分前统一写法", vi.norm)
        // D-013 第 6 项：中文、泰语用识别听错容错版（asr1，同为 e5-small、384 维）；英语、老挝语仍用默认那份；都没有 veto、不统一写法
        // D-021：老挝语也换 asr1（贴近小声听乱的识别结果在默认那份上打分偏高，普通误判 2/346→0）
        assertEquals("en", ContextScorer.DEFAULT_MODEL, m.langs.getValue("en").model)
        for (l in listOf("zh", "th", "lo")) assertEquals(l, "asr1", m.langs.getValue(l).model)
        val asr1 = m.models.getValue("asr1")
        assertEquals(ModelCatalog.INTIMACY_FT_ASR.files.single().fileName, asr1.file)
        assertEquals(384, asr1.w.size)
        assertEquals(0.55, m.langs.getValue("zh").off, 0.0)
        for (l in listOf("en", "th", "lo", "zh")) {
            assertNull(l, m.langs.getValue(l).veto)
            assertFalse(l, m.langs.getValue(l).norm)
        }
        assertFalse("日语没过线，不接", "ja" in m.langs)
        assertEquals(setOf(ContextScorer.DEFAULT_MODEL, "javi", "asr1"), m.usedModels)
    }

    private val meta2 = """
        {"model": "intimacy-ft-q8_0.gguf",
         "head": {"w": [0.5, -1.25, 2.0], "b": 0.125},
         "models": {"javi": {"file": "intimacy-ft-javi-q8_0.gguf", "head": {"w": [1.0, 2.0, 3.0, 4.0], "b": -0.5}}},
         "langs": {"zh": {"q2": 1.0, "q4": 3.0, "off": 0.4},
                   "vi": {"model": "javi", "q2": -2.0, "q4": 2.0, "off": 0.35, "veto": 0.2}}}
    """.trimIndent()

    @Test
    fun parseMetaWithModelsAndVeto() {
        val m = ContextScorer.parseMeta(meta2)
        assertEquals("intimacy-ft-q8_0.gguf", m.modelFile)
        assertEquals(setOf(ContextScorer.DEFAULT_MODEL, "javi"), m.models.keys)
        val j = m.models.getValue("javi")
        assertEquals("intimacy-ft-javi-q8_0.gguf", j.file)
        assertArrayEquals(floatArrayOf(1f, 2f, 3f, 4f), j.w, 0f)
        assertEquals(-0.5f, j.b, 0f)
        assertEquals(ContextScorer.LangCal(-2.0, 2.0, 0.35, "javi", 0.2), m.langs["vi"])
        assertEquals(ContextScorer.LangCal(1.0, 3.0, 0.4, ContextScorer.DEFAULT_MODEL, null), m.langs["zh"])
        // 用了没登记的模型：读的时候就报错（不能悄悄当成没接）
        val bad = meta2.replace("\"model\": \"javi\", \"q2\"", "\"model\": \"nope\", \"q2\"")
        assertTrue(runCatching { ContextScorer.parseMeta(bad) }.isFailure)
    }

    @Test
    fun picksModelByLanguage() {
        // 越南语走 javi 那份、中文走默认那份；每个模型各算各的
        val calls = ArrayList<String>()
        val m = ContextScorer.parseMeta(meta2)
        val s = ContextScorer(mapOf(
            ContextScorer.DEFAULT_MODEL to ContextScorer.RawScorer { _, _ -> calls += "默认"; 2.0f },
            "javi" to ContextScorer.RawScorer { _, _ -> calls += "javi"; 1.0f },
        ), m.langs)
        assertEquals(0.5, s.score("这句", "zh", emptyList())!!, 1e-9)
        assertEquals(0.75, s.score("anh muốn em", "vi", emptyList())!!, 1e-9)
        assertEquals(listOf("默认", "javi"), calls)
        assertEquals(0.2, s.veto("vi")!!, 0.0)
        assertNull("中文没设 veto", s.veto("zh"))
        assertEquals(0.35, s.off("vi")!!, 0.0)
    }

    @Test
    fun normalizeMatchesPython() {
        // 和 tests/bench/intimacy_ft.normalize 的输出逐字相同（期望值由 Python 算出）
        val cases = listOf(
            "Thiệt hông? Em mới mua hôm qua đó." to "Thiệt hông em mới mua hôm qua đó.",
            "thiệt hông em mới mua hôm qua đó" to "Thiệt hông em mới mua hôm qua đó.",
            "  Anh… “yêu” em — nhiều!!  " to "Anh yêu em nhiều.",
            "Đ\u00a0ẸP\tquá\n(thật)" to "Đ ẹp quá thật.",
            "don't STOP, baby..." to "Don t stop baby.",
            "¿Qué? ¡Sí!" to "Qué sí.",
            "「好き」、だよ。" to "好き だよ.",
            "???" to "",
            "A-B_c 50% #1 @x \$5 1+1=2" to "A b c 50 1 x \$5 1+1=2.",
            "ßtraße" to "SStraße.",
            "đi đâu" to "Đi đâu.",
        )
        for ((x, want) in cases) assertEquals(x, want, ContextScorer.normalize(x))
    }

    @Test
    fun normLanguageScoresNormalizedText() {
        // norm=true 的语言（越南语：识别结果没有标点）：这句和上文都统一写法再打分；没设的语言原样
        val seen = ArrayList<Pair<String, List<String>>>()
        val langs = mapOf(
            "vi" to ContextScorer.LangCal(-2.0, 2.0, 0.35, ContextScorer.DEFAULT_MODEL, 0.2, norm = true),
            "en" to ContextScorer.LangCal(-2.0, 2.0, 0.4),
        )
        val s = ContextScorer({ t, c -> seen += t to c; 0f }, langs)
        s.score("Thiệt hông? Em mới mua hôm qua đó.", "vi", listOf("Bữa nay em mặc đầm đỏ dễ thương quá trời."))
        s.score("Right there, don't stop.", "en", listOf("How's that?"))
        assertEquals("Thiệt hông em mới mua hôm qua đó." to listOf("Bữa nay em mặc đầm đỏ dễ thương quá trời."), seen[0])
        assertEquals("Right there, don't stop." to listOf("How's that?"), seen[1])
        val m = ContextScorer.parseMeta(meta2.replace("\"veto\": 0.2}", "\"veto\": 0.2, \"norm\": true}"))
        assertTrue(m.langs.getValue("vi").norm)
        assertFalse(m.langs.getValue("zh").norm)
    }

    @Test
    fun languageWhoseModelIsMissingIsOff() {
        // 越南语专用模型没下载（只装上了默认那份）：越南语当没接，入口照旧只用字面打分；中文不受影响
        var called = false
        val m = ContextScorer.parseMeta(meta2)
        val s = ContextScorer(ContextScorer.RawScorer { _, _ -> called = true; 2.0f }, m.langs)
        assertFalse(s.enabled("vi"))
        assertNull(s.score("anh muốn em", "vi", emptyList()))
        assertNull(s.off("vi"))
        assertNull(s.veto("vi"))
        assertFalse("没装上的模型不该被别的模型顶替", called)
        assertTrue(s.enabled("zh"))
        assertEquals(0.5, s.score("这句", "zh", emptyList())!!, 1e-9)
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
    fun memoSameTextAndContextRunsOnce() {
        // D-018：同一句 + 同一份上文只跑一次模型，分数逐位一样；上文、句子、模型不同都重算；出错（NaN）不缓存
        var n = 0
        val s = scorer { t, c -> n++; (t.length + 10 * c.size).toFloat() }
        val a = s.score("这句", "zh", listOf("一", "二"))
        val b = s.score("这句", "zh", listOf("零", "一", "二"))  // 只带最后 2 句：上文其实一样
        assertEquals(1, n)
        assertEquals(a!!, b!!, 0.0)
        s.score("这句", "zh", listOf("二"))
        s.score("另一句", "zh", listOf("一", "二"))
        assertEquals(3, n)
        assertEquals(3, s.calls)
        s.clearMemo()
        assertEquals(a, s.score("这句", "zh", listOf("一", "二"))!!, 0.0)
        assertEquals(4, n)
        var m = 0
        val bad = scorer { _, _ -> m++; Float.NaN }
        assertNull(bad.score("x", "en", emptyList()))
        assertNull(bad.score("x", "en", emptyList()))
        assertEquals(2, m)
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
