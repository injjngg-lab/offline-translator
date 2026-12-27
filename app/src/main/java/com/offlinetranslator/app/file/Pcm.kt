package com.offlinetranslator.app.file

/** 纯计算部分（单元测试直接测）：声道合并、转浮点、重采样到 16 kHz */
object Pcm {
    fun toFloat(a: ShortArray): FloatArray = FloatArray(a.size) { a[it] / 32768f }

    fun downmix(a: FloatArray, channels: Int): FloatArray {
        if (channels <= 1) return a
        val n = a.size / channels
        return FloatArray(n) { i ->
            var s = 0f
            for (c in 0 until channels) s += a[i * channels + c]
            s / channels
        }
    }
}

/**
 * 流式线性插值重采样（解码器一块一块吐数据，块和块之间要接得上，不能每块单独算）。
 * 降采样前先做简单的平均（盒式低通），防止 44.1/48 kHz 里的高频折叠成杂音影响识别。
 */
class Resampler(private val target: Int) {
    private var data = FloatArray(1 shl 16)
    var size = 0
        private set
    private var pos = 0.0          // 下一个输出样本在输入时间轴上的位置（以当前块起点为 0）
    private var last = 0f          // 上一块最后一个样本（插值接缝用）
    private var hasLast = false

    fun push(input: FloatArray, rate: Int) {
        if (input.isEmpty()) return
        if (rate == target) { append(input); return }
        val step = rate.toDouble() / target
        val src = if (step > 1.5) boxFilter(input, step.toInt()) else input
        // 把上一块最后一个样本放在 -1 位置，这样跨块插值是连续的
        while (true) {
            val idx = pos
            if (idx >= src.size - 1) break
            val i0 = kotlin.math.floor(idx).toInt()
            val frac = (idx - i0).toFloat()
            val a = if (i0 < 0) (if (hasLast) last else src[0]) else src[i0]
            val b = src[i0 + 1]
            appendOne(a + (b - a) * frac)
            pos += step
        }
        pos -= src.size
        last = src[src.size - 1]
        hasLast = true
    }

    private fun boxFilter(x: FloatArray, w: Int): FloatArray {
        if (w <= 1) return x
        val out = FloatArray(x.size)
        var acc = 0f
        for (i in x.indices) {
            acc += x[i]
            if (i >= w) acc -= x[i - w]
            out[i] = acc / minOf(i + 1, w)
        }
        return out
    }

    private fun append(x: FloatArray) { ensure(size + x.size); System.arraycopy(x, 0, data, size, x.size); size += x.size }
    private fun appendOne(v: Float) { ensure(size + 1); data[size++] = v }
    // 审查 A5：长录音（几十分钟）时不再每次翻倍——超过约 4 分钟（64 MB）后每次只多要四分之一，峰值内存少一大截
    private fun ensure(n: Int) { if (n > data.size) data = data.copyOf(maxOf(n, if (data.size < (1 shl 24)) data.size * 2 else data.size + data.size / 4)) }

    fun take(max: Int): FloatArray = if (minOf(size, max) == data.size) data else data.copyOf(minOf(size, max))

    /** 边解码边用：取走到现在为止重采样好的样本、清空缓冲（缓冲一直只有一块解码输出那么大，不随录音变长） */
    fun drain(): FloatArray {
        val out = data.copyOf(size)
        size = 0
        return out
    }
}
