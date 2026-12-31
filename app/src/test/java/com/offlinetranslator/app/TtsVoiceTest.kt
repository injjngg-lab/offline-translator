package com.offlinetranslator.app

import com.offlinetranslator.app.tts.TtsVoice
import org.junit.Assert.assertEquals
import org.junit.Test

/** M7：朗读声音跟“我的性别”，没填保持原来的声音 */
class TtsVoiceTest {
    @Test
    fun unsetKeepsOldVoice() {
        assertEquals(0, TtsVoice.supertonicSid(""))
        assertEquals(0, TtsVoice.supertonicSid("x"))
    }

    @Test
    fun maleAndFemale() {
        assertEquals(TtsVoice.SUPERTONIC_MALE, TtsVoice.supertonicSid("m"))
        assertEquals(TtsVoice.SUPERTONIC_FEMALE, TtsVoice.supertonicSid("f"))
        assert(TtsVoice.SUPERTONIC_MALE in 5..9)
    }

    @Test
    fun onlyVoiceForPartnerFollowsMe() {
        // 我说中文、对方英语：念英语（替我说给对方听）跟我的性别，念中文（念给我听）不跟
        assertEquals("m", TtsVoice.genderFor("en", "zh", "m"))
        assertEquals("", TtsVoice.genderFor("zh", "zh", "m"))
        assertEquals("", TtsVoice.genderFor("en", "zh", ""))
    }

    @Test
    fun voiceChoiceOverridesDefaults() {
        // 设置“朗读声音”：没选时和原来一样；选了女/男就用选的
        assertEquals("m", TtsVoice.genderFor("en", "zh", "m", "", ""))
        assertEquals("f", TtsVoice.genderFor("en", "zh", "m", "f", ""))
        assertEquals("", TtsVoice.genderFor("zh", "zh", "m", "f", ""))
        assertEquals("m", TtsVoice.genderFor("zh", "zh", "", "", "m"))
    }

    @Test
    fun newVoicesFollowGender() {
        assertEquals("af_heart", TtsVoice.nanoEdgeVoice(""))
        assertEquals("af_heart", TtsVoice.nanoEdgeVoice("f"))
        assertEquals("am_michael", TtsVoice.nanoEdgeVoice("m"))
        assertEquals("hai_dang", TtsVoice.vietTinyVoice(""))
        assertEquals("hai_dang", TtsVoice.vietTinyVoice("m"))
        assertEquals("ngoc_huyen", TtsVoice.vietTinyVoice("f"))
        assertEquals(true, TtsVoice.thaiUsesMale("m", true))
        assertEquals(false, TtsVoice.thaiUsesMale("m", false))   // 没下载男声包：照旧女声
        assertEquals(false, TtsVoice.thaiUsesMale("", true))
        assertEquals(false, TtsVoice.thaiUsesMale("f", true))
    }
}
