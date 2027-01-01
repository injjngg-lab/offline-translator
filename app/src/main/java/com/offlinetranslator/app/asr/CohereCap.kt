package com.offlinetranslator.app.asr

import java.util.Random

/**
 * sherpa-onnx 跑 Cohere Transcribe v1 接口的模型时，一句最多出“音频秒数 × 6”个词元
 * （offline-cohere-transcribe-greedy-search-decoder.cc，v2 才放到 12，而且没有开关）。
 * 阿拉伯语方言说得密，D-001A 实测近一半句子后半截被截掉（现用 Cohere Arabic 420 句里 195 句结果不到参考八成）。
 *
 * 办法（和 tests/bench/arabic_asr.py 的 _CoherePad 同一规则）：结果出满上限就认为被截，在音频后面补一段
 * 极轻的底噪（-80 dB，模型当静音）把上限翻倍重解，再截再翻倍，最多补到 4 倍长。没被截的句子不多花时间。
 *
 * D-010E：App 用的自编 sherpa 库（build-sherpa-ort.yml，包名带 -cap12）已照上游对 Cohere Transcribe 2.0 的做法把上限
 * 放到“每秒 12 个、至少 32 个”（tests/ci/patch_sherpa_cohere_cap.py），这里的判定跟着改：正常说话基本出不满，
 * 补长重解只剩真被截的极少数（以前英语说得快、短句常被当成截断整段重跑，编码器输入还翻倍）。
 * Python 测试脚本用的是官方 pip 包（仍是每秒 6 个），所以 _CoherePad 不跟着改。
 */
object CohereCap {
    private const val SAMPLE_RATE = 16000
    private const val TOKENS_PER_SECOND = 12.0
    /** 短句至少给这么多个（上游同值） */
    private const val MIN_TOKENS = 32
    const val MAX_FACTOR = 4

    /** 这么多采样点 sherpa 最多给几个词元（特征帧 10 ms 一帧） */
    fun cap(samples: Int): Int = maxOf(MIN_TOKENS, (samples / (SAMPLE_RATE / 100.0) / 100.0 * TOKENS_PER_SECOND).toInt())

    /** 出了这么多词元算不算被截（留 1 个余量：特征帧数比采样点/160 略少） */
    fun truncated(tokens: Int, samples: Int): Boolean = tokens >= cap(samples) - 1

    /** 原音频后面补底噪，总长 = 原长 × factor */
    fun padded(samples: FloatArray, factor: Int): FloatArray {
        val out = samples.copyOf(samples.size * factor)
        val rnd = Random(0)
        for (i in samples.size until out.size) out[i] = (rnd.nextGaussian() * 1e-4).toFloat()
        return out
    }

    /**
     * 解一句：decode 先解原音频，被截就补长重解。
     * @return 最后一次的结果
     */
    fun <R> decode(samples: FloatArray, tokensOf: (R) -> Int, decode: (FloatArray) -> R): R {
        var r = decode(samples)
        var factor = 1
        while (truncated(tokensOf(r), samples.size * factor) && factor < MAX_FACTOR) {
            factor *= 2
            r = decode(padded(samples, factor))
        }
        return r
    }
}
