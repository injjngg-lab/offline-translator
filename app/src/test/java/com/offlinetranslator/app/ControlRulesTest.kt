package com.offlinetranslator.app

import com.offlinetranslator.app.core.ControlRules
import com.offlinetranslator.app.core.ControlRules.QuickStart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 按钮和开关之间谁管谁（R93）：用户 12-24“全面核查软件各个按钮，选项” */
class ControlRulesTest {
    private fun speak(main: Boolean, listen: Boolean, listenSpeak: Boolean, ear: Boolean = false) =
        ControlRules.speakAllowed(main, listen, listenSpeak, ear)

    @Test fun 旁听页点成朗读开就念_不看对话页的总开关() {
        assertTrue(speak(main = false, listen = true, listenSpeak = true))
        assertTrue(speak(main = true, listen = true, listenSpeak = true))
    }

    @Test fun 旁听页点成不朗读就不念_总开关开着也不念() {
        assertFalse(speak(main = true, listen = true, listenSpeak = false))
        assertFalse(speak(main = false, listen = true, listenSpeak = false))
    }

    @Test fun 对话页只看朗读开关_旁听的设置不影响() {
        assertTrue(speak(main = true, listen = false, listenSpeak = false))
        assertFalse(speak(main = false, listen = false, listenSpeak = true))
    }

    @Test fun 耳机同传时走自己的念法() {
        for (m in listOf(true, false)) for (l in listOf(true, false)) for (s in listOf(true, false))
            assertFalse(speak(m, l, s, ear = true))
    }

    @Test fun 手动结束只管短按() {
        assertTrue(ControlRules.holdUntilTap(manualStop = true, pushToTalk = false, listenMode = false, auto = false))
        assertFalse("按住说话", ControlRules.holdUntilTap(true, pushToTalk = true, listenMode = false, auto = false))
        assertFalse("旁听", ControlRules.holdUntilTap(true, pushToTalk = false, listenMode = true, auto = false))
        assertFalse("连续对话", ControlRules.holdUntilTap(true, pushToTalk = false, listenMode = false, auto = true))
        assertFalse("没打开", ControlRules.holdUntilTap(false, pushToTalk = false, listenMode = false, auto = false))
    }

    @Test fun 自动切换说话方要朗读开着且不是手动结束() {
        assertTrue(ControlRules.autoSwitchWorks(speakEnabled = true, manualStop = false))
        assertFalse(ControlRules.autoSwitchWorks(speakEnabled = false, manualStop = false))
        assertFalse(ControlRules.autoSwitchWorks(speakEnabled = true, manualStop = true))
        // 12-31：只念一方时另一方说完不念，等不到“念完”，自动切换用不上
        assertFalse(ControlRules.autoSwitchWorks(true, false, com.offlinetranslator.app.core.Settings.SPEAK_PARTNER))
        assertFalse(ControlRules.autoSwitchWorks(true, false, com.offlinetranslator.app.core.Settings.SPEAK_MINE))
    }

    @Test fun 自动朗读念谁的话() {
        val me = com.offlinetranslator.app.core.Side.ME
        val other = com.offlinetranslator.app.core.Side.PARTNER
        val S = com.offlinetranslator.app.core.Settings
        assertTrue(ControlRules.speakSide(S.SPEAK_BOTH, me, false))
        assertTrue(ControlRules.speakSide(S.SPEAK_BOTH, other, false))
        assertTrue(ControlRules.speakSide(S.SPEAK_PARTNER, other, false))
        assertFalse(ControlRules.speakSide(S.SPEAK_PARTNER, me, false))
        assertTrue(ControlRules.speakSide(S.SPEAK_MINE, me, false))
        assertFalse(ControlRules.speakSide(S.SPEAK_MINE, other, false))
        // 旁听只有对方在说，看旁听自己的开关，不受它管
        assertTrue(ControlRules.speakSide(S.SPEAK_MINE, other, true))
    }

    @Test fun 一键开始停在旁听就接着旁听() {
        assertEquals(QuickStart.LISTEN_IN, ControlRules.quickStart(listenMode = true, canAutoDetect = true))
        assertEquals(QuickStart.LISTEN_IN, ControlRules.quickStart(listenMode = true, canAutoDetect = false))
        assertEquals(QuickStart.CONTINUOUS, ControlRules.quickStart(listenMode = false, canAutoDetect = true))
        assertEquals(QuickStart.MY_SIDE, ControlRules.quickStart(listenMode = false, canAutoDetect = false))
    }

    @Test fun 面对面时两个半屏的大字都是各自看得懂的语言() {
        for (view in listOf(1, 2)) {
            assertTrue("自己说的看原文", ControlRules.sourceMain(view, mine = true, faceToFace = true))
            assertFalse("别人说的看译文", ControlRules.sourceMain(view, mine = false, faceToFace = true))
        }
    }

    @Test fun 单屏的大字照设置来() {
        for (mine in listOf(true, false)) {
            assertFalse("默认突出译文", ControlRules.sourceMain(2, mine, faceToFace = false))
            assertTrue("突出原文", ControlRules.sourceMain(1, mine, faceToFace = false))
            assertEquals("自动", mine, ControlRules.sourceMain(0, mine, faceToFace = false))
            for (face in listOf(true, false)) {
                assertFalse("只译文", ControlRules.sourceMain(3, mine, face))
                assertTrue("只原文", ControlRules.sourceMain(4, mine, face))
            }
        }
    }

    @Test fun 设置没改就不写盘() {
        val w = ControlRules.Saver()
        w.put(4, 4) { error("没改也写了") }
        w.put<Float?>(null, null) { error("没改也写了") }
        assertFalse(w.changed)
    }

    @Test fun 设置改了才写_写的是新值() {
        val w = ControlRules.Saver()
        var stored: Float? = null
        w.put(1.2f, stored) { stored = it }
        assertEquals(1.2f, stored!!, 0f)
        assertTrue(w.changed)
        w.put(null, stored) { stored = it }
        assertEquals("调回自动要能清掉", null, stored)
    }
}
