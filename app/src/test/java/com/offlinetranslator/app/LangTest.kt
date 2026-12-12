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

    private fun pickAfter(code: String, text: String, a: Lang, b: Lang, last: Lang?) =
        com.offlinetranslator.app.asr.SpeechRecognizer.pickLang(code, text, a, b, last)

    @Test
    fun undecidableUsesTurnTakingFromLastSpeaker() {
        // 标签对不上、文字也看不出语种（空、只有数字）：上一句是谁说的，这一句就判给另一方
        assertEquals(Lang.EN, pickAfter("<|ko|>", "", Lang.ZH, Lang.EN, Lang.ZH))
        assertEquals(Lang.ZH, pickAfter("<|ko|>", "", Lang.ZH, Lang.EN, Lang.EN))
        assertEquals(Lang.JA, pickAfter("<|nospeech|>", "123", Lang.ZH, Lang.JA, Lang.ZH))
        assertEquals(Lang.ZH, pickAfter("<|nospeech|>", "123", Lang.ZH, Lang.JA, Lang.JA))
        // 不知道上一句，或上一句的语言不在这一对里：保持原来的默认（b）
        assertEquals(Lang.EN, pickAfter("<|ko|>", "", Lang.ZH, Lang.EN, null))
        assertEquals(Lang.EN, pickAfter("<|ko|>", "", Lang.ZH, Lang.EN, Lang.JA))
        assertEquals(Lang.EN, pick("<|ko|>", "", Lang.ZH, Lang.EN))
    }

    @Test
    fun clearEvidenceBeatsTurnTaking() {
        // 标签或文字能判断时，不受上一句影响
        assertEquals(Lang.ZH, pickAfter("<|zh|>", "你好", Lang.ZH, Lang.EN, Lang.ZH))
        assertEquals(Lang.EN, pickAfter("<|en|>", "hello", Lang.ZH, Lang.EN, Lang.EN))
        assertEquals(Lang.ZH, pickAfter("<|ko|>", "谢谢", Lang.ZH, Lang.EN, Lang.ZH))
        assertEquals(Lang.JA, pickAfter("<|ko|>", "ありがとう", Lang.ZH, Lang.JA, Lang.JA))
        // 越南语/泰语一方：SenseVoice 标签不是另一种语言就判给越/泰
        assertEquals(Lang.VI, pickAfter("<|en|>", "xin chao", Lang.ZH, Lang.VI, Lang.VI))
    }

    @Test
    fun noSpeechTag() {
        val r = com.offlinetranslator.app.asr.SpeechRecognizer
        org.junit.Assert.assertTrue(r.isNoSpeechTag("<|nospeech|>"))
        org.junit.Assert.assertTrue(r.isNoSpeechTag("nospeech"))
        org.junit.Assert.assertFalse(r.isNoSpeechTag("<|zh|>"))
        org.junit.Assert.assertFalse(r.isNoSpeechTag(""))
    }

    @Test
    fun autoModeNeedsOneSenseVoiceLanguage() {
        val r = com.offlinetranslator.app.asr.SpeechRecognizer
        assert(r.canAutoDetect(Lang.ZH, Lang.TH))
        org.junit.Assert.assertFalse(r.canAutoDetect(Lang.VI, Lang.TH))
        // 英语即使用 Parakeet 识别，自动模式仍可用 SenseVoice 判断语种
        assert(r.canAutoDetect(Lang.EN, Lang.VI))
        assert(r.isSenseVoice(Lang.EN))
    }

    @Test
    fun fireRedUppercaseEnglishIsLowered() {
        val r = com.offlinetranslator.app.asr.SpeechRecognizer
        assertEquals("昨天是 monday 礼拜八 it's ok", r.lowercaseAsciiWords("昨天是 MONDAY 礼拜八 IT'S ok"))
        assertEquals("我用 iPhone", r.lowercaseAsciiWords("我用 iPhone"))
    }
}

class UnclearTest {
    private fun unclear(t: String) = com.offlinetranslator.app.asr.SpeechRecognizer.isUnclear(t)

    @Test
    fun emptyOrPunctuationIsUnclear() {
        org.junit.Assert.assertTrue(unclear(""))
        org.junit.Assert.assertTrue(unclear("   "))
        org.junit.Assert.assertTrue(unclear("。"))
        org.junit.Assert.assertTrue(unclear("？！…"))
        org.junit.Assert.assertTrue(unclear("<|zh|><|NEUTRAL|><|Speech|>"))
        org.junit.Assert.assertTrue(unclear(". , ?"))
    }

    @Test
    fun singleMeaninglessCharacterIsUnclear() {
        org.junit.Assert.assertTrue(unclear("a"))
        org.junit.Assert.assertTrue(unclear("I."))
        org.junit.Assert.assertTrue(unclear("あ"))
        org.junit.Assert.assertTrue(unclear("ก"))
        org.junit.Assert.assertTrue(unclear("嗯"))
        org.junit.Assert.assertTrue(unclear("嗯。"))
    }

    @Test
    fun fillersOnlyIsUnclear() {
        org.junit.Assert.assertTrue(unclear("嗯嗯"))
        org.junit.Assert.assertTrue(unclear("Um."))
        org.junit.Assert.assertTrue(unclear("uh, hmm"))
        org.junit.Assert.assertTrue(unclear("えー"))
    }

    @Test
    fun realShortAnswersAreKept() {
        org.junit.Assert.assertFalse(unclear("好"))
        org.junit.Assert.assertFalse(unclear("对。"))
        org.junit.Assert.assertFalse(unclear("是"))
        org.junit.Assert.assertFalse(unclear("OK"))
        org.junit.Assert.assertFalse(unclear("Yes."))
        org.junit.Assert.assertFalse(unclear("はい"))
        org.junit.Assert.assertFalse(unclear("ค่ะ"))
        org.junit.Assert.assertFalse(unclear("Có"))
        org.junit.Assert.assertFalse(unclear("嗯，好的"))
        org.junit.Assert.assertFalse(unclear("Hello, I'm Wang."))
        org.junit.Assert.assertFalse(unclear("10"))
    }
}
