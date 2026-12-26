package com.offlinetranslator.app.audio

/**
 * App 正在朗读的声音（J1，D-015）：朗读那边每写一批声音进喇叭就记一份（换成 16 kHz），按“大概什么时候播出来”放进一条时间轴；
 * 收音那边按麦克风这一块的时间取同一时刻的朗读声，交给 [EchoCanceller] 当参考。
 *
 * 时间轴的位置只要“不晚于真正播出的时刻”就行：真正的延迟（播放缓冲 + 喇叭 + 麦克风缓冲，几十到几百毫秒）由 [EchoCanceller]
 * 用互相关自己找（最多 500 ms）。所以每段朗读开头记在“开始写的那一刻”，后面的声音紧接着往后放（一段朗读里声音是连续播的）。
 * 线程安全：朗读线程写、收音线程读。
 */
class EchoReference(private val clock: () -> Long = System::nanoTime) {
    companion object {
        const val SR = 16000
        private const val SIZE = SR * 8
    }

    private val ring = FloatArray(SIZE)
    private val origin = clock()
    /** 已经写到时间轴的哪个位置（采样序号，从 [origin] 起算） */
    private var writeEnd = 0L
    @Volatile private var lastWriteNanos = Long.MIN_VALUE / 2

    private fun indexAt(nanos: Long): Long = (nanos - origin) * SR / 1_000_000_000L

    /** 一段朗读（一个 AudioTrack）：[rate] 是它的采样率。开始写声音前打开 */
    inner class Stream(private val rate: Int) {
        private var pos = -1L
        private var phase = 0.0          // 重采样：下一个输出点在输入里的位置（相对本批开头）
        private var last = 0f            // 上一批最后一个输入点（插值跨批用）

        /** 写进喇叭的一批声音（写之前或刚写完调用都行） */
        fun write(samples: FloatArray, count: Int = samples.size) {
            if (count <= 0) return
            synchronized(this@EchoReference) {
                if (pos < 0) {
                    pos = maxOf(indexAt(clock()), writeEnd)
                }
                if (pos > writeEnd) clear(writeEnd, pos)
                val stepIn = rate.toDouble() / SR
                var p = phase
                // 输入第 -1 个点是 last，第 i 个点是 samples[i]
                while (p < count - 1 + 1e-9) {
                    val i = kotlin.math.floor(p).toInt()
                    val f = (p - i).toFloat()
                    val a = if (i < 0) last else samples[i]
                    val b = if (i + 1 < 0) last else samples[minOf(i + 1, count - 1)]
                    ring[((pos % SIZE).toInt())] = a + (b - a) * f
                    pos++
                    p += stepIn
                }
                phase = p - count
                last = samples[count - 1]
                if (pos > writeEnd) writeEnd = pos
                lastWriteNanos = clock()
            }
        }
    }

    fun open(rate: Int): Stream = Stream(rate)

    private fun clear(from: Long, to: Long) {
        var i = maxOf(from, to - SIZE)
        while (i < to) { ring[(i % SIZE).toInt()] = 0f; i++ }
    }

    /** 最近 [withinMs] 毫秒内有没有在朗读（写过声音），加上已写但还没“播到”的部分 */
    fun active(withinMs: Long = 1500): Boolean {
        val now = clock()
        if (now - lastWriteNanos < withinMs * 1_000_000L) return true
        synchronized(this) { return writeEnd > indexAt(now) - withinMs * SR / 1000 }
    }

    /** 取时间轴上截止 [endNanos] 的 [out].size 个点（没写过的地方是 0） */
    fun read(endNanos: Long, out: FloatArray) {
        synchronized(this) {
            val end = indexAt(endNanos)
            val start = end - out.size
            for (k in out.indices) {
                val i = start + k
                out[k] = if (i < 0 || i >= writeEnd || i < writeEnd - SIZE) 0f else ring[(i % SIZE).toInt()]
            }
        }
    }
}
