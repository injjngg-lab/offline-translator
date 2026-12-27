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
        val strict = listOf(Lang.ZH, Lang.JA, Lang.KO, Lang.TH, Lang.LO, Lang.HI, Lang.AR, Lang.RU)
        val bad = mutableListOf<String>()
        for (p in cats.flatMap { it.items }) for (l in strict) {
            val g = TextLang.guess(p.text(l), listOf(l))
            // 日语纯汉字短句会被认成中文，算合格
            if (g != l && !(l == Lang.JA && g == Lang.ZH)) bad += "${p.id}/${l.code}: ${p.text(l)} → $g"
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun enoughScenesAndPhrases() {
        // 12-22 用户“常用句子太少了”：扩到 20 个场景 500+ 句，交通/住宿/餐厅/购物/医疗/问路/社交/约会/亲密都要有
        val ids = cats.map { it.id }.toSet()
        for (need in listOf("greet", "smalltalk", "direction", "taxi", "transit", "airport", "sights", "food", "hotel", "shop",
            "money", "phone", "medical", "help", "police", "beauty", "work", "date", "bar", "intimate")) {
            assertTrue("缺场景 $need", need in ids)
        }
        val all = cats.flatMap { it.items }
        assertTrue("至少 500 句（现在 ${all.size}）", all.size >= 500)
        for (c in cats) assertTrue("${c.name} 至少 15 句", c.items.size >= 15)
        val zh = all.map { it.texts["zh"].orEmpty().replace(Regex("[\\p{P}\\s]"), "") }
        // 餐厅和购物都要问“可以刷卡吗”，两边都留
        val dup = zh.groupBy { it }.filterValues { it.size > 1 }.keys - setOf("可以刷卡吗")
        assertTrue("跨场景中文原句重复：$dup", dup.isEmpty())
    }

    @Test fun customPhrasesRoundTrip() {
        val a = com.offlinetranslator.app.phrases.Phrase("my-1", mapOf("zh" to "我住在希尔顿酒店", "th" to "ผมพักที่โรงแรมฮิลตันครับ"))
        val b = com.offlinetranslator.app.phrases.Phrase("my-2", mapOf("en" to "I'm allergic to peanuts"))
        val back = Phrasebook.decodeCustom(Phrasebook.encodeCustom(listOf(a, b)))
        assertEquals(listOf(a, b), back)
        // 我的语言不是中文时，没有中文也能显示原句
        assertEquals("I'm allergic to peanuts", back[1].text(Lang.ZH))
        assertTrue(back[0].has(Lang.TH) && !back[0].has(Lang.EN))
        // 坏数据不让常用句打不开
        assertTrue(Phrasebook.decodeCustom("not json").isEmpty())
        assertTrue(Phrasebook.decodeCustom(null).isEmpty())
    }

    @Test fun searchAnyLanguage() {
        assertTrue(Phrasebook.search(cats, "洗手间").isNotEmpty())
        assertTrue(Phrasebook.search(cats, "MENU").isNotEmpty())
        assertTrue(Phrasebook.search(cats, "  ").isEmpty())
    }
}
