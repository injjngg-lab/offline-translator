package com.offlinetranslator.app.asr

import kotlin.math.log10

/**
 * G2（12-27）：泰语快速档识别（Chao Phraya）出来的字一个空格都没有，泰文却是靠空格断开短句/分句的。
 * 盲评 134 句泰语对话：去掉空格后“整句意思对”从 72% 掉到 53%（翻译断不开句、两句意思混在一起）。
 * 识别器本来就给每个词元的开始时刻：两个词元之间录音里有一段停顿（≥ [PAUSE_MS]），就在那里补一个空格——
 * 人说泰语时空格的地方基本就是换气停顿的地方。
 * 泰语电视访谈真人录音 570 句：补的空格和人写的空格对上 70%（找回 46%）；300 句翻译 chrF 45.5→49.1（自助区间 +2.1～+4.8）。
 * 不多算一遍模型，只看已有的录音能量。Python 镜像：tests/speech_e2e/app_chain.py 的 th_spaced。
 */
object ThaiSpacer {
    /** 停顿至少多长才补空格（毫秒）。150 和 250 两个值的翻译分数差不多，250 补错的少 */
    const val PAUSE_MS = 250
    private const val FRAME = 160          // 10 ms 一帧（16 kHz）
    private const val TOKEN_MIN = 0.08     // 一个词元自己至少占这么久（秒），从它开始后这么久才算停顿

    /**
     * 按停顿补好空格的文字；词元和时刻对不上、太短时返回 null（就用识别器原来的文字）。
     * [samples] 必须是送进识别器的同一段录音（时刻从它开头算）。
     */
    fun spaced(tokens: Array<String>, times: FloatArray, samples: FloatArray, sampleRate: Int = 16000): String? {
        if (tokens.isEmpty() || tokens.size != times.size) return null
        val n = samples.size / FRAME
        if (n < 10) return null
        val e = DoubleArray(n) { f ->
            var s = 0.0
            for (i in f * FRAME until (f + 1) * FRAME) s += samples[i].toDouble() * samples[i]
            10 * log10(s / FRAME + 1e-10)
        }
        val sorted = e.sorted()
        val floor = pct(sorted, 10.0)
        val peak = pct(sorted, 95.0)
        val quietBelow = floor + (peak - floor) * 0.25
        val need = PAUSE_MS / 10
        val frameSec = FRAME.toDouble() / sampleRate
        val out = StringBuilder()
        for (i in tokens.indices) {
            val tok = tokens[i].replace('▁', ' ')
            if (i > 0 && out.isNotEmpty() && !out.endsWith(" ") && !tok.startsWith(" ")) {
                val a = ((times[i - 1] + TOKEN_MIN) / frameSec).toInt().coerceIn(0, n)
                val b = (times[i] / frameSec).toInt().coerceIn(0, n)
                var run = 0
                var best = 0
                for (f in a until b) {
                    run = if (e[f] < quietBelow) run + 1 else 0
                    if (run > best) best = run
                }
                if (best >= need) out.append(' ')
            }
            out.append(tok)
        }
        return out.toString().replace(SPACES, " ").trim()
    }

    /** numpy.percentile 的默认算法（线性插值），两边结果一致 */
    private fun pct(sorted: List<Double>, p: Double): Double {
        val k = (sorted.size - 1) * p / 100.0
        val lo = k.toInt()
        val hi = minOf(lo + 1, sorted.size - 1)
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (k - lo)
    }

    private val SPACES = Regex(" {2,}")
}
