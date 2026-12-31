package com.offlinetranslator.app.lang

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.TextLang
import com.offlinetranslator.app.phrases.Phrasebook
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 第三批解耦（12-31）：打字猜语言的小词表、特有字母、字母范围搬进各语言模块后，结果要和搬之前一句不差。
 * 题目：常用句库每句每种语言 + 各语言快照样例句 + 混写/边界句；每句按“不给偏好 / 偏好本语言 / 偏好本语言和中文 / 偏好英语”四种问法各比一次。
 */
class TextLangEquivalenceTest {
    private fun file(rel: String) = listOf(File("src/$rel"), File("app/src/$rel")).first { it.exists() }

    private fun texts(): List<Pair<Lang, String>> {
        val out = mutableListOf<Pair<Lang, String>>()
        val cats = Phrasebook.parse(file("main/assets/phrases/phrases.json").readText())
        for (p in cats.flatMap { it.items }) for (l in Lang.entries) p.texts[l.code]?.takeIf { it.isNotBlank() }?.let { out += l to it }
        val dir = file("test/resources/lang_samples")
        for (l in Lang.entries) File(dir, "${l.code}.txt").takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() }?.forEach { out += l to it }
        val extra = listOf(
            "", "12345", "!!!", "Tôi tên Nam", "Je suis là", "Você está bem?", "no problem", "Di mana tandas", "l'hôtel", "ok",
            "我在 Hilton 酒店", "WeChat で連絡します", "رحلتي EK 307 إلى دبي", "یہ کیا ہے", "این چیست", "ห้องน้ำ ຫ້ອງ", "가 ก", "Привет hello",
            "Merhaba, nasılsın?", "Ciao, come stai?", "Kumusta po kayo?", "Saya mau pergi", "Guten Tag", "¿Dónde está?", "Ça va",
        )
        for (e in extra) out += Lang.EN to e
        return out
    }

    @Test fun sameAsBeforeDecoupling() {
        val bad = mutableListOf<String>()
        val all = texts()
        for ((l, t) in all) {
            for (pref in listOf(emptyList(), listOf(l), listOf(l, Lang.ZH), listOf(Lang.EN))) {
                val old = LegacyTextLang.guess(t, pref)
                val new = TextLang.guess(t, pref)
                if (old != new) bad += "${l.code} $pref「$t」: 原来 $old，现在 $new"
            }
        }
        assertTrue("题目太少：${all.size}", all.size > 1000)
        assertTrue("和搬迁前不同 ${bad.size} 处：\n" + bad.take(40).joinToString("\n"), bad.isEmpty())
    }
}
