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
    fun midSentencePauseSplitsEarlyButCandidateStillMatchesTheWholeFinalSegment() {
        // D-009：句中停顿 0.7 秒——提前那路（0.5 秒）切成两段，正式那路（1.0 秒）是一整段；候选从第一段起点截，就能对上
        val p = PreRoll(pre = sr, keep = 2 * sr)
        val h = SampleHistory(28 * sr)
        val cut = EarlyCut(sr)
        // 先用一句普通的话把终点差校准成 192
        feed(p, h, 0, 24000)
        p.onSpeechStart()
        feed(p, h, 24000, 80000)
        cut.onEarly(19200, 44800)
        cut.onFinal(19200, 44800 + 192)
        assertEquals(192, cut.shift)
        // 第二句：5.0 秒开始说，前半句 2 秒，停 0.7 秒，后半句 2 秒
        feed(p, h, 80000, 104000)
        p.onSpeechStart()
        feed(p, h, 104000, 150000)
        cut.onEarly(80000, 32000)  // 前半句被提前那路切出（白算一次）
        assertEquals(80000L, cut.from())
        feed(p, h, 150000, 220000)
        val end = cut.onEarly(123200, 32000)  // 后半句
        assertEquals("候选从本句第一段提前段起截", 80000L, cut.from())
        val head = cut.from()
        val cand = h.slice(p.fromFor(head, (123200 + 32000 - head).toInt(), sr * 2 / 5), end)!!
        val finalLen = 123200 + 32000 + 192 - 80000
        cut.onFinal(80000, finalLen)
        val fin = p.extend(80000, seg(80000, finalLen), sr * 2 / 5)
        assertArrayEquals("整句和候选逐个采样一样，直接用提前识别的结果", fin, cand, 0f)
        assertEquals("校准不受影响", 192, cut.shift)
        // 切句之后重新开始：下一句的候选从它自己的起点截
        cut.onEarly(240000, 16000)
        assertEquals(240000L, cut.from())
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
