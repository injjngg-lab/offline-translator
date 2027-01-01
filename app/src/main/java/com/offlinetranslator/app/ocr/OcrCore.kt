package com.offlinetranslator.app.ocr

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 拍照翻译（D-001P）的纯计算部分，不碰安卓 API，单元测试直接跑。
 * 与 Python 对照实现一一对应（G-mirror）：
 *   DbPost.boxes ↔ tests/ocr/ocr_engine.py Detector.boxes
 *   Ctc.decode   ↔ tests/ocr/ocr_engine.py ctc
 *   AsterPrep    ↔ tests/ocr/ocr_engine.py percentile / aster_should_invert / aster_cuts
 *   OcrFix       ↔ tests/ocr/ocr_engine.py post_fix
 *   OcrLayout    ↔ tests/ocr/layout.py
 */

/** 四个角（左上、右上、右下、左下），原图坐标 */
data class Quad(val pts: List<Pair<Float, Float>>) {
    val cx: Float get() = pts.sumOf { it.first.toDouble() }.toFloat() / 4
    val cy: Float get() = pts.sumOf { it.second.toDouble() }.toFloat() / 4
    val minX: Float get() = pts.minOf { it.first }
    val maxX: Float get() = pts.maxOf { it.first }
    val minY: Float get() = pts.minOf { it.second }
    val maxY: Float get() = pts.maxOf { it.second }
    /** 上边的长度（行宽）、左边的长度（行高） */
    val width: Float get() = dist(pts[0], pts[1])
    val height: Float get() = dist(pts[0], pts[3])

    companion object {
        fun dist(a: Pair<Float, Float>, b: Pair<Float, Float>): Float {
            val dx = a.first - b.first
            val dy = a.second - b.second
            return sqrt(dx * dx + dy * dy)
        }

        /** 和 Python order_points 一样：按 x 排，左边两个按 y 分上下，右边两个按 y 分上下 */
        fun ordered(p: List<Pair<Float, Float>>): Quad {
            val xs = p.sortedBy { it.first }
            val left = xs.take(2).sortedBy { it.second }
            val right = xs.drop(2).sortedBy { it.second }
            return Quad(listOf(left[0], right[0], right[1], left[1]))
        }
    }
}

/**
 * 识别出的一行。[ink]：贴着笔画收紧后的四边形（画译文底框用，见 [InkFit]；找不到可靠笔画时 = null，用 [quad]）；
 * [bg]/[fg]：这一行原图的背景色、字色（ARGB），底框照背景色画，不再一律白底。
 */
data class OcrLine(val quad: Quad, val text: String, val score: Float,
                   val ink: Quad? = null, val bg: Int = InkFit.WHITE, val fg: Int = InkFit.BLACK)

/**
 * 译文底框贴字（12-31 用户“译文的白色底不合适，有点偏大会覆盖”）。
 * 检测框按 DB 规则往外扩过（unclip 1.4），比字本身高出三四成、左右也多出一截，邻行的框互相压，盖住旁边的价格和图。
 * 这里在转正后的这一行小图（行优先 ARGB，w×h）里找真正有笔画的上下左右边，留一点边距；同时取背景色和字色。
 * 和 Python 对照 tests/ocr/ocr_engine.py ink_fit 逐步一致（G-mirror，期望值 ocr_expected.json 的 ink）。
 */
object InkFit {
    const val WHITE = 0xFFFFFFFF.toInt()
    const val BLACK = 0xFF000000.toInt()
    /** 笔画和背景亮度至少差这么多才算找到字（0–255）；再淡的不收紧，免得把框缩没了 */
    const val MIN_CONTRAST = 40
    /** 上下左右各留的边距：笔画高度的这个比例（再加 1 像素） */
    const val PAD_PCT = 12

    /** 上下左右边（0–1，占行小图的比例）+ 背景色 + 字色 */
    data class Fit(val top: Float, val bottom: Float, val left: Float, val right: Float, val bg: Int, val fg: Int)

    fun lum(c: Int): Int = (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000

    /** 0–255 的值排序后第 [k] 个（从 0 数）：数直方图，不排序（12-31：每行 160→约 40 微秒，结果和排序完全一样） */
    private fun kth(v: IntArray, n: Int, k: Int): Int {
        val hist = IntArray(256)
        for (i in 0 until n) hist[v[i].coerceIn(0, 255)]++
        var c = 0
        for (x in 0..255) { c += hist[x]; if (c > k) return x }
        return 255
    }

    private fun median(v: IntArray, n: Int): Int = kth(v, n, n / 2)

    /** 各通道分别取中位数 */
    private fun medianColor(px: IntArray, idx: IntArray, n: Int): Int {
        val r = IntArray(n) { (px[idx[it]] shr 16) and 0xFF }
        val g = IntArray(n) { (px[idx[it]] shr 8) and 0xFF }
        val b = IntArray(n) { px[idx[it]] and 0xFF }
        return (0xFF shl 24) or (median(r, n) shl 16) or (median(g, n) shl 8) or median(b, n)
    }

    fun fit(px: IntArray, w: Int, h: Int): Fit? {
        if (w < 4 || h < 4) return null
        val n = w * h
        val l = IntArray(n) { lum(px[it]) }
        // 外圈一圈像素（上下两行、左右两列）当背景
        val border = IntArray(2 * w + 2 * (h - 2))
        var nb = 0
        for (x in 0 until w) { border[nb++] = x; border[nb++] = (h - 1) * w + x }
        for (y in 1 until h - 1) { border[nb++] = y * w; border[nb++] = y * w + w - 1 }
        val bl = median(IntArray(nb) { l[border[it]] }, nb)
        val dev = IntArray(n) { abs(l[it] - bl) }
        val p95 = kth(dev, n, min(n - 1, n * 95 / 100))
        if (p95 < MIN_CONTRAST) return null
        val thr = max(MIN_CONTRAST, p95 / 2)
        val rows = IntArray(h)
        val cols = IntArray(w)
        for (y in 0 until h) for (x in 0 until w) if (dev[y * w + x] >= thr) { rows[y]++; cols[x]++ }
        val rowMin = max(1, w * 2 / 100)
        val colMin = max(1, h / 16)
        val top = (0 until h).firstOrNull { rows[it] >= rowMin } ?: return null
        val bottom = (h - 1 downTo 0).first { rows[it] >= rowMin }
        val left = (0 until w).firstOrNull { cols[it] >= colMin } ?: return null
        val right = (w - 1 downTo 0).first { cols[it] >= colMin }
        val ih = bottom - top + 1
        if (ih * 4 < h || right - left + 1 < ih) return null
        val pad = ih * PAD_PCT / 100 + 1
        val bgIdx = IntArray(nb)
        var k = 0
        for (i in 0 until nb) if (dev[border[i]] < thr) bgIdx[k++] = border[i]
        val bg = if (k > 0) medianColor(px, bgIdx, k) else medianColor(px, border, nb)
        val inkIdx = IntArray(n)
        var m = 0
        for (i in 0 until n) if (dev[i] >= thr) inkIdx[m++] = i
        val fg = medianColor(px, inkIdx, m)
        return Fit(max(0, top - pad).toFloat() / h, min(h, bottom + 1 + pad).toFloat() / h,
            max(0, left - pad).toFloat() / w, min(w, right + 1 + pad).toFloat() / w, bg, fg)
    }

    /** 按比例在原四边形里取收紧后的四边形（双线性插值：左上、右上、右下、左下） */
    fun apply(q: Quad, f: Fit): Quad {
        fun at(u: Float, v: Float): Pair<Float, Float> {
            val (x0, y0) = q.pts[0]; val (x1, y1) = q.pts[1]; val (x2, y2) = q.pts[2]; val (x3, y3) = q.pts[3]
            val tx = x0 + (x1 - x0) * u; val ty = y0 + (y1 - y0) * u
            val bx = x3 + (x2 - x3) * u; val by = y3 + (y2 - y3) * u
            return (tx + (bx - tx) * v) to (ty + (by - ty) * v)
        }
        return Quad(listOf(at(f.left, f.top), at(f.right, f.top), at(f.right, f.bottom), at(f.left, f.bottom)))
    }

    /** 网页无障碍标准（WCAG 2.x）的对比度门槛：正文至少 4.5:1 */
    const val MIN_RATIO = 4.5

    /** WCAG 相对亮度（0–1）：各通道先换回线性光再加权 */
    fun relLum(c: Int): Double {
        fun ch(v: Int): Double { val x = v / 255.0; return if (x <= 0.04045) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4) }
        return 0.2126 * ch((c shr 16) and 0xFF) + 0.7152 * ch((c shr 8) and 0xFF) + 0.0722 * ch(c and 0xFF)
    }

    /** 两种颜色的 WCAG 对比度（1–21） */
    fun ratio(a: Int, b: Int): Double {
        val la = relLum(a); val lb = relLum(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /**
     * 底框上写字用什么颜色（12-31 用户担心“底色取原图色彩会不会译文不明显”）：原图字色和底色对比度 ≥ 4.5:1（WCAG 正文标准）
     * 就照原样（红字标题还是红字），否则在近黑、白里挑对比度高的那个——任何底色下纯黑、白至少有一个 ≥ 4.58:1。
     */
    fun textColor(bg: Int, fg: Int): Int = when {
        ratio(fg, bg) >= MIN_RATIO -> fg
        ratio(BLACK, bg) >= ratio(WHITE, bg) -> BLACK
        else -> WHITE
    }

    /** 醒目样式：底色至少推 [BOLD_PUSH_MIN]%，每次加 [BOLD_PUSH_STEP]%，直到底和字对比 ≥ [BOLD_RATIO]（网页无障碍 AAA 级 7:1） */
    const val BOLD_PUSH_MIN = 15
    const val BOLD_PUSH_STEP = 5
    const val BOLD_RATIO = 7.0

    /**
     * “醒目”译文样式（12-31 用户看了贴原图色的截图：“感觉译文不够明显”）：字一律纯白/纯黑，底色还是原图的，
     * 往和字相反的方向推（白字压深、黑字提亮），只推到对比够 [BOLD_RATIO] 为止（用户随后：“这个底色稍微有点过了”——原来固定推 55%）；
     * 再加一圈 40% 不透明的同字色细边，一眼看出哪里是译文。返回 [底色, 字色, 描边色]（OcrCoreMirrorTest 查对比）。
     */
    fun boldColors(bg: Int, fg: Int): IntArray {
        val light = relLum(textColor(bg, fg)) > relLum(bg)
        val nt = if (light) WHITE else BLACK
        var p = BOLD_PUSH_MIN
        while (true) {
            fun ch(sh: Int): Int {
                val c = (bg shr sh) and 0xFF
                return if (light) c * (100 - p) / 100 else c + (255 - c) * p / 100
            }
            val nb = (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
            if (p >= 100 || ratio(nt, nb) >= BOLD_RATIO) return intArrayOf(nb, nt, (0x66 shl 24) or (nt and 0xFFFFFF))
            p += BOLD_PUSH_STEP
        }
    }
}

object DbPost {
    /**
     * DB 检测后处理：二值化 → 8 连通块 → 块内平均概率 ≥ boxThresh → 凸包最小外接矩形 → 按 面积×unclip/周长 向外扩 → 换回原图坐标。
     * prob 是 h×w 的概率图（行优先）；sx、sy 是概率图到原图的缩放。
     */
    fun boxes(prob: FloatArray, w: Int, h: Int, thresh: Float, boxThresh: Float, unclip: Float, sx: Float, sy: Float): List<Quad> {
        val label = IntArray(w * h)
        val out = ArrayList<Pair<Quad, Float>>()
        var next = 0
        val stack = IntArray(w * h)
        val rowMin = IntArray(h)
        val rowMax = IntArray(h)
        for (start in 0 until w * h) {
            if (label[start] != 0 || prob[start] <= thresh) continue
            next++
            if (next > 3000) break
            // 泛洪填充（8 连通），记下每行最左、最右的像素
            var sp = 0
            stack[sp++] = start
            label[start] = next
            var count = 0
            var sum = 0.0
            var y0 = h
            var y1 = -1
            while (sp > 0) {
                val p = stack[--sp]
                val x = p % w
                val y = p / w
                count++
                sum += prob[p]
                if (y < y0) { for (r in y until min(y0, h)) { rowMin[r] = Int.MAX_VALUE; rowMax[r] = Int.MIN_VALUE }; y0 = y }
                if (y > y1) { for (r in max(y1 + 1, y0)..y) { rowMin[r] = Int.MAX_VALUE; rowMax[r] = Int.MIN_VALUE }; y1 = y }
                if (x < rowMin[y]) rowMin[y] = x
                if (x > rowMax[y]) rowMax[y] = x
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny < 0 || ny >= h) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx < 0 || nx >= w || (dx == 0 && dy == 0)) continue
                        val q = ny * w + nx
                        if (label[q] == 0 && prob[q] > thresh) {
                            label[q] = next
                            stack[sp++] = q
                        }
                    }
                }
            }
            if (count < 4) continue
            val score = (sum / count).toFloat()
            if (score < boxThresh) continue
            val pts = ArrayList<Pair<Float, Float>>()
            for (r in y0..y1) {
                if (rowMin[r] == Int.MAX_VALUE) continue
                pts.add(rowMin[r].toFloat() to r.toFloat())
                if (rowMax[r] != rowMin[r]) pts.add(rowMax[r].toFloat() to r.toFloat())
            }
            val rect = minAreaRect(pts) ?: continue
            var rw = rect.w + 1f
            var rh = rect.h + 1f
            if (min(rw, rh) < 3f) continue
            val d = rw * rh * unclip / (2f * (rw + rh))
            rw += 2 * d
            rh += 2 * d
            if (min(rw, rh) < 5f) continue
            val corners = rect.copy(w = rw, h = rh).corners()
            val q = Quad.ordered(corners.map { ((it.first + 0.5f) * sx) to ((it.second + 0.5f) * sy) })
            out.add(q to score)
        }
        return out.sortedWith(compareBy<Pair<Quad, Float>> { it.first.cy }.thenBy { it.first.minX }).map { it.first }
    }

    /** 旋转矩形：中心、沿 (ux,uy) 方向的宽 w、垂直方向的高 h */
    data class RRect(val cx: Float, val cy: Float, val w: Float, val h: Float, val ux: Float, val uy: Float) {
        fun corners(): List<Pair<Float, Float>> {
            val vx = -uy
            val vy = ux
            val hw = w / 2
            val hh = h / 2
            return listOf(
                (cx - ux * hw - vx * hh) to (cy - uy * hw - vy * hh),
                (cx + ux * hw - vx * hh) to (cy + uy * hw - vy * hh),
                (cx + ux * hw + vx * hh) to (cy + uy * hw + vy * hh),
                (cx - ux * hw + vx * hh) to (cy - uy * hw + vy * hh),
            )
        }
    }

    /** 点集的最小面积外接矩形（凸包 + 旋转卡壳），和 OpenCV minAreaRect 结果相同（同面积时方向可能不同，角点集合一样） */
    fun minAreaRect(pts: List<Pair<Float, Float>>): RRect? {
        if (pts.isEmpty()) return null
        val hull = convexHull(pts)
        if (hull.size == 1) return RRect(hull[0].first, hull[0].second, 0f, 0f, 1f, 0f)
        if (hull.size == 2) {
            val (a, b) = hull
            val len = Quad.dist(a, b)
            val ux = (b.first - a.first) / len
            val uy = (b.second - a.second) / len
            return RRect((a.first + b.first) / 2, (a.second + b.second) / 2, len, 0f, ux, uy)
        }
        var best: RRect? = null
        var bestArea = Float.MAX_VALUE
        for (i in hull.indices) {
            val a = hull[i]
            val b = hull[(i + 1) % hull.size]
            val len = Quad.dist(a, b)
            if (len == 0f) continue
            val ux = (b.first - a.first) / len
            val uy = (b.second - a.second) / len
            var minU = Float.MAX_VALUE; var maxU = -Float.MAX_VALUE; var minV = Float.MAX_VALUE; var maxV = -Float.MAX_VALUE
            for (p in hull) {
                val u = p.first * ux + p.second * uy
                val v = -p.first * uy + p.second * ux
                if (u < minU) minU = u; if (u > maxU) maxU = u
                if (v < minV) minV = v; if (v > maxV) maxV = v
            }
            val area = (maxU - minU) * (maxV - minV)
            if (area < bestArea - 1e-3f) {
                bestArea = area
                val cu = (minU + maxU) / 2
                val cv = (minV + maxV) / 2
                // (u,v) → (x,y)：x = u*ux - v*uy，y = u*uy + v*ux
                best = RRect(cu * ux - cv * uy, cu * uy + cv * ux, maxU - minU, maxV - minV, ux, uy)
            }
        }
        return best
    }

    /** Andrew 单调链凸包（逆时针，不含共线点） */
    fun convexHull(points: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
        val p = points.distinct().sortedWith(compareBy<Pair<Float, Float>> { it.first }.thenBy { it.second })
        if (p.size <= 2) return p
        fun cross(o: Pair<Float, Float>, a: Pair<Float, Float>, b: Pair<Float, Float>) =
            (a.first - o.first) * (b.second - o.second) - (a.second - o.second) * (b.first - o.first)
        val lower = ArrayList<Pair<Float, Float>>()
        for (pt in p) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], pt) <= 0) lower.removeAt(lower.size - 1)
            lower.add(pt)
        }
        val upper = ArrayList<Pair<Float, Float>>()
        for (pt in p.asReversed()) {
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], pt) <= 0) upper.removeAt(upper.size - 1)
            upper.add(pt)
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        return lower + upper
    }
}

object Ctc {
    /**
     * CTC 贪心解码：每一步取最大，去重复、去空白（下标 0）。data 是 [T, C] 行优先，从 base 开始。
     * 返回 (文字, 输出字的平均最大概率)。logits=true 时先做 softmax（老挝识别模型输出未归一化）。
     */
    fun decode(data: FloatArray, base: Int, t: Int, c: Int, chars: List<String>, logits: Boolean = false): Pair<String, Float> {
        val sb = StringBuilder()
        var sum = 0.0
        var n = 0
        var last = 0
        for (step in 0 until t) {
            val off = base + step * c
            var arg = 0
            var mx = data[off]
            for (k in 1 until c) if (data[off + k] > mx) { mx = data[off + k]; arg = k }
            if (arg != last && arg != 0) {
                sb.append(if (arg < chars.size) chars[arg] else "")
                val conf = if (logits) {
                    var z = 0.0
                    for (k in 0 until c) z += kotlin.math.exp((data[off + k] - mx).toDouble())
                    1.0 / z
                } else mx.toDouble()
                sum += conf
                n++
            }
            last = arg
        }
        return sb.toString() to if (n > 0) (sum / n).toFloat() else 0f
    }
}

/**
 * 识别后的小修正：行首点线残留；泰文 $→฿；泰/印地字母后的单个句点（点线残留；老挝文句末常用句点，不动）；
 * 印地文天城文数字→阿拉伯数字、र 紧跟数字→₹。
 */
object OcrFix {
    private val LEAD = Regex("^[.:·…‥_]+(?=[\\p{L}\\p{M}\\p{N}_])")
    private val DOLLAR_NUM = Regex("\\$(?=\\p{Nd})")
    private val RA_NUM = Regex("र(?=\\p{Nd})")

    private val PUNCT_ONLY = Regex("^[\\s.:·…‥_\\-]+$")

    fun apply(text: String, lang: String): String {
        if (PUNCT_ONLY.matches(text)) return ""  // 整行只有点线碎片
        var t = LEAD.replace(text, "")
        if (lang == "th") t = DOLLAR_NUM.replace(t, "฿")
        if (lang == "ja") t = JaKanji.fix(t)  // 中日共用识别模型常把 費/対 认成简体 费/对（D-008P）
        if (lang == "hi") {
            t = buildString { t.forEach { c -> append(if (c in '०'..'९') '0' + (c - '०') else c) } }
            t = RA_NUM.replace(t, "₹")
        }
        val range = when (lang) { "th" -> 0x0E00..0x0E7F; "hi" -> 0x0900..0x097F; else -> null }
        if (range != null && t.length >= 2 && t.last() == '.' && t[t.length - 2].code in range) t = t.dropLast(1)
        return t
    }
}

/**
 * 从右往左的文字（阿拉伯文）：PP-OCR 阿拉伯文模型按画面从左到右出字，整串倒过来才是阅读顺序；
 * 拉丁字母、数字（含阿拉伯-印度数字）、常见符号连成的一段本来就是从左到右写，段内保持原序。
 * 和 PaddleOCR 的 pred_reverse 同一做法，多保留了阿拉伯-印度数字和千分号（D-010P）。与 ocr_engine.rtl_logical 相同。
 */
object Rtl {
    private fun keep(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in " :*./%+-,،٫" ||
        c in '\u0660'..'\u0669' || c in '\u06F0'..'\u06F9'

    fun logical(pred: String): String {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        for (c in pred) {
            if (!keep(c)) {
                if (cur.isNotEmpty()) { out.add(cur.toString()); cur.clear() }
                out.add(c.toString())
            } else cur.append(c)
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out.asReversed().joinToString("")
    }
}

/** 越南文识别模型 AsterNet 的前处理：深底浅字反色、超长行切段（模型最长 1024 像素） */
object AsterPrep {
    const val HEIGHT = 32
    const val MAX_W = 1024

    /** 和 numpy.percentile 默认（线性插值）一样 */
    fun percentile(vals: FloatArray, q: Double): Double {
        if (vals.isEmpty()) return 0.0
        val a = vals.copyOf().also { it.sort() }
        val pos = q / 100.0 * (a.size - 1)
        val lo = kotlin.math.floor(pos).toInt()
        val hi = min(lo + 1, a.size - 1)
        return a[lo] + (a[hi] - a[lo]) * (pos - lo)
    }

    /** gray：h 行 w 列的 0..255 灰度（行优先）。深底浅字返回 true */
    fun shouldInvert(gray: FloatArray, w: Int, h: Int): Boolean {
        val b = max(1, h / 6)
        val border = FloatArray(2 * b * w)
        for (y in 0 until b) for (x in 0 until w) {
            border[y * w + x] = gray[y * w + x]
            border[(b + y) * w + x] = gray[(h - b + y) * w + x]
        }
        val center = if (h > 2 * b) gray.copyOfRange(b * w, (h - b) * w) else gray
        val m = percentile(border, 50.0)
        val dBright = percentile(center, 90.0) - m
        val dDark = m - percentile(center, 10.0)
        return dBright > dDark && dBright > 20
    }

    /** 超长行切段：每段在 [start+lo, start+hi) 里找墨最少的列（同样少取最左）切开；返回 [起, 止) 列表 */
    fun cuts(ink: FloatArray, maxW: Int = MAX_W, lo: Int = 512, hi: Int = 1000): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        var st = 0
        while (ink.size - st > maxW) {
            var best = st + lo
            for (i in st + lo until min(st + hi, ink.size)) if (ink[i] < ink[best]) best = i
            out.add(st to best)
            st = best
        }
        out.add(st to ink.size)
        return out
    }
}

/**
 * 一行灰度图 → 白底黑字（D-003P，泰文 OpenThai 识别前用；和 tests/ocr/ocr_engine.py flatten 逐像素一致）：
 * 每列背景 = 上下边各 max(2, h/6) 行的中位数、沿行方向再中值平滑（窗口 h|1，两端复制边缘）；
 * 和背景差得越多越黑，按差值 98% 分位（至少 24）拉满。深底浅字、彩色底都会变成白底黑字。
 */
object Flatten {
    /** RGB 像素（0xRRGGBB）→ 灰度（四舍五入到偶数，同 numpy rint） */
    fun gray(px: IntArray): IntArray = IntArray(px.size) { k ->
        val c = px[k]
        Math.rint(0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF)).toInt()
    }

    fun apply(g: IntArray, w: Int, h: Int): IntArray {
        val k = max(2, h / 6)
        val bg0 = IntArray(w)
        val col = DoubleArray(2 * k)
        for (x in 0 until w) {
            for (y in 0 until k) { col[y] = g[y * w + x].toDouble(); col[k + y] = g[(h - k + y) * w + x].toDouble() }
            col.sort()
            bg0[x] = kotlin.math.floor((col[k - 1] + col[k]) / 2).toInt()
        }
        val win = max(3, min(h or 1, 255))
        val r = win / 2
        val bg = IntArray(w)
        val buf = IntArray(win)
        for (x in 0 until w) {
            for (t in 0 until win) buf[t] = bg0[(x - r + t).coerceIn(0, w - 1)]
            buf.sort()
            bg[x] = buf[r]
        }
        val d = FloatArray(w * h)
        val hist = LongArray(256)
        for (y in 0 until h) for (x in 0 until w) {
            val v = kotlin.math.abs(g[y * w + x].toFloat() - bg[x].toFloat())
            d[y * w + x] = v
            hist[v.toInt()]++
        }
        for (b in 1 until 256) hist[b] += hist[b - 1]
        val target = 0.98 * hist[255]
        var idx = 0
        while (idx < 256 && hist[idx] < target) idx++
        val hi = max(idx.toDouble(), 24.0)
        val s = (255.0 / hi).toFloat()
        return IntArray(w * h) { (255f - (d[it] * s).coerceIn(0f, 255f)).toInt() }
    }
}

/** 翻译用的一块：一段话 / 一个菜名 / 一个价格 */
data class OcrBlock(
    val lines: List<Int>,
    val text: String,
    val price: Boolean,
    /** 转正后的外框（只用于排序、合并判断） */
    val box: List<Float>,
    /** 价格块：同一行左边最近的文字块下标 */
    val labelOf: Int?,
    val row: Int,
)

object OcrLayout {
    private val LEADER = Regex("[.·…‥・_]{2,}|(?:[.·] ){2,}")
    private val EDGE = Regex("^[\\s\\p{Z}.·…]+|[\\s\\p{Z}.·…]+$")
    private val SPACES = Regex("[\\s\\p{Z}]{2,}")
    private val CURRENCY = Regex("RM|Rp|VND|vnd|SAR|AED|EGP|RUB|บาท|ກີບ|[Kk]ip|руб|ر\\.س|د\\.إ|ج\\.م|(?<![\\u0621-\\u064A])(?:رس|دإ|جم)(?![\\u0621-\\u064A])|ريال|درهم|جنيه|[$€£¥￥₩₫₭฿₹₽đĐ円元원]")
    private val NON_PRICE = Regex("[\\p{Nd}\\s\\p{Z}.,:/\\-~～+%()（）×*]")
    private val LIST_START = Regex(
        "^[\\s\\p{Z}]*(?:[0-9０-９]{1,2}[.)、．）]|[(（][0-9一二三四五六七八九十]{1,3}[)）]|第[一二三四五六七八九十百0-9]+[条章款]|" +
            "[一二三四五六七八九十]{1,3}、|Điều\\s*\\p{Nd}|ข้อ\\s*\\p{Nd}|ມາດຕາ\\s*\\p{Nd}|Article\\s*\\p{Nd}|Section\\s*\\p{Nd}|Clause\\s*\\p{Nd}|" +
            "제\\s*\\p{Nd}+\\s*조|第\\p{Nd}+条|Fasal\\s*\\p{Nd}|धारा\\s*\\p{Nd}|[•·\\-–—*]\\s)"
    )

    fun clean(text: String): String {
        var t = LEADER.replace(text, " ")
        t = EDGE.replace(t, "")
        return SPACES.replace(t, " ").trim()
    }

    fun isPrice(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.none { it.isDigit() }) return false
        val rest = NON_PRICE.replace(CURRENCY.replace(t, ""), "")
        return rest.length <= 1
    }

    /** 文字行的中位倾角（弧度） */
    fun pageAngle(quads: List<Quad>): Double {
        val angs = ArrayList<Double>()
        for (q in quads) {
            val dx = (q.pts[1].first - q.pts[0].first).toDouble()
            val dy = (q.pts[1].second - q.pts[0].second).toDouble()
            if (dx > 0 && abs(dx) > 2 * abs(dy)) angs.add(atan2(dy, dx))
        }
        if (angs.isEmpty()) return 0.0
        angs.sort()
        return angs[angs.size / 2]
    }

    private class Item(val i: Int, val text: String, val x0: Double, val y0: Double, val x1: Double, val y1: Double, val price: Boolean) {
        val h get() = y1 - y0
    }

    private class Blk(val lines: MutableList<Int>, var text: String, val price: Boolean, var box: DoubleArray, var last: Item, val row: Int) {
        var labelOf: Int? = null
    }

    private class Row(var y0: Double, var y1: Double, val items: MutableList<Item>)

    /** rtl=从右往左的文字（阿拉伯文）：横坐标镜像后同一套规则（右边对齐才并段、同一行从右往左、价格挂右边的菜名），框再镜像回来 */
    /**
     * 认得没把握的块（12-31，取景“认错字”、拍照慢）：真实菜单照片上一张约 100 行，平均把握 <0.6 的几乎全是花纹、图片、
     * 斜着的小字认出来的乱码（“19GOGGGnGo…”“sS2รTEE”），翻出来是一串胡话，还每块多花一次翻译。
     * 规则：块里各行平均把握 < [JUNK_SCORE]，或 < [JUNK_SCORE_SHORT] 且字母不超过 2 个 → 不翻、不盖译文（点开仍能看到原文）。
     * 价格块不算。↔ layout.junk
     */
    fun junk(blocks: List<OcrBlock>, scores: List<Float>): Set<Int> = blocks.indices.filter { i ->
        val b = blocks[i]
        if (b.price || b.lines.isEmpty()) return@filter false
        val m = b.lines.sumOf { scores.getOrElse(it) { 1f }.toDouble() } / b.lines.size
        val letters = b.text.count { it.isLetter() }
        m < JUNK_SCORE || (m < JUNK_SCORE_SHORT && letters <= 2)
    }.toSet()

    const val JUNK_SCORE = 0.6
    const val JUNK_SCORE_SHORT = 0.75

    /**
     * 原文已经是译文那种语言、不用翻（12-31）：译成中文时，韩国、英文菜单上常并排印着中文菜名（实拍里约一成的块），
     * 原样留着就能看，不翻也不盖。只看“译成中文、原文不是中日文、汉字占字母六成以上”这一种，别的不猜。↔ layout.in_target
     */
    fun inTarget(text: String, from: String, to: String): Boolean {
        if (to != "zh" || from == "zh" || from == "ja") return false
        val letters = text.count { it.isLetter() }
        if (letters == 0) return false
        val han = text.count { it.code in 0x4E00..0x9FFF || it.code in 0x3400..0x4DBF }
        return han * 10 >= letters * 6
    }

    /**
     * 画译文底框用的块（12-31 用户“白色底…偏大会覆盖”）：每块的框换成它各行贴字四边形（[InkFit]）在转正坐标里的外框，
     * 行没有贴字结果（[ink] 为 null）时用检测框。分块、排序、合并仍按检测框（[blocks]），只是画的框变小。↔ layout.ink_blocks
     */
    fun inkBlocks(blocks: List<OcrBlock>, quads: List<Quad>, ink: List<Quad?>): List<OcrBlock> {
        val a = pageAngle(quads)
        val ca = cos(-a)
        val sa = sin(-a)
        return blocks.map { b ->
            var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
            for (i in b.lines) for ((x, y) in (ink.getOrNull(i) ?: quads[i]).pts) {
                val rx = (x * ca - y * sa).toFloat()
                val ry = (x * sa + y * ca).toFloat()
                x0 = min(x0, rx); y0 = min(y0, ry); x1 = max(x1, rx); y1 = max(y1, ry)
            }
            if (b.lines.isEmpty()) b else b.copy(box = listOf(x0, y0, x1, y1))
        }
    }

    fun blocks(quads: List<Quad>, texts: List<String>, rtl: Boolean = false): List<OcrBlock> {
        val a = pageAngle(quads)
        val ca = cos(-a)
        val sa = sin(-a)
        val items = ArrayList<Item>()
        for (i in quads.indices) {
            val t = clean(texts[i])
            if (t.isEmpty()) continue
            val q = quads[i].pts.map { (x, y) -> (x * ca - y * sa) to (x * sa + y * ca) }
            val x0 = q.minOf { it.first }
            val x1 = q.maxOf { it.first }
            items.add(Item(i, t, if (rtl) -x1 else x0, q.minOf { it.second }, if (rtl) -x0 else x1, q.maxOf { it.second }, isPrice(t)))
        }
        if (items.isEmpty()) return emptyList()
        val rows = ArrayList<Row>()
        for (it in items.sortedBy { it.y0 }) {
            var placed = false
            for (r in rows) {
                val ov = min(it.y1, r.y1) - max(it.y0, r.y0)
                if (ov >= 0.5 * min(it.h, r.y1 - r.y0)) {
                    r.items.add(it)
                    r.y0 = min(r.y0, it.y0)
                    r.y1 = max(r.y1, it.y1)
                    placed = true
                    break
                }
            }
            if (!placed) rows.add(Row(it.y0, it.y1, mutableListOf(it)))
        }
        val sortedRows = rows.sortedBy { it.y0 }
        val order = sortedRows.flatMap { r -> r.items.sortedBy { it.x0 } }
        val rowOf = HashMap<Int, Int>()
        sortedRows.forEachIndexed { ri, r -> r.items.forEach { rowOf[it.i] = ri } }
        val pricedRows = order.filter { it.price }.map { rowOf[it.i]!! }.toSet()
        fun pricedRow(it: Item) = rowOf[it.i] in pricedRows && !it.price
        fun colWidth(it: Item): Double {
            val right = order.filter { o -> abs(o.x0 - it.x0) <= 1.5 * it.h && !o.price }.maxOfOrNull { o -> o.x1 } ?: it.x1
            return max(1.0, right - it.x0)
        }

        val out = ArrayList<Blk>()
        var open = ArrayList<Blk>()
        for (it in order) {
            var merged = false
            if (!it.price && !LIST_START.containsMatchIn(it.text)) {
                for (b in open) {
                    val last = b.last
                    val gap = it.y0 - last.y1
                    if (abs(it.x0 - last.x0) <= 1.5 * last.h && gap >= -0.3 * last.h && gap <= 0.8 * last.h &&
                        max(it.h, last.h) / max(1.0, min(it.h, last.h)) <= 1.25 &&
                        (last.x1 - last.x0) >= 0.75 * colWidth(last) &&
                        !pricedRow(last) && !pricedRow(it) &&
                        !last.text.trimEnd().endsWith(":") && !last.text.trimEnd().endsWith("：") &&
                        rowOf[it.i] != rowOf[last.i]
                    ) {
                        val joiner = if (cjkEnd(last.text) && cjkStart(it.text)) "" else " "
                        b.text += joiner + it.text
                        b.lines.add(it.i)
                        b.last = it
                        b.box = doubleArrayOf(min(b.box[0], it.x0), b.box[1], max(b.box[2], it.x1), it.y1)
                        merged = true
                        break
                    }
                }
            }
            if (merged) continue
            val b = Blk(mutableListOf(it.i), it.text, it.price, doubleArrayOf(it.x0, it.y0, it.x1, it.y1), it, rowOf[it.i]!!)
            out.add(b)
            open = ArrayList(open.filter { o -> abs(o.last.x0 - it.x0) > 1.5 * it.h })
            if (!it.price) open.add(b)
        }
        for (b in out) {
            if (!b.price) continue
            var best: Int? = null
            for ((j, c) in out.withIndex()) {
                if (c.price || c.box[2] > b.box[0] + 2) continue
                if (rowOf[c.last.i] == b.row || rowOf[c.lines[0]] == b.row) {
                    if (best == null || c.box[2] > out[best].box[2]) best = j
                }
            }
            b.labelOf = best
        }
        return out.map {
            val bx = if (rtl) doubleArrayOf(-it.box[2], it.box[1], -it.box[0], it.box[3]) else it.box
            OcrBlock(it.lines.toList(), it.text, it.price, bx.map { v -> v.toFloat() }, it.labelOf, it.row)
        }
    }

    /**
     * 原图上不单独盖译文、也不单独翻译的碎片块：去掉空白后不超过 4 个字，且一半以上面积落在另一个更大的块里
     * （泰文叠加声调、杂点被检测成单独小框）。与 layout.py fragments 相同。
     */
    fun fragments(blocks: List<OcrBlock>): Set<Int> {
        val out = HashSet<Int>()
        for ((i, b) in blocks.withIndex()) {
            if (b.price) continue
            if (b.text.count { !it.isWhitespace() } > 4) continue
            val r = b.box
            val ar = max(1e-6, (r[2] - r[0]).toDouble() * (r[3] - r[1]))
            for ((j, o) in blocks.withIndex()) {
                if (j == i) continue
                val q = o.box
                val iw = (min(r[2], q[2]) - max(r[0], q[0])).toDouble()
                val ih = (min(r[3], q[3]) - max(r[1], q[1])).toDouble()
                if (iw > 0 && ih > 0 && iw * ih >= 0.5 * ar && (q[2] - q[0]).toDouble() * (q[3] - q[1]) > ar) {
                    out.add(i)
                    break
                }
            }
        }
        return out
    }

    /**
     * 原图上盖译文用的框（转正后的坐标，画时整体按 [pageAngle] 转回去）。相邻块的框互相压住时，从重叠窄的方向的中线切开
     * （上下叠切上下、左右叠切左右），来回 3 遍；[skip] 里的块为 null。与 layout.py draw_boxes 相同（D-001P，用户 12-21“段落重叠”）。
     */
    fun drawBoxes(blocks: List<OcrBlock>, skip: Set<Int> = emptySet()): List<FloatArray?> {
        val idx = blocks.indices.filter { it !in skip }
        val r = arrayOfNulls<DoubleArray>(blocks.size)
        for (i in idx) r[i] = DoubleArray(4) { k -> blocks[i].box[k].toDouble() }
        repeat(3) {
            for (i in idx) for (j in idx) {
                if (i == j) continue
                val a = r[i]!!
                val b = r[j]!!
                val iw = min(a[2], b[2]) - max(a[0], b[0])
                val ih = min(a[3], b[3]) - max(a[1], b[1])
                if (iw <= 0 || ih <= 0) continue
                if (ih <= iw && (a[1] + a[3]) < (b[1] + b[3])) {
                    val m = (a[3] + b[1]) / 2
                    a[3] = min(a[3], m); b[1] = max(b[1], m)
                } else if (ih > iw && (a[0] + a[2]) < (b[0] + b[2])) {
                    val m = (a[2] + b[0]) / 2
                    a[2] = min(a[2], m); b[0] = max(b[0], m)
                }
            }
        }
        return r.map { d -> d?.let { floatArrayOf(it[0].toFloat(), it[1].toFloat(), it[2].toFloat(), it[3].toFloat()) } }
    }

    private fun cjk(c: Char): Boolean {
        val o = c.code
        return o in 0x3000..0x9FFF || o in 0xF900..0xFAFF || o in 0xFF00..0xFFEF || o in 0x0E00..0x0EFF
    }

    private fun cjkEnd(t: String) = t.isNotEmpty() && cjk(t.last())
    private fun cjkStart(t: String) = t.isNotEmpty() && cjk(t.first())
}
