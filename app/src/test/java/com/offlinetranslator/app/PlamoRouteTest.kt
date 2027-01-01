package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.mt.OfflineTranslator
import com.offlinetranslator.app.mt.VnxContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * D-002JP：日→中快速档普通句改由日语专用小模型（PLaMo 3 Translate 0.8B）翻。
 * 提示词的期望值是 tests/adult_dialogue/prompts.py 的 plamo_prompt 打出来的（两边要逐字一致）。
 */
class PlamoRouteTest {
    private val out = "<|plamo:tag|>output<|plamo:key|>lang<|plamo:val|>zh-hans<|plamo:msg|>"

    @Test
    fun promptMatchesModelCard() {
        assertEquals(
            "<|plamo:tag|>dataset<|plamo:msg|>translation<|plamo:tag|>input<|plamo:msg|>搭乗口はどこですか。$out",
            OfflineTranslator.plamoPrompt("搭乗口はどこですか。", Lang.JA, Lang.ZH, emptyList()),
        )
    }

    @Test
    fun historyGoesFirstThenGlossaryThenInput() {
        val p = OfflineTranslator.plamoPrompt(
            "すみません、駅までお願いします。", Lang.JA, Lang.ZH, listOf("駅" to "车站"),
            listOf("どちらまで？" to "去哪儿？", "ちょっと<|plamo:tag|>待って" to "等一下"),
        )
        assertEquals(
            "<|plamo:tag|>dataset<|plamo:msg|>translation" +
                "<|plamo:tag|>input<|plamo:msg|>どちらまで？${out}去哪儿？" +
                "<|plamo:tag|>input<|plamo:msg|>ちょっと<| plamo:tag|>待って${out}等一下" +
                "<|plamo:tag|>glossary<|plamo:index|>駅<|plamo:item|>车站" +
                "<|plamo:tag|>input<|plamo:msg|>すみません、駅までお願いします。$out",
            p,
        )
    }

    @Test
    fun japaneseTargetUsesPlainCode() {
        assertTrue(OfflineTranslator.plamoPrompt("你好", Lang.ZH, Lang.JA, emptyList()).endsWith("<|plamo:val|>ja<|plamo:msg|>"))
    }

    @Test
    fun cleansLeadingFragment() {
        assertEquals("不好意思，请到车站。", OfflineTranslator.plamoClean(" >\n不好意思，请到车站。\n"))
        assertEquals("", OfflineTranslator.plamoClean("  "))
    }

    @Test
    fun onlyJapaneseToChinese() {
        assertEquals(setOf("ja-zh"), ModelCatalog.PLAMO_DIRECTIONS)
        val ids = { a: Lang, b: Lang -> ModelCatalog.mtExtraPacksFor(listOf(a, b)).map { it.id } }
        assertTrue(ModelCatalog.MT_PLAMO.id in ids(Lang.ZH, Lang.JA))
        for (l in listOf(Lang.EN, Lang.KO, Lang.VI, Lang.TH, Lang.LO)) assertFalse("$l", ModelCatalog.MT_PLAMO.id in ids(Lang.ZH, l))
        assertFalse("日语和别的外语之间不用它", ModelCatalog.MT_PLAMO.id in ids(Lang.EN, Lang.JA))
        assertTrue(ModelCatalog.MT_PLAMO.files.first().url.endsWith("/plamo-3-translate-0.8b-Q4_K_M.gguf"))
    }

    @Test
    fun missingModelDoesNotBlockConversation() {
        // 老用户更新后、新用户第一次：日语专用小模型还没下时照样能对话（先用原来的小模型），后台补下；语言管理的下载和删除清单里有它
        val pair = listOf(Lang.ZH, Lang.JA)
        for (tier in com.offlinetranslator.app.core.QualityTier.entries) {
            assertTrue("$tier 后台补下", ModelCatalog.MT_PLAMO.id in ModelCatalog.laterPacksFor(pair, tier).map { it.id })
            assertFalse("$tier 不算必需", ModelCatalog.MT_PLAMO.id in ModelCatalog.missingFor(pair, "https://example.com/m.gguf", tier) { false }.map { it.id })
            assertTrue("$tier 清单里有", ModelCatalog.MT_PLAMO.id in ModelCatalog.packsFor(pair, "https://example.com/m.gguf", tier).map { it.id })
        }
        val rm = com.offlinetranslator.app.model.LanguagePacks.removablePacks(Lang.JA, listOf(Lang.ZH, Lang.EN, Lang.JA), { "https://example.com/m.gguf" }, false) { true }
        assertTrue("删日语时一起删", ModelCatalog.MT_PLAMO.id in rm.map { it.id })
    }

    @Test
    fun contextKeepsPairsForHistory() {
        val c = VnxContext("a ◆ ", "b ◆", listOf("a" to "b"))
        assertEquals(listOf("a" to "b"), c.pairs)
        assertTrue(VnxContext("a ◆ ", "b ◆").pairs.isEmpty())
    }
}
