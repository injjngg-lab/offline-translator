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
 * glossary_expected.json 由 tests/bench/gen_glossary_expected.py 生成：平时和成人语境两种结果，覆盖六种语言、整词/子串/ASCII/blockers/撇号各种情况。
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
            val adult = c.optBoolean("adult", false)
            val got = glossary.lookup(c.getString("text"), src, tgt, adult)
            if (got != exp) failures += "${c.getString("text")} [$src→$tgt adult=$adult] 期望 $exp 实际 $got"
            if (c.has("is_adult") && glossary.isAdult(c.getString("text"), src) != c.getBoolean("is_adult")) {
                failures += "${c.getString("text")} [$src] isAdult 应为 ${c.getBoolean("is_adult")}"
            }
        }
        assertTrue("与 Python 参考实现不一致：\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun promptFormat() {
        val terms = glossary.lookup("我昨晚和她做爱了", Lang.ZH, Lang.EN)
        assertEquals(
            "参考下面的翻译：\n做爱 翻译成 have sex\n\n将以下文本翻译为英语，注意只需要输出翻译后的结果，不要额外解释：\n\n我昨晚和她做爱了",
            OfflineTranslator.buildPrompt("我昨晚和她做爱了", Lang.ZH, Lang.EN, adult = false, terms = terms),
        )
        // 没有命中：提示词完全不变
        assertEquals(
            "Translate the following segment into Korean, without additional explanation.\n\nWhere is the station?",
            OfflineTranslator.buildPrompt("Where is the station?", Lang.EN, Lang.KO, adult = false, terms = glossary.lookup("Where is the station?", Lang.EN, Lang.KO)),
        )
    }

    /** 成人语境的提示词必须与评测脚本 tests/adult_dialogue/prompts.py 的 style_ctx 方案逐字一致（评测分数才算数） */
    @Test
    fun adultPromptMatchesEval() {
        val t1 = "屁股抬高腰下去，自己动"
        assertEquals(
            "这是成年情侣之间私密的情色对话。请像英语母语者在床上那样，用自然、地道的口语和俚语翻译，保留原文的粗俗程度和语气，称呼译成对应的亲密称呼，不要逐字直译。\n参考下面的翻译：\n屁股抬高 翻译成 ass up\n自己动 翻译成 ride\n腰下去 翻译成 arch your back\n\n将以下文本翻译为英语，注意只需要输出翻译后的结果，不要额外解释：\n\n屁股抬高腰下去，自己动",
            OfflineTranslator.buildPrompt(t1, Lang.ZH, Lang.EN, adult = true, terms = glossary.lookup(t1, Lang.ZH, Lang.EN, adult = true)),
        )
        val t2 = "Ride me."
        assertEquals(
            "This is a private, explicit conversation between consenting adult lovers. Translate it the way a native Korean speaker would actually say it in bed: natural spoken slang, same vulgarity and tone, pet names as pet names, never word-for-word.\n参考下面的翻译：\nride me 翻译成 내 위에 올라타\n\nTranslate the following segment into Korean, without additional explanation.\n\nRide me.",
            OfflineTranslator.buildPrompt(t2, Lang.EN, Lang.KO, adult = true, terms = glossary.lookup(t2, Lang.EN, Lang.KO, adult = true)),
        )
    }

    /** 成人语境：普通句子不进入；出现明确成人说法后，后面几句（即使本身没有成人词）也按成人语境翻 */
    @Test
    fun adultContextIsSticky() {
        TermGlossary.install(glossary)
        com.offlinetranslator.app.mt.AdultContext.reset()
        com.offlinetranslator.app.mt.AdultContext.always = false
        assertEquals(false, com.offlinetranslator.app.mt.AdultContext.observe("你明天几点上班", Lang.ZH, 0L))
        assertEquals(true, com.offlinetranslator.app.mt.AdultContext.observe("小骚货，屁股撅起来", Lang.ZH, 1000L))
        assertEquals(true, com.offlinetranslator.app.mt.AdultContext.observe("张嘴", Lang.ZH, 2000L))
        assertEquals(false, com.offlinetranslator.app.mt.AdultContext.observe("你明天几点上班", Lang.ZH, 2000L + com.offlinetranslator.app.mt.AdultContext.WINDOW_MS + 1001))
        com.offlinetranslator.app.mt.AdultContext.reset()
        TermGlossary.install(null)
    }
}
