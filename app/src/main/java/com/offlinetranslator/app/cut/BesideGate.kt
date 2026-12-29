package com.offlinetranslator.app.cut

import kotlin.math.log10

/**
 * 旁边小声的人声（电视、旁人、朗读漏回来的声音）别当成对方在说话（D-010D）。
 * [TenVad] 比原来的检测耳朵尖得多，低 15～25 dB 的旁人也听得见，泰语外放测试多出来的字因此翻了一倍多。
 * 做法：比刚才说话的人小声 [GAP] dB 以上的窗，门槛提到 [STRICT]；连着 [CLEAR] 窗都过了，说明听得很清楚、真有人在说
 * （两个人隔着桌子聊，远的那位就低 10～15 dB），放行到他说完为止。只提门槛，不丢整段（用户 12-17：可能有好几个人在对话）。
 * 录音小到放大封顶还不够响时不管（D-015D）：说话人自己忽大忽小就会差出 12 dB，分不清是不是旁人，挡了会丢真话。
 * Python 对照：tests/speech_e2e/smart_cut.py 的 beside_gate。
 */
class BesideGate {
    private var voice = NONE
    private val recent = DoubleArray(HOLD) { NONE }
    private var at = 0
    private var run = 0
    private var low = 0
    private var clear = false

    /** 来一窗：[p] = 说话检测的原始分，[x] = 这一窗的声音，[usual] = 本来要用的门槛。[capped] = 放大已经封顶（[AutoGain.capped]）。返回这一窗用的门槛 */
    fun threshold(p: Float, x: FloatArray, usual: Float, capped: Boolean = false): Float {
        var s = 0.0
        for (v in x) s += v.toDouble() * v
        val level = 10 * log10(s / x.size + 1e-10)
        recent[at] = level
        at = (at + 1) % HOLD
        voice -= FADE
        val far = recent.max() < voice - GAP
        run = if (p >= STRICT) run + 1 else 0
        low = if (p < IDLE) low + 1 else 0
        if (low >= IDLE_WINDOWS || !far) clear = false else if (run >= CLEAR) clear = true
        if (p >= 0.5f && level > voice) voice = level
        return if (far && !clear && !capped) maxOf(usual, STRICT) else usual
    }

    fun reset() { voice = NONE; recent.fill(NONE); at = 0; run = 0; low = 0; clear = false }

    companion object {
        /** 比刚才说话的人小声多少 dB 才算旁人 */
        const val GAP = 12.0
        const val STRICT = 0.8f
        /** 连着几窗（每窗 32 毫秒）过了 [STRICT] 就放行 */
        const val CLEAR = 4
        /** 记着的音量每窗降多少：每秒 1 dB，换了小声的人说话后慢慢跟过去 */
        const val FADE = 0.032
        /** 看最近几窗里最响的，一个轻的音节不算 */
        private const val HOLD = 5
        private const val IDLE = 0.3f
        private const val IDLE_WINDOWS = 19
        private const val NONE = -200.0
    }
}
