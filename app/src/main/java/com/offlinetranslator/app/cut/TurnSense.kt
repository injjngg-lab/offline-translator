package com.offlinetranslator.app.cut

import com.offlinetranslator.app.ocr.OrtModel
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * 中文停顿处“这句说完没有”，只听声音、不用等识别（D-001D 12-27，TurnSense 1.0 int8，52 MB）。
 *
 * 区分力（真人对话 974 处 / 会议 545 处 / 真机和影片 157 处）：看文字 0.78/0.78/0.81 → 0.95/0.96/0.84。
 * 会议整段回放 16 人：停顿处下刀的等待 0.76 → 0.46 秒，切坏 11.6% → 11.1%（389 刀盲评，分不出差别），
 * 切段要识别的录音少 23%（停顿处不用再认一遍）。英语没用（0.55，比现在的 0.79 差），只给中文。
 * Python 对照在 tests/speech_e2e/smart_cut.py 的 TurnSense。
 */
class TurnSense private constructor(private val model: OrtModel, private val front: Front) : AutoCloseable {
    /** [x] = 从这段开头到现在的录音（放大过的），只听最后 [SECONDS] 秒。返回 -1（没说完）～1（说完了）；算不出来返回 null */
    fun score(x: FloatArray): Float? {
        val f = front.features(x) ?: return null
        val p = model.runFeats(f, DIM)?.first ?: return null
        return if (p.size >= 2) p[0] - p[1] else null
    }

    override fun close() = model.close()

    /** 录音 → 模型要的特征：每 10 毫秒一帧 80 维 fbank（kaldi 算法），前后各 3 帧拼在一起、隔 6 帧取一个，再按训练数据归一 */
    class Front private constructor(private val shift: FloatArray, private val scale: FloatArray) {
        fun features(sound: FloatArray): FloatArray? {
            val x = if (sound.size > SECONDS * RATE) sound.copyOfRange(sound.size - SECONDS * RATE, sound.size) else sound
            if (x.size < WIN) return null
            val n = 1 + (x.size - WIN) / HOP
            val mel = FloatArray(n * MEL)
            val re = FloatArray(FFT)
            val im = FloatArray(FFT)
            for (t in 0 until n) {
                var mean = 0.0
                for (i in 0 until WIN) mean += x[t * HOP + i]
                mean /= WIN
                re.fill(0f); im.fill(0f)
                var last = x[t * HOP] - mean
                for (i in 0 until WIN) {
                    val v = x[t * HOP + i] - mean
                    re[i] = ((v - 0.97 * last) * 32768 * HAMMING[i]).toFloat()
                    last = v
                }
                SPECTRUM.run(re, im)
                for (b in 0 until MEL) {
                    var s = 0f
                    for (i in FIRST[b] until FIRST[b] + BANK[b].size) s += (re[i] * re[i] + im[i] * im[i]) * BANK[b][i - FIRST[b]]
                    mel[t * MEL + b] = ln(max(s, FLOOR))
                }
            }
            val m = (n + STRIDE - 1) / STRIDE
            val out = FloatArray(m * DIM)
            for (k in 0 until m) for (c in 0 until STACK) {
                val t = (k * STRIDE + c - STACK / 2).coerceIn(0, n - 1)
                for (b in 0 until MEL) { val d = c * MEL + b; out[k * DIM + d] = (mel[t * MEL + b] + shift[d]) * scale[d] }
            }
            return out
        }

        companion object {
            /** assets/cut/turn-mvn.bin：两组数（先加、再乘），每组先是个数 */
            fun read(bytes: ByteArray): Front {
                val b = ByteBuffer.wrap(bytes)
                return Front(FloatArray(b.int) { b.float }, FloatArray(b.int) { b.float })
            }
        }
    }

    companion object {
        const val SECONDS = 8
        /** 到这么高就当说完了 / 低于这个就当没说完，中间算说不准（会议、对话、真机录音 1676 处停顿上选的，误切不比看文字多） */
        const val DONE = 0.79f
        const val OPEN = -0.24f
        private const val RATE = 16000
        private const val WIN = 400
        private const val HOP = 160
        private const val FFT = 512
        private const val MEL = 80
        private const val STACK = 7
        private const val STRIDE = 6
        const val DIM = MEL * STACK
        private const val FLOOR = 1.1920929e-7f
        private val SPECTRUM = Fft(FFT)
        private val HAMMING = DoubleArray(WIN) { 0.54 - 0.46 * cos(2 * PI * it / (WIN - 1)) }
        private val FIRST = IntArray(MEL)
        private val BANK: Array<FloatArray>

        init {
            fun scale(hz: Double) = 1127 * ln(1 + hz / 700)
            val lo = scale(20.0)
            val d = (scale(8000.0) - lo) / (MEL + 1)
            BANK = Array(MEL) { b ->
                val w = FloatArray(FFT / 2) { i ->
                    val m = scale(i * RATE / FFT.toDouble())
                    max(0.0, min((m - lo - b * d) / d, (lo + (b + 2) * d - m) / d)).toFloat()
                }
                FIRST[b] = w.indexOfFirst { it > 0 }
                w.copyOfRange(FIRST[b], w.indexOfLast { it > 0 } + 1)
            }
        }

        /** 换算成停顿打分那把尺（[SmartCut.SCORE_DONE]、[SmartCut.SCORE_OPEN]） */
        fun chance(z: Float): Double = if (z >= DONE) 0.9 else if (z < OPEN) 0.1 else 0.45

        /** 模型打不开时返回 null（照旧看文字判断） */
        fun load(path: String, front: Front): TurnSense? {
            val m = OrtModel(path, 1)
            return if (m.ok) TurnSense(m, front) else null
        }
    }
}
