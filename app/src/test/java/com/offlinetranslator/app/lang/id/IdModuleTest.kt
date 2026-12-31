package com.offlinetranslator.app.lang.id

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.Langs
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 印尼语模块（D-001IT）：登记、识别后句首大写、朗读前数字读法（和 tests/lang/id/id_spoken.py 逐字一样） */
class IdModuleTest {
    @Test fun registeredAndHooks() {
        assertEquals(IdModule, Langs.of(Lang.ID))
        assertEquals("id", Langs.of(Lang.ID).ttsLangCode)
        assertEquals("Saya mau pesan nasi goreng", IdModule.afterAsr("saya mau pesan nasi goreng"))
        assertEquals("", IdModule.afterAsr(""))
        assertEquals("Harganya dua puluh lima ribu.", IdModule.ttsText("Harganya 25.000."))
    }

    @Test fun spokenExamples() {
        assertEquals("seribu", IdSpoken.number(1000))
        assertEquals("sebelas", IdSpoken.number(11))
        assertEquals("seratus sepuluh", IdSpoken.number(110))
        assertEquals("dua ribu dua puluh enam", IdSpoken.number(2026))
        assertEquals("Kereta berangkat jam delapan belas tiga puluh.", IdSpoken.verbalize("Kereta berangkat jam 18.30."))
        assertEquals("Suhunya tiga puluh delapan koma lima derajat.", IdSpoken.verbalize("Suhunya 38,5 derajat."))
        assertEquals("Tidak ada angka.", IdSpoken.verbalize("Tidak ada angka."))
    }

    @Test fun sameAsPythonMirror() {
        val rows = JSONArray(javaClass.getResource("/lang/id/spoken_expected.json")!!.readText())
        assertTrue(rows.length() > 100)
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val got = if (r.has("text")) IdSpoken.verbalize(r.getString("text")) else IdSpoken.number(r.getLong("n"))
            assertEquals(r.toString(), r.getString("spoken"), got)
        }
    }
}
