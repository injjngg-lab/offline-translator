package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.Turn
import com.offlinetranslator.app.mt.VnxContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** D-002N：快模型带前两句对话（和 tests/mt_big/run_eval.py 的 vnx_context 一致） */
class VnxContextTest {
    private val no = { _: Turn -> false }
    private val ask = Turn(Lang.EN, "Can I try this on?", "我能试穿吗？", fresh = true)
    private val size = Turn(Lang.ZH, "可以，你穿什么码？", "Sure, what size are you?", fresh = true)

    @Test
    fun usesBothSidesInTheRightLanguage() {
        // 接着翻英语：对方说的中文那句，用它的英语译文当原文、中文原话当译文
        val c = VnxContext.of(listOf(ask, size), Lang.EN, no)!!
        assertEquals("Can I try this on? ◆ Sure, what size are you? ◆ ", c.source)
        assertEquals("我能试穿吗？ ◆ 可以，你穿什么码？ ◆", c.target)
    }

    @Test
    fun onlyLastTwo() {
        val c = VnxContext.of(listOf(Turn(Lang.EN, "Hi", "你好", fresh = true), ask, size), Lang.ZH, no)!!
        assertEquals("我能试穿吗？ ◆ 可以，你穿什么码？ ◆ ", c.source)
    }

    @Test
    fun oldAdultLongOrEmptyTurnsAreNotUsed() {
        assertNull(VnxContext.of(emptyList(), Lang.EN, no))
        assertNull(VnxContext.of(listOf(ask.copy(fresh = false)), Lang.EN, no))
        assertNull(VnxContext.of(listOf(ask.copy(translation = "")), Lang.EN, no))
        assertNull(VnxContext.of(listOf(ask), Lang.EN) { true })
        assertNull(VnxContext.of(listOf(size.copy(source = "好".repeat(41))), Lang.EN, no))
        // 中间隔了一句不能带的：更早的也不带
        assertNull(VnxContext.of(listOf(ask, size.copy(fresh = false)), Lang.EN, no))
        assertEquals("Sure, what size are you? ◆ ", VnxContext.of(listOf(ask.copy(fresh = false), size), Lang.EN, no)!!.source)
    }

    @Test
    fun keepsOnlyThisSentence() {
        assertEquals("我穿中号。", VnxContext.own(" 我穿中号。 ◆ 好的"))
        assertEquals("我穿中号。", VnxContext.own("我穿中号。"))
    }
}
