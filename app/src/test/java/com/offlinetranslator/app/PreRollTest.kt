package com.offlinetranslator.app

import com.offlinetranslator.app.audio.PreRoll
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** 每段话往前补一小段录音：补的必须正好是起点之前那一段，不能补重、不能补错位置 */
class PreRollTest {
    /** 录音内容就是采样的序号，方便核对补回来的是哪一段 */
    private fun feedTo(p: PreRoll, from: Int, to: Int, block: Int = 512) {
        var i = from
        while (i < to) {
            val n = minOf(block, to - i)
            p.feed(FloatArray(n) { (i + it).toFloat() }, n)
            i += n
        }
    }

    private fun seg(start: Int, len: Int) = FloatArray(len) { (start + it).toFloat() }

    @Test
    fun prependsExactlyTheAudioBeforeTheDetectedStart() {
        val p = PreRoll(pre = 1000, keep = 2000)
        feedTo(p, 0, 5000)
        p.onSpeechStart()                 // 检测到说话时已经喂了 5000；说话检测给出的起点是 4700
        feedTo(p, 5000, 9000)
        val out = p.extend(4700, seg(4700, 3000))
        assertEquals(4000, out.size)
        assertArrayEquals(FloatArray(4000) { (3700 + it).toFloat() }, out, 0f)
    }

    @Test
    fun neverRepeatsAudioOfThePreviousSegment() {
        val p = PreRoll(pre = 1000, keep = 2000)
        feedTo(p, 0, 3000)
        p.onSpeechStart()
        feedTo(p, 3000, 6000)
        p.extend(2800, seg(2800, 2000))   // 第一段：2800～4800
        // 一口气说太长被硬切：第二段紧接着第一段，不补
        val second = seg(4800, 1000)
        assertSame(second, p.extend(4800, second))
        // 停了一小会儿又说：只补上一段结束之后的部分（5800 之后），不是整整 1000
        feedTo(p, 6000, 6400)
        p.onSpeechStart()
        val out = p.extend(6100, seg(6100, 500))
        assertEquals(300 + 500, out.size)
        assertEquals(5800f, out[0], 0f)
    }

    @Test
    fun shortNoiseIsNotExtendedAndStartOfRecordingIsSafe() {
        val p = PreRoll(pre = 1000, keep = 2000)
        feedTo(p, 0, 400)
        p.onSpeechStart()
        // 刚开始录就说话：前面只有 100 个采样，有多少补多少
        val out = p.extend(100, seg(100, 900))
        assertEquals(1000, out.size)
        assertEquals(0f, out[0], 0f)
        // 太短的片段（咳嗽、碰撞声）原样返回，上层照旧按长度丢弃
        feedTo(p, 400, 4000)
        p.onSpeechStart()
        val cough = seg(3500, 200)
        assertSame(cough, p.extend(3500, cough, minLen = 400))
    }

    @Test
    fun resetStartsCountingFromZeroAgain() {
        val p = PreRoll(pre = 1000, keep = 2000)
        feedTo(p, 0, 5000)
        p.onSpeechStart()
        p.extend(4000, seg(4000, 800))
        p.reset()
        // reset 后没有新的“开始说话”就不补（不会把朗读前的旧录音补进来）
        val s = seg(300, 600)
        assertSame(s, p.extend(300, s))
        feedTo(p, 0, 2500)
        p.onSpeechStart()
        val out = p.extend(2200, seg(2200, 600))
        assertEquals(1600, out.size)
        assertEquals(1200f, out[0], 0f)
    }

    /** 按住说话（用户 12-22“点击按钮开头存在漏录”）：第一段从录音开头补起（不止 pre），短段也补；第二段照旧 */
    @Test
    fun holdStartExtendsFirstSegmentFromRecordingStart() {
        val p = PreRoll(pre = 1000, keep = 2000).also { it.fromStart = true }
        feedTo(p, 0, 1800)
        p.onSpeechStart()                 // 按下后 1800 才认定在说，起点 1500
        feedTo(p, 1800, 2400)
        assertEquals(0L, p.fromFor(1500, 300, minLen = 400))   // 短段也从开头补
        val first = p.extend(1500, seg(1500, 300), minLen = 400)
        assertArrayEquals(FloatArray(1800) { it.toFloat() }, first, 0f)
        // 第二段（停顿后再说）照旧只补 pre 且尊重 minLen
        feedTo(p, 2400, 6000)
        p.onSpeechStart()
        feedTo(p, 6000, 7000)
        val short = seg(5900, 300)
        assertSame(short, p.extend(5900, short, minLen = 400))
        // 没开 fromStart：第一段只补 pre
        val q = PreRoll(pre = 1000, keep = 2000)
        feedTo(q, 0, 1800); q.onSpeechStart(); feedTo(q, 1800, 4000)
        assertEquals(2000, q.extend(1500, seg(1500, 1000)).size)  // 从 500 补起
    }

    @Test
    fun doesNotReachBackIntoAudioAnotherPathAlreadyDelivered() {
        // D-032L：上一段是长段先切 / 12 秒必切交出去的（没经过 extend），下一句往前补不能越过它的结尾
        val p = PreRoll(pre = 1000, keep = 2000)
        feedTo(p, 0, 5000)
        p.deliveredTo(4600)
        p.onSpeechStart()
        assertEquals(4600L, p.fromFor(5000, 800))
        val out = p.extend(5000, seg(5000, 800))
        assertEquals(400 + 800, out.size)
        assertEquals(4600f, out[0], 0f)
        // 往回的位置不会把已记下的结尾改小
        p.deliveredTo(100)
        feedTo(p, 5000, 6200)
        p.onSpeechStart()
        assertEquals(5800L, p.fromFor(6200, 800))
    }

    @Test
    fun openingIsReplacedBeforeItIsHandedOver() {
        val p = PreRoll(1000)
        p.feed(FloatArray(1500) { 1f })
        p.onSpeechStart()
        p.feed(FloatArray(500) { 1f })
        p.rewriteHead(FloatArray(1200) { 2f })
        val out = p.extend(1400, FloatArray(600) { 1f })
        assertEquals(1600, out.size)
        for (i in out.indices) assertEquals(if (400 + i < 1200) 2f else 1f, out[i], 0f)
    }
}
