package com.offlinetranslator.app

import com.offlinetranslator.app.asr.SpeechRecognizer
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.UserWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** B4（12-27）：我的词表 → 识别热词（英/越当热词，韩/老挝当 TinyASR 上下文偏向） */
class UserHotwordsTest {
    private fun w(form: String, src: Lang, adult: Boolean = false) = UserWords.Word(form, src, Lang.ZH, "x", adult = adult)

    @Test fun onlyThisLanguageAndAdultOnlyWhenIntimate() {
        val words = listOf(w("Douyin", Lang.EN), w("tuanbo room", Lang.EN), w("团播", Lang.ZH), w("thirst trap", Lang.EN, adult = true))
        assertEquals("Douyin/tuanbo room", SpeechRecognizer.userHotwords(words, Lang.EN, intimate = false))
        assertEquals("Douyin/tuanbo room/thirst trap", SpeechRecognizer.userHotwords(words, Lang.EN, intimate = true))
        assertNull(SpeechRecognizer.userHotwords(words, Lang.KO, intimate = true))
    }

    @Test fun vietnameseUppercaseEnglishAsciiOnlyAndCap() {
        assertEquals("LIVESTREAM NHÓM", SpeechRecognizer.userHotwords(listOf(w("livestream nhóm", Lang.VI)), Lang.VI, false))
        assertEquals("cafe", SpeechRecognizer.userHotwords(listOf(w("PC café", Lang.EN), w("cafe", Lang.EN)), Lang.EN, false))
        assertEquals("a b", SpeechRecognizer.userHotwords(listOf(w("a/b", Lang.EN)), Lang.EN, false))
        val many = (1..60).map { w("word$it", Lang.EN) }
        assertEquals(SpeechRecognizer.USER_HOT_MAX, SpeechRecognizer.userHotwords(many, Lang.EN, false)!!.split('/').size)
    }
}
