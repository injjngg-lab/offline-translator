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
 * - 翻页：两页菜单排版一样时，翻完的小图和上次认过的那页几乎一样，会被当成“同一画面”。所以中途只要出现过
 *   和上次认过的那帧完全对不上的画面（手挡住、翻页），停稳后就当新画面重认（模拟器量尺 c5 发现的问题）。
 *
 * 思路参考 TranslatAR（UCSB 2010）：认一次字、之后用画面跟踪挪动译文，画面变了才重认。
 */
class LiveGate(
    var intervalMs: Long = DEFAULT_INTERVAL_MS,
    private val settleMs: Long = 300,
    private val maxRepeat: Int = 1,
) {
    enum class Action { PROCESS, SKIP, MOVING }

    /**
     * [dx]/[dy]：相对上次认字那帧的平移（小图像素，乘 帧宽/[W] 换成原图像素）；[fx]/[fy]：同一平移精确到小数（抛物线插值，
     * 12-31：整数一格约 1/64 画面宽、20 像素，译文一格一格跳）；[overlay]：译文还能不能盖在画面上
     */
    data class Decision(val action: Action, val dx: Int, val dy: Int, val overlay: Boolean, val fx: Float = dx.toFloat(), val fy: Float = dy.toFloat())

    /** 发热档：1 正常，2 有点热，4 很热（见 LiveSession 读系统温度状态） */
    var thermalFactor: Int = 1

    private var prev: IntArray? = null
    private var ref: IntArray? = null
    private var refAt = -1L
    private var repeats = 0
    private var stillSince = -1L
    /** 上次认字以后出现过和那帧完全对不上的画面（翻页、手挡住） */
    private var changedSinceRef = false
    /** 连续几次和认字那帧对不上：偶尔一帧对不上（反光、手指晃过）不马上藏译文，免得一闪一闪（12-31） */
    private var staleRun = 0

    fun reset() {
        prev = null; ref = null; refAt = -1L; repeats = 0; stillSince = -1L; changedSinceRef = false; staleRun = 0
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
        val (fx, fy) = if (r != null && d <= STALE_DIFF) refine(r, thumb, dx, dy) else (dx.toFloat() to dy.toFloat())
        staleRun = if (r != null && d > STALE_DIFF) staleRun + 1 else 0
        // 明显换了东西（差得很远）马上藏；差一点点的要连着两次才藏
        val overlay = r != null && (d <= STALE_DIFF || (staleRun < 2 && d <= 2 * STALE_DIFF))
        if (r != null && d > STALE_DIFF) changedSinceRef = true
        if (moving) return Decision(Action.MOVING, dx, dy, overlay, fx, fy)
        val settled = now - stillSince >= settleMs
        val gap = intervalMs * max(1, thermalFactor)
        val due = refAt < 0 || now - refAt >= gap
        val same = r != null && d <= SAME_DIFF && max(abs(dx), abs(dy)) <= MAX_SHIFT / 2 && !changedSinceRef
        val want = !same || repeats < maxRepeat
        if (!settled || !due || busy || !want) return Decision(Action.SKIP, dx, dy, overlay, fx, fy)
        repeats = if (same) repeats + 1 else 0
        changedSinceRef = false
        ref = thumb
        refAt = now
        staleRun = 0
        return Decision(Action.PROCESS, 0, 0, true)
    }

    companion object {
        const val W = 64
        const val H = 48
        /** 小图每格取 SUB×SUB 个点平均 */
        const val SUB = 4
        /** 先定的默认认字间隔；以模拟器量的耗电为准再调（tests 见 OnDeviceTest.c5_photoLivePower） */
        const val DEFAULT_INTERVAL_MS = 1000L
        /** 对齐时最多找的平移（小图像素，约 1/8 画面宽） */
        const val MAX_SHIFT = 8
        /** 对齐后平均每点灰度差：≤6 算同一画面，>12 算在晃，>22 算换了画面 */
        const val SAME_DIFF = 6f
        const val MOVE_DIFF = 12f
        const val STALE_DIFF = 22f

        /**
         * 找 b 相对 a 平移多少（|dx|,|dy| ≤ [maxShift]）时重叠部分平均灰度差最小；返回 (dx, dy, 平均差)。
         * 提速（结果和逐点算完全一样）：先算不平移的差当起点，之后每个平移逐行累加，累加值已经超过目前最好的就提前停。
         * 模拟器量尺里每次判断要 5 毫秒（每秒 10 次），大多花在注定比不过的平移上。
         */
        fun align(a: IntArray, b: IntArray, maxShift: Int): Triple<Int, Int, Float> {
            var best = Triple(0, 0, sad(a, b, 0, 0, Long.MAX_VALUE).let { it.toFloat() / (W * H) })
            for (dy in -maxShift..maxShift) for (dx in -maxShift..maxShift) {
                if (dx == 0 && dy == 0) continue
                val n = (W - abs(dx)) * (H - abs(dy))
                if (n < W * H / 3) continue
                // 平均差要 < best+1e-3 才可能胜出或打平，累加超过这个上限就不用再算了
                val limit = ((best.third + 1e-3f) * n).toDouble().let { if (it >= Long.MAX_VALUE.toDouble()) Long.MAX_VALUE else it.toLong() + 1 }
                val s = sad(a, b, dx, dy, limit)
                if (s < 0) continue
                val m = s.toFloat() / n
                // 一样好时取平移小的（不让纯色画面乱跳）
                if (m < best.third - 1e-3f || (abs(m - best.third) <= 1e-3f && abs(dx) + abs(dy) < abs(best.first) + abs(best.second)))
                    best = Triple(dx, dy, m)
            }
            return best
        }

        /**
         * 整数平移 (dx, dy) 附近用抛物线插值找小数位：左右（上下）各算一次平均差，三点拟合抛物线取最低点，最多挪半格。
         * 画面里只有横线（一行行字）时上下方向能对准、左右方向平的，平的那个方向不插值。
         */
        fun refine(a: IntArray, b: IntArray, dx: Int, dy: Int): Pair<Float, Float> {
            fun m(x: Int, y: Int): Float {
                if (abs(x) > MAX_SHIFT + 1 || abs(y) > MAX_SHIFT + 1) return Float.NaN
                val n = (W - abs(x)) * (H - abs(y))
                if (n <= 0) return Float.NaN
                return sad(a, b, x, y, Long.MAX_VALUE).toFloat() / n
            }
            fun off(l: Float, c: Float, r: Float): Float {
                if (l.isNaN() || r.isNaN()) return 0f
                val den = l - 2 * c + r
                if (den <= 1e-3f) return 0f
                return ((l - r) / (2 * den)).coerceIn(-0.5f, 0.5f)
            }
            val c = m(dx, dy)
            return (dx + off(m(dx - 1, dy), c, m(dx + 1, dy))) to (dy + off(m(dx, dy - 1), c, m(dx, dy + 1)))
        }

        /** 平移 (dx, dy) 后重叠部分的灰度差总和；超过 [limit] 就返回 -1 */
        private fun sad(a: IntArray, b: IntArray, dx: Int, dy: Int, limit: Long): Long {
            val x0 = max(0, -dx); val x1 = minOf(W, W - dx)
            val y0 = max(0, -dy); val y1 = minOf(H, H - dy)
            var s = 0L
            for (y in y0 until y1) {
                val ra = y * W
                val rb = (y + dy) * W + dx
                for (x in x0 until x1) s += abs(a[ra + x] - b[rb + x])
                if (s > limit) return -1
            }
            return s
        }

        /**
         * 从一帧亮度平面（YUV 的 Y，行跨度 [rowStride]）抽出 [W]×[H] 灰度小图：每格均匀取 [SUB]×[SUB] 个点求平均。
         * 以前每格只取中心一个点，细笔画的字时有时无，小图会跟着闪；取 16 个点平均更稳，仍只要几十微秒。
         * 小图按“转正后”的方向取（[rotation] = 相机帧要顺时针转几度才正），这样算出的平移和画面上的译文方向一致。
         */
        fun thumbFromY(get: (Int) -> Int, width: Int, height: Int, rowStride: Int, pixelStride: Int = 1, rotation: Int = 0,
                       /** 只取帧里 ([x0],[y0]) 起 [width]×[height] 的一块（取景框显示的那部分，见 LiveCameraView 的 cropRect） */
                       x0: Int = 0, y0: Int = 0): IntArray {
            val out = IntArray(W * H)
            val rot = ((rotation % 360) + 360) % 360
            for (j in 0 until H) {
                for (i in 0 until W) {
                    var sum = 0
                    for (b in 0 until SUB) for (a in 0 until SUB) {
                        val u = (i * SUB + a + 0.5f) / (W * SUB)
                        val v = (j * SUB + b + 0.5f) / (H * SUB)
                        // 转正后的 (u, v) 对应相机帧里的 (sx, sy)（都是 0–1）
                        val (sx, sy) = when (rot) {
                            90 -> v to 1f - u
                            180 -> 1f - u to 1f - v
                            270 -> 1f - v to u
                            else -> u to v
                        }
                        val x = x0 + (sx * width).toInt().coerceIn(0, width - 1)
                        val y = y0 + (sy * height).toInt().coerceIn(0, height - 1)
                        sum += get(y * rowStride + x * pixelStride) and 0xFF
                    }
                    out[j * W + i] = sum / (SUB * SUB)
                }
            }
            return out
        }
    }
}
