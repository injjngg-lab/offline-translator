package com.offlinetranslator.app

import com.offlinetranslator.app.asr.MaskPower
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** D-001DN：识别前轻度降噪的“掩码指数”和电脑上的对照实现 denoise_front.mask_power 逐点一致（期望值 gen_mask_power_expected.py 生成） */
class MaskPowerTest {
    private val root by lazy { JSONObject(javaClass.classLoader!!.getResource("asr/mask_power_expected.json")!!.readText()) }

    /** 和 gen_mask_power_expected.signal 同样的式子 */
    private fun signal(n: Int): Pair<FloatArray, FloatArray> {
        var r = 12345L
        val x = FloatArray(n); val y = FloatArray(n)
        for (i in 0 until n) {
            r = (r * 1103515245L + 12345L) % 2147483648L
            val noise = r / 2147483648.0 - 0.5
            val s = 0.3 * sin(2 * PI * 220 * i / 16000) + (if (i > 900) 0.2 * sin(2 * PI * 1330 * i / 16000) else 0.0)
            x[i] = (s + 0.1 * noise).toFloat()
            y[i] = (0.9 * s).toFloat()
        }
        return x to y
    }

    @Test
    fun matchesPython() {
        val n = root.getInt("n")
        val (x, y) = signal(n)
        val cases = root.getJSONArray("cases")
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            val want = case.getJSONArray("out")
            val got = MaskPower.apply(x, y, case.getDouble("alpha").toFloat())
            assertEquals(n, got.size)
            var worst = 0.0
            for (i in 0 until n) worst = maxOf(worst, abs(got[i] - want.getDouble(i)))
            assertTrue("alpha=${case.getDouble("alpha")} 最大差 $worst", worst < 1e-3)   // 手机上 FFT 是单精度，0.2 次方在很小的频点上放大误差（本机 4e-4）
        }
    }

    /** 降噪前调音量的倍数和 denoise_front.normalize_gain 一样 */
    @Test
    fun gainMatchesPython() {
        val (x, _) = signal(root.getInt("n"))
        val gs = root.getJSONArray("gains")
        for (k in 0 until gs.length()) {
            val c = gs.getJSONObject(k)
            val s = c.getDouble("scale").toFloat()
            val got = com.offlinetranslator.app.asr.NoisyDenoise.gain(FloatArray(x.size) { x[it] * s })
            assertEquals("scale=$s", c.getDouble("gain"), got.toDouble(), c.getDouble("gain") * 1e-3)
        }
    }

    /** 降噪声和原声一样时（增益全是 1）原样还回来 */
    @Test
    fun identityWhenNothingRemoved() {
        val (x, _) = signal(2000)
        val got = MaskPower.apply(x, x, 0.2f)
        for (i in x.indices) assertEquals(x[i], got[i], 1e-4f)
    }
}
