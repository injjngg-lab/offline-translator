package com.offlinetranslator.app.audio

import com.offlinetranslator.app.cut.BesideGate
import com.offlinetranslator.app.cut.DraftPace
import com.offlinetranslator.app.cut.FaintGate
import com.offlinetranslator.app.cut.SmartCut
import com.offlinetranslator.app.cut.SpeechGate
import com.offlinetranslator.app.cut.TenVad
import kotlin.math.abs

/**
 * 对话按停顿切段用的说话检测（D-003D）：[TenVad] 每窗只算一次，正式那路 [main] 和提前那路 [early] 各按自己的停顿时间切。
 * 原来是三份 Silero 同时算（正常音量、小声、提前），小声和有噪声时漏掉的话多一倍以上，而且小声时正式、提前两路门槛差得远，对不上。
 * 门槛：平常 [USUAL]；录音很小声时，最近 10 秒内听到过人声就用 [QUIET_SURE]，没听到过用 [QUIET]（底噪放大后不会被当成有人说话）。
 * 提前那路平常要过 [EARLY]；录音很小声时开口和正式那路同一门槛，说完了按 [EARLY_QUIET] 判断。
 * 比刚才说话的人小声很多的声音要求更严（[BesideGate]），旁人、电视不会被当成对方在说。
 * Python 对照：tests/speech_e2e/app_chain.py 的 ten_tracks 和 SpeechGate。
 */
class SpeechTracks(
    private val vad: TenVad,
    silence: Float,
    earlySilence: Float = 0f,
    /** 开始收音以来的录音，前后放大到一样响（[AutoGain.head]）；不用补时是 null。切出一段前取，说话检测听的不变 */
    private val head: () -> FloatArray? = { null },
    private val pace: DraftPace = DraftPace(),
) {
    /** 切出来的一段：[start] = 从上次 reset 起第几个采样 */
    class Cut(val start: Long, val samples: FloatArray)

    inner class Track internal constructor(silence: Float) {
        internal val gate = SpeechGate(0.5f, silence)
        private val done = ArrayDeque<Cut>()

        val speaking get() = gate.speaking

        /** [level] = 先把开头补响；提前那路刚交过同一段时不再补，两份录音才逐个采样一样 */
        internal fun keep(start: Long, end: Long, level: Boolean = true) {
            if (level) head()?.let(history::rewriteHead)
            // 说满 25 秒后还找不到停顿时段会更长，前面的早由 12 秒必切交过了，只留得下的部分
            val from = maxOf(start, history.fed - KEEP)
            history.slice(from, minOf(end, history.fed))?.let { done.add(Cut(from, it)) }
        }

        fun next(): Cut? = done.removeFirstOrNull()

        internal fun reset() { gate.reset(); done.clear() }
    }

    private val history = SampleHistory(KEEP)
    private val faint = FaintGate(SURE)
    private val beside = BesideGate()
    private val win = FloatArray(2 * TenVad.HOP)
    private var filled = 0

    val main = Track(silence)
    val early: Track? = if (earlySilence > 0f) Track(earlySilence) else null
    /** 提前那路最近一段交到哪；提前那路又听到人说话就作废（-1） */
    private var earlyEnd = -1L
    /** 正式那路现在这段里提前那路已经切过了 */
    private var earlyCut = false

    /** 收到 [n] 个采样（已经去低频、放大过）；[quiet] = 录音很小声，正在放大，[capped] = 放大封顶还不够（[AutoGain.capped]） */
    fun push(x: FloatArray, n: Int, quiet: Boolean, capped: Boolean = false) {
        history.feed(x, n)
        for (i in 0 until n) {
            win[filled++] = x[i]
            if (filled < win.size) continue
            filled = 0
            val raw = vad.window(win)
            val sure = faint.allow(raw, quiet)
            val th = beside.threshold(raw, win, if (sure) QUIET_SURE else if (quiet) QUIET else USUAL, capped)
            main.gate.push(TenVad.scaled(raw, th))?.let {
                // 停在同一处：终点取提前那路的，两段录音逐个采样一样，提前识别的结果才能直接用
                val end = it.last + 1
                val same = earlyEnd >= 0 && abs(earlyEnd - end) <= SAME
                main.keep(it.first, if (same) earlyEnd else end, level = !same)
            }
            pace.window(raw, main.speaking)
            if (!main.speaking) earlyCut = false
            val e = early ?: continue
            // 录音很小声时提前那路的开口跟着正式那路走（只看 0.5 的话六成句子听不到开口，提前识别白等，D-020D），合上仍要比正式那路早
            val eth = if (!quiet) maxOf(th, EARLY) else if (e.speaking) maxOf(th, EARLY_QUIET) else th
            e.gate.push(TenVad.scaled(raw, eth))?.let {
                // 终点多带 0.2 秒（这时已经停了更久，里面没有新的话），轻声的句尾不会丢
                earlyEnd = minOf(it.last + 1 + PAD, history.fed)
                e.keep(if (main.speaking && !earlyCut) minOf(main.gate.openAt, it.first) else it.first, earlyEnd)
                earlyCut = main.speaking
            }
            if (e.speaking) earlyEnd = -1
        }
    }

    /** 开始收音以来的录音换成放大到位的 [x]，从头再听一遍（[AutoGain.settle]） */
    fun restart(x: FloatArray, quiet: Boolean, capped: Boolean) {
        reset()
        vad.warm(x)
        push(x, x.size, quiet, capped)
    }

    /** 收音停了：正式那路还没说完的半句也切出来 */
    fun finish() { main.gate.finish()?.let { main.keep(it.first, it.last + 1) } }

    fun reset() {
        vad.reset(); faint.reset(); beside.reset(); pace.reset(); history.reset(); filled = 0; earlyEnd = -1; earlyCut = false
        main.reset(); early?.reset()
    }

    companion object {
        const val USUAL = 0.4f
        const val QUIET = 0.42f
        const val QUIET_SURE = 0.2f
        const val SURE = 0.45f
        const val EARLY = 0.5f
        const val EARLY_QUIET = 0.3f
        private const val PAD = SmartCut.RATE / 5
        private const val SAME = SmartCut.RATE * 2 / 5
        private const val KEEP = SmartCut.RATE * 30
    }
}
