package com.offlinetranslator.app.asr

import kotlin.math.log10
import kotlin.math.roundToLong

/**
 * 粗估一段录音的信噪比（dB），D-007L：老挝语安静时换用老挝文识别新模型（准但怕噪声），嘈杂/外放时仍用泰语 Zipformer。
 * 25 ms 一帧（16 kHz 下 400 个采样点）算平均能量，说话电平 = 第 90 百分位，底噪 = 第 10 百分位，返回 10·log10(两者之比)。
 * 交给识别的每段录音前面都补了最多 1 秒（PreRoll），里面通常有说话前的底噪，所以单段就能估。
 * 和 tests/speech_e2e/app_chain.py 的 estimate_snr 一致（百分位按 numpy 默认的线性插值），AsrPostMirrorTest 核对。
 */
object AudioSnr {
    const val FRAME = 400

    /** 不到 5 帧（0.125 秒）返回 null */
    fun estimate(x: FloatArray, frame: Int = FRAME): Double? {
        val n = x.size / frame
        if (n < 5) return null
        val e = DoubleArray(n) { f ->
            var s = 0.0
            for (i in f * frame until (f + 1) * frame) {
                val v = x[i].toDouble()
                s += v * v
            }
            s / frame + 1e-10
        }
        e.sort()
        val lo = percentile(e, 10.0)
        val hi = percentile(e, 90.0)
        return (10 * log10(hi / lo) * 100).roundToLong() / 100.0
    }

    /** numpy.percentile 默认（linear）：位置 = p/100 × (n−1)，在相邻两个值之间线性插值。e 已排好序 */
    private fun percentile(e: DoubleArray, p: Double): Double {
        val pos = p / 100.0 * (e.size - 1)
        val i = pos.toInt()
        val frac = pos - i
        return if (i + 1 < e.size) e[i] + (e[i + 1] - e[i]) * frac else e[i]
    }
}
