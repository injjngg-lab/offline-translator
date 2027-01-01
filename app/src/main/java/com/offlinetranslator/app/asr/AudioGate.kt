package com.offlinetranslator.app.asr

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

/**
 * 旁边有人说话时按音量切掉段首、段尾的旁人声音（D-008L）。手机拿在说话人嘴边，旁人的声音通常比主说话人低 10–20 dB；
 * 噪声矩阵里旁人低 20 dB 时插字 12–19%，多是往前补的 1 秒和段尾里旁人的话被认了出来。
 * 每段算 25 ms 帧能量（dB），主体音量 = 第 90 百分位；段首、段尾低于主体 [GATE_DB] 的帧切掉（前后各留 [HANG] 帧），
 * 而且只在切掉的那头真有声音（最响的帧比整段底噪高 [BG_DB]）时才切——安静录音不动。
 * 不丢整段：用户 12-17“也不用这么严格，因为可能存在多人对话的情况”，第三个人自己说的一段照常识别。
 * 和 tests/speech_e2e/app_chain.py 的 gate_bounds 一致（百分位按 numpy 默认的线性插值），AsrPostMirrorTest 核对。
 */
object AudioGate {
    const val FRAME = 400
    const val GATE_DB = 15.0
    const val BG_DB = 10.0
    const val HANG = 6
    /** 只给 LangModule.softEdge 的语言：切掉的那头挨着的这么多采样（0.3 秒）压低到 [SOFT] 倍留着（D-018D） */
    const val EDGE = 4800
    const val SOFT = 0.1f

    /** 保留的 [起, 止)（采样点）；不到 4 帧返回 null（不切） */
    fun bounds(x: FloatArray, frame: Int = FRAME): IntArray? {
        val n = x.size / frame
        if (n < 4) return null
        val db = DoubleArray(n) { f ->
            var s = 0.0
            for (i in f * frame until (f + 1) * frame) {
                val v = x[i].toDouble()
                s += v * v
            }
            10 * log10(s / frame + 1e-10)
        }
        val lv = percentile(db, 0, n, 90.0)
        var first = -1
        var last = -1
        for (f in 0 until n) if (db[f] >= lv - GATE_DB) { if (first < 0) first = f; last = f }
        var a = max(0, first - HANG)
        var b = min(n, last + 1 + HANG)
        val floor = percentile(db, 0, n, 10.0)
        if (!busy(db, 0, a, floor)) a = 0
        if (!busy(db, b, n, floor)) b = n
        return intArrayOf(a * frame, if (b < n) b * frame else x.size)
    }

    /** 切好的录音；没什么可切时原样返回同一个数组 */
    fun trim(x: FloatArray, soft: Boolean = false): FloatArray {
        val g = bounds(x) ?: return x
        if (g[0] == 0 && g[1] == x.size) return x
        if (!soft) return x.copyOfRange(g[0], g[1])
        val from = max(0, g[0] - EDGE)
        val y = x.copyOfRange(from, min(x.size, g[1] + EDGE))
        for (i in y.indices) if (from + i < g[0] || from + i >= g[1]) y[i] *= SOFT
        return y
    }

    private fun busy(db: DoubleArray, from: Int, to: Int, floor: Double): Boolean =
        to > from && percentile(db, from, to, 90.0) >= floor + BG_DB

    /** numpy.percentile 默认（linear）：db[from, to) 排序后，位置 = p/100 × (n−1)，相邻两值线性插值 */
    private fun percentile(db: DoubleArray, from: Int, to: Int, p: Double): Double {
        val e = db.copyOfRange(from, to)
        e.sort()
        val pos = p / 100.0 * (e.size - 1)
        val i = pos.toInt()
        val frac = pos - i
        return if (i + 1 < e.size) e[i] + (e[i + 1] - e[i]) * frac else e[i]
    }
}
