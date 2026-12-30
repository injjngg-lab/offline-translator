package com.offlinetranslator.app

import com.offlinetranslator.app.asr.SpeechRecognizer
import com.offlinetranslator.app.core.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LangTest {
    @Test
    fun fiveLanguagesWithUniqueCodes() {
        assertEquals(listOf("zh", "en", "ja", "vi", "th", "ko", "lo", "hi", "ms", "ar", "ru", "es", "pt", "fr", "de", "id", "tl", "tr", "it", "fa", "bn", "ur"), Lang.entries.map { it.code })
        Lang.entries.forEach { assertEquals(it, Lang.fromCode(it.code)) }
        assertEquals(Lang.FR, Lang.fromCode("fr"))
        assertEquals(Lang.DE, Lang.fromCode("de"))
        assertEquals(Lang.ID, Lang.fromCode("id"))
        assertEquals(Lang.TL, Lang.fromCode("tl"))
        assertEquals(Lang.UR, Lang.fromCode("ur"))
        assertNull(Lang.fromCode("xx"))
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

/** R94（用户 12-25）：点了哪个语言的按钮，就只能出那个语言。中文为主，七种语言都查，含啊、哦、嗯这类短声音 */
class PickedLanguageOnlyTest {
    private fun clean(text: String, lang: Lang) = com.offlinetranslator.app.asr.SpeechRecognizer.cleanup(text, lang)
    private val kana = Regex("[\\u3041-\\u3096\\u30a1-\\u30fa]")
    private val hangul = Regex("[\\uac00-\\ud7a3]")
    private val han = Regex("[\\u4e00-\\u9fff]")
    private val thai = Regex("[\\u0e00-\\u0e7f]")

    @Test
    fun senseVoiceIsToldThePickedLanguage() {
        fun l(x: Lang?) = com.offlinetranslator.app.asr.SpeechRecognizer.senseVoiceLang(x)
        assertEquals(listOf("zh", "ja", "ko"), listOf(l(Lang.ZH), l(Lang.JA), l(Lang.KO)))
        assertEquals("自动模式要靠它判断语种", "auto", l(null))
        assertEquals("固定英语会在噪声里多编词", "auto", l(Lang.EN))
    }

    @Test
    fun chineseButtonNeverShowsJapaneseOrKorean() {
        assertEquals("", clean("<|ja|>うん。", Lang.ZH))
        assertEquals("", clean("そう。", Lang.ZH))
        assertEquals("", clean("ครับ", Lang.ZH))
        assertEquals("谁?", clean("저기谁?", Lang.ZH))
        // 中文的短声音、夹英文词照常
        for (t in listOf("啊。", "哦。", "嗯。", "啊哦。", "OK", "我用WiFi", "3点见")) assertEquals(t, clean(t, Lang.ZH))
    }

    @Test
    fun everyButtonShowsOnlyItsOwnScript() {
        val short = listOf("啊哦。", "嗯。", "ええ。", "うん。", "저기.", "응.", "ครับ", "Oh.", "ừ")
        val banned = mapOf(
            Lang.ZH to listOf(kana, hangul, thai), Lang.EN to listOf(kana, hangul, thai, han), Lang.JA to listOf(hangul, thai),
            Lang.KO to listOf(kana, han, thai), Lang.VI to listOf(kana, hangul, thai, han), Lang.TH to listOf(kana, hangul, han),
            Lang.LO to listOf(kana, hangul, han),
        )
        for ((lang, bad) in banned) for (t in short + short.joinToString("")) {
            val out = clean(t, lang)
            for (r in bad) org.junit.Assert.assertFalse("点${lang.zhLabel}却出了 $out（$t）", r.containsMatchIn(out))
        }
        // 各语言自己的字不受影响
        for ((lang, t) in listOf(Lang.JA to "うん、大丈夫。", Lang.KO to "응, 괜찮아.", Lang.TH to "ครับ", Lang.LO to "ສະບາຍດີ", Lang.VI to "Ừ, được.", Lang.EN to "Oh, okay."))
            assertEquals(t, clean(t, lang))
        assertEquals("老挝语没下专用模型时用泰语模型，出泰文不能丢", "ครับ", clean("ครับ", Lang.LO))
    }

    @Test
    fun promptLeftoversAreDropped() {
        assertEquals("", clean("user", Lang.ZH))
        assertEquals("你好", clean("language Chinese你好", Lang.ZH))
        assertEquals("user", clean("user", Lang.EN))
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

    /** 12-25 各语言排查：夹英文词、标成第三种语言时，日语韩语和中文一样不能整句被当成英语 */
    @Test
    fun mixedOrThirdScriptIsNotEnglish() {
        assertEquals(Lang.JA, pick("<|en|>", "この presentation はいい", Lang.JA, Lang.EN))
        assertEquals(Lang.KO, pick("<|en|>", "그 morning 회의", Lang.EN, Lang.KO))
        assertEquals(Lang.EN, pick("<|en|>", "good morning", Lang.JA, Lang.EN))
        assertEquals(Lang.ZH, pick("<|ko|>", "저기 가자", Lang.ZH, Lang.EN))
        val r = com.offlinetranslator.app.asr.SpeechRecognizer
        assertEquals(Lang.KO, r.pickLangWhisperChecked("ja", "<|ko|>", Lang.KO, Lang.LO))
        assertEquals(Lang.LO, r.pickLangWhisperChecked("th", "<|ko|>", Lang.KO, Lang.LO))
        assertEquals(Lang.LO, r.pickLangWhisperChecked("ja", "<|yue|>", Lang.KO, Lang.LO))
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
        // SenseVoice 标成这一对以外的语言：Whisper 说是中文就按中文（12-25：吵时 40% 的中文因此整句被当成越南语），否则算对方语言
        assertEquals(Lang.ZH, r.pickLangAssisted("<|en|>", "Nng eye", "zh", Lang.ZH, Lang.VI))
        assertEquals(Lang.JA, r.pickLangAssisted("<|ko|>", "", "ja", Lang.VI, Lang.JA))
        assertEquals(Lang.VI, r.pickLangAssisted("<|en|>", "Nng eye", "vi", Lang.ZH, Lang.VI))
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
        // 12-30 乌尔都语：选的是乌尔都语时 ur/hi 都归乌尔都语；没选乌尔都语时照旧归印地语；两种都选时各认各的
        assertEquals(Lang.UR, r.pickLangWhisper("ur", Lang.ZH, Lang.UR))
        assertEquals(Lang.UR, r.pickLangWhisper("hi", Lang.ZH, Lang.UR))
        assertEquals(Lang.ZH, r.pickLangWhisper("zh", Lang.ZH, Lang.UR))
        assertEquals(Lang.UR, r.pickLangWhisper("ur", Lang.HI, Lang.UR))
        assertEquals(Lang.HI, r.pickLangWhisper("hi", Lang.HI, Lang.UR))
        // 土耳其、意大利、波斯、孟加拉语：自己的代码和常被标成的近亲语种
        assertEquals(Lang.TR, r.pickLangWhisper("az", Lang.ZH, Lang.TR))
        assertEquals(Lang.IT, r.pickLangWhisper("it", Lang.ES, Lang.IT))
        assertEquals(Lang.ES, r.pickLangWhisper("es", Lang.ES, Lang.IT))
        assertEquals(Lang.FA, r.pickLangWhisper("ps", Lang.EN, Lang.FA))
        assertEquals(Lang.BN, r.pickLangWhisper("bn", Lang.ZH, Lang.BN))
        assertEquals(Lang.EN, r.pickLangWhisper("en", Lang.EN, Lang.BN))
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
        // 12-25 各语言排查：一个字就是完整回答的（是、不、好、有），以前显示“没听清”
        for (t in listOf("네.", "왜?", "응", "ดี", "มี", "ບໍ່", "ừ", "3")) org.junit.Assert.assertFalse(t, unclear(t))
        for (t in listOf("그.", "어", "อืม", "ອືມ", "Ừm")) org.junit.Assert.assertTrue(t, unclear(t))
        org.junit.Assert.assertFalse(unclear("10"))
    }
}

class ArabicLangTest {
    @Test
    fun onlyArabicScriptIsRightToLeft() {
        // 阿拉伯字母写的语言从右往左：阿拉伯语，以及第一拨扩充的波斯语、乌尔都语
        assertEquals(listOf(Lang.AR, Lang.FA, Lang.UR), Lang.entries.filter { it.rtl })
        assertEquals("阿拉伯语", Lang.AR.chineseName)
        assertEquals("Arabic", Lang.AR.englishName)
    }

    @Test
    fun arabicHalvesJoinWithArabicComma() {
        assertEquals("لو سمحت، وين المترو", com.offlinetranslator.app.core.SpeechHold.join("لو سمحت", "وين المترو", Lang.AR))
        assertEquals("وين أنت؟ تعال", com.offlinetranslator.app.core.SpeechHold.join("وين أنت؟", "تعال", Lang.AR))
    }

    /** 中英轮流说（D-004D）：含糊、很短的英语被 SenseVoice 判成中文时，用英语的快模型核对；正常的中文不多听 */
    @Test
    fun shortEnglishToldAsChineseIsCheckedAgain() {
        assertFalse(SpeechRecognizer.fewHan("<|zh|>", "我觉得有些地区高三的学生是可以复读的", 4f))
        assertTrue(SpeechRecognizer.fewHan("<|zh|>", "嗯", 0.6f))
        assertTrue(SpeechRecognizer.fewHan("<|zh|>", "他说好", 2.4f))
        assertTrue(SpeechRecognizer.fewHan("<|ko|>", "그래", 1f))
        assertTrue(SpeechRecognizer.latinOnly("yeah right"))
        assertFalse(SpeechRecognizer.latinOnly("OK 好"))
        assertFalse(SpeechRecognizer.latinOnly("OK"))
        // 真的是“嗯”“好的”，英语模型没出字：还是中文
        assertFalse(SpeechRecognizer.moreEnglish("<|zh|>", "好的", ""))
        assertTrue(SpeechRecognizer.moreEnglish("<|zh|>", "嗯", "Yeah."))
        assertTrue(SpeechRecognizer.moreEnglish("<|zh|>", "他说好的", "I said it was all right."))
        assertFalse(SpeechRecognizer.moreEnglish("<|zh|>", "他说好的", "Tess how the."))
    }
}
