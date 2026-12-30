package com.offlinetranslator.app.lang.it

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.Langs
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 意大利语模块（12-30 第一拨扩充语言）：登记、钩子、朗读前数字读法（和 tests/lang/it/it_spoken.py 逐字一样） */
class ItModuleTest {
    @Test fun registeredAndHooks() {
        assertEquals(ItModule, Langs.of(Lang.IT))
        assertEquals("it", Langs.of(Lang.IT).ttsLangCode)
        assertTrue(ItModule.whisperCodes.contains("it"))
        assertEquals("Costa milleduecentocinquanta euro, con lo sconto del dieci per cento.", ItModule.ttsText("Costa 1.250 euro, con lo sconto del 10%."))
        assertTrue(ItModule.negation.containsMatchIn("Non lo so"))
        assertFalse(ItModule.negation.containsMatchIn("Lo so benissimo"))
    }

    @Test fun spokenExamples() {
        assertEquals("zero", ItSpoken.number(0))
        assertEquals("ventuno", ItSpoken.number(21))
        assertEquals("cento", ItSpoken.number(100))
        assertEquals("mille", ItSpoken.number(1000))
        assertEquals("milleduecentocinquanta", ItSpoken.number(1250))
        assertEquals("duemilaventisei", ItSpoken.number(2026))
        assertEquals("centomila", ItSpoken.number(100000))
        assertEquals("un milione", ItSpoken.number(1000000))
        assertEquals("sette", ItSpoken.clock(7, 0))
        assertEquals("sette e mezza", ItSpoken.clock(7, 30))
        assertEquals("diciannove e cinque", ItSpoken.clock(19, 5))
        assertEquals("Il treno parte alle sette e quaranta.", ItSpoken.verbalize("Il treno parte alle 7:40."))
        assertEquals("Costa milleduecentocinquanta euro, con lo sconto del dieci per cento.", ItSpoken.verbalize("Costa 1.250 euro, con lo sconto del 10%."))
        assertEquals("Ha la febbre a trentotto virgola cinque.", ItSpoken.verbalize("Ha la febbre a 38,5."))
        assertEquals("Volo AZ tre cinque otto alle sei e mezza.", ItSpoken.verbalize("Volo AZ358 alle 6:30."))
        assertEquals("Niente numeri.", ItSpoken.verbalize("Niente numeri."))
    }

    @Test fun sameAsPythonMirror() {
        val rows = JSONArray(javaClass.getResource("/lang/it/spoken_expected.json")!!.readText())
        assertTrue(rows.length() > 1300)
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val got = when {
                r.has("text") -> ItSpoken.verbalize(r.getString("text"))
                r.has("n") -> ItSpoken.number(r.getLong("n"))
                else -> ItSpoken.clock(r.getInt("h"), r.getInt("m"))
            }
            assertEquals(r.toString(), r.getString("spoken"), got)
        }
    }
}
