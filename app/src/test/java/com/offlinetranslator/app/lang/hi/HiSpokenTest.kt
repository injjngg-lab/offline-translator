package com.offlinetranslator.app.lang.hi

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.Langs
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 印地语朗读前数字读法（D-001MC，和 tests/lang/hi/hi_spoken.py 逐字一样） */
class HiSpokenTest {
    @Test fun hookAndExamples() {
        assertEquals("इसकी कीमत दो सौ पचास रुपये है।", Langs.of(Lang.HI).ttsText("इसकी कीमत ₹250 है।"))
        assertEquals("एक लाख पच्चीस हज़ार", HiSpoken.number(125_000))
        assertEquals("सात बजकर तीस मिनट", HiSpoken.verbalize("7:30 बजे"))
        assertEquals("नौ आठ सात छह पाँच चार तीन दो एक शून्य", HiSpoken.verbalize("98765 43210"))
        assertEquals("कोई संख्या नहीं", HiSpoken.verbalize("कोई संख्या नहीं"))
    }

    @Test fun sameAsPythonMirror() {
        val rows = JSONArray(javaClass.getResource("/lang/hi/spoken_expected.json")!!.readText())
        assertTrue(rows.length() > 100)
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val got = if (r.has("text")) HiSpoken.verbalize(r.getString("text")) else HiSpoken.number(r.getLong("n"))
            assertEquals(r.toString(), r.getString("spoken"), got)
        }
    }
}
