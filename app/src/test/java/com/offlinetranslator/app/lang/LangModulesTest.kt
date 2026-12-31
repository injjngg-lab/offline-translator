package com.offlinetranslator.app.lang

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.PauseDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 各语言模块（docs/lang/README.md）：每种语言都登记了、按钮文字齐全、搬过来的数值和搬之前一样 */
class LangModulesTest {
    @Test
    fun everyLangHasItsOwnModule() {
        Lang.entries.forEach { l ->
            assertTrue("$l 没在 lang/Langs.kt 登记", l in Langs.registered())
            assertEquals(l, Langs.of(l).lang)
        }
    }

    @Test
    fun partnerTextsFilledAndInOwnLanguage() {
        Lang.entries.forEach { l ->
            val ui = Langs.of(l).ui
            listOf(ui.tapToSpeak, ui.listening, ui.holdToSpeak, ui.releaseToFinish, ui.unclearHint, ui.failedHint, ui.closeLabel)
                .forEach { assertFalse("$l 有空的按钮文字", it.isBlank()) }
            assertEquals(ui.tapToSpeak, l.tapToSpeak)
        }
        // 抽查几条和搬之前（core/Lang.kt）一样
        assertEquals("点击说话", Lang.ZH.tapToSpeak)
        assertEquals("Tap to speak", Lang.EN.tapToSpeak)
        assertEquals("แตะเพื่อพูด", Lang.TH.tapToSpeak)
        assertEquals("Нажмите, чтобы говорить", Lang.RU.tapToSpeak)
        // 每种语言的文字各不相同（没有整段复制错）
        assertEquals(Lang.entries.size, Lang.entries.map { it.tapToSpeak }.toSet().size)
    }

    @Test
    fun movedValuesUnchanged() {
        assertEquals(0.8f, PauseDefaults.secondsFor(Lang.ZH))
        assertEquals(0.8f, PauseDefaults.secondsFor(Lang.EN))
        assertEquals(0.7f, PauseDefaults.secondsFor(Lang.KO))
        listOf(Lang.JA, Lang.VI, Lang.TH, Lang.LO).forEach { assertEquals(0.6f, PauseDefaults.secondsFor(it)) }
        listOf(Lang.HI, Lang.MS, Lang.AR, Lang.RU).forEach { assertEquals(PauseDefaults.FALLBACK, PauseDefaults.secondsFor(it)) }
        assertTrue(Lang.AR.rtl)
        assertEquals(listOf(Lang.AR, Lang.FA, Lang.UR), Lang.entries.filter { it.rtl })
        assertEquals("id", Langs.of(Lang.MS).ttsLangCode)
        Lang.entries.filter { it != Lang.MS }.forEach { assertEquals(it.code, Langs.of(it).ttsLangCode) }
    }

    @Test
    fun beforeMtCleansOnlyZhEn() {
        assertEquals("a b", Langs.of(Lang.VI).beforeMt("a b"))
        assertEquals(com.offlinetranslator.app.asr.EnDisfluency.clean("uh I I want it"), Langs.of(Lang.EN).beforeMt("uh I I want it"))
        assertEquals(com.offlinetranslator.app.asr.ZhDisfluency.clean("我我我想要"), Langs.of(Lang.ZH).beforeMt("我我我想要"))
    }

    @Test
    fun ttsTextSameAsBefore() {
        listOf("en", "zh", "ja", "ko", "vi", "th", "lo").forEach { c ->
            val l = Lang.fromCode(c)!!
            assertEquals(com.offlinetranslator.app.tts.NumberSpoken.verbalize("3 点 15", c), Langs.of(l).ttsText("3 点 15"))
        }
        assertEquals(com.offlinetranslator.app.tts.ArabicSpoken.verbalize("12"), Langs.of(Lang.AR).ttsText("12"))
        assertEquals(com.offlinetranslator.app.tts.RussianSpoken.verbalize("12"), Langs.of(Lang.RU).ttsText("12"))
        assertEquals(com.offlinetranslator.app.lang.hi.HiSpoken.verbalize("12"), Langs.of(Lang.HI).ttsText("12"))   // D-001MC 起印地语数字写成数词
        assertEquals(com.offlinetranslator.app.lang.ms.MsSpoken.verbalize("12"), Langs.of(Lang.MS).ttsText("12"))
    }

    /** 第二批搬进各语言模块的值，和搬之前公共代码里写死的逐项一样（TurnWindow / Translators，PR 218 之后） */
    @Test
    // 只核对第二批搬过来的那几种语言；之后新加的语言有自己的值，不进这张表（各语言解耦）
    fun batch2ValuesUnchanged() {
        val short = setOf(Lang.ZH, Lang.VI, Lang.EN, Lang.JA)
        Lang.entries.forEach {
            assertEquals(it.code, if (it in short) com.offlinetranslator.app.core.TurnWindow.SHORT_OPEN_SECONDS else com.offlinetranslator.app.core.TurnWindow.MAX_OPEN_SECONDS,
                com.offlinetranslator.app.core.TurnWindow.openSecondsFor(it))
        }
        assertEquals(setOf(Lang.ZH, Lang.JA, Lang.TH, Lang.LO), Lang.entries.filter { com.offlinetranslator.app.core.TurnWindow.isTight(it) }.toSet())
        assertEquals(setOf(Lang.ZH, Lang.JA), Lang.entries.filter { Langs.of(it).joinWithoutSpace }.toSet())
        mapOf(Lang.ZH to 1, Lang.JA to 1, Lang.TH to 1, Lang.LO to 3).let { want -> assertEquals(want, Lang.entries.mapNotNull { l -> Langs.of(l).charsPerUnit?.let { l to it } }.toMap().filterKeys { it in want.keys }) }
        val neg = mapOf(
            Lang.EN to "\\b(?:not|no|never|cannot)\\b|n't",
            Lang.ZH to "[不没別别未]",
            Lang.JA to "ません|なかっ|ない",
            Lang.KO to "(?<!\\p{L})(?:못|안(?!\\p{L})|안(?=[돼되된해했할])|마세요|마십시오|마라|마요|말아)|않|없|아니|지마",
            Lang.VI to "(?<![\\p{L}])(?:không|chưa|chẳng|đừng)(?![\\p{L}])",
            Lang.TH to "ไม่|อย่า|ห้าม|มิได้|เปล่า",
            Lang.LO to "ບໍ່|ຢ່າ",
            Lang.RU to "(?<![\\p{L}])(?:не|нет|ни|нельзя|никогда|никто|ничего)(?![\\p{L}])",
            Lang.HI to "(?<![\\p{L}\\p{M}])(?:नहीं|नही|मत)(?![\\p{L}\\p{M}])",   // D-001HM（PR 222）新加，不是搬过来的
            Lang.MS to "(?<![\\p{L}])(?:tidak|tak|takde|tiada|bukan|jangan|belum)(?![\\p{L}])",
            Lang.AR to "(?<![\\p{L}\\p{M}])[وف]?(?:لا|لم|لن|ليس|ليست|لست|غير|ما|مش|مو|مب|مفيش|مافي|ماكو|بلاش)(?![\\p{L}\\p{M}])",
            // 第一拨扩充语言（PR 234）自带的否定词
            Lang.TR to "(?<![\\p{L}\\p{M}])(?:değil\\p{L}*|yok\\p{L}*|hayır|hiç\\p{L}*|asla|\\p{L}{2,}(?:mıyor|miyor|muyor|müyor|madı|medi|mamış|memiş|mayacak|meyecek|mayın|meyin)\\p{L}*)(?![\\p{L}\\p{M}])",
            Lang.IT to "(?<![\\p{L}\\p{M}])(?:non|né|mai|niente|nessun[oa]?|nulla|neanche|nemmeno|neppure)(?![\\p{L}\\p{M}])",
            Lang.FA to "(?<![\\p{L}\\p{M}])(?:نه|نیست\\p{L}*|هیچ\\p{L}*|نمی[\\u200C ]?\\p{L}+|نباید|نکن\\p{L}*|ندار\\p{L}*|نخواه\\p{L}*|نشد\\p{L}*|نبود\\p{L}*)(?![\\p{L}\\p{M}])",
            Lang.BN to "(?<![\\p{L}\\p{M}])(?:না|নয়|নয়|নেই|নাই|নি|কখনো|কখনও)(?![\\p{L}\\p{M}])",
            Lang.UR to "(?<![\\p{L}\\p{M}])(?:نہیں|نہ|مت|کبھی)(?![\\p{L}\\p{M}])",
        )
        assertEquals(neg, Lang.entries.mapNotNull { l -> Langs.of(l).negation?.let { l to it.pattern } }.toMap().filterKeys { it in neg.keys })
        mapOf(Lang.JA to "ません|なかっ|ない", Lang.TH to "ไม่|อย่า|ห้าม|มิได้|เปล่า", Lang.LO to "ບໍ່|ຢ່າ").let { want ->
            assertEquals(want, Lang.entries.mapNotNull { l -> Langs.of(l).atomicNegation?.let { l to it } }.toMap().filterKeys { it in want.keys }) }
        val greet = mapOf(Lang.ZH to "你好", Lang.JA to "こんにちは", Lang.KO to "안녕하세요", Lang.VI to "Xin chào", Lang.TH to "สวัสดี", Lang.LO to "ສະບາຍດີ", Lang.RU to "Здравствуйте", Lang.AR to "مرحبا",
            Lang.TR to "Merhaba", Lang.IT to "Ciao", Lang.FA to "سلام", Lang.BN to "নমস্কার", Lang.UR to "السلام علیکم")   // 第一拨扩充语言（PR 234）自带的预热句   // 阿拉伯语那句是第十三批原有的预热句
        assertEquals(greet, Lang.entries.mapNotNull { l -> Langs.of(l).greeting?.let { l to it } }.toMap().filterKeys { it in greet.keys })
        val T = com.offlinetranslator.app.mt.OfflineTranslator
        assertEquals("，使用敬语（-요/-습니다 结尾）", T.formalityNote(Lang.ZH, Lang.KO, "polite"))
        assertEquals("，使用半语（平语，不用 -요/-습니다）", T.formalityNote(Lang.ZH, Lang.KO, "casual"))
        assertEquals("，使用敬体（です/ます）", T.formalityNote(Lang.ZH, Lang.JA, "polite"))
        assertEquals("，使用简体（普通体，不用です/ます）", T.formalityNote(Lang.ZH, Lang.JA, "casual"))
        assertEquals("", T.formalityNote(Lang.EN, Lang.JA, "polite"))
        assertEquals("", T.formalityNote(Lang.ZH, Lang.VI, "polite"))
        // 译文收尾：老挝语换写泰文，别的语言中文数字 + 中日全角标点
        Lang.entries.filter { it != Lang.LO }.forEach { l ->
            listOf("三点十五分, ok?", "Tôi có 3 cái.").forEach { t ->
                assertEquals(com.offlinetranslator.app.mt.CjkPunct.fix(l, com.offlinetranslator.app.asr.ZhNumbers.out(l, t)), Langs.of(l).finishMt(t))
            }
        }
        assertEquals(com.offlinetranslator.app.core.LaoText.out("ສະບາຍດີ ไม่"), Langs.of(Lang.LO).finishMt("ສະບາຍດີ ไม่"))
    }

    /**
     * 第三批（12-31）：识别/朗读主模型、SenseVoice/Whisper 语种分工、识别后处理从 ModelCatalog、SpeechRecognizer 搬进各语言模块。
     * 下面是搬之前公共代码里写死的表，原样抄来逐项比（只比这些语言，后加的语言不受影响）。
     */
    @Test
    fun batch3ValuesUnchanged() {
        val m = com.offlinetranslator.app.model.ModelCatalog
        val std = com.offlinetranslator.app.core.QualityTier.STANDARD
        val high = com.offlinetranslator.app.core.QualityTier.HIGH
        val oldStd = mapOf(
            Lang.ZH to m.ASR_ZH_XM, Lang.EN to m.ASR_EN_VNX, Lang.JA to m.ASR_JA_HAAS15, Lang.KO to m.ASR_KO_TINY, Lang.VI to m.ASR_VI,
            Lang.TH to m.ASR_TH, Lang.HI to m.ASR_HI, Lang.MS to m.ASR_MS, Lang.LO to m.ASR_LO_TINY, Lang.AR to m.ASR_KO_COHERE_NANO,
            Lang.RU to m.ASR_RU, Lang.ID to m.ASR_OMNI_300M, Lang.TL to m.ASR_TL_FC,
        )
        val oldHigh = mapOf(
            Lang.ZH to m.ASR_ZH_XM, Lang.EN to (if (m.en2b()) m.ASR_EN_COHERE else m.ASR_EN_COHERE_NANO), Lang.JA to m.ASR_JA_HAAS15,
            Lang.KO to m.ASR_KO_TINY, Lang.VI to m.ASR_VI, Lang.TH to m.ASR_TH, Lang.HI to m.ASR_HI, Lang.MS to m.ASR_MS, Lang.LO to m.ASR_LO_TINY,
            Lang.AR to (if (m.AR_USE_COHERE) m.ASR_AR_COHERE else m.ASR_KO_COHERE_NANO), Lang.RU to m.ASR_RU_HQ, Lang.ID to m.ASR_OMNI_1B, Lang.TL to m.ASR_TL_FC,
        )
        oldStd.forEach { (l, p) -> assertEquals("$l 标准档识别", p.id, m.asrPackFor(l, std).id) }
        oldHigh.forEach { (l, p) -> assertEquals("$l 高质量档识别", p.id, m.asrPackFor(l, high).id) }
        try {
            m.tinyBroken = true
            assertEquals(m.ASR_SENSEVOICE.id, m.asrPackFor(Lang.KO, std).id)
            assertEquals(m.ASR_KO_COHERE_NANO.id, m.asrPackFor(Lang.KO, high).id)
            assertEquals(m.ASR_LO.id, m.asrPackFor(Lang.LO, std).id)
            assertEquals(m.ASR_LO.id, m.asrPackFor(Lang.LO, high).id)
        } finally { m.tinyBroken = false }
        try {
            m.cohere2bBroken = true
            assertEquals(m.ASR_KO_COHERE_NANO.id, m.asrPackFor(Lang.AR, high).id)
            assertEquals(m.ASR_EN_COHERE_NANO.id, m.asrPackFor(Lang.EN, high).id)
        } finally { m.cohere2bBroken = false }
        val oldTts = mapOf(
            Lang.EN to m.TTS_EN, Lang.VI to m.TTS_VI, Lang.ZH to m.TTS_ZH, Lang.TH to m.TTS_TH, Lang.LO to m.TTS_LO_MMS, Lang.TL to m.TTS_TL_MMS,
        ) + listOf(Lang.JA, Lang.KO, Lang.HI, Lang.MS, Lang.AR, Lang.RU, Lang.ES, Lang.PT, Lang.FR, Lang.DE, Lang.ID).associateWith { m.TTS_SUPERTONIC }
        oldTts.forEach { (l, p) -> assertEquals("$l 朗读", p.id, m.ttsPackFor(l)?.id) }

        assertEquals(setOf(Lang.ZH, Lang.EN, Lang.JA, Lang.KO), m.SENSEVOICE_LANGS)
        assertEquals(setOf(Lang.VI, Lang.TH), m.WHISPER_ASSIST_LANGS)
        val oldLid = setOf(Lang.LO, Lang.HI, Lang.MS, Lang.AR, Lang.RU, Lang.ES, Lang.PT, Lang.FR, Lang.DE, Lang.ID, Lang.TL) +
            Lang.entries.filter { Langs.of(it).whisperCodes != null }
        assertEquals(oldLid, m.WHISPER_LID_LANGS)
        val sv = com.offlinetranslator.app.asr.SpeechRecognizer
        Lang.entries.forEach { l ->
            val want = if (l == Lang.ZH || l == Lang.JA || l == Lang.KO) l.code else sv.AUTO_LANG
            assertEquals("$l SenseVoice 语种", want, sv.senseVoiceLang(l))
        }
        val near = mapOf(
            Lang.HI to setOf("hi", "ur"), Lang.LO to setOf("lo", "th", "km", "vi"), Lang.MS to setOf("ms", "id", "jw", "jv", "su"),
            Lang.ES to setOf("es", "gl", "ca", "pt", "it"), Lang.PT to setOf("pt", "gl", "es", "it"), Lang.FR to setOf("fr", "oc", "br", "ht", "ca"),
            Lang.DE to setOf("de", "lb", "nl", "yi", "af"), Lang.ID to setOf("id", "ms", "jw", "jv", "su"), Lang.TL to setOf("tl", "fil", "id", "ms", "jw"),
        )
        near.forEach { (l, w) -> assertEquals("$l Whisper 近亲代码", w, Langs.of(l).whisperNear) }
        listOf(Lang.EN, Lang.JA, Lang.VI, Lang.TH, Lang.AR, Lang.RU, Lang.ZH, Lang.KO).forEach { assertEquals(null, Langs.of(it).whisperNear) }
        mapOf(Lang.EN to "en", Lang.KO to "ko", Lang.VI to "vi", Lang.ES to "es", Lang.PT to "pt", Lang.FR to "fr", Lang.DE to "de")
            .forEach { (l, c) -> assertEquals(c, Langs.of(l).cohereLang) }
        assertEquals(setOf(Lang.ZH, Lang.JA, Lang.TH, Lang.KO, Lang.LO, Lang.HI), Lang.entries.filter { Langs.of(it).asrKeepCase }.toSet())
        assertEquals(setOf(Lang.ZH, Lang.KO), Lang.entries.filter { Langs.of(it).asrPromptEcho }.toSet())
        // 去外文：中文去假名谚文泰老、日语去谚文泰老、韩语去假名汉字泰老、泰老去假名谚文汉字，其余都去
        val mix = "中かな한ไทยລາວabc1"
        val drop = mapOf(Lang.ZH to "中abc1", Lang.JA to "中かなabc1", Lang.KO to "한abc1", Lang.TH to "ไทยລາວabc1", Lang.LO to "ไทยລາວabc1")
        Lang.entries.forEach { l -> assertEquals("$l 去外文", drop[l] ?: "abc1", sv.dropForeign(mix, l).replace(" ", "")) }
    }
}
