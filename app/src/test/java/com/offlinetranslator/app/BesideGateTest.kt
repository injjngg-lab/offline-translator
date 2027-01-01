package com.offlinetranslator.app

import com.offlinetranslator.app.cut.BesideGate
import org.junit.Assert.assertEquals
import org.junit.Test

/** 旁边小声的人声要求更严，连续听得很清楚就放行（同一组数在 tests/speech_e2e/test_beside_gate.py） */
class BesideGateTest {
    private class Part(val windows: Int, val score: Float, val volume: Float)

    /** 逐窗的门槛是不是提高了 */
    private fun strict(vararg parts: Part): List<Boolean> {
        val g = BesideGate()
        return parts.flatMap { p -> List(p.windows) { g.threshold(p.score, FloatArray(512) { p.volume }, 0.4f) == BesideGate.STRICT } }
    }

    @Test
    fun sideTalkNeedsMore() {
        // 说话的人 0.1，停下后旁边 0.01（低 20 dB）含糊的人声：头几窗还算说话人的余音，之后要求更严
        val s = strict(Part(30, 0.9f, 0.1f), Part(40, 0.6f, 0.01f))
        assertEquals(List(34) { false } + List(36) { true }, s)
    }

    @Test
    fun clearPartnerIsLetThrough() {
        // 隔着桌子的另一位也低 20 dB，但听得很清楚：放行，中间轻一点的音节也不再卡；停够 0.6 秒后重新算
        val s = strict(
            Part(30, 0.9f, 0.1f), Part(20, 0.1f, 0.0001f), Part(4, 0.95f, 0.01f),
            Part(30, 0.5f, 0.01f), Part(19, 0.1f, 0.0001f), Part(5, 0.5f, 0.01f),
        )
        assertEquals(16, s.subList(34, 50).count { it })
        assertEquals(3, s.subList(50, 53).count { it })
        assertEquals(0, s.subList(53, 101).count { it })
        assertEquals(6, s.subList(102, s.size).count { it })
    }

    @Test
    fun veryQuietRecordingIsLeftAlone() {
        // 放大封顶还不够响：说话人自己轻下去 20 dB 也照样听；一恢复正常音量又管
        val g = BesideGate()
        repeat(30) { g.threshold(0.9f, FloatArray(512) { 0.1f }, 0.3f, true) }
        repeat(40) { assertEquals(0.3f, g.threshold(0.6f, FloatArray(512) { 0.01f }, 0.3f, true), 0f) }
        assertEquals(BesideGate.STRICT, g.threshold(0.6f, FloatArray(512) { 0.01f }, 0.3f), 0f)
    }

    @Test
    fun softerOrAloneIsNormal() {
        assertEquals(0, strict(Part(30, 0.9f, 0.1f), Part(40, 0.6f, 0.03f)).count { it })
        assertEquals(0, strict(Part(200, 0.6f, 0.001f)).count { it })
    }
}
