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
        assertEquals("12", Langs.of(Lang.HI).ttsText("12"))
    }
}
