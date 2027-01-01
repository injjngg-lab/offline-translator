package com.offlinetranslator.app.lang.tl

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.Langs
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 菲律宾语模块（D-001IT）：登记、识别后句首大写、朗读前数字读法（和 tests/lang/tl/tl_spoken.py 逐字一样） */
class TlModuleTest {
    @Test fun registeredAndHooks() {
        assertEquals(TlModule, Langs.of(Lang.TL))
        assertEquals("Magkano po ito", TlModule.afterAsr("magkano po ito"))
        assertEquals("", TlModule.afterAsr(""))
        assertEquals("Aalis ang bus ng alas-siyete kuwarenta.", TlModule.ttsText("Aalis ang bus ng 7:40."))
    }

    @Test fun spokenExamples() {
        assertEquals("isang libo", TlSpoken.number(1000))
        assertEquals("apat na raan", TlSpoken.number(400))
        assertEquals("dalawampu't isa", TlSpoken.number(21))
        assertEquals("ala-una", TlSpoken.clock(13, 0))
        assertEquals("alas-sais y medya", TlSpoken.clock(6, 30))
        assertEquals("Ang lagnat niya ay tatlumpu't walo punto lima.", TlSpoken.verbalize("Ang lagnat niya ay 38.5."))
        assertEquals("alas-kuwatro ng hapon", TlSpoken.verbalize("Alas 4:00 ng hapon"))
        assertEquals("Walang numero.", TlSpoken.verbalize("Walang numero."))
    }

    @Test fun sameAsPythonMirror() {
        val rows = JSONArray(javaClass.getResource("/lang/tl/spoken_expected.json")!!.readText())
        assertTrue(rows.length() > 300)
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val got = when {
                r.has("text") -> TlSpoken.verbalize(r.getString("text"))
                r.has("n") -> TlSpoken.number(r.getLong("n"))
                else -> TlSpoken.clock(r.getInt("h"), r.getInt("m"))
            }
            assertEquals(r.toString(), r.getString("spoken"), got)
        }
    }
}
