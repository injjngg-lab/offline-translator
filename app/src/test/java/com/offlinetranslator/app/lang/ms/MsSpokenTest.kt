package com.offlinetranslator.app.lang.ms

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.Langs
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 马来语朗读前数字读法（D-001MC，和 tests/lang/ms/ms_spoken.py 逐字一样） */
class MsSpokenTest {
    @Test fun hookAndExamples() {
        assertEquals("id", Langs.of(Lang.MS).ttsLangCode)
        assertEquals("Harga dua puluh lima ringgit lima puluh sen.", Langs.of(Lang.MS).ttsText("Harga RM25.50."))
        assertEquals("lapan", MsSpoken.number(8))
        assertEquals("satu bilion", MsSpoken.number(1_000_000_000))
        assertEquals("Suhu tiga puluh lapan perpuluhan lima darjah.", MsSpoken.verbalize("Suhu 38.5 darjah."))
        assertEquals("Pukul tujuh tiga puluh pagi.", MsSpoken.verbalize("Pukul 7.30 pagi."))
        assertEquals("Tiada nombor.", MsSpoken.verbalize("Tiada nombor."))
    }

    @Test fun sameAsPythonMirror() {
        val rows = JSONArray(javaClass.getResource("/lang/ms/spoken_expected.json")!!.readText())
        assertTrue(rows.length() > 100)
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val got = if (r.has("text")) MsSpoken.verbalize(r.getString("text")) else MsSpoken.number(r.getLong("n"))
            assertEquals(r.toString(), r.getString("spoken"), got)
        }
    }
}
