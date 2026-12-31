package com.offlinetranslator.app

import com.offlinetranslator.app.core.Romanize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 译文下面附读音（12-31）：查表和规则，常用句读音要对 */
class RomanizeTest {
    @Test
    fun pinyinToneMarks() {
        assertEquals("nǐ", Romanize.toneMark("ni3"))
        assertEquals("hǎo", Romanize.toneMark("hao3"))
        assertEquals("lǜ", Romanize.toneMark("lv4"))
        assertEquals("guō", Romanize.toneMark("guo1"))
        assertEquals("liú", Romanize.toneMark("liu2"))
        assertEquals("de", Romanize.toneMark("de5"))
    }

    @Test
    fun chineseWithInjectedTable() {
        Romanize.usePinyin(mapOf('你' to "ni3", '好' to "hao3"))
        assertEquals("nǐ hǎo!", Romanize.of("你好！", "zh"))
    }

    @Test
    fun korean() {
        assertEquals("annyeonghaseyo.", Romanize.of("안녕하세요.", "ko"))
        assertEquals("gamsahamnida", Romanize.of("감사합니다", "ko"))
        assertEquals("hwajangsiri", Romanize.of("화장실이", "ko"))
    }

    @Test
    fun thaiFromReadingSymbols() {
        assertEquals("sà-wàt-dii khráp", Romanize.thaiIpaToLatin("sa↓.wat↓.diː→ kʰrap↑"))
        assertEquals("raa-khaa thâo-rài", Romanize.thaiIpaToLatin("raː→.kʰaː→ tʰaw↘.raj↓"))
    }

    @Test
    fun lao() {
        assertEquals("sa-bai-dii", Romanize.of("ສະບາຍດີ", "lo"))
        assertEquals("khop-chai-lai", Romanize.of("ຂອບໃຈຫຼາຍ", "lo"))
        assertEquals("khoi-hak-chao", Romanize.of("ຂ້ອຍຮັກເຈົ້າ", "lo"))
    }

    @Test
    fun russianAndHindi() {
        assertEquals("Spasibo.", Romanize.of("Спасибо.", "ru"))
        assertEquals("Zdravstvuyte!", Romanize.of("Здравствуйте!", "ru"))
        assertEquals("namaste", Romanize.of("नमस्ते", "hi"))
        assertEquals("bahut dhanyavaad.", Romanize.of("बहुत धन्यवाद।", "hi"))
    }

    @Test
    fun japaneseWithDictionary() {
        assertEquals("koohii", Romanize.kanaToRomaji("コーヒー"))
        assertEquals("kitte", Romanize.kanaToRomaji("きって"))
        assertEquals("kon'ya", Romanize.kanaToRomaji("コンヤ"))
        Romanize.enabled = true
        assertEquals("toire wa doko desu ka?", Romanize.of("トイレはどこですか？", "ja"))
        assertEquals("koohii o ippai kudasai.", Romanize.of("コーヒーを一杯ください。", "ja"))
        Romanize.prepareFor(listOf("zh", "en"))
        assertEquals(false, Romanize.jaLoaded)
    }

    @Test
    fun latinLanguagesGetNothing() {
        assertNull(Romanize.of("Xin chào", "vi"))
        assertNull(Romanize.of("Hello", "en"))
    }
}
