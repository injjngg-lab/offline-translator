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
        // 12-22 用户“常用句子太少了”；12-31 用户“常用语场景和内容根本不够，要全，餐馆，交通，问路，机场登机，飞机上，寒暄之类的放前面”
        // “几十句也不够，按照使用频率排序，要地道，别忘了亲密场景”：31 个场景 2700 句左右
        val ids = cats.map { it.id }
        assertEquals("常用场景放最前面", listOf("greet", "food", "taxi", "transit", "direction", "airport", "plane", "arrival"), ids.take(8))
        for (need in listOf("hotel", "shop", "pay", "smalltalk", "sights", "cafe", "market", "delivery", "car", "medical", "pharmacy",
            "help", "police", "phone", "money", "beauty", "work", "rent", "date", "bar", "flirt", "intimate", "aftercare")) {
            assertTrue("缺场景 $need", need in ids)
        }
        val all = cats.flatMap { it.items }
        assertTrue("至少 2500 句（现在 ${all.size}）", all.size >= 2500)
        for (c in cats) assertTrue("${c.name} 至少 40 句（现在 ${c.items.size}）", c.items.size >= 40)
        for (c in cats.take(8)) assertTrue("${c.name} 是最常用场景，至少 80 句（现在 ${c.items.size}）", c.items.size >= 80)
        // 同一句话可以出现在几个场景（餐馆、购物、咖啡店都会问“可以刷卡吗”），但同一场景内不重复（上面已查）
    }

    @Test fun phraseIdsStableForFavorites() {
        // 收藏按编号记：旧版 555 句的编号（场景-序号）都还在，扩充、重排、挪场景都不丢收藏
        val ids = cats.flatMap { it.items }.map { it.id }.toSet()
        val old = mapOf("greet" to 30, "smalltalk" to 28, "direction" to 30, "taxi" to 25, "transit" to 25, "airport" to 30, "sights" to 25,
            "food" to 36, "hotel" to 31, "shop" to 31, "money" to 21, "phone" to 21, "medical" to 37, "help" to 26, "police" to 22,
            "beauty" to 22, "work" to 25, "date" to 30, "bar" to 25, "intimate" to 35)
        val missing = old.flatMap { (c, n) -> (0 until n).map { "$c-$it" } }.filterNot { it in ids }
        assertTrue("旧编号丢了：$missing", missing.isEmpty())
        // 没有 _id 的旧格式仍按“场景-序号”
        val legacy = Phrasebook.parse("""{"categories":[{"id":"x","name":"x","items":[{"zh":"你好","en":"Hi"}]}]}""")
        assertEquals("x-0", legacy[0].items[0].id)
        assertTrue("_id 不算一种语言", "_id" !in cats[0].items[0].texts)
    }

    @Test fun intimateScenesOnlyInIntimateMode() {
        // 非亲密模式下不能出现成人内容（12-21 用户：“非亲密模式下…普通句子不要进入成人向”）
        val adult = cats.filter { it.adult }.map { it.id }.toSet()
        assertEquals(setOf("flirt", "intimate", "aftercare"), adult)
        val off = Phrasebook.visible(cats, intimate = false)
        assertTrue(off.none { it.adult })
        assertEquals(cats.size - 3, off.size)
        assertTrue("关着时搜不到亲密句", Phrasebook.search(off, "戴套").isEmpty())
        assertTrue("开着能搜到", Phrasebook.search(Phrasebook.visible(cats, intimate = true), "戴套").isNotEmpty())
    }

    @Test fun femaleSpeakerVersions() {
        // 设置里“我的性别”选女时用女性说话人版本；没有女性版的句子男女同一句
        val all = cats.flatMap { it.items }
        val hello = all.first { it.id == "greet-0" }
        assertEquals("สวัสดีครับ", hello.text(Lang.TH))
        assertTrue("泰语女性版用 ค่ะ：${hello.text(Lang.TH, female = true)}", hello.text(Lang.TH, female = true).endsWith("ค่ะ"))
        val thFemale = all.count { it.texts["th@f"] != null }
        assertTrue("泰语礼貌句大多要有女性版（现在 $thFemale）", thFemale >= 2000)
        assertTrue("女性版里不该还有 ครับ", all.none { it.texts["th@f"].orEmpty().contains("ครับ") })
        // 约会：女性用户夸对方用对男性的说法
        val pretty = all.first { it.id == "date-0" }
        assertTrue(pretty.text(Lang.ES).contains("guapa") && pretty.text(Lang.ES, female = true).contains("guapo"))
        // 没有女性版时退回同一句
        val noVar = all.first { it.texts["ko@f"] == null }
        assertEquals(noVar.text(Lang.KO), noVar.text(Lang.KO, female = true))
        // 女性版只能是已知语言 + @f
        val codes = Lang.entries.map { it.code }.toSet()
        for (p in all) for (k in p.texts.keys) if (k.endsWith("@f")) assertTrue("${p.id} 多余的键 $k", k.removeSuffix("@f") in codes)
    }

    @Test fun sceneNamesInEveryLanguage() {
        for (c in cats) for (l in Lang.entries) {
            assertTrue("${c.id} 缺 ${l.code} 场景名", c.label(l).isNotBlank() && (l == Lang.ZH || c.names[l.code] != null))
        }
        assertEquals("寒暄问候", cats[0].label(Lang.ZH))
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
