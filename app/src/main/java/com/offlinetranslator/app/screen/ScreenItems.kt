package com.offlinetranslator.app.screen

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 屏幕翻译（R121，D-002ST）的纯逻辑部分，不碰安卓，单元测试 ScreenItemsTest。
 *
 * 无障碍服务把屏幕上每个带字的控件（文字 + 在屏幕上的位置）交给这里：
 * - [clean]：去掉外层容器重复的字（网页里外层常把里面几行字拼在一起再报一遍）、空的、看不见的、太小的；
 * - [needsTranslation]：已经是目标语言的、纯数字价格符号的不翻；
 * - [order]：先翻屏幕中间看得最清楚的，再往上下扩；
 * - [shift]：滚动了多少就把那个滚动区域里的译文挪多少（下一次读屏之前也对得上）。
 */
data class Box(val l: Int, val t: Int, val r: Int, val b: Int) {
    val w get() = r - l
    val h get() = b - t
    val cx get() = (l + r) / 2
    val cy get() = (t + b) / 2
    fun contains(o: Box) = o.l >= l && o.t >= t && o.r <= r && o.b <= b
    fun intersects(o: Box) = l < o.r && o.l < r && t < o.b && o.t < b
    fun offset(dx: Int, dy: Int) = Box(l + dx, t + dy, r + dx, b + dy)
}

data class ScreenItem(val text: String, val box: Box)

object ScreenItems {
    /** 一屏最多处理的块数（网页很长时只要屏幕上看得见的，这是上限防卡） */
    const val MAX_ITEMS = 150
    /** 一块最长多少字（整段长文照样整段翻，太长的截断防一块卡住后面） */
    const val MAX_CHARS = 600

    private val LETTER = Regex("\\p{L}")
    private val SPACES = Regex("\\s+")

    fun normalize(s: String) = s.replace(SPACES, " ").trim()

    /**
     * 清理一屏的字：只留和屏幕相交、有字母、不太小的；同样的字在同一位置只留一份；
     * 外层框把里面的字整段包住又报一遍的，去掉外层（留里面的，位置更准）。
     */
    fun clean(raw: List<ScreenItem>, screen: Box, minH: Int = 8): List<ScreenItem> {
        val items = raw.asSequence()
            .map { it.copy(text = normalize(it.text).take(MAX_CHARS)) }
            .filter { it.text.isNotEmpty() && LETTER.containsMatchIn(it.text) }
            .filter { it.box.w > 0 && it.box.h >= minH && it.box.intersects(screen) }
            .distinctBy { it.text to it.box }
            .toList()
        val out = items.filter { outer ->
            // 外层：完全包住别的块，并且那些块的字都在它的字里 → 是重复报的容器
            val inner = items.filter { it !== outer && outer.box.contains(it.box) && it.box != outer.box }
            !(inner.isNotEmpty() && inner.all { outer.text.contains(it.text) })
        }
        return out.sortedWith(compareBy({ it.box.t }, { it.box.l })).take(MAX_ITEMS)
    }

    /** 价格、编号、时间这类纯数字符号块（字母不到两个）不翻；已经是目标语言（[isTarget]）的不翻 */
    fun needsTranslation(text: String, isTarget: (String) -> Boolean): Boolean {
        if (LETTER.findAll(text).count() < 2 && !text.any { it.code in 0x3040..0x9FFF || it.code in 0xAC00..0xD7AF }) return false
        return !isTarget(text)
    }

    /** 先翻离屏幕中间（偏上三分之一，眼睛先看的地方）近的，屏幕外的排最后 */
    fun order(items: List<ScreenItem>, screen: Box): List<ScreenItem> {
        val focus = screen.t + screen.h * 2 / 5
        return items.sortedBy { i ->
            val off = if (i.box.intersects(screen)) 0 else 1_000_000
            off + abs(i.box.cy - focus)
        }
    }

    /** 滚动：[area]（滚动的那个控件的屏幕位置）里的块整体挪 (-dx, -dy)，挪出 [area] 的就不显示了 */
    /**
     * 一次读屏没读完（超时）时：新读到的为准，旧的块里和新块不重叠的先留着（多半是这次没来得及读到的），
     * 免得没读到的行译文一闪就没、下次又重翻。换了页面（newScreen）不留旧的。
     */
    fun mergeTruncated(fresh: List<ScreenItem>, old: List<ScreenItem>, newScreen: Boolean): List<ScreenItem> =
        if (newScreen) fresh else fresh + old.filter { o -> fresh.none { it.box.intersects(o.box) } }

    fun shift(items: List<ScreenItem>, area: Box, dx: Int, dy: Int): List<ScreenItem> =
        items.mapNotNull { i ->
            if (!area.contains(Box(i.box.cx, i.box.cy, i.box.cx, i.box.cy))) return@mapNotNull i
            val moved = i.copy(box = i.box.offset(-dx, -dy))
            if (moved.box.intersects(area)) moved else null
        }

    /**
     * 译文字号：从原文那一行的高度开始（原文多高、译文就多大），放不下就缩，最小 [minPx]；
     * [measure] 返回某字号排进框宽要几行，[lineH] 每行高（字号的倍数）。
     */
    /**
     * 每块译文最多能占到哪（用户 12-31“注意译文相互别覆盖”）：译文比原文长时往下、往右撑，
     * 但不能盖到下面 / 右边别的原文块上。返回每块的 (最右, 最下) 屏幕坐标，顺序和 [boxes] 一样。
     * 下面的块：横向有重叠、顶边比本块顶边低的块里最高的那个顶边（至少到本块原文底边）；没有就到屏幕底。右边同理（纵向有重叠的）。
     */
    fun room(boxes: List<Box>, screen: Box): List<Pair<Int, Int>> = boxes.mapIndexed { i, b ->
        var bottom = screen.b
        var right = screen.r
        boxes.forEachIndexed { j, o ->
            if (j == i) return@forEachIndexed
            val hOverlap = o.l < b.r && b.l < o.r
            val vOverlap = o.t < b.b && b.t < o.b
            if (hOverlap && o.t > b.t) bottom = minOf(bottom, maxOf(o.t, b.b))
            if (vOverlap && o.l >= b.r - 1 && o.l < right) right = o.l
        }
        maxOf(right, b.r) to maxOf(bottom, b.b)
    }

    fun fitSize(box: Box, maxPx: Float, minPx: Float, lineH: Float, measure: (Float) -> Int): Float {
        var size = min(maxPx, max(minPx, box.h * 0.72f))
        while (size > minPx) {
            val lines = measure(size)
            if (lines * size * lineH <= box.h * 1.15f) return size
            size -= 1f
        }
        return minPx
    }
}
