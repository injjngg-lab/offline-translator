package com.offlinetranslator.app.cut

/**
 * 把 [TenVad] 逐窗的概率变成“有人在说 / 说完了”（D-002D）：规则和 sherpa 的说话检测一样——
 * 连着 [minSpeech] 秒过门槛才算开口；低于门槛减 [DIP] 满 [silence] 秒才算说完；一段超过 [maxSpeech] 秒后换成
 * 门槛 0.9、停 0.1 秒就切。实时字幕（只看 [speaking]）和文件翻译（用 [push] 返回的段）共用。
 * 量尺 tests/media_cap/front_bench.py 的 machine 是同一套规则（SpeechGateTest 用同样的例子核对）。
 */
class SpeechGate(
    private val threshold: Float,
    silence: Float,
    minSpeech: Float = 0.25f,
    maxSpeech: Float = 25f,
) {
    /** 现在算不算有人在说 */
    var speaking = false
        private set

    private val silenceN = (silence * RATE).toLong()
    private val minN = (minSpeech * RATE).toLong()
    private val maxN = (maxSpeech * RATE).toLong()
    private var fed = 0L
    private var rise = 0L
    private var fall = 0L
    private var from = -1L
    /** 正在说的这段从哪个采样开始；没人说是 -1 */
    val openAt get() = from

    /** 喂一窗（512 个采样）的概率；这一窗正好说完一段时返回它的起止（采样点），否则 null */
    fun push(p: Float): LongRange? {
        fed += WINDOW
        val long = from >= 0 && fed - from > maxN
        val th = if (long) 0.9f else threshold
        val wait = if (long) RATE / 10L else silenceN
        val before = speaking
        if (p > th) {
            fall = 0
            if (rise == 0L) rise = fed else if (!speaking && fed - rise >= minN) speaking = true
        } else if (!speaking) {
            rise = 0
        } else if (p <= th - DIP) {
            if (fall == 0L) fall = fed
            if (fed - fall >= wait) { rise = 0; fall = 0; speaking = false }
        }
        if (speaking && !before) from = maxOf(fed - 2 * WINDOW - minN, 0)
        if (!speaking && from >= 0) return (from until fed - wait).also { from = -1 }
        return null
    }

    /** 声音放完了：还没说完的那段（没有是 null） */
    fun finish(): LongRange? = if (from < 0) null else (from until fed).also { from = -1; speaking = false }

    fun reset() { fed = 0; rise = 0; fall = 0; from = -1; speaking = false }

    private companion object {
        const val RATE = 16000
        const val WINDOW = 512
        const val DIP = 0.15f
    }
}
