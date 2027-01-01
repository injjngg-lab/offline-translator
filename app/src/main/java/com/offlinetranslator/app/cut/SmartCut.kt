package com.offlinetranslator.app.cut

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** 识别出来的一个词（中文是一个字）：[text] 带着跟在后面的标点，[start] = 开始时刻，[last] = 最后一小截的时刻（秒，从这轮录音开头算） */
data class HeardWord(val text: String, val start: Double, val last: Double)

/** 对一截录音的一次识别。[lastSound] = 最后一个有声音的词元（不算标点）的开始时刻，没有就是 null */
class Heard(val text: String, val words: List<HeardWord>, val lastSound: Double?) {
    /** 停顿前的音调走势（[PauseScorer.prepare] 先算好的）；没算就是 null */
    @Volatile var prosody: FloatArray? = null
    /** 停顿处只听声音得的分（[TurnSense.score]）；有它就不看文字 */
    var turn: Float? = null
        private set

    companion object {
        /** 停顿处只听了声音、没有识别 */
        fun byTurn(z: Float) = Heard("", emptyList(), null).also { it.turn = z }

        /**
         * 只留开始时刻在 [lo, hi) 里的词（秒，从这截录音开头算），接成文字。[byChar] = 中文按字；
         * [prev] = 紧挨着的前一段已经认出来的文字：切口上的词两边各认一次，时刻差一点就会两边都留或两边都剪，拿它对一下；
         * [said] = 下刀前这一段单独认出来的文字，段尾停在哪个字按它对（[tail]）；[sure] = 草稿和它的最后一个字是一样的 */
        fun within(tokens: Array<String>, times: FloatArray, lo: Double, hi: Double, byChar: Boolean, prev: String = "", said: String = "", sure: Boolean = false): String {
            val words = ArrayList<Pair<StringBuilder, Double>>()
            for (i in 0 until min(tokens.size, times.size)) {
                val raw = tokens[i].replace('▁', ' ')
                val t = raw.trim()
                val glue = if (byChar) t.isEmpty() || t.all { it in PUNCT } else !raw.startsWith(" ")
                if (glue && words.isNotEmpty()) words.last().first.append(raw) else words.add(StringBuilder(raw) to times[i].toDouble())
            }
            var from = words.indexOfFirst { it.second >= lo }.let { if (it < 0) words.size else it }
            var to = words.indexOfFirst { it.second >= hi }.let { if (it < 0) words.size else it }
            var more = ""
            if (from < to && said.isNotBlank()) tail(words, to, hi, byChar, said, sure).let { to = it.first; more = it.second }
            if (from in 1 until to && prev.isNotBlank()) from = seam(words.map { it.first.toString() }, from, to, byChar, prev)
            val text = words.subList(minOf(from, to), to).joinToString("") { it.first }.replace(SPACES, " ").trim()
            return if (more.isEmpty() || text.isEmpty()) text else text.trimEnd { it in PUNCT } + more
        }

        /**
         * 这段到第几个词为止。一直说着话切开时，刀离下一句第一个字常常只有 0.02 秒，而识别给的时刻一格是 0.04 秒，
         * 换一截录音再认差一格，下一句的头一个字就算进这一段（12-28 真机中文包 18 刀里 4 刀：“收摊了你。｜你莽撞的…”）。
         * 下刀前这一段单独认过一遍，它停在哪个字就到哪个字：只挪紧贴着刀的那一个。
         * 后一半 = 连着听时漏掉、单独听和草稿都有的最后一个字（“接盘侠吗”的“吗”），只有中文补。
         */
        private fun tail(words: List<Pair<StringBuilder, Double>>, to: Int, hi: Double, byChar: Boolean, said: String, sure: Boolean): Pair<Int, String> {
            fun unit(i: Int) = words.getOrNull(i)?.let { CutRule.split(it.first.toString(), byChar).joinToString("") }.orEmpty()
            val p = CutRule.split(said, byChar)
            val last = p.lastOrNull() ?: return to to ""
            if (unit(to - 1) == last) return to to ""
            // 句号打在这个词后面、前面没有（英语“…the feet today.”，单独听漏了 today）：词是这一句的，不挪
            fun ends(i: Int) = words[i].first.trim().last() in END
            if (to >= 2 && unit(to - 2) == last && hi - words[to - 1].second < NEAR && (!ends(to - 1) || ends(to - 2))) return to - 1 to ""
            if (to < words.size && unit(to) == last && words[to].second - hi < NEAR) return to + 1 to ""
            if (byChar && sure && p.size >= 2 && unit(to - 1) == p[p.size - 2]) return to to last
            return to to ""
        }
        /** 离刀不到这么近（秒）的字才挪 */
        private const val NEAR = 0.1

        /**
         * 这段从第几个词开始：开头的词前一段末尾已经有了、而录音里只说了一遍 → 去掉；前一段到不了这里、中间漏了一个词 → 补上。
         * 12-25 真人对话 英语 487、中文 171 个紧挨着的切口：两边重 22、9 处，两边都没有 5、3 处。
         */
        private fun seam(words: List<String>, from: Int, to: Int, byChar: Boolean, prev: String): Int {
            val u = words.map { CutRule.split(it, byChar).joinToString("") }
            val p = CutRule.split(prev, byChar).takeLast(2)
            for (n in minOf(2, p.size) downTo 1) {
                val end = p.takeLast(n)
                if (from + n >= to || u.subList(from, from + n) != end || u.subList(maxOf(0, from - n), from) == end) continue
                // 前一段在这个词后面已经打了句号，这边没有（“…is behind you.｜You can…”）：词归这一段，去掉反而缺字
                if (prev.trim().last() in END && words[from + n - 1].trim().last() !in PUNCT) return from
                return from + n
            }
            if (from >= 3 && p.size == 2 && u[from - 1].isNotEmpty() && u[from - 1] != p[1] && u.subList(from - 3, from - 1) == p) return from - 1
            return from
        }

        /** 连着前一段一起听，这一段 [lo, hi) 的开头像是被模型跳过了：空了 0.3 秒以上才出字，或者每秒不到 2.5 个字 */
        fun suspect(tokens: Array<String>, times: FloatArray, lo: Double, hi: Double): Boolean {
            val at = (0 until min(tokens.size, times.size)).filter { times[it] >= lo && times[it] < hi && letters(tokens[it]).isNotEmpty() }.map { times[it].toDouble() }
            return at.isEmpty() || at[0] - lo >= 0.3 || at.size / (hi - lo) < 2.5
        }

        /**
         * 中文：[kept] = 连着前一段一起听、按时刻留下的字（[within]）；[alone] = 只听这一段得到的字；[prev] = 前一段的文字。
         * 录音差时带着前一段一起听，模型会把这一段开头几个字整个跳过，两段都不算就丢了（12-27 真机中文包 30 段里 7 段）：
         * 两份比一下，把跳过的字补回来。单独听的开头常把切口上那个字又认一遍，先和 [prev] 的末尾去重。
         */
        fun refill(kept: String, alone: String, prev: String): String {
            val p = letters(prev)
            val h = letters(kept)
            val all = letters(alone)
            val n = (min(4, min(all.length - 1, p.length)) downTo 1).firstOrNull { p.endsWith(all.take(it)) } ?: 0
            val u = all.drop(n)
            val own = drop(alone, n)
            if (h.isEmpty()) return own
            val a = solid(u)
            val b = solid(h)
            if (a - b >= max(2.0, 0.15 * b)) return own
            // 只少了开头一两个字；连着听的头一个字也可能认错了（“到底干什么”→“底干什么”）
            for (off in 0..1) {
                if (h.length < off + 2) break
                val x = u.indexOf(h.substring(off, off + 2)) - off
                if (x !in 1..2) continue
                if (solid(u.take(x)) == 0 || p.lastOrNull() == u[x - 1]) return kept
                return own.dropLast(drop(own, x).length) + drop(kept, 0)
            }
            return kept
        }

        private fun letters(t: String) = t.filter { it in '\u4e00'..'\u9fff' || it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
        /** 语气字不算数：多一个“嗯”不值得换 */
        private fun solid(t: String) = t.count { it !in "嗯啊哦呃额唉哎" }
        /** 去掉前 [n] 个字（标点不算字），再去掉露在最前面的标点 */
        private fun drop(t: String, n: Int): String {
            var left = n
            var i = 0
            while (left > 0 && i < t.length) if (letters(t[i++].toString()).isNotEmpty()) left--
            return t.drop(i).trimStart { it in PUNCT || it == ' ' }
        }

        private const val END = "。？！?!."

        private val SPACES = Regex("\\s+")
        private const val PUNCT = "。？！?!，,、；：;.…"

        /** [tokens]、[times] 是识别器给的词元和时刻（秒，从这截录音开头算），[from] = 这截录音从哪一秒开始；[byChar] = 中文按字 */
        fun of(text: String, tokens: Array<String>, times: FloatArray, from: Double, byChar: Boolean): Heard {
            val out = ArrayList<HeardWord>()
            var sound: Double? = null
            for (i in 0 until min(tokens.size, times.size)) {
                val raw = tokens[i].replace('▁', ' ')
                val t = raw.trim()
                val at = Math.round((from + times[i]) * 1000) / 1000.0
                if (t.isNotEmpty() && t.any { it !in ".,?!" }) sound = at
                if (byChar) {
                    if (t.isEmpty()) continue
                    val last = out.lastOrNull()
                    if (t.all { it in PUNCT }) { if (last != null) out[out.size - 1] = last.copy(text = last.text + t) }
                    else out.add(HeardWord(t, at, at + 0.2))
                } else if (raw.startsWith(" ") || out.isEmpty()) out.add(HeardWord(t, at, at))
                else out[out.size - 1] = out.last().let { HeardWord(it.text + raw, it.start, at) }
            }
            return Heard(text, out.filter { it.text.isNotEmpty() }, sound)
        }
    }
}

/**
 * 切得快慢（D-006D）：[hard] = 到这么长必须切；[waitSlow] = 像没说完时等多久；[topZh] = 中文句末要多像才回头切。默认是对话用的。
 * [CAPTION] 实时字幕（只有中文用）：说的人不会停下来等，字幕要跟上。真人视频 60 段对白、60 段带配乐（按停顿切 → 对话的快慢 → 这一组）：
 * 对白识别错误 18.9 → 17.7 → 17.6%，说完到出字 1.57 → 2.63 → 1.89 秒；配乐 32.1 → 29.6 → 29.8%，2.18 → 4.00 → 2.85 秒。
 */
class CutPace(val hard: Double = SmartCut.HARD, val waitSlow: Double = SmartCut.WAIT_SLOW, val topZh: Double = SmartCut.TOP_ZH) {
    companion object { val CAPTION = CutPace(8.0, 0.8, 0.7) }
}

/**
 * 按意思切段（D-001D）：说话停下来时先看这句话说完没有，再决定等多久；一直不停地说时，每隔半秒看一眼草稿，
 * 找已经说完的那句的句末回头切；下刀前把左半截单独再认一遍，停在“的、因为、because、the…”上就不切。
 *
 * 纯逻辑，不碰麦克风和识别器：收音循环每收满一窗调 [window]；要识别时回调 [ask]，识别完在同一个线程调 [reply]；要下刀时回调 [cut]。
 * 时刻一律是“这轮录音开头起多少秒”。Python 对照和对拍数据见 SmartCutMirrorTest。
 *
 * 数字（回放，12-25）：英语日常对话 80 分钟，平均等待 5.8 → 3.9 秒，切在半句上的占比 35% → 25%；
 * 中文多人对话 30 段，切坏 85 → 41 次；识别错误率都不比原来高。
 */
class SmartCut(
    rule: CutRule,
    /** 请识别 [from, to) 这截录音；结果用同一个 [Ask] 交回 [reply]。识别不了就交回 null */
    private val ask: (Ask) -> Unit,
    /** 切出 [from, to)；[keepOpen] = 话还在说，下一段紧接着从 to 开始 */
    private val cut: (from: Double, to: Double, keepOpen: Boolean, why: String) -> Unit,
    /** 在 [lo, hi] 秒之间连着约 [win] 秒最轻处的中点 */
    private val quietest: (lo: Double, hi: Double, win: Double) -> Double,
    /** 停顿处“说完了”的把握（0～1） */
    private val score: (Heard, openFrom: Double, speechEnd: Double) -> Double,
    /** 按住说话：第一句往前多补，从录音开头算起（按下就开口时开头不丢） */
    private val fromStart: Boolean = false,
    /** 两种语言轮流说、不知道是谁：停顿前后语种不同就切在停顿处（问法见 [Kind.SWITCH]），[rule] 跟着换（[speak]） */
    private val twoWay: Boolean = false,
    private val pace: CutPace = CutPace(),
) {
    /** [TEXT] = 停顿处只听声音说“没说完”，再认一遍看文字；[SWITCH] = 停顿（[Ask.at]～[Ask.end]）前后是不是换了语言，用 [replySwitch] 交回 */
    enum class Kind { PAUSE, TEXT, SWITCH, DRAFT, LONG, CHECK }

    /** 一次识别请求。[epoch] 对不上（这段已经切掉了）的结果不用 */
    class Ask internal constructor(val kind: Kind, val from: Double, val to: Double, internal val epoch: Int, internal val at: Double = 0.0,
        /** 停顿打分时：话停在哪一秒 */
        val end: Double = to,
        /** [Kind.SWITCH]：第几遍问 */
        internal val look: Int = 1)

    /** 打分还没回来、人又接着说了的那次停顿：停在 [end]，停了 [gap] 秒，[began] 又开口，那时这段说了 [said] 秒 */
    private class Missed(val end: Double, val gap: Double, val began: Double, val said: Double)

    /** [tail] = 刀左边最后一个字（词） */
    private class Spot(val at: Double, val score: Double, val tail: String)

    /** 正在用哪种语言的规则 */
    @Volatile var rule = rule
        private set
    private val preRoll = if (rule.lang == "zh" || twoWay) PRE_ROLL_ZH else PRE_ROLL
    /** 段刚开头时回头切要多像句末（中文放低：12-27 真机句末刀从段尾到下刀中位 2.1 秒，回放 24 段对话 0.95→0.8 中位 2.15→1.28 秒，多出的刀盲评切坏率和原来一样） */
    private val top get() = if (rule.lang == "zh") pace.topZh else TOP
    /** 这段里最近一次停顿：停在 [gapEnd]，[gapBegan] 又开口；到 [gapNext] 秒时第 [gapLook] 遍问前后是不是一种语言（无穷大 = 不用问） */
    private var gapEnd = 0.0
    private var gapBegan = 0.0
    private var gapNext = Double.POSITIVE_INFINITY
    private var gapLook = 1
    private var frames = 0L
    private var now = 0.0
    private var openFrom = -1.0
    private var lastCut = 0.0
    private var silence = 0.0
    private var speechEnd = 0.0
    private var speech = 0.0
    private var wait = -1.0
    private var pauseAsked = false
    /** 声音说没说完，停满 [TEXT_AFTER] 就去看文字 */
    private var doubt = false
    /** 正在等哪次停顿的文字；-1 = 没在等 */
    @Volatile private var textOf = -1.0
    /**
     * 文字还没轮到认、中间只响了不到 [BLIP] 秒（换气、杂音）就又停下来的那次停顿：不用认了，新的这次停顿自己会问，
     * 而且包着它。慢机器上两次都认，译文要多等一秒多（D-005D）
     */
    @Volatile private var outdone = -1.0
    private var nextDraft = 0.0
    @Volatile private var epoch = 0
    private var draftBusy = false
    private var longAsked = -1.0
    /** 正在复核的那一刀，草稿里左边最后一个字；null = 不查 */
    private var tail: String? = null
    private val rejected = ArrayDeque<Double>()
    private var longSpots: List<Spot> = emptyList()
    private var longNext = 0
    private var longSaid = ""
    private val recent = FloatArray(1024)
    private val missed = HashMap<Int, Missed>()

    /** 这个请求问的那段话已经切掉了，不用再识别（识别线程可以调） */
    fun stale(a: Ask) = a.epoch != epoch || a.kind == Kind.TEXT && (a.at != textOf || a.at == outdone)

    /** 停顿处正等着看文字（[Kind.TEXT] 还没回来） */
    val texting: Boolean get() = openFrom >= 0 && textOf >= 0

    /** 切段自己正在看草稿（说满 [DRAFT_AFTER] 之后） */
    val drafting: Boolean get() = openFrom >= 0 && now - openFrom >= DRAFT_AFTER

    /** 回头切的这一刀左边单独认出来是什么字（下刀前复核、停顿打分时认的）；没有就是空。只在 [cut] 回调里有意义 */
    var said = ""
        private set

    /** 有没有正在说、还没切出来的话；没有就是 -1 */
    val open: Double get() = openFrom

    fun reset() {
        frames = 0; now = 0.0; openFrom = -1.0; lastCut = 0.0; silence = 0.0; speechEnd = 0.0; speech = 0.0
        wait = -1.0; pauseAsked = false; doubt = false; textOf = -1.0; nextDraft = 0.0; epoch++; draftBusy = false; longAsked = -1.0
        rejected.clear(); longSpots = emptyList(); longNext = 0; missed.clear(); gapNext = Double.POSITIVE_INFINITY
    }

    /** 收满一窗（[FRAME] 秒）；[prob] = 这一窗有人说话的概率（门槛已换算到 0.5） */
    fun window(prob: Float) {
        recent[(frames % recent.size).toInt()] = prob
        val began = frames * FRAME
        frames++
        now = frames * FRAME
        val speaking = prob >= 0.5f
        if (speaking) {
            if (openFrom < 0) {
                openFrom = max(lastCut, began - if (fromStart && lastCut == 0.0) HOLD_PRE_ROLL else preRoll)
                speech = 0.0
                nextDraft = openFrom + DRAFT_AFTER
                epoch++
                draftBusy = false
                longAsked = -1.0
            }
            val texting = textOf == pauseEpoch.toDouble()
            if (pauseAsked && (wait < 0 && silence >= WAIT_FAST || texting && silence >= WAIT_MID)) missed[pauseEpoch] = Missed(speechEnd, silence, began, speech)
            else if (pauseAsked && texting) textOf = -1.0   // 停得太短，文字怎么说都不切，不用认了
            if (silence >= SWITCH_GAP && speech > 0) { gapEnd = speechEnd; gapBegan = began; gapNext = began + SWITCH_AFTER; gapLook = 1 }
            speech += FRAME
            speechEnd = now
            silence = 0.0
            if (pauseAsked) { pauseAsked = false; wait = -1.0 }
            doubt = false
        } else {
            silence += FRAME
        }
        if (openFrom < 0) return
        if (!speaking) {
            if (!pauseAsked && silence >= CHECK) {
                pauseAsked = true
                if (speech < MIN_SPEECH) wait = WAIT_MID
                else {
                    if (textOf >= 0 && missed[textOf.toInt()]?.let { speechEnd - it.began < BLIP } == true) outdone = textOf
                    pauseEpoch = ++pauseCount
                    ask(Ask(Kind.PAUSE, max(openFrom, now - SCORE_SPAN), now, epoch, pauseEpoch.toDouble(), speechEnd))
                }
            }
            if (doubt && silence >= TEXT_AFTER) {
                doubt = false
                textOf = pauseEpoch.toDouble()
                ask(Ask(Kind.TEXT, max(openFrom, now - SCORE_SPAN), now, epoch, textOf, speechEnd))
            }
            if (cutAtPause()) return
        }
        if (twoWay && gapNext < Double.POSITIVE_INFINITY && (if (speaking) now >= gapNext else gapLook == 2 && silence < CHECK)) {
            gapNext = Double.POSITIVE_INFINITY
            if (gapEnd - openFrom >= SWITCH_HEAD) {
                ask(Ask(Kind.SWITCH, openFrom, now, epoch, gapEnd, gapBegan, gapLook))
                if (openFrom < 0) return
            }
        }
        if (longAsked < 0 && !draftBusy && now >= nextDraft && now - openFrom >= DRAFT_AFTER && (speaking || silence < CHECK)) {
            nextDraft = now + DRAFT_EVERY
            draftBusy = true
            ask(Ask(Kind.DRAFT, openFrom, now, epoch))
            if (openFrom < 0) return
        }
        if (now - openFrom >= pace.hard) {
            if (longAsked < 0) {
                longAsked = now
                longSpots = emptyList()
                ask(Ask(Kind.LONG, openFrom, now, epoch))
            } else if (now - longAsked >= LONG_PATIENCE) {
                // 识别迟迟没回来：在最近几秒最轻的地方切，不能一直拖下去
                deliver(quietest(now - 4, now - 0.2, 0.096), true, "long-quiet")
            }
        }
    }

    private var pauseCount = 0
    private var pauseEpoch = 0

    private fun cutAtPause(): Boolean {
        if (!pauseAsked) return false
        if (wait < 0) {
            // 识别忙不过来，迟迟没说这句说完没有：不能一直等
            if (silence < PAUSE_PATIENCE) return false
            deliver(min(speechEnd + 0.1, now), false, "pause-late")
            return true
        }
        if (silence < wait) return false
        deliver(min(speechEnd + 0.1, now), false, if (wait == WAIT_FAST) "pause-fast" else if (wait == pace.waitSlow) "pause-slow" else "pause-mid")
        return true
    }

    private fun waitFor(kind: Kind, heard: Heard?, end: Double): Double {
        if (kind == Kind.TEXT) return if (heard != null && rule.finished(heard.text) && score(heard, openFrom, end) >= SCORE_TEXT) WAIT_MID else pace.waitSlow
        val s = if (heard == null) 0.5 else heard.turn?.let { TurnSense.chance(it) } ?: if (heard.text.isBlank()) 0.0 else score(heard, openFrom, end)
        return if (s >= SCORE_DONE) WAIT_FAST else if (s < SCORE_OPEN) pace.waitSlow else WAIT_MID
    }

    /**
     * 打分回来晚了、人已经接着说了：那次停顿够长就补切在那里，和识别没有延迟时一样。
     * 不补的话，识别稍慢（每秒录音要 0.08 秒）短停顿的刀就全丢了，一段拖到 16 秒，译文迟迟不出（模拟器整机测试 12-25：开口 12.6 秒才出）。
     */
    private fun cutLate(a: Ask, heard: Heard?) {
        val m = missed.remove(a.at.toInt()) ?: return
        if (m.gap < waitFor(a.kind, heard, m.end)) return
        said = if (a.from <= openFrom + 0.01) heard?.text.orEmpty() else ""
        val after = speech - m.said
        speech = m.said
        deliver(min(m.end + 0.1, now), false, "pause-back") { max(it, m.began - preRoll) }
        speech = after
        nextDraft = max(openFrom + DRAFT_AFTER, now)
    }

    /** 识别结果交回来（和 [window] 同一个线程）。[heard] 为 null = 没认出来或识别器没空 */
    fun reply(a: Ask, heard: Heard?) {
        if (a.epoch != epoch || openFrom < 0) return
        when (a.kind) {
            Kind.PAUSE -> {
                if (!pauseAsked || a.at != pauseEpoch.toDouble()) { cutLate(a, heard); return }   // 又接着说了
                wait = waitFor(a.kind, heard, speechEnd)
                doubt = heard?.turn?.let { it < TurnSense.OPEN } == true
                cutAtPause()
            }
            Kind.TEXT -> {
                if (a.at != textOf) return
                textOf = -1.0
                if (!pauseAsked || a.at != pauseEpoch.toDouble()) { cutLate(a, heard); return }
                wait = min(wait, waitFor(a.kind, heard, speechEnd))
                cutAtPause()
            }
            Kind.DRAFT -> {
                val best = heard?.let { h -> spots(h.words, a.to, false).maxByOrNull { it.score } }
                if (best == null) { draftBusy = false; return }
                tail = best.tail.takeIf { rule.lang == "zh" }   // 英语没量过，不查
                ask(Ask(Kind.CHECK, openFrom, best.at, epoch, best.at))
            }
            Kind.LONG -> {
                val words = heard?.words.orEmpty()
                longSpots = spots(words, a.to, true).filter { it.at >= a.to - 9 }.sortedByDescending { it.score }
                longNext = 0
                if (longSpots.isEmpty()) {
                    val near = words.filter { it.start >= a.to - 6 && it.start <= a.to - 0.3 }
                    val gap = near.zipWithNext().maxByOrNull { (p, q) -> q.start - p.last }
                    val at = if (gap != null) (gap.first.last + gap.second.start) / 2 + 0.05 else quietest(a.to - 4, a.to - 0.2, 0.096)
                    deliver(at, true, "long-gap")
                } else ask(Ask(Kind.CHECK, openFrom, longSpots[0].at, epoch, longSpots[0].at))
            }
            Kind.SWITCH -> Unit
            Kind.CHECK -> {
                // 草稿和单独听左半句，句尾的字对不上：多半漏字、听错了，先不切（吵的时候草稿换小米后切坏 26%，加这条 23%；安静 13.6→11.7%，等待多 0.1～0.3 秒）
                val whole = heard != null && rule.finished(heard.text) &&
                    (longSpots.isNotEmpty() || tail == null || rule.units(heard.text).last() == tail)
                if (whole) said = heard!!.text
                if (longSpots.isNotEmpty()) {
                    if (longNext == 0) longSaid = heard?.text.orEmpty()
                    longNext++
                    if (whole) deliver(a.at, true, "long-sentence")
                    else if (longNext < min(3, longSpots.size)) ask(Ask(Kind.CHECK, openFrom, longSpots[longNext].at, epoch, longSpots[longNext].at))
                    else { said = longSaid; deliver(longSpots[0].at, true, "long-sentence") }
                } else if (whole) deliver(a.at, true, "sentence")
                else {
                    draftBusy = false
                    rejected.addLast(a.at)
                    if (rejected.size > 32) rejected.removeFirst()
                }
            }
        }
    }

    /** 这段话是 [rule] 那种语言说的（两种语言轮流说时，识别结果交回来之前调） */
    fun speak(rule: CutRule) { this.rule = rule }

    /**
     * [Kind.SWITCH] 的回答：停顿前是 [left]、后面换成了 [right]（没换不用交）。第一遍只听了一秒，容易听错，再听一遍还是才切：
     * 切在停顿处、后面的接着算下一段，返回 true
     */
    fun replySwitch(a: Ask, left: CutRule, right: CutRule): Boolean {
        if (a.epoch != epoch || openFrom < 0) return false
        if (a.look == 1) {
            if (gapEnd == a.at && gapBegan == a.end) { gapLook = 2; gapNext = a.end + SWITCH_SURE }
            return false
        }
        this.rule = left
        val after = max(speechEnd - a.end, FRAME)
        deliver(min(a.at + 0.1, (a.at + a.end) / 2), false, "switch") { max(it, a.end - preRoll) }
        this.rule = right
        speech = after
        nextDraft = max(openFrom + DRAFT_AFTER, now)
        return true
    }

    /** 收音停了：把还没切的半句交出去 */
    fun finish() {
        if (openFrom >= 0) { if (speech >= MIN_SPEECH) deliver(now, false, "stop") else { openFrom = -1.0; epoch++ } }
    }

    /** [reopen] = 停顿过后已经又在说的那段从哪开始（给它这一刀的位置） */
    private fun deliver(at: Double, keepOpen: Boolean, why: String, reopen: ((Double) -> Double)? = null) {
        val from = openFrom
        lastCut = at
        if (gapBegan <= at) gapNext = Double.POSITIVE_INFINITY
        epoch++
        wait = -1.0
        pauseAsked = false
        doubt = false
        textOf = -1.0
        draftBusy = false
        longAsked = -1.0
        longSpots = emptyList()
        missed.clear()
        val had = speech
        if (keepOpen) {
            openFrom = at
            speech = max(0.3, now - at)
            nextDraft = now + DRAFT_EVERY
            // 回头切完已经停下来了（识别结果晚到）：停顿重新判断
        } else openFrom = reopen?.invoke(at) ?: -1.0
        if ((had >= MIN_SPEECH || keepOpen) && at - from >= 0.25) cut(from, at, keepOpen, why)
        said = ""
    }

    /** 识别线程认完就调：把 [spots] 要用的句末概率先算好存着，[reply] 在收音线程里就很快（云端一次 0.07～0.16 秒，手机更久） */
    fun prepare(a: Ask, heard: Heard, rule: CutRule = this.rule) {
        if (a.kind != Kind.DRAFT && a.kind != Kind.LONG) return
        val units = heard.words.map { rule.units(it.text) }
        for (k in 1 until heard.words.size - (if (a.kind == Kind.LONG) 1 else rule.wordsAfter)) if (inReach(heard.words[k + 1].start, a.from, a.to, rule)) ends(units, k, rule)
    }

    private fun inReach(next: Double, from: Double, to: Double, rule: CutRule = this.rule) = next - from >= rule.minSeconds && to - next >= 0.4

    private fun ends(units: List<List<String>>, k: Int, rule: CutRule = this.rule): FloatArray =
        rule.model.probs(units.subList(max(0, k - rule.leftWords), k + 1).flatten(),
            units.subList(k + 1, min(units.size, k + 2 + rule.rightWords)).flatten().take(rule.rightWords))

    /** 草稿里可以下刀的词间位置。[any] = 说得太久了，必须切：不设门槛 */
    private fun spots(words: List<HeardWord>, heardTo: Double, any: Boolean): List<Spot> {
        val after = if (any) 1 else rule.wordsAfter
        val units = words.map { rule.units(it.text) }
        val dur = heardTo - openFrom
        val need = if (any) 0.0 else top - (top - LOW) * min(max((dur - 4) / 7, 0.0), 1.0)
        val out = ArrayList<Spot>()
        for (k in 1 until words.size - after) {
            val next = words[k + 1].start
            if (!inReach(next, openFrom, heardTo)) continue
            val q = ends(units, k)
            var s = q[2] + rule.comma * q[1] + (if (words[k].text.last() in ".?!。？！") 0.1 else 0.0)
            if (s < need) continue
            val at = if (rule.lag == 0.0) min(max(next - 0.1, words[k].last + 0.12), next - 0.02)
            else {
                // 识别给的词时刻偏晚：往前挪，再在附近找最轻处
                val hi = next - rule.lag + 0.12
                val lo = max(max(min(words[k].last - rule.lag + 0.05, hi - 0.15), hi - 0.6), openFrom + 0.5)
                quietest(lo, hi, 0.048)
            }
            // 切口附近有没有换气、停顿：说话概率掉下来就加分
            s += DIP * (0.5 - lowestProb(at - 0.12, at + 0.12))
            if (s < need) continue
            // 必须切时，否掉过的位置也留着备用
            if (!any && rejected.any { abs(at - it) < 0.2 }) continue
            out.add(Spot(at, s, units[k].lastOrNull().orEmpty()))
        }
        return out
    }

    private fun lowestProb(from: Double, to: Double): Double {
        val a = (max(from, 0.0) / FRAME).toLong()
        val b = min((to / FRAME).toLong() + 1, frames)
        var low = 1f
        for (i in max(a, frames - recent.size) until b) low = min(low, recent[(i % recent.size).toInt()])
        return low.toDouble()
    }

    companion object {
        const val WINDOW = 512
        const val RATE = 16000
        const val FRAME = WINDOW / RATE.toDouble()
        /**
         * 开口前往回多带多少秒（不会越过上一刀）。英语 1.0（D-001D 12-26：团播 10 分钟真机通道模拟，−45/−55/−61/−64 dB
         * 词错 13.3→13.1、16.2→15.8、32.8→31.3、59.1→57.2%，等待几乎不变——小声时说话检测开口晚，句首轻音被切掉）；
         * 中文另外在 SmartLine 多带 0.7 秒，这里保持 0.3
         */
        const val PRE_ROLL = 1.0
        const val PRE_ROLL_ZH = 0.3
        const val HOLD_PRE_ROLL = 2.0
        /** 停了这么久就开始判断说完没有 */
        const val CHECK = 0.2
        /** 说完了 / 说不准 / 没说完，各等多久才切 */
        const val WAIT_FAST = 0.25
        const val WAIT_MID = 0.55
        const val WAIT_SLOW = 1.3
        /** 停了这么久还没等到打分，就当说完了 */
        const val PAUSE_PATIENCE = 0.9
        const val SCORE_DONE = 0.6
        const val SCORE_OPEN = 0.3
        /**
         * 只听声音说“没说完”时，停满 [TEXT_AFTER] 秒再认一遍看文字，像说完了（≥ [SCORE_TEXT]）就按说不准等：清楚朗读、播报式的话
         * 小模型常把说完的句子当没说完，句间只停半秒就一直不切，拖到 16 秒（模拟器 12-27：译文 11.2 秒才出）。
         * 标注过的停顿上误切：真人对话 76 → 79/706，会议 11 → 12/229
         */
        const val TEXT_AFTER = 0.35
        const val SCORE_TEXT = 0.4
        const val BLIP = 0.5
        const val SCORE_SPAN = 12.0
        const val MIN_SPEECH = 0.25
        /** 连着说满这么久才开始找句末回头切；之后每隔 [DRAFT_EVERY] 看一次 */
        const val DRAFT_AFTER = 3.5
        const val DRAFT_EVERY = 0.5
        /** 句末把握的门槛：刚开始要很有把握，越长越放宽 */
        /** 英语也从 0.95 放到 0.8（D-023D，12-31）：43 段英语 90 分钟回放，句末刀等待中位 1.54→1.40、最慢一成 4.4→2.5 秒，词错 16.49→16.53%，切在句中 21.7→22.7%（多出来的都接得回去） */
        const val TOP = 0.8
        const val TOP_ZH = 0.8
        const val LOW = 0.65
        const val DIP = 0.3
        /**
         * 两种语言轮流说（自动判断是谁）：停顿 ≥ [SWITCH_GAP] 秒后又说了 [SWITCH_AFTER] 秒，就听听停顿前后是不是同一种语言，
         * 像是换了就等说到 [SWITCH_SURE] 秒（或又停下来）再听一遍，两遍都不是同一种才切在停顿处。两人接话常只隔 0.2～0.5 秒，光靠停顿会把两个人的话粘成一段，只剩一种语言。停顿前不足 [SWITCH_HEAD] 秒听不准，不问
         */
        const val SWITCH_AFTER = 1.0
        const val SWITCH_SURE = 1.7
        const val SWITCH_GAP = 0.15
        const val SWITCH_HEAD = 1.0
        /** 到这么长必须切 */
        const val HARD = 16.0
        /** 必须切时最多等识别这么久 */
        const val LONG_PATIENCE = 2.5
    }
}
