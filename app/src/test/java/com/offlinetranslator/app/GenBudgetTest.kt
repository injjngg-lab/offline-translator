package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.GenBudget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 每段译文的生成上限：中/日/韩 → 老挝/印地要给够（全面审查 12-24：以前按字数 × 3，长句译文被截断） */
class GenBudgetTest {
    private val zh30 = "我们明天早上八点在酒店大堂集合然后一起坐车去机场可以吗"   // 约 30 个字

    @Test
    fun zhToLaoGetsEnoughRoom() {
        // 同样意思的老挝译文约是中文字数的 5–7 倍词元
        assertTrue(GenBudget.maxTokens(zh30, Lang.ZH, Lang.LO) >= zh30.length * 7)
        assertTrue(GenBudget.maxTokens(zh30, Lang.ZH, Lang.HI) >= zh30.length * 7)
        assertTrue(GenBudget.maxTokens(zh30, Lang.JA, Lang.LO) >= zh30.length * 7)
        assertEquals(96, GenBudget.maxTokens("好", Lang.ZH, Lang.LO))
        assertEquals(400, GenBudget.maxTokens(zh30.repeat(3), Lang.ZH, Lang.LO))   // 上限不变（上下文 1024）
    }

    @Test
    fun otherDirectionsUnchanged() {
        assertEquals((zh30.length * 3).coerceIn(64, 400), GenBudget.maxTokens(zh30, Lang.ZH, Lang.EN))
        assertEquals((zh30.length * 3).coerceIn(64, 400), GenBudget.maxTokens(zh30, Lang.ZH, Lang.TH))
        assertEquals(64, GenBudget.maxTokens("好", Lang.ZH, Lang.EN))
        val en = "Shall we meet in the hotel lobby at eight tomorrow morning and take the bus together?"
        assertEquals((en.length * 3).coerceIn(64, 400), GenBudget.maxTokens(en, Lang.EN, Lang.LO))
        assertEquals(400, GenBudget.maxTokens(en.repeat(3), Lang.LO, Lang.ZH))
    }
}
