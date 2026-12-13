package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.OfflineTranslator
import com.offlinetranslator.app.mt.TermGlossary
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 术语表匹配必须与评测脚本 tests/bench/adult_lexicon.py 的 glossary() 完全一致（那边实测过效果）。
 * glossary_expected.json 由 Python 参考实现生成：107 句，覆盖六种语言、整词/子串/ASCII/blockers 各种情况。
 */
class TermGlossaryTest {
    private val glossary by lazy {
        TermGlossary.parse(File("src/main/assets/lexicon/adult_lexicon.json").readText())
    }

    @Test
    fun matchesPythonReference() {
        val cases = JSONArray(javaClass.classLoader!!.getResource("glossary_expected.json")!!.readText())
        val failures = mutableListOf<String>()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val src = Lang.fromCode(c.getString("src"))!!
            val tgt = Lang.fromCode(c.getString("tgt"))!!
            val exp = c.getJSONArray("terms").let { a -> (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } } }
            val got = glossary.lookup(c.getString("text"), src, tgt)
            if (got != exp) failures += "${c.getString("text")} [$src→$tgt] 期望 $exp 实际 $got"
        }
        assertTrue("与 Python 参考实现不一致：\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun promptFormat() {
        val terms = glossary.lookup("我昨晚和她做爱了", Lang.ZH, Lang.EN)
        assertEquals(
            "参考下面的翻译：\n做爱 翻译成 have sex\n\n将以下文本翻译为英语，注意只需要输出翻译后的结果，不要额外解释：\n\n我昨晚和她做爱了",
            OfflineTranslator.buildPrompt("我昨晚和她做爱了", Lang.ZH, Lang.EN, terms),
        )
        // 没有命中：提示词完全不变
        assertEquals(
            "Translate the following segment into Korean, without additional explanation.\n\nWhere is the station?",
            OfflineTranslator.buildPrompt("Where is the station?", Lang.EN, Lang.KO, glossary.lookup("Where is the station?", Lang.EN, Lang.KO)),
        )
    }
}
