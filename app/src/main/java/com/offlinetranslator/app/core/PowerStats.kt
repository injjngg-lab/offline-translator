package com.offlinetranslator.app.core

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * 耗电分环节记账（R103，D-005S）：每一环（说话检测、识别、翻译……）调了几次、花了多少时间。
 * - wall：从进到出经过的时间；cpu：调用线程自己用的处理器时间（原生库另开的计算线程不算在内，所以多线程的环节 cpu 偏小，
 *   看 wall × 线程数估）；audio：识别听了多少秒录音。
 * 每次记账只多两次读时钟（约 1 微秒），一直开着。测试按段清零再取（PowerProfileDeviceTest），以后也可放进诊断数据看真机。
 */
object PowerStats {
    class Stat {
        val calls = AtomicLong()
        val wallNs = AtomicLong()
        val cpuNs = AtomicLong()
        val audioSamples = AtomicLong()
    }

    @PublishedApi internal val stats = ConcurrentHashMap<String, Stat>()

    @PublishedApi internal fun cpuNow(): Long = runCatching { android.os.Debug.threadCpuTimeNanos() }.getOrDefault(0L)

    @PublishedApi internal fun add(stage: String, wall: Long, cpu: Long, samples: Int) {
        val s = stats.getOrPut(stage) { Stat() }
        s.calls.incrementAndGet()
        s.wallNs.addAndGet(wall)
        if (cpu > 0) s.cpuNs.addAndGet(cpu)
        if (samples > 0) s.audioSamples.addAndGet(samples.toLong())
    }

    /** 给一环记一次账；[samples] = 这次听了多少个 16 kHz 采样（识别用，其他填 0） */
    inline fun <T> track(stage: String, samples: Int = 0, block: () -> T): T {
        val w0 = System.nanoTime()
        val c0 = cpuNow()
        try {
            return block()
        } finally {
            add(stage, System.nanoTime() - w0, cpuNow() - c0, samples)
        }
    }

    fun reset() = stats.clear()

    /** 环节 → [次数, 经过毫秒, 本线程处理器毫秒, 录音秒×1000] */
    fun snapshot(): Map<String, LongArray> = stats.mapValues { (_, s) ->
        longArrayOf(s.calls.get(), s.wallNs.get() / 1_000_000, s.cpuNs.get() / 1_000_000, s.audioSamples.get() * 1000 / 16000)
    }
}
