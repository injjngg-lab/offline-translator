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
