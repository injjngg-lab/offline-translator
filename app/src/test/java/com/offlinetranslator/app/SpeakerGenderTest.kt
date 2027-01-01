package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.SpeakerGender
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** mt/SpeakerGender.kt 和 tests/bench/speaker_gender.py 逐条一致（speaker_gender_expected.json 由 gen_speaker_gender_expected.py 生成）。 */
class SpeakerGenderTest {
    private val root by lazy { JSONObject(javaClass.classLoader!!.getResource("speaker_gender_expected.json")!!.readText()) }

    @Test fun matchesPython() {
        val arr = root.getJSONArray("apply")
        val bad = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val to = Lang.fromCode(c.getString("to"))!!
            val got = SpeakerGender.apply(c.getString("text"), c.getString("src"), Lang.ZH, to, c.getString("me"), c.getString("other"))
            if (got != c.getString("out")) bad += "[${c.getString("me")}/${c.getString("other")}] ${c.getString("text")} 应为 ${c.getString("out")}，实际 $got"
        }
        assertTrue("和 speaker_gender.py 不一致（${bad.size}/${arr.length()}）：\n" + bad.take(20).joinToString("\n"), bad.isEmpty())
        assertTrue(arr.length() >= 1000)
    }

    /** 没填性别 = 和以前一样，一个字都不改 */
    @Test fun unsetChangesNothing() {
        val th = "ใช่ค่ะ ผมนัดไว้สิบโมง แล้วคุณล่ะคะ?"
        assertEquals(th, SpeakerGender.apply(th, "对，我约的十点，你呢？", Lang.ZH, Lang.TH, "", ""))
        assertFalse(SpeakerGender.active(Lang.ZH, Lang.TH, "", ""))
        assertFalse(SpeakerGender.active(Lang.TH, Lang.ZH, "m", "f"))
    }

    @Test fun examples() {
        assertEquals("ใช่ครับ ผมนัดไว้สิบโมง แล้วคุณล่ะครับ?",
            SpeakerGender.apply("ใช่ค่ะ ผมนัดไว้สิบโมง แล้วคุณล่ะคะ?", "对，我约的十点，你呢？", Lang.ZH, Lang.TH, "m", ""))
        assertEquals("คุณจะไปไหมคะ", SpeakerGender.apply("คุณจะไปไหมครับ", "你去吗", Lang.ZH, Lang.TH, "f", ""))
        assertEquals("ผมยาวมากค่ะ", SpeakerGender.apply("ผมยาวมากครับ", "我头发很长", Lang.ZH, Lang.TH, "f", ""))   // ผม 是头发，不改
        assertEquals("Chị có việc gì à?", SpeakerGender.apply("Anh có việc gì à?", "你有事啊？", Lang.ZH, Lang.VI, "m", "f"))
        assertEquals("có vẻ như anh ấy có hai", SpeakerGender.apply("có vẻ như anh ấy có hai", "你问问他", Lang.ZH, Lang.VI, "m", "f"))
    }
}
