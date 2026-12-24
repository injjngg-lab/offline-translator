package com.offlinetranslator.app.core

/**
 * 耳机同声传译（R82，D-001J，用户 12-24：“戴着耳机对方一边说，耳朵里一边听译好的中文”“旧的跳过不行”
 * “屏幕上可以稍微牺牲一点点时间，但完整准确”）。纯逻辑，单元测试 EarFollowTest / EarPaceTest 覆盖。
 *
 * 做法（资料与取舍见 roadmap.md 第六节 D-001J）：
 * - 念的永远是屏幕上的**正式译文**（不是会跳的草稿），对方还在说也念：一条消息里“连着两次看到都没变、又不在会变的淡色尾巴里”
 *   的部分，切到最近的句读处就念出来（[EarFollow]）；这条消息定下来（说完了 / 后面另起了气泡）时把剩下的全部念完。
 * - **不跳过**：每条消息按顺序念，前一条没念完不念后一条；屏幕上的译文后来被重识别改了字，按改后的文字找到“念到哪了”接着念，
 *   最多重复或漏掉切口附近几个字，不会整句丢（[EarFollow.rewrites] 记次数）。
 * - **落后追赶只靠加快语速**（[EarPace]），不删减内容。最快 2 倍（用户 12-24：“最快加到2倍”）；研究（Zheng 2020
 *   arXiv 2010.10048）测过整句 2 倍时自然度 4.0→2.1 分，所以只在落后很多时才到 2 倍，排队不到 2 秒不加速。
 */
class EarFollow(private val tight: Boolean) {
    /** 一条消息此刻的样子：[text] 正式译文（不含草稿），[faint] 末尾还会变的字数，[final] 这条已经定下来（说完了） */
    data class Item(val id: Long, val text: String, val faint: Int = 0, val final: Boolean = false)

    private val spoken = HashMap<Long, String>()
    private val lastSeen = HashMap<Long, String>()

    /** 念过的部分后来被改写、要重新对位的次数（诊断用） */
    var rewrites = 0
        private set

    /** 这条消息已经交去念的译文（测试和诊断用） */
    fun spokenOf(id: Long): String = spoken[id] ?: ""

    /**
     * 按屏幕上的消息（旧→新）算出这次要新念的几小段，按顺序返回。
     * 遇到第一条还没定下来的消息就停：后面的要等它念完（顺序不乱、不跳过）。
     */
    fun update(items: List<Item>): List<String> {
        val out = ArrayList<String>()
        for (it in items) {
            val t = it.text
            // 还没有正式译文（识别中、灰字）：后面的都等它
            if (t.isBlank()) { if (it.final) continue else break }
            val s = spoken[it.id] ?: ""
            val start = alignedEnd(s, t)
            if (it.final) {
                if (start < t.length) {
                    val rest = t.substring(start).trim()
                    if (rest.isNotEmpty() && rest.any { c -> c.isLetterOrDigit() }) out += rest
                }
                spoken[it.id] = t
                lastSeen[it.id] = t
                continue
            }
            val prev = lastSeen[it.id]
            lastSeen[it.id] = t
            val stableEnd = minOf(t.length - it.faint.coerceIn(0, t.length), if (prev == null) 0 else commonPrefix(prev, t))
            val cut = cutPoint(t, start, stableEnd)
            if (cut > start) {
                val piece = t.substring(start, cut).trim()
                if (piece.any { c -> c.isLetterOrDigit() }) out += piece
                spoken[it.id] = t.substring(0, cut)
            } else if (start != s.length || !t.startsWith(s)) {
                // 改写后对过位：记下新文字里念到的位置，下次按新文字比
                spoken[it.id] = t.substring(0, start)
            }
            break
        }
        return out
    }

    /** 已念的 [s] 在新译文 [t] 里对应到哪（下标，之后的还没念） */
    private fun alignedEnd(s: String, t: String): Int {
        if (s.isEmpty()) return 0
        if (t.startsWith(s)) return s.length
        rewrites++
        val lcp = commonPrefix(s, t)
        // 用已念部分的结尾几个字在新文字里找：离原位置最近的那处
        val anchor = minOf(ANCHOR, s.length)
        if (anchor >= 2) {
            val tail = s.substring(s.length - anchor)
            var best = -1
            var idx = t.indexOf(tail, maxOf(0, lcp - anchor))
            while (idx >= 0) {
                if (best < 0 || kotlin.math.abs(idx + anchor - s.length) < kotlin.math.abs(best + anchor - s.length)) best = idx
                idx = t.indexOf(tail, idx + 1)
            }
            if (best >= 0) return best + anchor
        }
        // 找不到：按已念的长度估、往回退几个字（宁可重复几个字也不漏）
        return maxOf(lcp, minOf(s.length, t.length) - BACKOFF).coerceIn(0, t.length)
    }

    /** 在 [start, end] 里找最靠后的句读切点；没有句读但已经很长时，在词边界（按字写的语言直接按字）切 */
    private fun cutPoint(t: String, start: Int, end: Int): Int {
        if (end <= start) return start
        var i = end
        while (i > start) {
            if (t[i - 1] in BREAKS) {
                // 太短的一小截先不念（念“好，”这种碎片每段多一次合成开销），等攒够
                return if (units(t, start, i) >= MIN_UNITS) i else start
            }
            i--
        }
        if (units(t, start, end) < LONG_UNITS) return start
        if (tight) return end
        val sp = t.lastIndexOf(' ', end - 1)
        return if (sp > start) sp else start
    }

    /** 长度按“字”算：按字写的语言一个字算 1，其他语言一个词算 1 */
    private fun units(t: String, a: Int, b: Int): Int {
        val seg = t.substring(a, b)
        return if (tight) seg.count { it.isLetterOrDigit() } else seg.split(' ').count { w -> w.any { it.isLetterOrDigit() } }
    }

    companion object {
        const val ANCHOR = 6
        const val BACKOFF = 2
        /** 一小段至少几个字（词）才念 */
        const val MIN_UNITS = 4
        /** 没有句读时，攒到这么多字（词）也念 */
        const val LONG_UNITS = 16
        val BREAKS = setOf('。', '！', '？', '；', '，', '、', '：', '…', '.', '!', '?', ';', ',', ':', '\n', '」', '”')

        fun commonPrefix(a: String, b: String): Int {
            val n = minOf(a.length, b.length)
            var i = 0
            while (i < n && a[i] == b[i]) i++
            return i
        }
    }
}

/**
 * 落后时自动加快（只加速，不删内容）。[backlogSeconds] = 还没念完的（含这一段）按正常语速要念多少秒。
 * ≤2 秒不加速；2–8 秒线性升到 1.5 倍；8–15 秒升到 2 倍；再多也不超过 2 倍（用户 12-24“最快加到2倍”）。
 * 用户设置的语速当底数，乘上去总共也不超过 [MAX_RATE]（用户设的语速本身比 2 倍还快时照用户的）。
 */
object EarPace {
    const val MAX_FACTOR = 2.0f
    const val MAX_RATE = 2.0f

    fun factor(backlogSeconds: Double): Float = when {
        backlogSeconds <= 2.0 -> 1.0f
        backlogSeconds <= 8.0 -> (1.0 + 0.5 * (backlogSeconds - 2.0) / 6.0).toFloat()
        backlogSeconds <= 15.0 -> (1.5 + 0.5 * (backlogSeconds - 8.0) / 7.0).toFloat()
        else -> MAX_FACTOR
    }

    fun rate(backlogSeconds: Double, base: Float): Float =
        (base * factor(backlogSeconds)).coerceAtMost(maxOf(base, MAX_RATE))

    /** 正常语速一秒念多少“字”（中日一个字、韩泰老挝按字母、其他语言按字母），估排队时长用 */
    fun charsPerSecond(lang: Lang): Double = when (lang) {
        Lang.ZH, Lang.JA -> 4.5
        Lang.KO -> 6.0
        else -> 14.0
    }

    fun seconds(text: String, lang: Lang, rate: Float = 1.0f): Double =
        text.count { !it.isWhitespace() } / charsPerSecond(lang) / rate.coerceAtLeast(0.1f)
}

/** 估算“排着队、还没念完的”还有多少秒（按交出去时的语速算），念完（播放器空了）时归零 */
class EarClock {
    private var finishAtMs = 0L

    fun backlog(nowMs: Long): Double = maxOf(0L, finishAtMs - nowMs) / 1000.0

    /** 交出去一段：返回这段该用的语速 */
    fun push(nowMs: Long, text: String, lang: Lang, base: Float): Float {
        val normal = EarPace.seconds(text, lang, base)
        val rate = EarPace.rate(backlog(nowMs) + normal, base)
        val dur = EarPace.seconds(text, lang, rate)
        finishAtMs = maxOf(finishAtMs, nowMs) + (dur * 1000).toLong()
        return rate
    }

    fun reset() { finishAtMs = 0L }
}
