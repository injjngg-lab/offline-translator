package com.offlinetranslator.app

import com.offlinetranslator.app.audio.EarlyCut
import com.offlinetranslator.app.audio.PreRoll
import com.offlinetranslator.app.audio.SampleHistory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 停顿时提前识别（R29）：提前截出的候选音频必须和正式那段（往前补录之后）逐个采样完全一样，
 * 上层才会用提前识别的结果——这样识别结果和原来必然一样。这里按 AudioCapture 的用法核对截取位置。
 */
class EarlyCutTest {
    private val sr = 16000

    /** 录音内容就是采样序号 */
    private fun feed(p: PreRoll, h: SampleHistory, from: Int, to: Int, block: Int = 512) {
        var i = from
        while (i < to) {
            val n = minOf(block, to - i)
            val x = FloatArray(n) { (i + it).toFloat() }
            p.feed(x, n)
            h.feed(x, n)
            i += n
        }
    }

    private fun seg(start: Int, len: Int) = FloatArray(len) { (start + it).toFloat() }

    @Test
    fun historySlicesExactRangesAndRefusesOverwrittenOrFuture() {
        val h = SampleHistory(1000)
        h.feed(FloatArray(2500) { it.toFloat() })
        assertArrayEquals(FloatArray(100) { (2000 + it).toFloat() }, h.slice(2000, 2100), 0f)
        assertNull("已经被覆盖", h.slice(1400, 1600))
        assertNull("还没收到", h.slice(2400, 2600))
        h.reset()
        assertNull(h.slice(0, 10))
    }

    @Test
    fun candidateEqualsTheFinalSegmentOnceShiftIsCalibrated() {
        val p = PreRoll(pre = sr, keep = 2 * sr)
        val h = SampleHistory(28 * sr)
        val cut = EarlyCut(sr)
        // 第一句：说话检测在 1.5 秒处认定开始说话，起点 1.2 秒；提前那路在 4.0 秒段尾，正式那路晚 192 个采样
        feed(p, h, 0, 24000)
        p.onSpeechStart()
        feed(p, h, 24000, 80000)
        val end1 = cut.onEarly(19200, 44800)
        val cand1 = h.slice(p.fromFor(19200, 44800, sr * 2 / 5), end1)!!
        cut.onFinal(19200, 44800 + 192)
        val final1 = p.extend(19200, seg(19200, 44800 + 192), sr * 2 / 5)
        assertFalse("还没校准：第一句对不上，照原来的方式识别", cand1.contentEquals(final1))
        assertEquals(192, cut.shift)
        // 第二句：校准之后完全一样
        feed(p, h, 80000, 110000)
        p.onSpeechStart()
        feed(p, h, 110000, 190000)
        val end2 = cut.onEarly(104000, 60000)
        val cand2 = h.slice(p.fromFor(104000, 60000, sr * 2 / 5), end2)!!
        cut.onFinal(104000, 60000 + 192)
        val final2 = p.extend(104000, seg(104000, 60000 + 192), sr * 2 / 5)
        assertArrayEquals(final2, cand2, 0f)
        // 往前补 1 秒（这里离上一句够远，不会补进上一句）
        assertEquals((104000 - sr).toFloat(), cand2[0])
    }

    @Test
    fun speakerContinuingMakesADifferentFinalSegmentAndKeepsShift() {
        val p = PreRoll(pre = sr, keep = 2 * sr)
        val h = SampleHistory(28 * sr)
        val cut = EarlyCut(sr)
        feed(p, h, 0, 20000)
        p.onSpeechStart()
        feed(p, h, 20000, 120000)
        cut.onEarly(16000, 30000)
        cut.onFinal(16000, 30192)          // 校准 192
        feed(p, h, 120000, 130000)
        p.onSpeechStart()
        feed(p, h, 130000, 260000)
        val end = cut.onEarly(126000, 20000)  // 停了 0.6 秒又接着说：提前那路先切了前半句
        val cand = h.slice(p.fromFor(126000, 20000, sr * 2 / 5), end)!!
        cut.onFinal(126000, 90000)            // 正式那段包含后半句
        val final = p.extend(126000, seg(126000, 90000), sr * 2 / 5)
        assertFalse(cand.contentEquals(final))
        assertEquals("终点差太大不算校准", 192, cut.shift)
        assertTrue(final.size > cand.size)
    }
}
