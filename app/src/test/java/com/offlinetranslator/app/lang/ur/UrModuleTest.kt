package com.offlinetranslator.app.lang.ur

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.Langs
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 乌尔都语模块（12-30 第一拨扩充语言）：登记、钩子、朗读前数字读法（和 tests/lang/ur/ur_spoken.py 逐字一样） */
class UrModuleTest {
    @Test fun registeredAndHooks() {
        assertEquals(UrModule, Langs.of(Lang.UR))
        assertEquals("ur", Langs.of(Lang.UR).ttsLangCode)
        assertTrue(UrModule.whisperCodes.contains("ur"))
        assertEquals("قیمت ایک ہزار دو سو پچاس روپے ہے، دس فیصد رعایت کے ساتھ۔", UrModule.ttsText("قیمت 1,250 روپے ہے، 10% رعایت کے ساتھ۔"))
        assertTrue(UrModule.rtl)
        assertTrue(UrModule.negation.containsMatchIn("مجھے نہیں معلوم"))
        assertFalse(UrModule.negation.containsMatchIn("مجھے معلوم ہے"))
    }

    @Test fun spokenExamples() {
        assertEquals("صفر", UrSpoken.number(0))
        assertEquals("اکیس", UrSpoken.number(21))
        assertEquals("ایک سو", UrSpoken.number(100))
        assertEquals("ایک ہزار", UrSpoken.number(1000))
        assertEquals("ایک ہزار دو سو پچاس", UrSpoken.number(1250))
        assertEquals("دو ہزار چھبیس", UrSpoken.number(2026))
        assertEquals("ایک لاکھ", UrSpoken.number(100000))
        assertEquals("دس لاکھ", UrSpoken.number(1000000))
        assertEquals("سات بجے", UrSpoken.clock(7, 0))
        assertEquals("سات بج کر تیس منٹ", UrSpoken.clock(7, 30))
        assertEquals("انیس بج کر پانچ منٹ", UrSpoken.clock(19, 5))
        assertEquals("بس سات بج کر چالیس منٹ پر روانہ ہوگی۔", UrSpoken.verbalize("بس 7:40 پر روانہ ہوگی۔"))
        assertEquals("قیمت ایک ہزار دو سو پچاس روپے ہے، دس فیصد رعایت کے ساتھ۔", UrSpoken.verbalize("قیمت 1,250 روپے ہے، 10% رعایت کے ساتھ۔"))
        assertEquals("بخار اڑتیس اعشاریہ پانچ ڈگری ہے۔", UrSpoken.verbalize("بخار ۳۸.۵ ڈگری ہے۔"))
        assertEquals("پرواز PK تین پانچ آٹھ صبح چھ بج کر تیس منٹ۔", UrSpoken.verbalize("پرواز PK358 صبح 6:30 بجے۔"))
        assertEquals("کوئی عدد نہیں۔", UrSpoken.verbalize("کوئی عدد نہیں۔"))
    }

    @Test fun sameAsPythonMirror() {
        val rows = JSONArray(javaClass.getResource("/lang/ur/spoken_expected.json")!!.readText())
        assertTrue(rows.length() > 1300)
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val got = when {
                r.has("text") -> UrSpoken.verbalize(r.getString("text"))
                r.has("n") -> UrSpoken.number(r.getLong("n"))
                else -> UrSpoken.clock(r.getInt("h"), r.getInt("m"))
            }
            assertEquals(r.toString(), r.getString("spoken"), got)
        }
    }
}
