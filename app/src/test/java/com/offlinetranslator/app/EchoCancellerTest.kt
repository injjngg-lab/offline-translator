package com.offlinetranslator.app

import com.offlinetranslator.app.audio.EchoCanceller
import com.offlinetranslator.app.audio.EchoReference
import com.offlinetranslator.app.core.EchoText
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.json.JSONObject
import org.junit.Test
import kotlin.math.log10
import kotlin.math.sin
import kotlin.random.Random

/** J1（D-015）：朗读期间不丢话——回声消除、朗读声时间轴、回声文字过滤 */
class EchoCancellerTest {
    private fun db(x: FloatArray, from: Int, to: Int): Double {
        var s = 0.0
        for (i in from until to) s += x[i] * x[i]
        return 10 * log10(s / (to - from) + 1e-12)
    }

    /** 像语音一样一阵一阵的参考声（调幅噪声），经过 120 ms 延迟 + 一段短回声路径进麦克风 */
    private fun echoScene(seconds: Int, seed: Int): Pair<FloatArray, FloatArray> {
        val r = Random(seed)
        val n = seconds * 16000
        val ref = FloatArray(n) { i -> (r.nextDouble(-1.0, 1.0) * 0.3 * (0.6 + 0.4 * sin(i / 800.0))).toFloat() }
        val h = doubleArrayOf(0.5, 0.0, -0.2, 0.1, 0.05, 0.0, 0.0, -0.03)
        val d = 1920
        val mic = FloatArray(n) { i ->
            var y = 0.0
            for (k in h.indices) { val j = i - d - k * 37; if (j >= 0) y += h[k] * ref[j] }
            (y + r.nextDouble(-1e-3, 1e-3)).toFloat()
        }
        return mic to ref
    }

    private fun run(mic: FloatArray, ref: FloatArray): FloatArray {
        val ec = EchoCanceller()
        val out = FloatArray(mic.size)
        var i = 0
        while (i + EchoCanceller.BLOCK <= mic.size) {
            ec.push(mic.copyOfRange(i, i + EchoCanceller.BLOCK), ref.copyOfRange(i, i + EchoCanceller.BLOCK)).copyInto(out, i)
            i += EchoCanceller.BLOCK
        }
        return out
    }

    @Test
    fun removesEchoAfterLearning() {
        val (mic, ref) = echoScene(8, 1)
        val out = run(mic, ref)
        // 后 3 秒：回声至少压掉 25 dB
        val a = 5 * 16000; val b = 8 * 16000 - 512
        assertTrue("压掉 ${db(mic, a, b) - db(out, a, b)} dB", db(mic, a, b) - db(out, a, b) > 25)
    }

    @Test
    fun keepsNearSpeechWithoutReference() {
        // 没在朗读（参考全 0）：麦克风原样通过（只晚一块）
        val r = Random(2)
        val mic = FloatArray(16000) { (r.nextDouble(-0.2, 0.2)).toFloat() }
        val out = run(mic, FloatArray(16000))
        val diff = FloatArray(16000 - 512) { out[it + EchoCanceller.BLOCK] - mic[it] }
        assertTrue(db(diff, 0, diff.size) < db(mic, 0, 15000) - 40)
    }

    @Test
    fun keepsTalkerDuringEcho() {
        // 学好以后有人开口（参考里没有的声音）：人声基本保留
        val (echo, ref) = echoScene(8, 3)
        val near = FloatArray(echo.size) { i -> if (i >= 6 * 16000) (0.1 * sin(i * 0.07) * sin(i / 300.0)).toFloat() else 0f }
        val mic = FloatArray(echo.size) { echo[it] + near[it] }
        val out = run(mic, ref)
        val a = 6 * 16000 + 4000; val b = 8 * 16000 - 512
        val res = FloatArray(b - a) { out[a + it + EchoCanceller.BLOCK] - near[a + it] }
        // 剩下的（回声 + 失真）比人声小 10 dB 以上
        assertTrue(db(res, 0, res.size) < db(near, a, b) - 10)
    }

    @Test
    fun referenceTimelineResamplesAndZeroFillsGaps() {
        var now = 0L
        val ref = EchoReference { now }
        val s = ref.open(32000)
        s.write(FloatArray(3200) { 1f })     // 0.1 秒、32 kHz → 1600 个 16 kHz 采样
        now = 100_000_000L
        val out = FloatArray(1600)
        ref.read(now, out)
        assertEquals(1f, out[10], 1e-6f)
        assertEquals(1f, out[1590], 1e-6f)
        // 没写到的时间是 0
        now = 3_000_000_000L
        ref.read(now, out)
        assertArrayEquals(FloatArray(1600), out, 0f)
        assertFalse(ref.active(1000))
    }

    @Test
    fun echoTextDropsOnlyNearCopies() {
        val spoken = listOf("The train to the city center is now approaching.", "请站在黄线后面。")
        assertTrue(EchoText.looksLikeEcho("train to the city center", spoken))
        assertTrue(EchoText.looksLikeEcho("请站在黄线后", spoken))
        assertFalse(EchoText.looksLikeEcho("我们晚上去哪里吃饭", spoken))
        assertFalse(EchoText.looksLikeEcho("Where is the toilet please", spoken))
        assertFalse(EchoText.looksLikeEcho("好", listOf("好的")))
    }

    /** 和 Python 对照实现逐点一致（tests/speech_e2e/gen_echo_expected.py 生成 echo_expected.json，同一公式造输入） */
    @Test
    fun matchesPythonMirror() {
        val exp = JSONObject(javaClass.classLoader!!.getResource("echo_expected.json")!!.readText())
        val n = EchoCanceller.BLOCK * 188
        val ref = FloatArray(n)
        var x = 12345L
        for (i in 0 until n) {
            x = (1103515245L * x + 12345L) % 2147483648L
            ref[i] = ((x / 2147483648.0 - 0.5) * 0.6 * (0.6 + 0.4 * sin(i / 800.0))).toFloat()
        }
        val taps = listOf(0 to 0.5, 37 to -0.2, 74 to 0.1, 111 to 0.05)
        val mic = FloatArray(n) { i ->
            var y = 0.0
            for ((k, g) in taps) { val j = i - 1920 - k; if (j >= 0) y += g * ref[j] }
            (y + if (i >= 2 * 16000) 0.05 * sin(0.05 * i) else 0.0).toFloat()
        }
        val ec = EchoCanceller()
        val energy = exp.getJSONArray("energy")
        var last = FloatArray(0)
        for (b in 0 until exp.getInt("blocks")) {
            val o = ec.push(mic.copyOfRange(b * 256, b * 256 + 256), ref.copyOfRange(b * 256, b * 256 + 256))
            var e = 0.0
            for (v in o) e += v.toDouble() * v
            assertEquals("第 $b 块", energy.getDouble(b), e, 1e-6 + 1e-4 * energy.getDouble(b))
            last = o
        }
        assertEquals(exp.getInt("delay"), ec.delay)
        val l = exp.getJSONArray("last")
        for (i in last.indices) assertEquals(l.getDouble(i), last[i].toDouble(), 1e-6)
    }

    @Test
    fun savedFilterWorksFromFirstBlock() {
        val (mic, ref) = echoScene(8, 4)
        val ec = EchoCanceller()
        var i = 0
        while (i + 256 <= mic.size) { ec.push(mic.copyOfRange(i, i + 256), ref.copyOfRange(i, i + 256)); i += 256 }
        val saved = ec.saveState()!!
        // 新的一次：接着用存下的滤波器，第 1 秒就压掉 20 dB 以上（从零学要好几秒）
        val ec2 = EchoCanceller()
        assertTrue(ec2.loadState(saved))
        val out = FloatArray(mic.size)
        i = 0
        while (i + 256 <= mic.size) { ec2.push(mic.copyOfRange(i, i + 256), ref.copyOfRange(i, i + 256)).copyInto(out, i); i += 256 }
        val a = 4000; val b = 16000
        assertTrue("压掉 ${db(mic, a, b) - db(out, a, b)} dB", db(mic, a, b) - db(out, a, b) > 20)
        assertFalse(EchoCanceller().loadState(ByteArray(10)))
        assertEquals(null, EchoCanceller().saveState())
    }
}
