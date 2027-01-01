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
        val c = VnxContext.of(listOf(ask, size), Lang.EN, isAdult = no)!!
        assertEquals("Can I try this on? ◆ Sure, what size are you? ◆ ", c.source)
        assertEquals("我能试穿吗？ ◆ 可以，你穿什么码？ ◆", c.target)
    }

    @Test
    fun onlyLastTwo() {
        val c = VnxContext.of(listOf(Turn(Lang.EN, "Hi", "你好", fresh = true), ask, size), Lang.ZH, isAdult = no)!!
        assertEquals("我能试穿吗？ ◆ 可以，你穿什么码？ ◆ ", c.source)
    }

    @Test
    fun oldAdultLongOrEmptyTurnsAreNotUsed() {
        assertNull(VnxContext.of(emptyList(), Lang.EN, isAdult = no))
        assertNull(VnxContext.of(listOf(ask.copy(fresh = false)), Lang.EN, isAdult = no))
        assertNull(VnxContext.of(listOf(ask.copy(translation = "")), Lang.EN, isAdult = no))
        assertNull(VnxContext.of(listOf(ask), Lang.EN, isAdult = { true }))
        assertNull(VnxContext.of(listOf(size.copy(source = "好".repeat(41))), Lang.EN, isAdult = no))
        // 中间隔了一句不能带的：更早的也不带
        assertNull(VnxContext.of(listOf(ask, size.copy(fresh = false)), Lang.EN, isAdult = no))
        assertEquals("Sure, what size are you? ◆ ", VnxContext.of(listOf(ask.copy(fresh = false), size), Lang.EN, isAdult = no)!!.source)
    }

    @Test
    fun keepsOnlyThisSentence() {
        assertEquals("我穿中号。", VnxContext.own(" 我穿中号。 ◆ 好的"))
        assertEquals("我穿中号。", VnxContext.own("我穿中号。"))
    }

    @Test
    fun turnsFollowSetting() {
        // 用户 12-26“设置里可选前文几句结合”：0 句不带，1 句只带最近的一句，3 句最多带三句
        val h = listOf(Turn(Lang.EN, "Hi", "你好", fresh = true), ask, size)
        assertNull(VnxContext.of(h, Lang.EN, 0, no))
        assertEquals("Sure, what size are you? ◆ ", VnxContext.of(h, Lang.EN, 1, no)!!.source)
        assertEquals(3, VnxContext.of(h, Lang.EN, 3, no)!!.source.split("◆").size - 1)
    }
}
