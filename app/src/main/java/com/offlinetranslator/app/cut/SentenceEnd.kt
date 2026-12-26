package com.offlinetranslator.app.cut

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import kotlin.math.exp
import kotlin.math.tanh

/**
 * “这里是不是一句话说完了”的小模型（D-001D 切段）：看切点左边十几个词和右边几个词（右边可以还没有），给出 句中 / 逗号处 / 句末 的概率。
 * 词向量 + 单层 GRU + 两层全连接，约 1 MB，一次几毫秒以内，纯 Kotlin 算，不经过原生库。
 * 权重在 assets/cut/end-<语种>.bin；Python 对照 tests/speech_e2e/smart_cut.py，核对见 SmartCutMirrorTest。
 */
class SentenceEnd private constructor(
    private val vocab: Map<String, Int>, private val left: Int, private val right: Int, private val dim: Int, private val hidden: Int,
    private val embScale: FloatArray, private val emb: ByteArray,
    private val wih: FloatArray, private val whh: FloatArray, private val bih: FloatArray, private val bhh: FloatArray,
    private val w0: FloatArray, private val b0: FloatArray, private val w1: FloatArray, private val b1: FloatArray,
) {
    /** 算过的先留着：每半秒看一次的草稿，前面的词和上一次大多一样；识别线程先算好（[SmartCut.prepare]），收音线程直接拿 */
    private val seen = object : LinkedHashMap<List<String?>, FloatArray>(256, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<List<String?>, FloatArray>) = size > KEEP
    }

    /** [句中, 逗号处, 句末]，三个加起来是 1。返回的数组别改 */
    fun probs(before: List<String>, after: List<String>): FloatArray {
        val key = ArrayList<String?>(left + right + 1)
        key.addAll(before.takeLast(left))
        key.add(null)
        key.addAll(after.take(right))
        synchronized(seen) { seen[key] }?.let { return it }
        return compute(before, after).also { synchronized(seen) { seen[key] = it } }
    }

    private fun compute(before: List<String>, after: List<String>): FloatArray {
        val h = FloatArray(hidden)
        val x = FloatArray(dim)
        val g = FloatArray(hidden * 3)
        val pad = left - minOf(left, before.size)
        for (t in 0 until left) {
            load(if (t < pad) 0 else vocab[before[before.size - left + t]] ?: 1, x, 0)
            step(x, h, g)
        }
        val f = FloatArray(hidden + right * dim)
        System.arraycopy(h, 0, f, 0, hidden)
        for (k in 0 until right) load(if (k < after.size) vocab[after[k]] ?: 1 else 0, f, hidden + k * dim)
        val m = b0.size
        val y = FloatArray(m)
        for (i in 0 until m) {
            var s = b0[i]
            for (j in f.indices) s += w0[i * f.size + j] * f[j]
            y[i] = if (s > 0) s else 0f
        }
        val o = FloatArray(3)
        for (i in 0 until 3) {
            var s = b1[i]
            for (j in 0 until m) s += w1[i * m + j] * y[j]
            o[i] = s
        }
        val top = maxOf(o[0], o[1], o[2])
        var sum = 0f
        for (i in 0 until 3) { o[i] = exp(o[i] - top); sum += o[i] }
        for (i in 0 until 3) o[i] /= sum
        return o
    }

    private fun load(id: Int, to: FloatArray, at: Int) {
        val s = embScale[id]
        for (i in 0 until dim) to[at + i] = emb[id * dim + i] * s
    }

    /** 一步 GRU（和 PyTorch 同一写法：重置门乘在上一步状态的线性变换之后） */
    private fun step(x: FloatArray, h: FloatArray, g: FloatArray) {
        val n = hidden
        for (i in 0 until n * 2) {
            var s = bih[i] + bhh[i]
            for (j in 0 until dim) s += wih[i * dim + j] * x[j]
            for (j in 0 until n) s += whh[i * n + j] * h[j]
            g[i] = 1f / (1f + exp(-s))
        }
        for (i in 0 until n) {
            var a = bih[2 * n + i]
            for (j in 0 until dim) a += wih[(2 * n + i) * dim + j] * x[j]
            var b = bhh[2 * n + i]
            for (j in 0 until n) b += whh[(2 * n + i) * n + j] * h[j]
            g[2 * n + i] = tanh(a + g[i] * b)
        }
        for (i in 0 until n) h[i] = (1 - g[n + i]) * g[2 * n + i] + g[n + i] * h[i]
    }

    companion object {
        private const val KEEP = 512

        /** 文件：词数、左、右、向量维、隐藏维、中间层（各 4 字节整数），词表（UTF-8，换行分隔，前面带字节数），词向量（每行一个比例 + 8 位整数），其余权重 32 位浮点 */
        fun read(bytes: ByteArray): SentenceEnd {
            val d = DataInputStream(ByteArrayInputStream(bytes))
            val n = d.readInt()
            val left = d.readInt()
            val right = d.readInt()
            val dim = d.readInt()
            val hid = d.readInt()
            val mid = d.readInt()
            val text = ByteArray(d.readInt()).also { d.readFully(it) }
            val vocab = HashMap<String, Int>(n * 2)
            String(text, Charsets.UTF_8).split('\n').forEachIndexed { i, w -> vocab[w] = i + 2 }
            fun floats(k: Int): FloatArray {
                val raw = ByteArray(k * 4).also { d.readFully(it) }
                return FloatArray(k).also { java.nio.ByteBuffer.wrap(raw).asFloatBuffer().get(it) }
            }
            val scale = floats(n)
            val emb = ByteArray(n * dim).also { d.readFully(it) }
            return SentenceEnd(
                vocab, left, right, dim, hid, scale, emb,
                floats(3 * hid * dim), floats(3 * hid * hid), floats(3 * hid), floats(3 * hid),
                floats(mid * (hid + right * dim)), floats(mid), floats(3 * mid), floats(3),
            )
        }
    }
}
