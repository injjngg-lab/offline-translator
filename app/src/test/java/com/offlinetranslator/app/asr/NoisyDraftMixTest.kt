package com.offlinetranslator.app.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 吵时英语草稿“小模型出字 + Nano 核”（发热方案 A，D-009S） */
class NoisyDraftMixTest {
    private fun audio(sec: Double, seed: Float = 0.1f) = FloatArray((sec * 16000).toInt()) { seed + it * 1e-6f }

    @Test fun firstBeatsShowSmallModelAndTranslateNothing() {
        val m = NoisyDraftMix()
        val a = audio(0.5)
        m.begin(a)
        assertFalse(m.shouldCheck(a, "the chief"))
        // 刚说出口的最后一个词先不显示；只有一个词时照样显示，第一个字不晚出
        assertEquals("the", m.compose("the chief"))
        assertEquals("the", m.compose("the"))
        assertEquals("", m.verified)
    }

    @Test fun checksAtClauseEndOrEveryOneAndHalfSeconds() {
        val m = NoisyDraftMix()
        val a1 = audio(1.0)
        m.begin(a1)
        assertTrue("说完一个小半句就核", m.shouldCheck(a1, "the chief, then"))
        m.checked(a1, "The chief then", "the chief, then")
        val a2 = audio(2.0)
        m.begin(a2)
        assertFalse("同样的标点数、离上次 1 秒：不核", m.shouldCheck(a2, "the chief, then called"))
        val a3 = audio(2.6)
        m.begin(a3)
        assertTrue("离上次 1.6 秒：核", m.shouldCheck(a3, "the chief, then called him"))
    }

    @Test fun composeKeepsNanoWordsAndAppendsNewSmallModelTail() {
        val m = NoisyDraftMix()
        val a = audio(1.6)
        m.begin(a)
        m.checked(a, "The lawsuit was breached", "the lawsuit was preached")
        val b = audio(2.0)
        m.begin(b)
        // 小模型这拍把前面又认得不一样（preached），后面多了两个词：前面用 Nano 的，只接新尾巴
        // 新尾巴最后一个词（sued）先不显示
        assertEquals("The lawsuit was breached and", m.compose("the lawsuit was preached and sued"))
        assertEquals("The lawsuit was breached", m.verified)
    }

    @Test fun newSegmentResets() {
        val m = NoisyDraftMix()
        val a = audio(1.6)
        m.begin(a)
        m.checked(a, "hello there", "hello there")
        val b = audio(0.5, seed = 0.5f)
        m.begin(b)
        assertEquals("", m.verified)
        assertEquals("next", m.compose("next one"))
    }

    @Test fun tailAlignsByWordsNotCharacters() {
        val w = NoisyDraftMix::words
        assertEquals(listOf("over", "there."), NoisyDraftMix.tail(w("uh the man went over there."), w("the man went")))
        assertEquals(listOf("c"), NoisyDraftMix.tail(w("a b c"), w("x y")).takeLast(1))
        assertEquals(w("a b"), NoisyDraftMix.tail(w("a b"), emptyList()))
    }

    /** D-016D：Nano 比小模型多听出词时，接尾巴不能把词重复一遍（真机“of of these”） */
    @Test fun joinDoesNotRepeatWords() {
        val m = NoisyDraftMix()
        val a = audio(3.5)
        m.begin(a)
        m.checked(a, "Every single day in China, 8,000 of", "every single day in China 8,000")
        assertEquals("Every single day in China, 8,000 of these", m.compose("every single day in China 8,000 of these group"))
    }

    /** D-016D：Nano 听到一半先猜的最后一个词先不显示；说完的句子、只有一个词的照样显示 */
    @Test fun nanoLastWordWaitsUnlessSentenceEnded() {
        val m = NoisyDraftMix()
        val a = audio(1.6)
        m.begin(a)
        m.checked(a, "And the tipping lever", "and the tipping liver")
        assertEquals("And the tipping", m.compose("and the tipping liver"))
        assertEquals("And the tipping lever", m.verified)
        assertEquals("It is a blur.", NoisyDraftMix.settled("It is a blur."))
        assertEquals("Wow", NoisyDraftMix.settled("Wow"))
        assertEquals("", NoisyDraftMix.settled(""))
    }
}
