package com.offlinetranslator.app.audio

import com.offlinetranslator.app.cut.BesideGate
import com.offlinetranslator.app.cut.CutKit
import com.offlinetranslator.app.cut.CutPace
import com.offlinetranslator.app.cut.DraftPace
import com.offlinetranslator.app.cut.FaintGate
import com.offlinetranslator.app.cut.Heard
import com.offlinetranslator.app.cut.Quiet
import com.offlinetranslator.app.cut.SmartCut
import com.offlinetranslator.app.cut.TenVad
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors

/** 快识别给切段用的原始结果：文字、词元、每个词元的时刻（秒，从这截录音开头算） */
class RawHeard(val text: String, val tokens: Array<String>, val times: FloatArray)

/**
 * 按意思切出来的一段（D-001D）。[samples] = 这段本身；切在话中间时两侧多带的声音放在 [before]、[after]：
 * 识别时连着听，再按词的时刻把不属于这一段的字剪掉，切口两边的词就不会丢半个。
 */
class SmartPiece(
    val samples: FloatArray, val before: FloatArray, val after: FloatArray,
    /** 话还在说，下一段紧接着这里开始 */
    val keepOpen: Boolean,
    /** 切这一刀时等了多久（秒） */
    val waited: Float, val why: String,
    /** 起止（毫秒，nanoTime 口径），看和下一段隔了多久用 */
    val startMs: Long, val endMs: Long,
    /** 切点之后已经录到多少采样了（诊断用） */
    val behind: Int,
    /** 回头切时，这一段单独认出来的字（下刀前复核用的那次）：草稿里多出来的下一句开头按它裁掉。没有就是空 */
    val said: String = "",
    /** 边听边认出来是哪种语言说的（[TwoWay]）；事先就知道是谁在说时是 null */
    val lang: String? = null,
    /** 开头紧挨着上一段（[before] 也可能是隔了一小会儿、同一种语言的上一段） */
    val near: Boolean = before.isNotEmpty(),
) {
    /** [said] 的最后一个字和草稿对过，是一样的（[SmartCut.Kind.CHECK]） */
    val sure: Boolean get() = why == "sentence"
}

/**
 * 两种语言轮流说、不知道是谁在说（连续对话）：边听边认语种，用那种语言的切段规则；停顿前后换了语言就切开（[SmartCut.Kind.SWITCH]）。
 * 真人录音拼的中英来回（电脑回放）：按停顿切时两人接话快就粘成一段，只剩一种语言，见交付记录 D-004D。
 */
class TwoWay(
    val kits: Map<String, CutKit>,
    /** 这截录音是哪种语言（参考 = 上一次认定的，分不出时用；null = 不给参考）。顺带认出来的字能直接给切段用就一起给 */
    val tell: (FloatArray, hint: String?) -> Told?,
    /** 按这种语言快速识别 */
    val hear: (String, FloatArray, alive: () -> Boolean) -> RawHeard?,
) {
    class Told(val lang: String, val heard: RawHeard?)
}

/**
 * 收音循环里按意思切段的那条路（代替按停顿切那几路，说的是中文或英语时用；不知道是谁在说时见 [TwoWay]）：
 * 收音线程每来一窗调 [push]；切段要的识别放到自己的一个后台线程做，做完在下一窗取回，收音不等识别。
 */
class SmartLine(
    private val kit: CutKit,
    /** [enough] = 从同一处开头、至少录到第几个采样的旧结果就够用，不必重认 */
    private val hear: (FloatArray, enough: Int, alive: () -> Boolean) -> RawHeard?,
    private val onOpen: () -> Unit, private val onPiece: (SmartPiece) -> Unit, private val onClosed: () -> Unit,
    /** 正在说的这段到目前为止的录音，每半秒一次 */
    private val onDraft: ((FloatArray) -> Unit)?,
    /** 按住说话：第一句从录音开头补起 */
    fromStart: Boolean,
    /** 停顿处只听声音判断说完没有（中文，[com.offlinetranslator.app.cut.TurnSense]）：不用识别。null = 没下载，照旧看文字 */
    private val turn: ((FloatArray) -> Float?)? = null,
    /** 两种语言轮流说；这时 [kit] 只是先当成哪种 */
    private val two: TwoWay? = null,
    /** 开始收音以来的录音，前后放大到一样响（[AutoGain.head]）；不用补时是 null */
    private val head: () -> FloatArray? = { null },
    /** 没放大过的录音（和送进 [push] 的一一对应）：说话本来就够响的段换回原声送识别（[ClipGain.loud]）；null = 不换 */
    private val raw: SampleHistory? = null,
    /** 切得快慢；实时字幕比对话快 */
    private val pace: CutPace = CutPace(),
    /** 草稿多久认一次（没人说话的背景声少认） */
    private val drafts: DraftPace = DraftPace(),
) {
    private val history = SampleHistory(RATE * HISTORY_SECONDS)
    private val vad: TenVad = kit.newVad()
    private val faintGate = FaintGate()
    private val beside = BesideGate()
    private val win = FloatArray(SmartCut.WINDOW)
    private var filled = 0
    private val done = ConcurrentLinkedQueue<Answer>()
    /** [lang] = 这段是哪种语言（[SmartCut.Kind.SWITCH] 时是停顿前那种），[next] = 停顿后换成了哪种 */
    private class Answer(val ask: SmartCut.Ask, val heard: Heard?, val lang: String? = null, val next: String? = null)
    /** 识别线程用：最近认定的语种；[sureOf] 那段已经听满 [SURE_SECONDS] 秒认定过，不再每次判断（省一遍识别） */
    @Volatile private var told = kit.lang
    private var sureOf = -1
    private val todo = ArrayList<Pair<SmartCut.Ask, FloatArray>>()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "smart-cut").also { it.isDaemon = true } }
    /** 听声音那个不和识别抢同一份识别器，另开一个线程，屏幕草稿正在认时也能马上出结果 */
    private val listener = turn?.let { t ->
        Executors.newSingleThreadExecutor { r -> Thread(r, "smart-turn").also { it.isDaemon = true } }
            .also { e -> e.execute { runCatching { t(FloatArray(RATE / 10)) } } }   // 先把模型加载好
    }
    private var speaking = false
    private var sinceDraft = 0
    private var restarting = false
    private var lastEnd = -1L
    /** 上一段是哪种语言（[two]） */
    private var lastLang: String? = null

    /** 最近一窗有没有人在说（诊断用） */
    var detected = false
        private set

    private val cutter = SmartCut(kit.rule, ::ask, ::cut, ::quietest, { h, open, end -> scorer(h, open, end) }, fromStart, two != null, pace)

    private fun kitOf(lang: String?) = two?.kits?.get(lang) ?: kit
    private fun scorer(h: Heard, open: Double, end: Double): Double =
        kitOf(cutter.rule.lang).scorer.score(h, open, end) { slice(maxOf(open, end - 4), end) }

    private fun at0(sec: Double) = (sec * RATE).toLong()
    private fun at(sec: Double) = (sec * RATE).toLong().coerceIn(0, history.fed)
    private fun slice(from: Double, to: Double): FloatArray = history.slice(maxOf(at(from), history.fed - RATE * HISTORY_SECONDS), at(to)) ?: FloatArray(0)

    /** 收到 [n] 个采样（已经去低频、放大过）；[quiet] = 录音很小声，[faint] = 小到要放大 [AutoGain.FAINT_NEED] 倍以上，[capped] = [AutoGain.capped] */
    fun push(x: FloatArray, n: Int, quiet: Boolean, faint: Boolean = false, capped: Boolean = false) {
        history.feed(x, n)
        for (i in 0 until n) {
            win[filled++] = x[i]
            if (filled < win.size) continue
            filled = 0
            val raw = vad.window(win)
            val p = TenVad.scaled(raw, beside.threshold(raw, win, kit.threshold(quiet || two != null, faintGate.allow(raw, faint)), capped))
            detected = p >= 0.5f
            drain()
            cutter.window(p)
            drafts.window(raw, cutter.open >= 0)
            // 刚开口：先告诉上层有人在说，再出草稿
            if (!speaking && cutter.open >= 0) { speaking = true; sinceDraft = 0; onOpen() }
            draft()
            closeIfDone()
        }
    }

    /** 开始收音以来的录音换成放大到位的 [x]，从头再听一遍（[AutoGain.settle]）；已经切出过一段就不重来，返回 false */
    fun restart(x: FloatArray, quiet: Boolean, faint: Boolean, capped: Boolean): Boolean {
        if (lastEnd >= 0) return false
        val open = speaking
        reset()
        // 已经告诉上层有人在说：听完再看是不是还在说，不要一关一开
        speaking = open
        restarting = true
        vad.warm(x)
        push(x, x.size, quiet, faint, capped)
        restarting = false
        closeIfDone()
        return true
    }

    private fun drain() {
        // 先处理完再拿掉：识别线程看到空了就知道这一刀已经定了
        while (true) {
            val r = done.peek() ?: break
            try {
                val fresh = !cutter.stale(r.ask)
                if (r.ask.kind == SmartCut.Kind.SWITCH) {
                    if (fresh && r.lang != null && r.next != null && cutter.replySwitch(r.ask, kitOf(r.lang).rule, kitOf(r.next).rule)) told = r.next
                } else {
                    if (fresh) r.lang?.let { cutter.speak(kitOf(it).rule) }
                    cutter.reply(r.ask, r.heard)
                }
            } finally { done.poll() }
        }
    }

    private fun closeIfDone() {
        if (speaking && !restarting && cutter.open < 0) { speaking = false; onClosed() }
    }

    private fun draft() {
        if (onDraft == null || !speaking || cutter.open < 0) return
        sinceDraft += SmartCut.WINDOW
        if (!detected || !drafts.due(sinceDraft)) return
        // 正等着看文字定这一刀切不切：现在认的多半一出来就过时了，还占着识别器，下一句的草稿也跟着等
        if (cutter.texting) return
        // 说满 3.5 秒后切段自己每半秒要看一次草稿，和屏幕上的草稿用同一截录音（识别一次、两边用）；它没空时才单独出
        if (cutter.drafting && sinceDraft < RATE) return
        val x = slice(cutter.open, history.fed / RATE.toDouble())
        if (x.size >= RATE / 2) { sinceDraft = 0; drafts.sent(); onDraft.invoke(x) }
    }

    private fun ask(a: SmartCut.Ask) {
        val x = slice(a.from, a.to)
        if (x.size < RATE / 10) { done.add(Answer(a, null)); return }
        if (a.kind == SmartCut.Kind.DRAFT && onDraft != null) {
            // 听着不像人声、上次也没认出字：这一次先不认（切段当成识别器没空，半秒后再要）
            if (drafts.slow && !drafts.due(sinceDraft)) { done.add(Answer(a, null)); return }
            sinceDraft = 0; drafts.sent(); onDraft.invoke(x)
        }
        if (a.kind == SmartCut.Kind.PAUSE && listener != null) listener.execute {
            if (cutter.stale(a)) { done.add(Answer(a, null)); return@execute }
            val z = runCatching { turn?.invoke(x) }.getOrNull()
            // 模型用不了：退回看文字
            if (z != null) done.add(Answer(a, Heard.byTurn(z))) else runCatching { recognize(a, x) }
        } else recognize(a, x)
    }

    private fun recognize(a: SmartCut.Ask, x: FloatArray) {
        synchronized(todo) { todo.add(a to x) }
        worker.execute {
            // 停顿处的判断最急，先做；这段已经切掉了的不用做
            val (k, y) = synchronized(todo) { todo.minByOrNull { it.first.kind.ordinal }?.also { todo.remove(it) } } ?: return@execute
            if (cutter.stale(k)) { done.add(Answer(k, null)); return@execute }
            if (k.kind == SmartCut.Kind.SWITCH) { done.add(runCatching { switched(k, y) }.getOrNull() ?: Answer(k, null)); return@execute }
            val alive = { !cutter.stale(k) && !(k.kind == SmartCut.Kind.DRAFT && pauseWaiting()) }
            var raw: RawHeard? = null
            val pair = two
            if (pair == null) raw = runCatching { hear(y, enough(k, y.size), alive) }.getOrNull()
            else runCatching {
                if (sureOf != k.epoch) pair.tell(y, told)?.let {
                    told = it.lang
                    raw = it.heard
                    if (y.size >= RATE * SURE_SECONDS) sureOf = k.epoch
                }
                if (raw == null) raw = pair.hear(told, y, alive)
            }
            val lang = told.takeIf { two != null }
            val use = kitOf(lang)
            val heard = raw?.let { Heard.of(it.text, it.tokens, it.times, k.from, use.lang == "zh") }
            if (heard != null) runCatching {
                cutter.prepare(k, heard, use.rule)
                if (k.kind == SmartCut.Kind.PAUSE || k.kind == SmartCut.Kind.TEXT) use.scorer.prepare(heard) {
                    val skip = (at0(maxOf(k.from, k.end - 4)) - at0(k.from)).toInt()
                    y.copyOfRange(skip.coerceIn(0, y.size), (at0(k.end) - at0(k.from)).toInt().coerceIn(0, y.size))
                }
            }
            done.add(Answer(k, heard, lang))
            // 收音线程下一窗（32 毫秒内）就按这个结果决定切不切：等它定了再认下一个。不等的话，刚切掉那段的请求还没标成作废，
            // 又白认一次，慢机器上一两秒，下一句的草稿全被它挡住（D-005D 模拟器原文停 7.7 秒）
            var ms = 0
            while (k.kind != SmartCut.Kind.DRAFT && !done.isEmpty() && ms < SETTLE_MS) { Thread.sleep(5); ms += 5 }
        }
    }

    /**
     * 停顿处看文字：话停下来以后又录到 [TEXT_TAIL] 秒的那次识别就够判断了，刚认过就直接用。原来一律重认整段，慢机器上一次一秒多，
     * 下一句都说了一两秒才下刀，原文、译文一起停住（D-005D 模拟器：开口 11 秒才出译文）。其余的要听到最后，不用旧的
     */
    private fun enough(a: SmartCut.Ask, size: Int): Int =
        if (a.kind == SmartCut.Kind.TEXT) (at0(a.end + TEXT_TAIL) - at0(a.from)).toInt().coerceIn(1, size) else size

    /** 有停顿处的判断在排队：还没轮到认的草稿先让出来（半秒后切段会再要一次），不然停顿要等它认完整段才轮得到 */
    private fun pauseWaiting() = synchronized(todo) { todo.any { it.first.kind <= SmartCut.Kind.TEXT } }

    /** 停顿（[SmartCut.Ask.at]～[SmartCut.Ask.end]）前后各听一遍是哪种语言；都听得出而且不一样才算换了 */
    private fun switched(k: SmartCut.Ask, y: FloatArray): Answer? {
        val left = two!!.tell(y.copyOfRange(0, (at0(k.at) - at0(k.from)).toInt().coerceIn(0, y.size)), null)?.lang ?: return null
        val from = maxOf(at0(k.end) - RATE / 10 - at0(k.from), 0L).toInt().coerceAtMost(y.size)
        val right = two.tell(y.copyOfRange(from, y.size), null)?.lang ?: return null
        if (left == right) return null
        return Answer(k, null, left, right)
    }

    private fun quietest(lo: Double, hi: Double, span: Double): Double {
        val a = at(lo)
        val x = history.slice(a, at(hi)) ?: return (lo + hi) / 2
        val base = a / RATE.toDouble()
        return base + Quiet.at(x, lo - base, hi - base, span)
    }

    private fun cut(from: Double, to: Double, keepOpen: Boolean, why: String) {
        head()?.let { history.rewriteHead(it) }
        val a = at(from)
        val b = at(to)
        val near = lastEnd >= 0 && a - lastEnd < RATE / 20
        // 中文识别要句子前面有点空白才稳：不紧挨前一段时多带 0.7 秒，不碰上一段（外放朗读 80 句字错 35.2 → 32.7%；英语没好处，不带）
        // 两种语言轮流说：同一种语言停了一小会儿接着说的，带着前一段一起听；别的多带 1 秒，接话的人开头几个字常常很轻
        // （中英来回 16 段慢接话，识别错误 16.2 → 15.6% / 15.8%）
        val lang = cutter.rule.lang.takeIf { two != null }
        val same = near || two != null && lastEnd >= 0 && a - lastEnd < RATE * SAME_TENTHS / 10
        val with = same && lang == lastLang
        val lead = if (near || with || two == null && kit.lang != "zh") a else maxOf(a - RATE * (if (two != null) LEAD_TWO_TENTHS else LEAD_TENTHS) / 10, lastEnd, history.fed - RATE * HISTORY_SECONDS, 0L)
        val x = history.slice(lead, b) ?: return
        val none = FloatArray(0)
        // 只有和邻段紧挨着的那一侧才多带：前面 3 秒，后面最多 1.5 秒（到现在为止录到的）
        // 前一段是另一种语言时不带：接着听只会让识别器认错语言
        val before = if (with) history.slice(maxOf(a - RATE * BEFORE_SECONDS, history.fed - RATE * HISTORY_SECONDS, 0L), a) ?: none else none
        val after = if (keepOpen) history.slice(b, minOf(b + RATE * AFTER_SECONDS_X2 / 2, history.fed)) ?: none else none
        lastEnd = b
        lastLang = lang
        val k = raw?.slice(a, b)?.let(ClipGain::loud)
        // 三截用同一个倍数，拼起来不会忽大忽小
        fun back(from: Long, y: FloatArray) = if (k == null || y.isEmpty()) y else raw?.slice(from, from + y.size)?.let { ClipGain.scaled(it, k) } ?: y
        val now = System.nanoTime() / 1_000_000
        // 切点后面已经又说了半秒以上，马上出下一段的草稿
        sinceDraft = if (cutter.open >= 0) minOf(history.fed - b, RATE / 2L).toInt() else 0
        onPiece(SmartPiece(back(lead, x), back(a - before.size, before), back(b, after), keepOpen, when (why) {
            "pause-fast" -> SmartCut.WAIT_FAST
            "pause-slow" -> pace.waitSlow
            "pause-mid", "pause-late", "pause-back" -> SmartCut.WAIT_MID
            else -> 0.0
        }.toFloat(), why, now - (history.fed - a) * 1000 / RATE, now - (history.fed - b) * 1000 / RATE, (history.fed - b).toInt(), cutter.said, lang, near))
    }

    /** 朗读暂停过收音：前面的不接着算 */
    fun reset() {
        cutter.reset(); vad.reset(); drafts.reset(); faintGate.reset(); history.reset(); filled = 0; speaking = false; sinceDraft = 0; lastEnd = -1L; lastLang = null; detected = false
        done.clear()
        synchronized(todo) { todo.clear() }
    }

    /** 收音停了：把没切的半句交出去 */
    fun finish() {
        drain()
        cutter.finish()
        closeIfDone()
        release()
    }

    /** 不要了：停掉后台线程，没切的不交 */
    fun release() {
        worker.shutdown()
        listener?.shutdown()
    }

    companion object {
        private const val RATE = SmartCut.RATE
        private const val HISTORY_SECONDS = 28
        const val BEFORE_SECONDS = 3
        private const val AFTER_SECONDS_X2 = 3
        private const val LEAD_TENTHS = 7
        private const val TEXT_TAIL = 0.15
        private const val SETTLE_MS = 100
        private const val SURE_SECONDS = 3
        /** 两种语言轮流说：同一种语言接着说，中间停了不到这么久（十分之一秒），识别时照样带上前一段 */
        private const val SAME_TENTHS = 15
        private const val LEAD_TWO_TENTHS = 10
    }
}
