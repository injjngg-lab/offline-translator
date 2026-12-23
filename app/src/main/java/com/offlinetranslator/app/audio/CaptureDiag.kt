package com.offlinetranslator.app.audio

import com.offlinetranslator.app.diag.DiagJournal
import com.offlinetranslator.app.diag.RawAudio
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * 收音诊断（R71 第三批，D-003G，用户 12-23 同意 340c67d 真机诊断方案）：以前漏听的那几秒既没有录音、也没有当时的放大倍数和
 * 说话检测状态，只能倒推。这里在 [AudioCapture] 收音循环里只读地记下：
 * - 每秒一行 `vad`：这一秒放大前的音量（平均/最响，dBFS）、放大倍数（最小/最大）、正式那路和提前那路判为“在说”的比例、是否朗读暂停中；
 * - 每切一段一行 `cut`：切段原因、在收音时钟上的起止（从这次开麦起按采样数算，毫秒）、这段实际用的放大倍数最小/中位/最大、放大前音量；
 *   同样的内容放在 [lastSeg]，上层交段时取走，写进这句话的 turn 行；
 * - 连续原始录音（放大前）交给 [RawAudio] 压成 m4a（设置里“附带录音”关掉就不录）。
 * 全部只是记录，不改收音、切段、放大的任何结果；出错只丢记录。
 *
 * 切段原因：pause 停顿切；hard 正式那路切出时还在说（25 秒硬切）；long 长段先切；force 连着说太久先切（[ForceCut]）；
 * rest 先切之后剩下的部分；stop 停止收音/松手交出的；energy 音量兜底开的段；smart 打分选的切点（后两种长段线下一包加）。
 */
class CaptureDiag {
    companion object {
        const val SR = AudioCapture.SAMPLE_RATE
        /** 记最近多少窗的放大倍数和音量（2048 窗 ≈ 65 秒，比最长一段长） */
        private const val RING = 2048

        /** 连续原始录音开关（跟着设置里的“附带录音”） */
        @Volatile var rawEnabled = true

        fun db(rms: Double): Double = if (rms <= 1e-9) -120.0 else Math.round(200 * log10(rms)) / 10.0
    }

    @Volatile private var lastSeg: Map<String, Any?>? = null

    /** 上层交段时取走刚切的这段的记录（取一次就清掉，免得别处交来的段误用） */
    fun takeSeg(): Map<String, Any?>? = lastSeg.also { lastSeg = null }

    /** 从这次开麦起收到的采样数（收音时钟） */
    private var fed = 0L
    /** 说话检测/录音历史的采样编号从收音时钟哪里开始（朗读暂停后它们会重置） */
    private var base = 0L
    private var micWall = 0L
    private var on = false

    private val ringEnd = LongArray(RING)
    private val ringGain = FloatArray(RING)
    private val ringRaw = FloatArray(RING)
    private var ringN = 0L
    private var pendingRaw = 0f

    // 这一秒的累计
    private var secStart = 0L
    private var wins = 0
    private var rawSum = 0.0
    private var rawMax = 0f
    private var gMin = Float.MAX_VALUE
    private var gMax = 0f
    private var speechWins = 0
    private var earlyWins = 0
    private var earlyKnown = false
    private var pausedWins = 0

    fun begin() = guard {
        fed = 0; base = 0; ringN = 0; secStart = 0; resetSec()
        micWall = System.currentTimeMillis()
        on = true
        lastSeg = null
        DiagJournal.record("mic", mapOf("on" to true, "micWall" to micWall))
        if (rawEnabled) RawAudio.begin(micWall)
    }

    /** 放大前的一窗（也就是送去放大的同一窗） */
    fun raw(x: FloatArray, n: Int) = guard {
        var s = 0.0
        for (i in 0 until n) s += x[i] * x[i]
        pendingRaw = sqrt(s / maxOf(n, 1)).toFloat()
        if (rawEnabled) RawAudio.feed(x, n)
    }

    /** 朗读暂停中读到的一窗：不做检测，但收音时钟照走、原始录音照录 */
    fun paused(buf: ShortArray, n: Int) = guard {
        val x = FloatArray(n) { buf[it] / 32768f }
        raw(x, n)
        pausedWins++
        push(n, 1f, false, null)
    }

    /** 放大、检测之后：这一窗用的倍数、正式那路是否在说、提前那路是否在说（没有提前那路为 null） */
    fun window(n: Int, gain: Float, detected: Boolean, early: Boolean?) = guard { push(n, gain, detected, early) }

    private fun push(n: Int, gain: Float, detected: Boolean, early: Boolean?) {
        fed += n
        val k = (ringN % RING).toInt()
        ringEnd[k] = fed; ringGain[k] = gain; ringRaw[k] = pendingRaw
        ringN++
        wins++
        rawSum += pendingRaw.toDouble() * pendingRaw
        if (pendingRaw > rawMax) rawMax = pendingRaw
        if (gain < gMin) gMin = gain
        if (gain > gMax) gMax = gain
        if (detected) speechWins++
        if (early != null) { earlyKnown = true; if (early) earlyWins++ }
        if (fed - secStart >= SR) emitSec()
    }

    /** 说话检测/录音历史重置了（朗读暂停后），之后它们的采样编号从现在算起 */
    fun rebase() = guard { base = fed }

    /** 交出一段之前调用：[start] 是说话检测/录音历史里的采样编号，[len] 是这段的采样数；[mid] 句中切为 true、句末 false、不知道 null */
    fun cut(reason: String, start: Long, len: Int, mid: Boolean? = null) = guard {
        val s = base + start
        val e = s + len
        val gains = ArrayList<Float>()
        var raw = 0.0
        val from = maxOf(0L, ringN - RING)
        for (i in from until ringN) {
            val k = (i % RING).toInt()
            val end = ringEnd[k]
            if (end > s && end <= e + 512) { gains.add(ringGain[k]); raw += ringRaw[k].toDouble() * ringRaw[k] }
        }
        gains.sort()
        val m = linkedMapOf<String, Any?>(
            "cut" to reason, "segStartMs" to s * 1000 / SR, "segEndMs" to e * 1000 / SR, "micWall" to micWall,
            "gainMin" to gains.firstOrNull()?.let { r2(it) }, "gainMed" to gains.getOrNull(gains.size / 2)?.let { r2(it) },
            "gainMax" to gains.lastOrNull()?.let { r2(it) },
            "rawRmsDb" to if (gains.isEmpty()) null else db(sqrt(raw / gains.size)),
            "atMs" to fed * 1000 / SR,
        )
        if (mid != null) m["mid"] = mid
        lastSeg = m
        DiagJournal.record("cut", m)
    }

    fun end() = guard {
        if (!on) return@guard
        if (wins > 0) emitSec()
        on = false
        DiagJournal.record("mic", mapOf("on" to false, "micWall" to micWall, "micMs" to fed * 1000 / SR))
        RawAudio.end()
    }

    private fun emitSec() {
        DiagJournal.record("vad", linkedMapOf(
            "micMs" to secStart * 1000 / SR, "micWall" to micWall,
            "rawDb" to db(sqrt(rawSum / maxOf(wins, 1))), "rawMaxDb" to db(rawMax.toDouble()),
            "gainMin" to r2(if (gMin == Float.MAX_VALUE) 1f else gMin), "gainMax" to r2(gMax),
            "speech" to r2(speechWins.toFloat() / maxOf(wins, 1)),
            "early" to if (earlyKnown) r2(earlyWins.toFloat() / maxOf(wins, 1)) else null,
            "paused" to if (pausedWins > 0) r2(pausedWins.toFloat() / maxOf(wins, 1)) else null,
        ))
        secStart = fed
        resetSec()
    }

    private fun resetSec() {
        wins = 0; rawSum = 0.0; rawMax = 0f; gMin = Float.MAX_VALUE; gMax = 0f
        speechWins = 0; earlyWins = 0; earlyKnown = false; pausedWins = 0
    }

    private fun r2(f: Float): Double = Math.round(f * 100) / 100.0

    private inline fun guard(block: () -> Unit) { runCatching(block) }
}
