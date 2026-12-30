package com.offlinetranslator.app.lang.bn

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.Langs
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 孟加拉语模块（12-30 第一拨扩充语言）：登记、钩子、朗读前数字读法（和 tests/lang/bn/bn_spoken.py 逐字一样） */
class BnModuleTest {
    @Test fun registeredAndHooks() {
        assertEquals(BnModule, Langs.of(Lang.BN))
        assertEquals("bn", Langs.of(Lang.BN).ttsLangCode)
        assertTrue(BnModule.whisperCodes.contains("bn"))
        assertEquals("দাম এক হাজার দুইশত পঞ্চাশ টাকা, দশ শতাংশ ছাড় আছে।", BnModule.ttsText("দাম 1,250 টাকা, 10% ছাড় আছে।"))
        assertTrue(BnModule.negation.containsMatchIn("আমি জানি না"))
        assertFalse(BnModule.negation.containsMatchIn("আমি জানি"))
    }

    @Test fun spokenExamples() {
        assertEquals("শূন্য", BnSpoken.number(0))
        assertEquals("একুশ", BnSpoken.number(21))
        assertEquals("একশত", BnSpoken.number(100))
        assertEquals("এক হাজার", BnSpoken.number(1000))
        assertEquals("এক হাজার দুইশত পঞ্চাশ", BnSpoken.number(1250))
        assertEquals("দুই হাজার ছাব্বিশ", BnSpoken.number(2026))
        assertEquals("এক লাখ", BnSpoken.number(100000))
        assertEquals("দশ লাখ", BnSpoken.number(1000000))
        assertEquals("সাতটা", BnSpoken.clock(7, 0))
        assertEquals("সাতটা ত্রিশ মিনিট", BnSpoken.clock(7, 30))
        assertEquals("উনিশটা পাঁচ মিনিট", BnSpoken.clock(19, 5))
        assertEquals("বাস সাতটা চল্লিশ মিনিট-এ ছাড়বে।", BnSpoken.verbalize("বাস 7:40-এ ছাড়বে।"))
        assertEquals("দাম এক হাজার দুইশত পঞ্চাশ টাকা, দশ শতাংশ ছাড় আছে।", BnSpoken.verbalize("দাম 1,250 টাকা, 10% ছাড় আছে।"))
        assertEquals("জ্বর আটত্রিশ দশমিক পাঁচ ডিগ্রি।", BnSpoken.verbalize("জ্বর ৩৮.৫ ডিগ্রি।"))
        assertEquals("ফ্লাইট BG তিন পাঁচ আট সাড়ে ছয়টা ত্রিশ মিনিট-এ।", BnSpoken.verbalize("ফ্লাইট BG358 সাড়ে 6:30-এ।"))
        assertEquals("কোনো সংখ্যা নেই।", BnSpoken.verbalize("কোনো সংখ্যা নেই।"))
    }

    @Test fun sameAsPythonMirror() {
        val rows = JSONArray(javaClass.getResource("/lang/bn/spoken_expected.json")!!.readText())
        assertTrue(rows.length() > 1300)
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val got = when {
                r.has("text") -> BnSpoken.verbalize(r.getString("text"))
                r.has("n") -> BnSpoken.number(r.getLong("n"))
                else -> BnSpoken.clock(r.getInt("h"), r.getInt("m"))
            }
            assertEquals(r.toString(), r.getString("spoken"), got)
        }
    }
}
