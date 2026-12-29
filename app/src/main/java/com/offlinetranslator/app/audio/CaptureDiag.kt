package com.offlinetranslator.app.audio

import com.offlinetranslator.app.diag.DiagJournal
import com.offlinetranslator.app.diag.AmpAudio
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
    /** 放大前人声频段（约 300–3400 Hz）的音量：算放大前的信噪比用（低频杂音不算进人声） */
    private val ringBand = FloatArray(RING)
    private var pendingBand = 0f
    // 人声频段滤波：二阶高通 300 Hz + 二阶低通 3400 Hz（16 kHz 采样，RBJ 公式系数）
    private val hp = Biquad.highPass(300.0)
    private val lp = Biquad.lowPass(3400.0)
    private var draftBeats = 0
    private var draftHeld = 0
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
        // M6：亲密模式下不录连续原始录音（对话录音由 ConvAudio 自己按 IntimatePrivacy 判断）
        if (rawEnabled && !com.offlinetranslator.app.core.IntimatePrivacy.diagOff) { RawAudio.begin(micWall); AmpAudio.begin(micWall) }
        com.offlinetranslator.app.refine.ConvAudio.begin(micWall)
    }

    /** 开麦后：记这次收音走的哪个麦克风、系统加了什么处理，之后每半分钟记一次手机状态（R115，[com.offlinetranslator.app.diag.DiagSys]） */
    fun env(record: android.media.AudioRecord?) = guard { com.offlinetranslator.app.diag.DiagSys.begin(record, micWall) }

    /** 放大前的一窗（也就是送去放大的同一窗） */
    fun raw(x: FloatArray, n: Int, paused: Boolean = false) = guard {
        // R110 保存对话录音：朗读暂停中的那几窗写静音（不把自己念的译文录进去）
        com.offlinetranslator.app.refine.ConvAudio.feed(x, n, silent = paused)
        var s = 0.0
        for (i in 0 until n) s += x[i] * x[i]
        pendingRaw = sqrt(s / maxOf(n, 1)).toFloat()
        var b = 0.0
        for (i in 0 until n) { val y = lp.step(hp.step(x[i].toDouble())); b += y * y }
        pendingBand = sqrt(b / maxOf(n, 1)).toFloat()
        if (rawEnabled && !com.offlinetranslator.app.core.IntimatePrivacy.diagOff) RawAudio.feed(x, n)
    }

    /** 放大、去低频之后的一窗（说话检测和识别实际听到的）：整场压成 amp-*.m4a（R115） */
    fun amp(x: FloatArray, n: Int) = guard { if (rawEnabled && !com.offlinetranslator.app.core.IntimatePrivacy.diagOff) AmpAudio.feed(x, n) }

    /** 朗读暂停中读到的一窗：不做检测，但收音时钟照走、原始录音照录 */
    fun paused(buf: ShortArray, n: Int) = guard {
        val x = FloatArray(n) { buf[it] / 32768f }
        raw(x, n, paused = true)
        if (rawEnabled && !com.offlinetranslator.app.core.IntimatePrivacy.diagOff) AmpAudio.feed(x, n)   // 暂停中没有放大这一步，照原样写，收音时钟不断
        pausedWins++
        push(n, 1f, false, null)
    }

    /** 放大、检测之后：这一窗用的倍数、正式那路是否在说、提前那路是否在说（没有提前那路为 null） */
    fun window(n: Int, gain: Float, detected: Boolean, early: Boolean?) = guard { push(n, gain, detected, early) }

    private fun push(n: Int, gain: Float, detected: Boolean, early: Boolean?) {
        fed += n
        val k = (ringN % RING).toInt()
        ringEnd[k] = fed; ringGain[k] = gain; ringRaw[k] = pendingRaw; ringBand[k] = pendingBand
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

    /** 草稿这一拍交出去了（[sent]），或者正式那路在说、提前那路没在说所以这一窗不攒草稿（[sent]=false，按窗计） */
    fun draft(sent: Boolean) = guard { if (sent) draftBeats++ else draftHeld++ }

    /** 说话检测/录音历史重置了（朗读暂停后），之后它们的采样编号从现在算起 */
    fun rebase() = guard { base = fed }

    /** 按意思切出的一段（D-001D）：这段到 [behind] 个采样之前为止（切点后面已经录到的）；[why] 是 SmartCut 给的原因 */
    fun smart(why: String, len: Int, behind: Int, mid: Boolean) = cut("smart:$why", fed - base - behind - len, len, mid)

    /** 交出一段之前调用：[start] 是说话检测/录音历史里的采样编号，[len] 是这段的采样数；[mid] 句中切为 true、句末 false、不知道 null */
    fun cut(reason: String, start: Long, len: Int, mid: Boolean? = null) = guard {
        val s = base + start
        val e = s + len
        val gains = ArrayList<Float>()
        var raw = 0.0
        var band = 0.0
        val before = ArrayList<Float>()
        val from = maxOf(0L, ringN - RING)
        for (i in from until ringN) {
            val k = (i % RING).toInt()
            val end = ringEnd[k]
            if (end > s && end <= e + 512) { gains.add(ringGain[k]); raw += ringRaw[k].toDouble() * ringRaw[k]; band += ringBand[k].toDouble() * ringBand[k] }
            else if (end <= s && end > s - 10L * SR) before.add(ringBand[k])
        }
        gains.sort()
        val m = linkedMapOf<String, Any?>(
            "cut" to reason, "segStartMs" to s * 1000 / SR, "segEndMs" to e * 1000 / SR, "micWall" to micWall,
            "gainMin" to gains.firstOrNull()?.let { r2(it) }, "gainMed" to gains.getOrNull(gains.size / 2)?.let { r2(it) },
            "gainMax" to gains.lastOrNull()?.let { r2(it) },
            "rawRmsDb" to if (gains.isEmpty()) null else db(sqrt(raw / gains.size)),
            // 放大前人声频段的信噪比：这段的人声频段音量 比 这段之前 10 秒里最轻的一成窗（当作底噪）；之前不够 1 秒就用这段自己最轻的一成
            "snrBandDb" to snrBand(sqrt(band / maxOf(gains.size, 1)), if (before.size >= 8) before else segBand(s, e)),
            "atMs" to fed * 1000 / SR,
        )
        if (mid != null) m["mid"] = mid
        lastSeg = m
        DiagJournal.record("cut", m)
    }

    private fun segBand(s: Long, e: Long): List<Float> {
        val out = ArrayList<Float>()
        for (i in maxOf(0L, ringN - RING) until ringN) { val k = (i % RING).toInt(); if (ringEnd[k] > s && ringEnd[k] <= e + 512) out.add(ringBand[k]) }
        return out
    }

    private fun snrBand(seg: Double, pool: List<Float>): Double? {
        if (pool.size < 8 || seg <= 0) return null
        val floor = pool.sorted()[pool.size / 10].toDouble()
        if (floor <= 1e-9) return null
        return Math.round(200 * log10(seg / floor)) / 10.0
    }

    fun end() = guard {
        if (!on) return@guard
        if (wins > 0) emitSec()
        on = false
        DiagJournal.record("mic", mapOf("on" to false, "micWall" to micWall, "micMs" to fed * 1000 / SR))
        com.offlinetranslator.app.diag.DiagSys.end()
        RawAudio.end()
        AmpAudio.end()
        com.offlinetranslator.app.refine.ConvAudio.end()
    }

    private fun emitSec() {
        DiagJournal.record("vad", linkedMapOf(
            "micMs" to secStart * 1000 / SR, "micWall" to micWall,
            "rawDb" to db(sqrt(rawSum / maxOf(wins, 1))), "rawMaxDb" to db(rawMax.toDouble()),
            "gainMin" to r2(if (gMin == Float.MAX_VALUE) 1f else gMin), "gainMax" to r2(gMax),
            "speech" to r2(speechWins.toFloat() / maxOf(wins, 1)),
            "early" to if (earlyKnown) r2(earlyWins.toFloat() / maxOf(wins, 1)) else null,
            "paused" to if (pausedWins > 0) r2(pausedWins.toFloat() / maxOf(wins, 1)) else null,
            "bandDb" to db(bandSec()),
            // 这一秒交了几拍草稿；在说但提前那路没在说、所以没攒草稿的窗占比
            "beats" to draftBeats, "draftHeld" to if (draftHeld > 0) r2(draftHeld.toFloat() / maxOf(wins, 1)) else null,
        ))
        secStart = fed
        resetSec()
    }

    private fun resetSec() {
        wins = 0; rawSum = 0.0; rawMax = 0f; gMin = Float.MAX_VALUE; gMax = 0f
        speechWins = 0; earlyWins = 0; earlyKnown = false; pausedWins = 0; draftBeats = 0; draftHeld = 0
    }

    private fun bandSec(): Double {
        var s = 0.0
        var c = 0
        for (i in maxOf(0L, ringN - wins) until ringN) { val k = (i % RING).toInt(); s += ringBand[k].toDouble() * ringBand[k]; c++ }
        return sqrt(s / maxOf(c, 1))
    }

    /** 二阶滤波器（直接 II 型转置） */
    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        private var z1 = 0.0
        private var z2 = 0.0
        fun step(x: Double): Double { val y = b0 * x + z1; z1 = b1 * x - a1 * y + z2; z2 = b2 * x - a2 * y; return y }
        companion object {
            private fun make(f: Double, high: Boolean): Biquad {
                val w = 2 * Math.PI * f / SR
                val alpha = Math.sin(w) / (2 * 0.7071)
                val c = Math.cos(w)
                val a0 = 1 + alpha
                val b0 = if (high) (1 + c) / 2 else (1 - c) / 2
                val b1 = if (high) -(1 + c) else 1 - c
                return Biquad(b0 / a0, b1 / a0, b0 / a0, -2 * c / a0, (1 - alpha) / a0)
            }
            fun highPass(f: Double) = make(f, true)
            fun lowPass(f: Double) = make(f, false)
        }
    }

    private fun r2(f: Float): Double = Math.round(f * 100) / 100.0

    private inline fun guard(block: () -> Unit) { runCatching(block) }
}
