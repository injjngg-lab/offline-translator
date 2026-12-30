package com.offlinetranslator.app.lang.tr

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.Langs
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 土耳其语模块（12-30 第一拨扩充语言）：登记、钩子、朗读前数字读法（和 tests/lang/tr/tr_spoken.py 逐字一样） */
class TrModuleTest {
    @Test fun registeredAndHooks() {
        assertEquals(TrModule, Langs.of(Lang.TR))
        assertEquals("tr", Langs.of(Lang.TR).ttsLangCode)
        assertTrue(TrModule.whisperCodes.contains("tr"))
        assertEquals("Fiyatı bin iki yüz elli lira, yüzde on indirim var.", TrModule.ttsText("Fiyatı 1.250 lira, %10 indirim var."))
        assertEquals("Merhaba, nasılsın", TrModule.afterAsr("merhaba, nasılsın"))
        assertEquals("İyi akşamlar", TrModule.afterAsr("iyi akşamlar"))
        assertEquals("", TrModule.afterAsr(""))
        assertTrue(TrModule.negation.containsMatchIn("Bunu istemiyorum"))
        assertTrue(TrModule.negation.containsMatchIn("Bu doğru değil"))
        assertFalse(TrModule.negation.containsMatchIn("Bir elma istiyorum"))
    }

    @Test fun spokenExamples() {
        assertEquals("sıfır", TrSpoken.number(0))
        assertEquals("yirmi bir", TrSpoken.number(21))
        assertEquals("yüz", TrSpoken.number(100))
        assertEquals("bin", TrSpoken.number(1000))
        assertEquals("bin iki yüz elli", TrSpoken.number(1250))
        assertEquals("iki bin yirmi altı", TrSpoken.number(2026))
        assertEquals("yüz bin", TrSpoken.number(100000))
        assertEquals("bir milyon", TrSpoken.number(1000000))
        assertEquals("yedi", TrSpoken.clock(7, 0))
        assertEquals("yedi buçuk", TrSpoken.clock(7, 30))
        assertEquals("on dokuz sıfır beş", TrSpoken.clock(19, 5))
        assertEquals("Otobüs yedi kırk'ta kalkıyor.", TrSpoken.verbalize("Otobüs 7:40'ta kalkıyor."))
        assertEquals("Fiyatı bin iki yüz elli lira, yüzde on indirim var.", TrSpoken.verbalize("Fiyatı 1.250 lira, %10 indirim var."))
        assertEquals("Ateşi otuz sekiz virgül beş derece.", TrSpoken.verbalize("Ateşi 38,5 derece."))
        assertEquals("Uçuş TK üç beş sekiz saat altı buçuk'da.", TrSpoken.verbalize("Uçuş TK358 saat 6:30'da."))
        assertEquals("Sayı yok.", TrSpoken.verbalize("Sayı yok."))
    }

    @Test fun sameAsPythonMirror() {
        val rows = JSONArray(javaClass.getResource("/lang/tr/spoken_expected.json")!!.readText())
        assertTrue(rows.length() > 1300)
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val got = when {
                r.has("text") -> TrSpoken.verbalize(r.getString("text"))
                r.has("n") -> TrSpoken.number(r.getLong("n"))
                else -> TrSpoken.clock(r.getInt("h"), r.getInt("m"))
            }
            assertEquals(r.toString(), r.getString("spoken"), got)
        }
    }
}
