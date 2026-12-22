package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LangTest {
    @Test
    fun fiveLanguagesWithUniqueCodes() {
        assertEquals(listOf("zh", "en", "ja", "vi", "th", "ko", "lo", "hi", "ms", "ar"), Lang.entries.map { it.code })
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
        assertEquals(Lang.KO, pick("<|ko|>", "안녕하세요", Lang.ZH, Lang.KO))
        assertEquals(Lang.ZH, pick("<|zh|>", "你好", Lang.ZH, Lang.KO))
        // 标签对不上时按韩文字母判断
        assertEquals(Lang.KO, pick("<|ja|>", "감사합니다", Lang.EN, Lang.KO))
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
        // 英语在高质量档用 Parakeet 识别，自动模式仍可用 SenseVoice 判断语种
        assert(r.canAutoDetect(Lang.EN, Lang.VI))
        assert(r.isSenseVoice(Lang.EN))
        // 老挝/印地/马来语靠 Whisper 判断语种，和任何语言都能自动（泰语↔老挝语除外：Whisper 把老挝语都判成泰语）
        assert(r.canAutoDetect(Lang.EN, Lang.MS))
        assert(r.canAutoDetect(Lang.VI, Lang.HI))
        assert(r.canAutoDetect(Lang.ZH, Lang.LO))
        org.junit.Assert.assertFalse(r.canAutoDetect(Lang.TH, Lang.LO))
    }

    @Test
    fun urduScriptDetection() {
        val r = com.offlinetranslator.app.asr.SpeechRecognizer
        assert(r.isMostlyArabicScript("ماف کیجیے سب سے نزدی کی میٹرو اسٹیشن کا ہے"))
        org.junit.Assert.assertFalse(r.isMostlyArabicScript("माफ कीजिए सबसे नज़दीकी स्टेशन"))
        org.junit.Assert.assertFalse(r.isMostlyArabicScript(""))
        assert(r.hasArabicScript("یह कितने کا ہै थھोडा सस्टा कर सकते हैं"))
        org.junit.Assert.assertFalse(r.hasArabicScript("माफ कीजिए सबसे नज़दीकी स्टेशन"))
    }

    /**
     * 12-15 整链路测试：自动模式（中文 + 越南语/泰语）下 SenseVoice 把真人越南语 76%、泰语 60% 标成粤语/中文，
     * App 就按中文识别出一串乱字。SenseVoice 说是中文时用 Whisper 复核。
     */
    @Test
    fun vietnameseThaiNeedWhisperConfirmation() {
        val r = com.offlinetranslator.app.asr.SpeechRecognizer
        // SenseVoice 标成粤语/中文，Whisper 认出是越南语 → 越南语
        assertEquals(Lang.VI, r.pickLangAssisted("<|yue|>", "海行攻单网络。", "vi", Lang.ZH, Lang.VI))
        assertEquals(Lang.VI, r.pickLangAssisted("<|zh|>", "我恨都想我了。", "vi", Lang.VI, Lang.ZH))
        // 两个都说是中文，或 Whisper 说的是别的语言（外放、嘈杂的中文常被标成英/日/俄语）→ 仍是中文
        assertEquals(Lang.ZH, r.pickLangAssisted("<|zh|>", "你好", "zh", Lang.ZH, Lang.VI))
        assertEquals(Lang.ZH, r.pickLangAssisted("<|zh|>", "你好", "ru", Lang.ZH, Lang.VI))
        assertEquals(Lang.ZH, r.pickLangAssisted("<|zh|>", "你好", "", Lang.ZH, Lang.VI))
        // SenseVoice 说不是中文 → 和以前一样算对方语言，不看 Whisper
        assertEquals(Lang.VI, r.pickLangAssisted("<|en|>", "Nng eye", "zh", Lang.ZH, Lang.VI))
        assertEquals(Lang.TH, r.pickLangAssisted("<|ko|>", "", "en", Lang.ZH, Lang.TH))
        // 泰语常被 Whisper 标成老挝/高棉/缅甸/越南语
        for (w in listOf("th", "lo", "km", "my", "vi")) assertEquals(w, Lang.TH, r.pickLangAssisted("<|yue|>", "系都对", w, Lang.ZH, Lang.TH))
        assertEquals(Lang.ZH, r.pickLangAssisted("<|zh|>", "你好", "en", Lang.ZH, Lang.TH))
        // 英/日/韩 + 越南语/泰语同理
        assertEquals(Lang.VI, r.pickLangAssisted("<|en|>", "but out I will", "vi", Lang.EN, Lang.VI))
        assertEquals(Lang.EN, r.pickLangAssisted("<|en|>", "hello", "en", Lang.EN, Lang.VI))
        assertEquals(Lang.TH, r.pickLangAssisted("<|ja|>", "ねえ", "th", Lang.JA, Lang.TH))
        // 没有越南语/泰语的语言对不受影响
        assertEquals(Lang.ZH, r.pickLangAssisted("<|zh|>", "你好", "vi", Lang.ZH, Lang.EN))
        assertEquals(Lang.EN, r.pickLangAssisted("<|en|>", "hello", "th", Lang.ZH, Lang.EN))
        org.junit.Assert.assertTrue(com.offlinetranslator.app.model.ModelCatalog.needsWhisperAssist(listOf(Lang.ZH, Lang.VI)))
        org.junit.Assert.assertTrue(com.offlinetranslator.app.model.ModelCatalog.needsWhisperAssist(listOf(Lang.TH, Lang.KO)))
        org.junit.Assert.assertFalse(com.offlinetranslator.app.model.ModelCatalog.needsWhisperAssist(listOf(Lang.VI, Lang.TH)))
        org.junit.Assert.assertFalse(com.offlinetranslator.app.model.ModelCatalog.needsWhisperAssist(listOf(Lang.ZH, Lang.EN)))
        org.junit.Assert.assertFalse(com.offlinetranslator.app.model.ModelCatalog.needsWhisperAssist(listOf(Lang.ZH, Lang.LO)))
    }

    @Test
    fun whisperLanguagePick() {
        val r = com.offlinetranslator.app.asr.SpeechRecognizer
        assertEquals(Lang.MS, r.pickLangWhisper("id", Lang.EN, Lang.MS))
        assertEquals(Lang.MS, r.pickLangWhisper("ms", Lang.EN, Lang.MS))
        assertEquals(Lang.EN, r.pickLangWhisper("en", Lang.EN, Lang.MS))
        assertEquals(Lang.HI, r.pickLangWhisper("ur", Lang.ZH, Lang.HI))
        assertEquals(Lang.LO, r.pickLangWhisper("th", Lang.ZH, Lang.LO))
        assertEquals(Lang.ZH, r.pickLangWhisper("yue", Lang.ZH, Lang.LO))
        assertEquals(Lang.TH, r.pickLangWhisper("th", Lang.TH, Lang.HI))
        // 判断出的语言不在这一对里：认为是新语言那一方
        assertEquals(Lang.MS, r.pickLangWhisper("it", Lang.EN, Lang.MS))
        // 判断失败（空）：按对话轮流
        assertEquals(Lang.EN, r.pickLangWhisper("", Lang.EN, Lang.MS, lastSpeakerLang = Lang.MS))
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

class ArabicLangTest {
    @Test
    fun onlyArabicIsRightToLeft() {
        assertEquals(listOf(Lang.AR), Lang.entries.filter { it.rtl })
        assertEquals("阿拉伯语", Lang.AR.chineseName)
        assertEquals("Arabic", Lang.AR.englishName)
    }

    @Test
    fun arabicHalvesJoinWithArabicComma() {
        assertEquals("لو سمحت، وين المترو", com.offlinetranslator.app.core.SpeechHold.join("لو سمحت", "وين المترو", Lang.AR))
        assertEquals("وين أنت؟ تعال", com.offlinetranslator.app.core.SpeechHold.join("وين أنت؟", "تعال", Lang.AR))
    }
}
