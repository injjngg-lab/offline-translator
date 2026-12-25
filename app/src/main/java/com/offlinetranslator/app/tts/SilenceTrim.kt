package com.offlinetranslator.app.tts

/**
 * 念出来的声音去掉开头、结尾的空白（D-005J）。离线朗读每段头尾各有约 0.2～0.27 秒静音，耳机同传一小段接一小段念时，
 * 这些空白攒起来就是落后（大样本重放：中文要每秒约 5 字才跟得上，Matcha 1.0 倍实测约 4.6 字/秒）。
 * 中间的停顿不动：结尾的静音先扣着，后面又有声音就原样放出去，到最后才只留一点。
 *
 * 边合成边播：[feed] 每来一块返回现在能播的，最后 [finish] 返回剩下的。
 */
class SilenceTrim(rate: Int, private val threshold: Float = THRESHOLD) {
    private val keep = maxOf(1, rate * KEEP_MS / 1000)
    private var started = false
    /** 还没出声前最后一小截（字头前留一点，免得切掉轻声的辅音） */
    private var pre = FloatArray(0)
    /** 出声以后末尾的静音：后面还有声音就放出去，没有就丢 */
    private var held = FloatArray(0)

    fun feed(c: FloatArray): FloatArray {
        var seg = c
        if (!started) {
            val all = pre + c
            val i = all.indexOfFirst { kotlin.math.abs(it) > threshold }
            if (i < 0) {
                pre = all.copyOfRange(maxOf(0, all.size - keep), all.size)
                return EMPTY
            }
            started = true
            pre = EMPTY
            seg = all.copyOfRange(maxOf(0, i - keep), all.size)
        }
        val j = seg.indexOfLast { kotlin.math.abs(it) > threshold }
        if (j < 0) {
            held += seg
            return EMPTY
        }
        val out = held + seg.copyOfRange(0, j + 1)
        held = seg.copyOfRange(j + 1, seg.size)
        return out
    }

    /** 合成完了：末尾静音只留一点 */
    fun finish(): FloatArray = held.copyOfRange(0, minOf(held.size, keep)).also { held = EMPTY }

    companion object {
        /** 头尾留多少毫秒 */
        const val KEEP_MS = 40
        const val THRESHOLD = 0.01f
        private val EMPTY = FloatArray(0)
    }
}
