package com.offlinetranslator.app

import com.offlinetranslator.app.core.BackgroundListen
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Message
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.core.UiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 切到后台继续听（R48，D-001B）：前台服务何时结束、通知栏写什么 */
class BackgroundListenTest {
    private val idle = UiState()
    private val listening = UiState(activeSide = Side.PARTNER)

    @Test fun keepsWhileListeningSpeakingOrBusy() {
        val k = BackgroundListen.Keeper(stopAfterMs = 6000)
        assertFalse(k.shouldStop(listening, 0))
        assertFalse(k.shouldStop(UiState(speaking = true), 100_000))
        assertFalse(k.shouldStop(UiState(busy = true), 200_000))
        assertFalse(k.shouldStop(UiState(autoListening = true), 300_000))
        // 刚停下：留几秒（最后半句还在识别、自动切换说话方的空档）
        assertFalse(k.shouldStop(idle, 305_999))
        assertTrue(k.shouldStop(idle, 306_000))
    }

    @Test fun gapBetweenTurnsDoesNotStop() {
        // 自动切换说话方：念完到开始听另一方之间几百毫秒没有在听
        val k = BackgroundListen.Keeper(stopAfterMs = 6000)
        assertFalse(k.shouldStop(UiState(activeSide = Side.ME, speaking = true), 0))
        assertFalse(k.shouldStop(idle, 300))
        assertFalse(k.shouldStop(UiState(activeSide = Side.PARTNER), 600))
        assertFalse(k.shouldStop(idle, 6_500))
    }

    @Test fun firstCheckGivesGrace() {
        // 服务刚起来时 startListening 可能还没把状态改成“在听”
        val k = BackgroundListen.Keeper(stopAfterMs = 6000)
        assertFalse(k.shouldStop(idle, 1_000))
        assertFalse(k.shouldStop(idle, 6_999))
        assertTrue(k.shouldStop(idle, 7_000))
    }

    @Test fun noticeShowsLatestTranslation() {
        val msgs = listOf(
            Message(1, Side.PARTNER, Lang.EN, Lang.ZH, "Where is gate 12?", "12 号登机口在哪？", MsgStatus.DONE),
            Message(2, Side.ME, Lang.ZH, Lang.EN, "嗯", "", MsgStatus.UNCLEAR),
        )
        val n = BackgroundListen.noticeText(listening.copy(messages = msgs), Lang.ZH, Lang.EN, micBlocked = false)
        assertTrue(n.title, n.title.startsWith("对话进行中"))
        assertTrue(n.title, n.title.contains("对方"))
        assertEquals("12 号登机口在哪？", n.line)
        assertEquals("Where is gate 12?\n→ 12 号登机口在哪？", n.expanded)
    }

    @Test fun noticeWhileTranslatingAndEmpty() {
        val m = Message(3, Side.PARTNER, Lang.EN, Lang.ZH, "Hello there", "", MsgStatus.TRANSLATING)
        val n = BackgroundListen.noticeText(listening.copy(messages = listOf(m)), Lang.ZH, Lang.EN, false)
        assertEquals("翻译中…", n.line)
        val e = BackgroundListen.noticeText(listening, Lang.ZH, Lang.EN, false)
        assertTrue(e.line, e.line.contains("切到其他应用也会继续翻译"))
    }

    @Test fun micBlockedNotice() {
        val n = BackgroundListen.noticeText(listening, Lang.ZH, Lang.EN, micBlocked = true)
        assertTrue(n.title, n.title.contains("麦克风被其他应用占用"))
        assertTrue(n.line, n.line.contains("自动继续"))
    }

    @Test fun clipsLongText() {
        val long = "很".repeat(200)
        val c = BackgroundListen.clip(long, BackgroundListen.MAX_LINE)
        assertEquals(BackgroundListen.MAX_LINE, c.length)
        assertTrue(c.endsWith("…"))
        assertEquals("a b", BackgroundListen.clip(" a\nb ", 10))
    }
}
