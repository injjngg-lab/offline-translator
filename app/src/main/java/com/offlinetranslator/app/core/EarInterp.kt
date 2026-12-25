package com.offlinetranslator.app.core

/**
 * 耳机同声传译（R89，D-001J，用户 12-24：“戴着耳机对方一边说，耳朵里一边听译好的中文”“旧的跳过不行”
 * “屏幕上可以稍微牺牲一点点时间，但完整准确”）。纯逻辑，单元测试 EarFollowTest / EarPaceTest 覆盖。
 *
 * 做法（资料与取舍见 roadmap.md 第六节 D-001J）：
 * - 念屏幕上“连着两次看到都没变、又不在会变的淡色尾巴里”的译文，对方还在说也念（[EarFollow]）：
 *   正文（准确版）切到最近的句读处就念；边说边出的草稿里**已经固定的小半句**（两次识别一致、说完了、翻过一次就不再改，
 *   见 [LiveDraft]）整句先念——第一声不用等停顿切段（用户 12-24 嫌第一声 11 秒太长，同意“定下来的小半句先念”）。
 *   这条消息定下来（说完了 / 后面另起了气泡）时把剩下的全部念完。
 * - 草稿念过以后准确版换上来（措辞可能不同）：按**原文**对位——记住念过的译文对应原文说到哪，在新原文里找到同一处，
 *   只把**没念过的那截原文**单独翻一遍来念（[rest]），念过的不回头（真机 0.1.0-b62bc61：退回句读重念，一共多念了 18%，前后不接还拖慢）；
 *   那一截翻不出来时才按比例退到最近的句读接着念（宁可重复半句，不漏）。
 * - **不跳过**：每条消息按顺序念，前一条没念完不念后一条；屏幕上的译文后来被重识别改了字，按改后的文字找到“念到哪了”接着念，
 *   最多重复或漏掉切口附近几个字，不会整句丢（[EarFollow.rewrites] 记次数）。
 * - **落后追赶只靠加快语速**（[EarPace]），不删减内容。最快 1.5 倍（用户 12-24 真机后从 2 倍降下来：“太快很多没听清”→“降”）；
 *   研究（Zheng 2020 arXiv 2010.10048）测过整句 2 倍时自然度 4.0→2.1 分。排队不到 2 秒不加速。
 */
class EarFollow(
    private val tight: Boolean,
    /** 单独翻一截原文：还在翻返回 null（下次再问），翻不了返回空串（退回按比例对位） */
    private val rest: ((String) -> String?)? = null,
) {
    /**
     * 一条消息此刻的样子。[paras] 一小段一小段对应的原文和译文（正文在前、草稿在后，草稿最后一段没翻的译文为空）；
     * 不给就是只有一段译文 [text]（没有原文，按译文对位）。[faint] 整条译文末尾还会变的字数，[final] 这条已经定下来（说完了）。
     */
    data class Item(val id: Long, val text: String, val faint: Int = 0, val final: Boolean = false, val paras: List<Para>? = null) {
        internal fun parts(): List<Para> = paras ?: listOf(Para("", text))
    }

    /** 一条消息念到哪：[src] 念完的小段对应的原文（当时的写法）；[at]/[tr] 最近念的那一小段在原文里的起点（投影下标）和已念的译文 */
    private class Pos(var src: String = "", var at: Int = -1, var paraSrc: String = "", var tr: String = "")

    private val pos = HashMap<Long, Pos>()
    private val lastSeen = HashMap<Long, String>()
    private val said = HashMap<Long, StringBuilder>()

    /** 念过的部分后来被改写、要重新对位的次数（诊断用） */
    var rewrites = 0
        private set

    /** 这条消息已经交去念的译文（测试和诊断用） */
    fun spokenOf(id: Long): String = said[id]?.toString() ?: ""

    /**
     * 按屏幕上的消息（旧→新）算出这次要新念的几小段，按顺序返回。
     * 遇到第一条还没定下来的消息就停：后面的要等它念完（顺序不乱、不跳过）。
     */
    fun update(items: List<Item>): List<String> {
        val out = ArrayList<String>()
        for (it in items) {
            val done = follow(it, out)
            if (!done) break
        }
        return out
    }

    /** 跟一条消息；返回 true = 这条念完了、可以接着看下一条 */
    private fun follow(it: Item, out: MutableList<String>): Boolean {
        val parts = it.parts()
        if (parts.all { p -> p.translation.isBlank() }) return it.final
        val p = pos.getOrPut(it.id) { Pos() }
        // 原文拼起来，每小段在里面的范围（按投影：只算字母数字，大小写不分）
        val srcAll = StringBuilder()
        val ranges = ArrayList<IntRange>()
        for (q in parts) {
            val a = srcAll.length
            srcAll.append(proj(q.source))
            ranges += a until srcAll.length
        }
        val S = srcAll.toString()
        val donePos = alignSrc(p.src, S)
        // 哪些译文字是稳的：连着两次一样、又不在淡色尾巴里（定下来了就全稳）
        val joined = parts.joinToString(SEP) { q -> q.translation }
        val prev = lastSeen[it.id]
        lastSeen[it.id] = joined
        val stableJoined = if (it.final) joined.length else {
            val f = it.faint.coerceIn(0, joined.length)
            minOf(joined.length - (if (f > 0) f + 1 else 0), if (prev == null) 0 else commonPrefix(prev, joined))
        }
        var off = 0
        for ((i, q) in parts.withIndex()) {
            val tr = q.translation
            val trOff = off
            off += tr.length + SEP.length
            val r = ranges[i]
            val a = r.first
            val b = r.last + 1
            if (tr.isBlank()) {
                if (it.final) continue
                return false
            }
            // 这一小段的原文已经全部念过（草稿念过、准确版换上来的那段也算）
            val hasSrc = b > a
            if (hasSrc && b <= donePos) continue
            // 前半截念过、译文换了说法：只翻、只念没念过的那截原文
            if (rest != null && hasSrc && donePos > a && !(p.at == a && p.tr.isNotEmpty() && tr.startsWith(p.tr))) {
                if (trOff + tr.length > stableJoined) return false   // 准确版的原文和译文先等两次一样
                val raw = rawFrom(q.source, donePos - a)
                val t = if (raw.isEmpty()) "" else (rest.invoke(raw) ?: return false).trim()
                if (raw.isEmpty() || t.isNotEmpty()) {
                    rewrites++
                    if (t.any { c -> c.isLetterOrDigit() }) speak(it.id, t, out)
                    p.at = a
                    p.paraSrc = proj(q.source)
                    p.tr = tr
                    p.src = S.substring(0, b)
                    continue
                }
            }
            val start = startIn(p, q, a, b, donePos, hasSrc)
            val stableEnd = (stableJoined - trOff).coerceIn(0, tr.length)
            // 整段稳了，又不是开着的消息里最后一段（最后一段还可能接着长；草稿固定的小半句后面总跟着没翻的尾巴）：整段念完，不等句读
            val whole = stableEnd == tr.length && (it.final || i < parts.lastIndex)
            val cut = if (whole) tr.length else cutPoint(tr, start, stableEnd)
            if (cut > start) {
                val piece = tr.substring(start, cut).trim()
                if (piece.any { c -> c.isLetterOrDigit() }) speak(it.id, piece, out)
            }
            val reached = maxOf(cut, start)
            p.at = a
            p.paraSrc = proj(q.source)
            p.tr = tr.substring(0, reached)
            if (reached >= tr.length) {
                // 这一小段念完：原文记到它的结尾
                p.src = S.substring(0, maxOf(b, donePos))
                continue
            }
            // 没念完：原文进度不往回退（后面可能有草稿时已经念过的小段，别再念一遍）
            p.src = S.substring(0, maxOf(a, donePos))
            return false
        }
        return it.final
    }

    private fun speak(id: Long, piece: String, out: MutableList<String>) {
        out += piece
        said.getOrPut(id) { StringBuilder() }.let { sb -> if (sb.isNotEmpty() && !tight) sb.append(' '); sb.append(piece) }
    }

    /** 这一小段的译文从哪接着念 */
    private fun startIn(p: Pos, q: Para, a: Int, b: Int, donePos: Int, hasSrc: Boolean): Int {
        val tr = q.translation
        val same = p.at == a && p.tr.isNotEmpty() && (!hasSrc || proj(q.source).startsWith(p.paraSrc.take(maxOf(1, minOf(p.paraSrc.length, b - a) / 2))))
        if (same) {
            if (tr.startsWith(p.tr)) return p.tr.length
            rewrites++
            val e = anchorEnd(p.tr, tr)
            if (e >= 0) return e
            if (!hasSrc) return maxOf(commonPrefix(p.tr, tr), minOf(p.tr.length, tr.length) - BACKOFF).coerceIn(0, tr.length)
        }
        if (hasSrc && donePos > a) {
            // 原文前半截念过（草稿念的），译文换了措辞：按原文比例估到译文里，往回退到最近的句读
            rewrites++
            val est = ((donePos - a).toDouble() / (b - a) * tr.length).toInt()
            return breakAtOrBefore(tr, minOf(tr.length, est + 2))
        }
        return 0
    }

    /** 已念的 [s] 的结尾几个字在新译文 [t] 里离原位置最近的那处之后；找不到 -1 */
    private fun anchorEnd(s: String, t: String): Int {
        val lcp = commonPrefix(s, t)
        val anchor = minOf(ANCHOR, s.length)
        if (anchor < 2) return -1
        val tail = s.substring(s.length - anchor)
        var best = -1
        var idx = t.indexOf(tail, maxOf(0, lcp - anchor))
        while (idx >= 0) {
            if (best < 0 || kotlin.math.abs(idx + anchor - s.length) < kotlin.math.abs(best + anchor - s.length)) best = idx
            idx = t.indexOf(tail, idx + 1)
        }
        return if (best >= 0) best + anchor else -1
    }

    /** 念过的原文 [old] 在新原文 [new]（都是投影）里念到哪 */
    private fun alignSrc(old: String, new: String): Int {
        if (old.isEmpty()) return 0
        if (new.startsWith(old)) return old.length
        // 念过的比现在屏幕上的还长（草稿带着下一句的开头，准确版只到这一句）：现在的结尾在念过的里面差不多的位置，就是全念过了
        if (new.length < old.length && new.length >= COVERED_TAIL) {
            val at = old.indexOf(new.substring(new.length - COVERED_TAIL), maxOf(0, new.length - COVERED_TAIL - COVERED_SLACK))
            if (at >= 0 && at + COVERED_TAIL <= new.length + COVERED_SLACK) return new.length
        }
        val k = minOf(old.length, if (srcTight(old)) 4 else 10)
        if (k >= 3) {
            val tail = old.substring(old.length - k)
            var best = -1
            var idx = new.indexOf(tail)
            while (idx >= 0) {
                if (best < 0 || kotlin.math.abs(idx + k - old.length) < kotlin.math.abs(best + k - old.length)) best = idx
                idx = new.indexOf(tail, idx + 1)
            }
            if (best >= 0) return best + k
        }
        // 找不到：往回退一点（宁可重复几个字也不漏）
        val back = if (srcTight(old)) 2 else 6
        return maxOf(commonPrefix(old, new), minOf(old.length, new.length) - back).coerceIn(0, new.length)
    }

    private fun srcTight(s: String) = s.count { it.code > 0x2E80 } * 2 > s.length

    /** [end] 以前最靠后的句读之后；没有就 0（整段重念） */
    private fun breakAtOrBefore(t: String, end: Int): Int {
        var i = end
        while (i > 0) {
            if (t[i - 1] in BREAKS) return i
            i--
        }
        return 0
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
        private const val COVERED_TAIL = 6
        private const val COVERED_SLACK = 8
        /** 一小段至少几个字（词）才念 */
        const val MIN_UNITS = 4
        /** 没有句读时，攒到这么多字（词）也念 */
        const val LONG_UNITS = 16
        private const val SEP = "\u0000"
        val BREAKS = setOf('。', '！', '？', '；', '，', '、', '：', '…', '.', '!', '?', ';', ',', ':', '\n', '」', '”')

        /** [s] 里前 [skip] 个字母数字之后的原文；落在单词中间就从这个词开头算起，开头的标点空格去掉 */
        fun rawFrom(s: String, skip: Int): String {
            var i = 0
            var n = 0
            while (i < s.length && n < skip) { if (s[i].isLetterOrDigit()) n++; i++ }
            val word = { c: Char -> c.isLetterOrDigit() && c.code < 0x0E00 }   // 泰文、中日文没有空格，不按词退
            if (i < s.length && word(s[i])) while (i > 0 && (word(s[i - 1]) || s[i - 1] == '\'')) i--
            return s.substring(i).trimStart { !it.isLetterOrDigit() }.trim()
        }

        /** 原文投影：只留字母数字、小写（草稿和准确版标点、大小写常不同） */
        fun proj(s: String): String = buildString { for (c in s) if (c.isLetterOrDigit()) append(c.lowercaseChar()) }

        fun commonPrefix(a: String, b: String): Int {
            val n = minOf(a.length, b.length)
            var i = 0
            while (i < n && a[i] == b[i]) i++
            return i
        }
    }
}

/**
 * 落后时自动加快（只加速，不删内容）。[backlogSeconds] = 前面排着、还没念完的还要多少秒（不含这一段自己：
 * 真机 0.1.0-b62bc61 把自己也算进去，前面没人排队的长句也加速，九成时间在 1.3 倍以上，用户听不清）。
 * ≤2 秒不加速；2–10 秒慢慢升到 1.5 倍；再多也不超过 1.5 倍（用户 12-24：原定 2 倍，真机听不清后同意“降”）。
 * 用户设置的语速当底数，乘上去总共也不超过 [MAX_RATE]（用户设的语速本身比 1.5 倍还快时照用户的）。
 */
object EarPace {
    const val MAX_FACTOR = 1.5f
    const val MAX_RATE = 1.5f

    fun factor(backlogSeconds: Double): Float = when {
        backlogSeconds <= 2.0 -> 1.0f
        backlogSeconds <= 10.0 -> (1.0 + 0.5 * (backlogSeconds - 2.0) / 8.0).toFloat()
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
        val rate = EarPace.rate(backlog(nowMs), base)
        val dur = EarPace.seconds(text, lang, rate)
        finishAtMs = maxOf(finishAtMs, nowMs) + (dur * 1000).toLong()
        return rate
    }

    fun reset() { finishAtMs = 0L }
}
