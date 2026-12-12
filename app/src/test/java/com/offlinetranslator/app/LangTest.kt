package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LangTest {
    @Test
    fun fiveLanguagesWithUniqueCodes() {
        assertEquals(listOf("zh", "en", "ja", "vi", "th"), Lang.entries.map { it.code })
        Lang.entries.forEach { assertEquals(it, Lang.fromCode(it.code)) }
        assertNull(Lang.fromCode("fr"))
    }
}

class RecognizerCleanupTest {
    @org.junit.Test
    fun vietnameseUppercaseIsNormalized() {
        org.junit.Assert.assertEquals(
            "Bạn có thể nói chậm hơn một chút được không",
            com.offlinetranslator.app.asr.SpeechRecognizer.cleanup("BẠN CÓ THỂ NÓI CHẬM HƠN MỘT CHÚT ĐƯỢC KHÔNG", Lang.VI),
        )
    }

    @org.junit.Test
    fun normalTextAndTagsUntouched() {
        org.junit.Assert.assertEquals(
            "Hello, I'm Wang.",
            com.offlinetranslator.app.asr.SpeechRecognizer.cleanup("<|en|><|NEUTRAL|>Hello, I'm Wang.", Lang.EN),
        )
        org.junit.Assert.assertEquals("你好", com.offlinetranslator.app.asr.SpeechRecognizer.cleanup("你好", Lang.ZH))
    }
}

class AutoDetectTest {
    private fun pick(code: String, text: String, a: Lang, b: Lang) =
        com.offlinetranslator.app.asr.SpeechRecognizer.pickLang(code, text, a, b)

    @Test
    fun usesSenseVoiceLanguageTag() {
        assertEquals(Lang.ZH, pick("<|zh|>", "你好", Lang.ZH, Lang.EN))
        assertEquals(Lang.EN, pick("<|en|>", "hello", Lang.ZH, Lang.EN))
        assertEquals(Lang.ZH, pick("<|yue|>", "你好", Lang.ZH, Lang.EN))
        assertEquals(Lang.JA, pick("<|ja|>", "こんにちは", Lang.ZH, Lang.JA))
    }

    @Test
    fun otherTagMeansVietnameseOrThaiSide() {
        assertEquals(Lang.VI, pick("<|en|>", "xin chao", Lang.ZH, Lang.VI))
        assertEquals(Lang.ZH, pick("<|zh|>", "你好", Lang.ZH, Lang.VI))
        assertEquals(Lang.TH, pick("<|ko|>", "", Lang.TH, Lang.EN))
    }

    @Test
    fun fallsBackToScriptWhenTagMismatches() {
        assertEquals(Lang.ZH, pick("<|ko|>", "谢谢", Lang.ZH, Lang.EN))
        assertEquals(Lang.EN, pick("<|ko|>", "thanks", Lang.ZH, Lang.EN))
    }

    @Test
    fun autoModeNeedsOneSenseVoiceLanguage() {
        val r = com.offlinetranslator.app.asr.SpeechRecognizer
        assert(r.canAutoDetect(Lang.ZH, Lang.TH))
        assert(!r.canAutoDetect(Lang.VI, Lang.TH))
    }
}
