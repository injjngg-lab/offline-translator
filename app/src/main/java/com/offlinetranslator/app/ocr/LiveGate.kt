package com.offlinetranslator.app.ocr

import kotlin.math.abs
import kotlin.math.max

/**
 * 实时取景翻译（E10）的“认不认这一帧”判断，纯逻辑（不碰安卓，单元测试 LiveGateTest）。
 *
 * 相机每秒送 30 帧，每帧只算一张 64×48 的灰度小图（几微秒），据此决定：
 * - 手在晃（和上一帧比移动大或画面糊了）→ 不认（认出来也是糊的，白费电）；
 * - 停稳 [settleMs] 以后才认；两次认字至少隔 [intervalMs]（发热时自动拉长到 2 倍、4 倍）；
 * - 画面和上次认过的那帧一样（只是轻微抖动）→ 不再认，最多补认 [maxRepeat] 次（第一次可能拍糊了）——对着同一张菜单时几乎不耗电；
 * - 画面平移了一点：算出平移量，叠在画面上的译文跟着挪（不用重新认字也能对得上），平移超过一半才重新认；
 * - 换了画面（和上次认过的对不上）→ 先把译文藏起来，免得旧译文盖在新东西上。
 *
 * 思路参考 TranslatAR（UCSB 2010）：认一次字、之后用画面跟踪挪动译文，画面变了才重认。
 */
class LiveGate(
    var intervalMs: Long = DEFAULT_INTERVAL_MS,
    private val settleMs: Long = 300,
    private val maxRepeat: Int = 1,
) {
    enum class Action { PROCESS, SKIP, MOVING }

    /** [dx]/[dy]：相对上次认字那帧的平移（小图像素，乘 帧宽/[W] 换成原图像素）；[overlay]：译文还能不能盖在画面上 */
    data class Decision(val action: Action, val dx: Int, val dy: Int, val overlay: Boolean)

    /** 发热档：1 正常，2 有点热，4 很热（见 LiveSession 读系统温度状态） */
    var thermalFactor: Int = 1

    private var prev: IntArray? = null
    private var ref: IntArray? = null
    private var refAt = -1L
    private var repeats = 0
    private var stillSince = -1L

    fun reset() {
        prev = null; ref = null; refAt = -1L; repeats = 0; stillSince = -1L
    }

    /** [thumb]：[W]×[H] 的灰度（0–255）；[busy]：上一次认字/翻译还没做完 */
    fun decide(thumb: IntArray, now: Long, busy: Boolean): Decision {
        require(thumb.size == W * H)
        val p = prev
        prev = thumb
        // 和上一帧比：移动超过 2 个小图像素（约 1/30 画面宽）或对齐后还差很多（糊了/换东西了）就算在晃
        val moving = p != null && align(p, thumb, 3).let { (dx, dy, d) -> max(abs(dx), abs(dy)) > 2 || d > MOVE_DIFF }
        if (moving || stillSince < 0) stillSince = now
        val r = ref
        val (dx, dy, d) = if (r != null) align(r, thumb, MAX_SHIFT) else Triple(0, 0, Float.MAX_VALUE)
        val overlay = r != null && d <= STALE_DIFF
        if (moving) return Decision(Action.MOVING, dx, dy, overlay)
        val settled = now - stillSince >= settleMs
        val gap = intervalMs * max(1, thermalFactor)
        val due = refAt < 0 || now - refAt >= gap
        val same = r != null && d <= SAME_DIFF && max(abs(dx), abs(dy)) <= MAX_SHIFT / 2
        val want = !same || repeats < maxRepeat
        if (!settled || !due || busy || !want) return Decision(Action.SKIP, dx, dy, overlay)
        repeats = if (same) repeats + 1 else 0
        ref = thumb
        refAt = now
        return Decision(Action.PROCESS, 0, 0, true)
    }

    companion object {
        const val W = 64
        const val H = 48
        /** 先定的默认认字间隔；以模拟器量的耗电为准再调（tests 见 OnDeviceTest.c5_photoLivePower） */
        const val DEFAULT_INTERVAL_MS = 1000L
        /** 对齐时最多找的平移（小图像素，约 1/8 画面宽） */
        const val MAX_SHIFT = 8
        /** 对齐后平均每点灰度差：≤6 算同一画面，>12 算在晃，>22 算换了画面 */
        const val SAME_DIFF = 6f
        const val MOVE_DIFF = 12f
        const val STALE_DIFF = 22f

        /** 找 b 相对 a 平移多少（|dx|,|dy| ≤ [maxShift]）时重叠部分平均灰度差最小；返回 (dx, dy, 平均差) */
        fun align(a: IntArray, b: IntArray, maxShift: Int): Triple<Int, Int, Float> {
            var best = Triple(0, 0, Float.MAX_VALUE)
            for (dy in -maxShift..maxShift) for (dx in -maxShift..maxShift) {
                val x0 = max(0, -dx); val x1 = minOf(W, W - dx)
                val y0 = max(0, -dy); val y1 = minOf(H, H - dy)
                val n = (x1 - x0) * (y1 - y0)
                if (n < W * H / 3) continue
                var s = 0L
                for (y in y0 until y1) {
                    val ra = y * W
                    val rb = (y + dy) * W + dx
                    for (x in x0 until x1) s += abs(a[ra + x] - b[rb + x])
                }
                val m = s.toFloat() / n
                // 一样好时取平移小的（不让纯色画面乱跳）
                if (m < best.third - 1e-3f || (abs(m - best.third) <= 1e-3f && abs(dx) + abs(dy) < abs(best.first) + abs(best.second)))
                    best = Triple(dx, dy, m)
            }
            return best
        }

        /**
         * 从一帧亮度平面（YUV 的 Y，行跨度 [rowStride]）抽出 [W]×[H] 灰度小图：每格取中心点（不求平均，够用且快）。
         * 小图按“转正后”的方向取（[rotation] = 相机帧要顺时针转几度才正），这样算出的平移和画面上的译文方向一致。
         */
        fun thumbFromY(get: (Int) -> Int, width: Int, height: Int, rowStride: Int, pixelStride: Int = 1, rotation: Int = 0): IntArray {
            val out = IntArray(W * H)
            for (j in 0 until H) {
                val v = (j * 2 + 1).toFloat() / (H * 2)
                for (i in 0 until W) {
                    val u = (i * 2 + 1).toFloat() / (W * 2)
                    // 转正后的 (u, v) 对应相机帧里的 (sx, sy)（都是 0–1）
                    val (sx, sy) = when (((rotation % 360) + 360) % 360) {
                        90 -> v to 1f - u
                        180 -> 1f - u to 1f - v
                        270 -> 1f - v to u
                        else -> u to v
                    }
                    val x = (sx * width).toInt().coerceIn(0, width - 1)
                    val y = (sy * height).toInt().coerceIn(0, height - 1)
                    out[j * W + i] = get(y * rowStride + x * pixelStride) and 0xFF
                }
            }
            return out
        }
    }
}
