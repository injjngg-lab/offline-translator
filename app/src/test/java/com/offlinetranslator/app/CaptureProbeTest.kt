package com.offlinetranslator.app

import com.offlinetranslator.app.core.CaptureProbe
import com.offlinetranslator.app.core.CaptureProbe.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** “检测其他软件能不能被录”的判法（R55 V0） */
class CaptureProbeTest {
    private fun tone(db: Double, n: Int = 1600): ShortArray {
        val amp = 32767 * Math.pow(10.0, db / 20) * Math.sqrt(2.0)
        return ShortArray(n) { (amp * sin(2 * PI * 440 * it / 16000)).toInt().coerceIn(-32768, 32767).toShort() }
    }

    @Test fun levelOfSilenceAndTone() {
        assertEquals(-120.0, CaptureProbe.levelDb(ShortArray(1600)), 0.01)
        assertEquals(-20.0, CaptureProbe.levelDb(tone(-20.0)), 0.3)
    }

    @Test fun heardWhenToneLongEnough() {
        val j = CaptureProbe.Judge()
        repeat(9) { j.feed(-30.0, playing = true) }
        assertEquals(Verdict.WAITING, j.verdict())
        j.feed(-30.0, playing = true)
        assertEquals(Verdict.HEARD, j.verdict())
        assertEquals(0, j.firstHeardAtMs)
    }

    @Test fun heardEvenIfSystemSaysNotPlaying() {
        val j = CaptureProbe.Judge()
        repeat(12) { j.feed(-35.0, playing = false) }
        assertEquals(Verdict.HEARD, j.finalVerdict())
    }

    @Test fun silentWhenPlayingButNothingCaptured() {
        val j = CaptureProbe.Judge()
        repeat(29) { j.feed(-120.0, playing = true) }
        assertEquals(Verdict.WAITING, j.verdict())
        j.feed(-120.0, playing = true)
        assertEquals(Verdict.SILENT, j.verdict())
        // 底噪（-80 dB）也不算听到
        repeat(20) { j.feed(-80.0, playing = true) }
        assertEquals(Verdict.SILENT, j.finalVerdict())
    }

    @Test fun captionBlockWatchRollsAndClears() {
        val w = CaptureProbe.BlockWatch()
        // 系统说在播放、录到静音：满 4 秒才提示（第 40 帧变）
        repeat(39) { assertEquals(false, w.feed(-120.0, playing = true)) }
        assertEquals(true, w.feed(-120.0, playing = true))
        assertEquals(true, w.blocked)
        // 一录到声音马上收回
        assertEquals(true, w.feed(-30.0, playing = true))
        assertEquals(false, w.blocked)
        // 中间夹着一帧声音就重新计时（视频里正常的短停顿不误报）
        repeat(30) { w.feed(-120.0, playing = true) }
        w.feed(-25.0, playing = true)
        repeat(30) { w.feed(-120.0, playing = true) }
        assertEquals(false, w.blocked)
        // 系统说没在播放（暂停、换了软件）：清零，不沿用旧结论
        repeat(40) { w.feed(-120.0, playing = true) }
        assertEquals(true, w.blocked)
        assertEquals(true, w.feed(-120.0, playing = false))
        repeat(30) { w.feed(-120.0, playing = true) }
        assertEquals(false, w.blocked)
        // 底噪（-80 dB）不算录到声音
        repeat(10) { w.feed(-80.0, playing = true) }
        assertEquals(true, w.blocked)
    }

    @Test fun noPlaybackAtEnd() {
        val j = CaptureProbe.Judge()
        repeat(50) { j.feed(-120.0, playing = false) }
        assertEquals(Verdict.NO_PLAYBACK, j.finalVerdict())
    }

    @Test fun firstHeardTime() {
        val j = CaptureProbe.Judge()
        repeat(5) { j.feed(-120.0, playing = true) }
        j.feed(-25.0, playing = true)
        assertEquals(500, j.firstHeardAtMs)
    }

    @Test fun encodeDecodeAndReport() {
        val rs = listOf(
            CaptureProbe.Result("抖音", Verdict.HEARD, -23.4, 1L),
            CaptureProbe.Result("Spo\ttify", Verdict.SILENT, -120.0, 2L),
        )
        val back = CaptureProbe.decode(CaptureProbe.encode(rs))
        assertEquals(2, back.size)
        assertEquals("Spo tify", back[1].app)
        assertEquals(Verdict.SILENT, back[1].verdict)
        assertEquals(-23.4, back[0].peakDb, 0.01)
        assertTrue(CaptureProbe.decode("坏行\n").isEmpty())
        val rep = CaptureProbe.report(back, "Xiaomi 测试机")
        assertTrue(rep, rep.contains("抖音：能录"))
        assertTrue(rep, rep.contains("禁止被录"))
        assertTrue(rep.indexOf("抖音") < rep.indexOf("Spo tify"))
    }
}
