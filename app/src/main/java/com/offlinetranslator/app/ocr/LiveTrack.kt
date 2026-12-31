package com.offlinetranslator.app.ocr

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 实时取景重认一帧后，把新认出的块和上一帧画面上已有的块对上（D-012P，用户 12-31“晃动乱跳、认错字”），纯逻辑（LiveTrackTest）。
 *
 * 以前每次重认都先清空译文再重翻：同一行字只要这次认得差一两个字母，框就先消失、过一两秒换个说法再出来——画面一闪一闪、译文来回变。
 * 现在（思路参考 TranslateAR，UIST 2026：跨帧对上同一块文字、认得一致就锁定）：
 * - 新块的中心挪回上一帧坐标后，落在某个旧块附近（不超过 [NEAR] 个行高），且两边文字够像（[similar] ≥ [SAME_TEXT]），就算同一块；
 * - 同一块：直接沿用旧译文，不重翻（认字的小出入不再让译文变来变去）；
 * - 没对上的才是新块，排队翻。
 */
object LiveTrack {
    /** 两块中心相距不超过几倍行高算同一位置 */
    const val NEAR = 0.8f
    /** 文字相似度（1 - 编辑距离/较长的长度）不低于这个算同一块 */
    const val SAME_TEXT = 0.7f

    /** 一块的位置：中心和平均行高（原图像素） */
    data class Spot(val cx: Float, val cy: Float, val h: Float)

    fun spot(block: OcrBlock, lines: List<OcrLine>): Spot {
        val q = block.lines.mapNotNull { lines.getOrNull(it)?.quad }
        if (q.isEmpty()) return Spot(0f, 0f, 1f)
        return Spot(q.map { it.cx }.average().toFloat(), q.map { it.cy }.average().toFloat(),
            q.map { it.maxY - it.minY }.average().toFloat().coerceAtLeast(1f))
    }

    /** 去掉空白、统一小写后的编辑距离相似度，0–1 */
    fun similar(a: String, b: String): Float {
        val x = a.filterNot { it.isWhitespace() }.lowercase()
        val y = b.filterNot { it.isWhitespace() }.lowercase()
        if (x == y) return 1f
        if (x.isEmpty() || y.isEmpty()) return 0f
        var prev = IntArray(y.length + 1) { it }
        var cur = IntArray(y.length + 1)
        for (i in 1..x.length) {
            cur[0] = i
            for (j in 1..y.length) cur[j] = min(min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + if (x[i - 1] == y[j - 1]) 0 else 1)
            val t = prev; prev = cur; cur = t
        }
        return 1f - prev[y.length].toFloat() / max(x.length, y.length)
    }

    /**
     * 新块 → 对上的旧块下标（没对上为 null）。[dx]/[dy]：旧帧到新帧画面平移了多少（原图像素，旧坐标 + 平移 = 新坐标）。
     * 一个旧块只给一个新块（取位置最近的）。
     */
    fun match(old: List<Spot>, oldText: List<String>, new: List<Spot>, newText: List<String>, dx: Float, dy: Float): List<Int?> {
        val cands = ArrayList<Triple<Int, Int, Float>>()
        for (j in new.indices) for (i in old.indices) {
            val o = old[i]; val n = new[j]
            val h = max(o.h, n.h)
            val d = max(abs(o.cx + dx - n.cx), abs(o.cy + dy - n.cy)) / h
            if (d > NEAR * (1 + (newText[j].length / 12).coerceAtMost(3))) continue   // 长行横向容差放宽一点（换行位置会变）
            if (abs(o.cy + dy - n.cy) > NEAR * h) continue
            if (similar(oldText[i], newText[j]) < SAME_TEXT) continue
            cands.add(Triple(j, i, d))
        }
        val out = arrayOfNulls<Int>(new.size)
        val used = HashSet<Int>()
        for ((j, i, _) in cands.sortedBy { it.third }) if (out[j] == null && used.add(i)) out[j] = i
        return out.toList()
    }
}
