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
 *   研究（Zheng 2020 arXiv 2010.10048）测过整句 2 倍时自然度 4.0→2.1 分。
 * - **草稿小半句什么时候念**（D-005J，[EarWait]，英语、日语）：用户 12-25 同意“只慢耳机里的声音，等一句说完整再念”，随后嫌 8.7 秒太慢。
 *   大样本重放（英语 120 段 4.2 小时）选的念法：开口第一声有小半句就念；之后一句说完就念，没说完时耳机空着最多等 3 秒、
 *   正在念最多等 12 秒，到点只在把握够大的小句边界断开。其他语言（越泰老挝韩）照旧定下来就念（识别几乎没标点，等也等不出整句）。
 */
class EarFollow(
    private val tight: Boolean,
    /** 单独翻一截原文：还在翻返回 null（下次再问），翻不了返回空串（退回按比例对位） */
    private val rest: ((String) -> String?)? = null,
    /** 草稿小半句等不等（null = 定下来就念） */
    private val wait: EarWait? = null,
) {
    /**
     * 一条消息此刻的样子。[paras] 一小段一小段对应的原文和译文（正文在前、草稿在后，草稿最后一段没翻的译文为空）；
     * 不给就是只有一段译文 [text]（没有原文，按译文对位）。[faint] 整条译文末尾还会变的字数，[final] 这条已经定下来（说完了）。
     */
    data class Item(
        val id: Long, val text: String, val faint: Int = 0, val final: Boolean = false, val paras: List<Para>? = null,
        /** [paras] 里从第几段起是边说边出的草稿（前面是准确版正文）；草稿小半句按 [EarWait] 决定等不等 */
        val draftFrom: Int = Int.MAX_VALUE,
        /**
         * 正文（[draftFrom] 以前的小段）的译文还在逐字流出来（翻译没跑完）。这时正文小段停住两拍也不算整段定了：
         * 只按句读念到稳的地方，原文不记成念完，后面流出来的接着念。12-29 模拟器慢机器：译文一字一字出、两字之间停了 0.3 秒，
         * “部落”停两拍就被当整段念完、原文记成念过，后面流出来的“首领叫来了那个男孩…”全被跳过，念出字数只有 22%。
         */
        val streaming: Boolean = false,
    ) {
        internal fun parts(): List<Para> = paras ?: listOf(Para("", text))
    }

    /** 一条消息念到哪：[src] 念完的小段对应的原文（当时的写法）；[at]/[tr] 最近念的那一小段在原文里的起点（投影下标）和已念的译文 */
    private class Pos(var src: String = "", var at: Int = -1, var paraSrc: String = "", var tr: String = "", val seen: ArrayList<LongArray> = ArrayList())

    private val pos = HashMap<Long, Pos>()
    /**
     * 上一条消息定下来时，念过的草稿原文比它最后的正文还多出来的那截（投影）：草稿挂在旧气泡后面念过，切段后这截话进了新气泡。
     * 新气泡开头对得上就记成念过（12-30 模拟器耳机同传：几乎每段先按草稿念一遍、零点几秒后新气泡出来又整句念一遍，念出字数 169%）
     */
    private var spill = ""
    private val spilled = HashSet<Long>()
    private val lastSeen = HashMap<Long, String>()
    private val said = HashMap<Long, StringBuilder>()

    /** 念过的部分后来被改写、要重新对位的次数（诊断用） */
    var rewrites = 0
        private set

    /** 这条消息已经交去念的译文（测试和诊断用） */
    fun spokenOf(id: Long): String = said[id]?.toString() ?: ""

    /** 念到哪（只在测试里打日志用）：原文投影念到第几个字、最近那一小段起点和已念译文 */
    fun debugOf(id: Long): String = pos[id]?.let { "src=${it.src.length} at=${it.at} tr=${it.tr}" } ?: "-"

    /**
     * 按屏幕上的消息（旧→新）算出这次要新念的几小段，按顺序返回。
     * 遇到第一条还没定下来的消息就停：后面的要等它念完（顺序不乱、不跳过）。
     */
    fun update(items: List<Item>, nowMs: Long = 0L, backlog: Double = 0.0, idle: Double = Double.MAX_VALUE): List<String> {
        now = nowMs
        busy = backlog > EarWait.SPEAKING
        // 开口第一声：这次还什么都没念，或耳机已经空了一阵（对方停了一会儿又开口）
        fresh = said.isEmpty() || (backlog <= 0.0 && idle > EarWait.FRESH_IDLE)
        val out = ArrayList<String>()
        for (it in items) {
            val done = follow(it, out)
            if (!done) break
        }
        return out
    }

    private var now = 0L
    private var busy = false
    private var fresh = true

    /** 跟一条消息；返回 true = 这条念完了、可以接着看下一条 */
    private fun follow(it: Item, out: MutableList<String>): Boolean {
        val parts = it.parts()
        if (parts.all { p -> p.translation.isBlank() }) return it.final
        val fresh = !pos.containsKey(it.id)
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
        if (fresh && spill.isNotEmpty()) { p.src = S.substring(0, spillIn(spill, S)); spill = "" }
        val donePos = alignSrc(p.src, S)
        if (it.final && p.src.length > S.length && spilled.add(it.id)) spill = leftover(p.src, S)
        // 哪些译文字是稳的：连着两次一样、又不在淡色尾巴里（定下来了就全稳）
        val joined = parts.joinToString(SEP) { q -> q.translation }
        val prev = lastSeen[it.id]
        lastSeen[it.id] = joined
        val stableJoined = if (it.final) joined.length else {
            val f = it.faint.coerceIn(0, joined.length)
            minOf(joined.length - (if (f > 0) f + 1 else 0), if (prev == null) 0 else commonPrefix(prev, joined))
        }
        var off = 0
        var gateUntil: Int? = null   // 草稿小半句念到第几段（含）；null = 还没算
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
            // 准确版译文里找得到念过的那句的主体（只是删了/换了开头的“于是，”之类）：从那之后接着念准确版，不另翻没念过的原文。
            // 另翻那截原文的说法常比准确版啰嗦还不准（“然后给了他50块冷冰冰的食物” vs “并给了他50块冰块”），12-30 模拟器念出字数 133%
            val anc = if (hasSrc && p.at == a && p.tr.isNotEmpty() && !tr.startsWith(p.tr)) contentAnchor(p.tr, tr) else -1
            // 前半截念过、译文换了说法：只翻、只念没念过的那截原文
            if (rest != null && anc < 0 && hasSrc && donePos > a && !(p.at == a && p.tr.isNotEmpty() && tr.startsWith(p.tr))) {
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
            // 译文还是上回念过的那句、原文却换了或变长了（准确版原文先换上来，译文还没重翻）：念完这句只算念过原来那截原文，
            // 不能把新原文整段记成念过（12-30 模拟器：两遍并成一个气泡时，后半句“并给了他50块冰块”因此一直没念）
            val staleTr = hasSrc && p.at == a && p.tr.isNotEmpty() && tr == p.tr && proj(q.source) != p.paraSrc
            val start = if (anc >= 0) { rewrites++; anc } else startIn(p, q, a, b, donePos, hasSrc)
            val stableEnd = (stableJoined - trOff).coerceIn(0, tr.length)
            // 这一小段的译文已经出全了（正文还在流式翻译时不算，见 [Item.streaming]）
            val settled = it.final || !(it.streaming && i < it.draftFrom)
            // 整段稳了，又不是开着的消息里最后一段（最后一段还可能接着长；草稿固定的小半句后面总跟着没翻的尾巴）：整段念完，不等句读
            val whole = settled && stableEnd == tr.length && (it.final || i < parts.lastIndex)
            // 草稿小半句：等一句说完整（或等到点）再念（D-005J）
            if (wait != null && !it.final && i >= it.draftFrom && start == 0) {
                val until = gateUntil ?: (i - 1 + gate(parts, i, trOff, stableJoined, p, ranges)).also { u -> gateUntil = u }
                if (i > until) return false
            }
            val cut = if (whole) tr.length else cutPoint(tr, start, stableEnd)
            if (cut > start) {
                val piece = tr.substring(start, cut).trim()
                if (piece.any { c -> c.isLetterOrDigit() }) speak(it.id, piece, out)
            }
            val reached = maxOf(cut, start)
            p.at = a
            if (!staleTr) p.paraSrc = proj(q.source)   // 译文没重翻时留着念那句时的原文，下一拍还认得出是旧译文
            p.tr = tr.substring(0, reached)
            if (reached >= tr.length && settled) {
                if (it.final || i < parts.lastIndex) {
                    // 这一小段念完：原文记到它的结尾
                    p.src = S.substring(0, if (staleTr) maxOf(a, donePos) else maxOf(b, donePos))
                    continue
                }
                // 开着的消息里最后一段、译文停在句号上念完了：原文可能已经比译文多说了几个词（还没翻进来），
                // 原文只记到它最后一个句末标点（原来记到原文结尾，译文换了说法时会把那几个词当成念过，漏掉；
                // 只记到这段开头又会在准确版换说法时把整句再念一遍，模拟器念出字数到 150%）
                p.src = S.substring(0, (if (staleTr) maxOf(a, donePos) else maxOf(a + saidUpTo(q.source), donePos)).coerceAtMost(S.length))
                return false
            }
            // 正文还在流式翻译、但这一截译文已经念到句末标点（一整句念完了）：原文记到最后一个句末标点，
            // 准确版换上来、译文换了说法时只补没念过的那截原文。原来记在这段开头，整句又念一遍（12-30 模拟器 144%：
            // 先念“于是，部落首领叫来了那个男孩。”，接着整段准确版“部落首领叫来了那个男孩，并送给他50块硬币。”从头再念）。
            // 停在逗号上的半截照旧不算念过（见 [Item.streaming]）
            if (reached >= tr.length && tr.trimEnd().lastOrNull()?.let { c -> c in SENTENCE_ENDS } == true) {
                p.src = S.substring(0, (if (staleTr) maxOf(a, donePos) else maxOf(a + saidUpTo(q.source), donePos)).coerceAtMost(S.length))
                return false
            }
            // 没念完：原文进度不往回退（后面可能有草稿时已经念过的小段，别再念一遍）
            p.src = S.substring(0, maxOf(a, donePos))
            return false
        }
        return it.final
    }

    /**
     * 从第 [i] 段起的草稿小半句这次念几段（0 = 先等着）。[trOff0] 是第 [i] 段译文在拼起来的译文里的起点；
     * 只有译文稳了的整段才能念，最后一段（没翻的尾巴）只当后文看。
     */
    private fun gate(parts: List<Para>, i: Int, trOff0: Int, stableJoined: Int, p: Pos, ranges: List<IntRange>): Int {
        val w = wait ?: return Int.MAX_VALUE
        // 每一小段原文最早什么时候出现（按它在原文里的起点认，前后差几个字算同一处）：等多久从对方说出来算，不从上一段念完算
        for (k in i until parts.size) {
            val at = ranges[k].first
            if (p.seen.none { e -> kotlin.math.abs(e[0] - at) <= SEEN_SLACK }) p.seen += longArrayOf(at.toLong(), now)
        }
        val a = ranges[i].first
        val since = p.seen.filter { e -> kotlin.math.abs(e[0] - a) <= SEEN_SLACK }.minOfOrNull { e -> e[1] } ?: now
        var n = 0
        var off = trOff0
        for (k in i until parts.lastIndex) {
            val tr = parts[k].translation
            if (tr.isBlank() || off + tr.length > stableJoined) break
            off += tr.length + SEP.length
            n++
        }
        if (n == 0) return 0
        return w.decide(parts.subList(i, parts.size).map { q -> q.source }, n, (now - since) / 1000.0, busy, fresh)
    }

    /** 译文念到句末时，原文 [src] 算念到哪（投影后的字数）：最后一个句末标点为止；后面没有字或没有句末标点就算全念了 */
    private fun saidUpTo(src: String): Int {
        val k = src.indexOfLast { c -> c in SENTENCE_ENDS }
        if (k < 0) return proj(src).length
        return proj(src.substring(0, k + 1)).length
    }

    private fun speak(id: Long, piece: String, out: MutableList<String>) {
        out += piece
        said.getOrPut(id) { StringBuilder() }.let { sb -> if (sb.isNotEmpty() && !tight) sb.append(' '); sb.append(piece) }
    }

    /** 这一小段的译文从哪接着念 */
    private fun startIn(p: Pos, q: Para, a: Int, b: Int, donePos: Int, hasSrc: Boolean): Int {
        val tr = q.translation
        // 同一处、译文还是念过的那句（准确版原文换上来了，译文还没重翻好）：念过的不再念。
        // 原来原文换了说法（chief then → chieftain）就当成另一段，按比例退回句读，把“于是，”后面整句又念一遍（12-30 模拟器 154～178%）
        if (p.at == a && p.tr.isNotEmpty() && tr.startsWith(p.tr)) return p.tr.length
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

    /**
     * 念过的 [said] 的主体在新译文 [t] 里的位置：两者最长的一截相同文字（至少 4 个字、占念过的字母数字六成以上），
     * 返回它在 [t] 里的结尾（紧跟着的句读一起算念过）；几处一样长取离 [said] 结尾最近的。找不到 -1
     */
    private fun contentAnchor(said: String, t: String): Int {
        val core = said.count { c -> c.isLetterOrDigit() }
        if (core < 4 || t.isEmpty()) return -1
        val prev = IntArray(t.length + 1)
        val cur = IntArray(t.length + 1)
        var best = 0
        val ends = ArrayList<IntArray>()   // [念过里的结尾, 新译文里的结尾]
        for (i in 1..said.length) {
            for (j in 1..t.length) {
                cur[j] = if (said[i - 1] == t[j - 1]) prev[j - 1] + 1 else 0
                if (cur[j] > best) { best = cur[j]; ends.clear(); ends += intArrayOf(i, j) } else if (cur[j] == best && best > 0) ends += intArrayOf(i, j)
            }
            System.arraycopy(cur, 0, prev, 0, cur.size)
            java.util.Arrays.fill(cur, 0)
        }
        val pick = ends.minByOrNull { e -> kotlin.math.abs(e[1] - said.length) } ?: return -1
        val e0 = pick[1]
        val matched = t.substring(e0 - best, e0).count { c -> c.isLetterOrDigit() }
        if (matched < 4 || matched * 10 < core * 6) return -1
        // 新译文在相同那截前面多出好几个字（不只是换了开头的“于是，”）：那是没念过的话，不能跳过
        val headT = t.substring(0, e0 - best).count { c -> c.isLetterOrDigit() }
        val headS = said.substring(0, pick[0] - best).count { c -> c.isLetterOrDigit() }
        if (headT > headS + 2) return -1
        // 念过的那句在相同那截后面还有几个字（“见” vs “集合”）：跳到新译文下一个句读之后，离得太远就不认
        val left = said.substring(pick[0]).count { c -> c.isLetterOrDigit() }
        var e = e0
        if (left > 0) {
            val k = (e0 until minOf(t.length, e0 + left + 3)).firstOrNull { x -> t[x] in BREAKS } ?: return -1
            e = k
        }
        while (e < t.length && (t[e] in BREAKS || t[e].isWhitespace())) e++
        return e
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

    /** 念过的原文 [old] 比这条消息最后的原文 [new] 多出来的那截（[new] 在 [old] 里找得到结尾才算）；没有就空 */
    private fun leftover(old: String, new: String): String {
        if (old.startsWith(new)) return old.substring(new.length)
        if (new.length < COVERED_TAIL) return ""
        val at = old.indexOf(new.substring(new.length - COVERED_TAIL), maxOf(0, new.length - COVERED_TAIL - COVERED_SLACK))
        return if (at >= 0 && at + COVERED_TAIL <= new.length + COVERED_SLACK) old.substring(at + COVERED_TAIL) else ""
    }

    /** 上一条多念出来的原文 [spill] 在新消息原文 [s] 开头念到哪（结尾几个字在开头附近找得到才算，找不到 0，宁可重念不漏） */
    private fun spillIn(spill: String, s: String): Int {
        if (s.startsWith(spill)) return spill.length
        val k = minOf(spill.length, if (srcTight(spill)) 4 else 10)
        if (k < 3) return 0
        val at = s.indexOf(spill.substring(spill.length - k))
        return if (at >= 0 && at + k <= spill.length + COVERED_SLACK) at + k else 0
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
        private const val SEEN_SLACK = 6
        /** 一小段至少几个字（词）才念 */
        const val MIN_UNITS = 4
        /** 没有句读时，攒到这么多字（词）也念 */
        const val LONG_UNITS = 16
        private const val SEP = "\u0000"
        private val SENTENCE_ENDS = setOf('.', '?', '!', '。', '？', '！')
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
 * 草稿里定下来的小半句什么时候念（D-005J，Python 对照 tests/speech_e2e/ear_replay.py 的念法 c+3/12/0.8）。
 * 大样本重放（英语 120 段 4.2 小时、约 2100 处开头，盲读对比）：比“定下来就念”断在句中的从 62% 降到 42%，
 * 盲读 34 好 11 差；第一声中位 3.9 秒不变，平时落后多约 1.3 秒。
 *
 * [rule] 是切段用的“说完没有”模型（只有英语、中文有）；没有时只看标点（日语）。
 */
class EarWait(private val rule: com.offlinetranslator.app.cut.CutRule?, private val tight: Boolean) {
    private val join = if (tight) "" else " "
    /** 小半句至少几个词（按字写的语言按字） */
    private val few = if (tight) 8 else 4

    private fun units(t: String): List<String> = rule?.units(t)
        ?: if (tight) t.filter { it.isLetterOrDigit() }.map { it.toString() } else t.split(' ').filter { w -> w.any { it.isLetterOrDigit() } }

    private fun probs(left: String, after: String): FloatArray? = rule?.let { r ->
        runCatching { r.model.probs(r.units(left), r.units(after).take(AFTER)) }.getOrNull()
    }

    /**
     * [srcs] = 从第一段没念的草稿起，每一小段的原文（最后几段还没稳，只当后文看）；前 [n] 段的译文已经稳了可以念。
     * [waited] = 第一段没念的话对方说出来多久了（秒），[busy] = 耳机里还排着在念，[fresh] = 开口第一声。返回这次念前几段（0 = 再等等）。
     */
    fun decide(srcs: List<String>, n: Int, waited: Double, busy: Boolean, fresh: Boolean): Int {
        val lefts = (1..n).map { k -> srcs.subList(0, k).joinToString(join) { it.trim() }.trim() }
        val afters = (1..n).map { k -> srcs.subList(k, srcs.size).joinToString(join) { it.trim() }.trim() }
        // 一句说完了：随时念（取最靠后的）
        for (k in n downTo 1) {
            val left = lefts[k - 1]
            if (left.lastOrNull() !in END || units(afters[k - 1]).size < 2) continue
            if (rule == null) return k
            if (rule.finished(left) && (probs(left, afters[k - 1])?.get(2) ?: 0f) >= SENTENCE) return k
        }
        // 开口第一声：有逗号隔开的小半句就念，不等整句
        if (fresh && !busy) {
            for (k in n downTo 1) if (lefts[k - 1].lastOrNull() in BREAKS && units(lefts[k - 1]).size >= few) return k
        }
        // 等到点：耳机空着最多等 3 秒，正在念最多等 12 秒；只在把握够大的小句边界断
        if (waited < if (busy) WAIT_BUSY else WAIT_IDLE) return 0
        var best = 0
        var bestV = 0.0
        for (k in 1..n) {
            val left = lefts[k - 1]
            if (units(left).size < few + 2 || units(afters[k - 1]).size < 2) continue
            val v = if (rule == null) {
                if (left.lastOrNull() in BREAKS) 1.0 else continue
            } else {
                if (!rule.finished(left.trimEnd(',', '，'))) continue
                val q = probs(left, afters[k - 1]) ?: continue
                q[1] + q[2] + if (left.lastOrNull() in BREAKS) 0.1 else 0.0
            }
            if (v >= CLAUSE && v >= bestV - 0.1) { best = k; bestV = maxOf(bestV, v) }
        }
        return best
    }

    companion object {
        const val WAIT_IDLE = 3.0
        const val WAIT_BUSY = 12.0
        /** 小句边界的把握至少多少才在等到点时断开 */
        const val CLAUSE = 0.8
        /** 句号处“一句说完”的把握至少多少 */
        const val SENTENCE = 0.5f
        /** 耳机里排着的还要念这么多秒以上，算“正在念” */
        const val SPEAKING = 1.5
        /** 耳机空了这么多秒以上，下一句当开口第一声 */
        const val FRESH_IDLE = 4.0
        private const val AFTER = 3
        private val END = setOf('.', '?', '!', '。', '？', '！')
        private val BREAKS = setOf(',', '.', '?', '!', ';', ':', '，', '。', '？', '！', '；', '：', '、')

        /** 哪些对方语言用这套等法（大样本选定：英语、日语；越泰老挝韩识别几乎没标点、或每段都打句号，照旧定下来就念） */
        fun usedFor(lang: Lang): Boolean = lang == Lang.EN || lang == Lang.JA
    }
}

/**
 * 落后时自动加快（只加速，不删内容）。[backlogSeconds] = 这一段交出去时，耳机里前面排着、还没念完的还要多少秒（不含这一段自己：
 * 真机 0.1.0-b62bc61 把自己也算进去，前面没人排队的长句也加速，九成时间在 1.3 倍以上，用户听不清）。
 * D-005J 新曲线：排队 ≤1 秒不加速，3 秒 1.2 倍，8 秒起 1.5 倍封顶（早一点小幅加速，大样本重放落后少 2～4 秒，平均语速反而更低）；
 * 用户 12-24 真机后从 2 倍降到 1.5 倍（“降”）。
 * 用户选的耳机语速（慢 0.8 / 正常 1.0 / 稍快 1.2 / 快 1.4，用户 12-25 同意）当底数，乘上去总共也不超过 [MAX_RATE]；
 * “落后时自动加快”关掉就一直按底数念。
 */
object EarPace {
    const val MAX_FACTOR = 1.5f
    const val MAX_RATE = 1.5f

    fun factor(backlogSeconds: Double): Float = when {
        backlogSeconds <= 1.0 -> 1.0f
        backlogSeconds <= 3.0 -> (1.0 + 0.2 * (backlogSeconds - 1.0) / 2.0).toFloat()
        backlogSeconds <= 8.0 -> (1.2 + 0.3 * (backlogSeconds - 3.0) / 5.0).toFloat()
        else -> MAX_FACTOR
    }

    fun rate(backlogSeconds: Double, base: Float, auto: Boolean = true): Float =
        (base * (if (auto) factor(backlogSeconds) else 1.0f)).coerceAtMost(maxOf(base, MAX_RATE))

    /** 正常语速一秒念多少“字”（中日一个字、韩泰老挝按字母、其他语言按字母），估排队时长用。中文去掉头尾空白后实测 4.85 字/秒 */
    fun charsPerSecond(lang: Lang): Double = when (lang) {
        Lang.ZH, Lang.JA -> 4.8
        Lang.KO -> 6.0
        else -> 14.0
    }

    fun seconds(text: String, lang: Lang, rate: Float = 1.0f): Double =
        text.count { !it.isWhitespace() } / charsPerSecond(lang) / rate.coerceAtLeast(0.1f)

    /** 耳机语速四档（设置里的值） */
    val SPEEDS = floatArrayOf(0.8f, 1.0f, 1.2f, 1.4f)
}

/** 估算“排着队、还没念完的”还有多少秒（按交出去时的语速算），念完（播放器空了）时归零 */
class EarClock {
    private var finishAtMs = 0L
    /** 最近一次念完（排队清空）是什么时候；还没念过是 0 */
    private var idleSinceMs = 0L

    fun backlog(nowMs: Long): Double = maxOf(0L, finishAtMs - nowMs) / 1000.0

    /** 耳机空着多久了（秒）；还排着返回 0，还没念过返回很大 */
    fun idle(nowMs: Long): Double = when {
        finishAtMs > nowMs -> 0.0
        finishAtMs == 0L && idleSinceMs == 0L -> Double.MAX_VALUE
        else -> (nowMs - maxOf(finishAtMs, idleSinceMs)) / 1000.0
    }

    /** 交出去一段：按交出去时的排队算这段的语速，记进排队时长，返回语速 */
    fun push(nowMs: Long, text: String, lang: Lang, base: Float, auto: Boolean = true): Float {
        val back = backlog(nowMs)
        val rate = EarPace.rate(back, base, auto)
        val dur = EarPace.seconds(text, lang, rate)
        finishAtMs = maxOf(finishAtMs, nowMs) + (dur * 1000).toLong()
        return rate
    }

    /** 播放器真的空了（比估的早念完）：排队归零，记下空出来的时刻 */
    fun drained(nowMs: Long) {
        if (finishAtMs > nowMs) finishAtMs = nowMs
        idleSinceMs = nowMs
    }

    fun reset() { finishAtMs = 0L; idleSinceMs = 0L }
}
