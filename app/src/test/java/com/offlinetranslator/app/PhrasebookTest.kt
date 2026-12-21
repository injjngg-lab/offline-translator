package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.TextLang
import com.offlinetranslator.app.phrases.Phrasebook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** F3 常用句内容完整：每句九种语言都有、文字确实是那种语言的字母、不重复 */
class PhrasebookTest {
    private val cats by lazy {
        val f = listOf(File("src/main/assets/phrases/phrases.json"), File("app/src/main/assets/phrases/phrases.json")).first { it.exists() }
        Phrasebook.parse(f.readText())
    }

    @Test fun everyPhraseHasAllNineLanguages() {
        assertTrue("至少 9 个场景", cats.size >= 9)
        val all = cats.flatMap { it.items }
        assertTrue("至少 130 句", all.size >= 130)
        for (p in all) for (l in Lang.entries) {
            assertTrue("${p.id} 缺 ${l.code}", p.texts[l.code].orEmpty().isNotBlank())
        }
        assertEquals("id 不重复", all.size, all.map { it.id }.toSet().size)
        for (c in cats) assertEquals("${c.name} 里中文原句不重复", c.items.size, c.items.map { it.texts["zh"] }.toSet().size)
    }

    @Test fun scriptMatchesLanguage() {
        // 有独立字母的语言：每句都要被认成那种语言（防止老挝语混进泰文字母、印地语写成拉丁字母等）
        val strict = listOf(Lang.ZH, Lang.JA, Lang.KO, Lang.TH, Lang.LO, Lang.HI, Lang.AR)
        val bad = mutableListOf<String>()
        for (p in cats.flatMap { it.items }) for (l in strict) {
            val g = TextLang.guess(p.text(l), listOf(l))
            // 日语纯汉字短句会被认成中文，算合格
            if (g != l && !(l == Lang.JA && g == Lang.ZH)) bad += "${p.id}/${l.code}: ${p.text(l)} → $g"
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun searchAnyLanguage() {
        assertTrue(Phrasebook.search(cats, "洗手间").isNotEmpty())
        assertTrue(Phrasebook.search(cats, "MENU").isNotEmpty())
        assertTrue(Phrasebook.search(cats, "  ").isEmpty())
    }
}
