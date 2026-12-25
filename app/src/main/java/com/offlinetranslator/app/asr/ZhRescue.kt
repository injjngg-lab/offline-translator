package com.offlinetranslator.app.asr

import kotlin.math.abs
import kotlin.math.min

/**
 * 小米普通话模型的两个补救（D-035L，用户 12-25 问“小米漏的原因排查了吗”）：
 *
 * 1. [boost]：它对音量敏感（SenseVoice 不敏感），声音偏小时整句整句不出字。手机隔空录的影片经 AutoGain 放大后
 *    峰值仍只有 0.2 左右，调足到 [PEAK]（平常录音的中位水平）漏字少约三分之一；本来就够响的段一个采样都不改
 *    （一律调到很响会多出字，所以只补到刚够）。
 * 2. [doubtful]：没人说话的地方它偶尔冒出一两个字。结果只有 1–[SHORT] 个字时让 SenseVoice 复核，
 *    它也没听到字就当没人说话；真人和合成共约 7400 条结果里只会去掉 5 条，都是本来就听错的。
 *
 * 和 tests/speech_e2e/app_chain.py 的 xm_boost / xm_doubtful 一致，AsrPostMirrorTest 核对。
 */
object ZhRescue {
    const val PEAK = 0.5f
    /** 最多再放大这么多倍，免得把几乎没声音的段放成噪声 */
    const val MAX = 8f
    const val SHORT = 3

    /** 偏小声的段放大到峰值 [PEAK]；不用放大时原样返回同一个数组 */
    fun boost(x: FloatArray): FloatArray {
        val g = gain(x)
        return if (g <= 1f) x else FloatArray(x.size) { x[it] * g }
    }

    fun gain(x: FloatArray): Float {
        var peak = 0f
        for (v in x) peak = maxOf(peak, abs(v))
        return if (peak <= 1e-4f || peak >= PEAK) 1f else min(MAX, PEAK / peak)
    }

    /** 只听出一两个字，值得复核 */
    fun doubtful(text: String): Boolean = letters(text) in 1..SHORT

    fun letters(text: String): Int = text.count { it.isLetterOrDigit() }
}
