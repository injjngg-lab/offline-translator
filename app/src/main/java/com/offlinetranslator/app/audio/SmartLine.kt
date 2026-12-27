package com.offlinetranslator.app.audio

import com.offlinetranslator.app.cut.CutKit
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
)

/**
 * 收音循环里按意思切段的那条路（代替 Silero 三路 + 长段先切 + 12 秒必切，只在知道说的是中文或英语时用）：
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
    /** 开始收音以来的录音，前后放大到一样响（[AutoGain.head]）；不用补时是 null */
    private val head: () -> FloatArray? = { null },
) {
    private val history = SampleHistory(RATE * HISTORY_SECONDS)
    private val vad: TenVad = kit.newVad()
    private val faintGate = FaintGate()
    private val win = FloatArray(SmartCut.WINDOW)
    private var filled = 0
    private val done = ConcurrentLinkedQueue<Pair<SmartCut.Ask, Heard?>>()
    private val todo = ArrayList<Pair<SmartCut.Ask, FloatArray>>()
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "smart-cut").also { it.isDaemon = true } }
    /** 听声音那个不和识别抢同一份识别器，另开一个线程，屏幕草稿正在认时也能马上出结果 */
    private val listener = turn?.let { t ->
        Executors.newSingleThreadExecutor { r -> Thread(r, "smart-turn").also { it.isDaemon = true } }
            .also { e -> e.execute { runCatching { t(FloatArray(RATE / 10)) } } }   // 先把模型加载好
    }
    private var speaking = false
    private var sinceDraft = 0
    private var lastEnd = -1L

    /** 最近一窗有没有人在说（诊断用） */
    var detected = false
        private set

    private val cutter = SmartCut(kit.rule, ::ask, ::cut, ::quietest, { h, open, end -> kit.scorer.score(h, open, end) {
        slice(maxOf(open, end - 4), end)
    } }, fromStart)

    private fun at0(sec: Double) = (sec * RATE).toLong()
    private fun at(sec: Double) = (sec * RATE).toLong().coerceIn(0, history.fed)
    private fun slice(from: Double, to: Double): FloatArray = history.slice(maxOf(at(from), history.fed - RATE * HISTORY_SECONDS), at(to)) ?: FloatArray(0)

    /** 收到 [n] 个采样（已经去低频、放大过）；[quiet] = 录音很小声，[faint] = 小到要放大 [AutoGain.FAINT_NEED] 倍以上 */
    fun push(x: FloatArray, n: Int, quiet: Boolean, faint: Boolean = false) {
        history.feed(x, n)
        for (i in 0 until n) {
            win[filled++] = x[i]
            if (filled < win.size) continue
            filled = 0
            val raw = vad.window(win)
            val p = TenVad.scaled(raw, kit.threshold(quiet, faintGate.allow(raw, faint)))
            detected = p >= 0.5f
            drain()
            cutter.window(p)
            // 刚开口：先告诉上层有人在说，再出草稿
            if (!speaking && cutter.open >= 0) { speaking = true; sinceDraft = 0; onOpen() }
            draft()
            closeIfDone()
        }
    }

    private fun drain() {
        // 先处理完再拿掉：识别线程看到空了就知道这一刀已经定了
        while (true) { val (a, h) = done.peek() ?: break; try { cutter.reply(a, h) } finally { done.poll() } }
    }

    private fun closeIfDone() {
        if (speaking && cutter.open < 0) { speaking = false; onClosed() }
    }

    private fun draft() {
        if (onDraft == null || !speaking || cutter.open < 0) return
        sinceDraft += SmartCut.WINDOW
        if (!detected || sinceDraft < RATE / 2) return
        // 正等着看文字定这一刀切不切：现在认的多半一出来就过时了，还占着识别器，下一句的草稿也跟着等
        if (cutter.texting) return
        // 说满 3.5 秒后切段自己每半秒要看一次草稿，和屏幕上的草稿用同一截录音（识别一次、两边用）；它没空时才单独出
        if (cutter.drafting && sinceDraft < RATE) return
        val x = slice(cutter.open, history.fed / RATE.toDouble())
        if (x.size >= RATE / 2) { sinceDraft = 0; onDraft.invoke(x) }
    }

    private fun ask(a: SmartCut.Ask) {
        val x = slice(a.from, a.to)
        if (x.size < RATE / 10) { done.add(a to null); return }
        if (a.kind == SmartCut.Kind.DRAFT && onDraft != null) { sinceDraft = 0; onDraft.invoke(x) }
        if (a.kind == SmartCut.Kind.PAUSE && listener != null) listener.execute {
            if (cutter.stale(a)) { done.add(a to null); return@execute }
            val z = runCatching { turn?.invoke(x) }.getOrNull()
            // 模型用不了：退回看文字
            if (z != null) done.add(a to Heard.byTurn(z)) else runCatching { recognize(a, x) }
        } else recognize(a, x)
    }

    private fun recognize(a: SmartCut.Ask, x: FloatArray) {
        synchronized(todo) { todo.add(a to x) }
        worker.execute {
            // 停顿处的判断最急，先做；这段已经切掉了的不用做
            val (k, y) = synchronized(todo) { todo.minByOrNull { it.first.kind.ordinal }?.also { todo.remove(it) } } ?: return@execute
            val h = if (cutter.stale(k)) null else runCatching { hear(y, enough(k, y.size)) { !cutter.stale(k) && !(k.kind == SmartCut.Kind.DRAFT && pauseWaiting()) } }.getOrNull()
            val heard = h?.let { Heard.of(it.text, it.tokens, it.times, k.from, kit.lang == "zh") }
            if (heard != null) runCatching {
                cutter.prepare(k, heard)
                if (k.kind == SmartCut.Kind.PAUSE || k.kind == SmartCut.Kind.TEXT) kit.scorer.prepare(heard) {
                    val skip = (at0(maxOf(k.from, k.end - 4)) - at0(k.from)).toInt()
                    y.copyOfRange(skip.coerceIn(0, y.size), (at0(k.end) - at0(k.from)).toInt().coerceIn(0, y.size))
                }
            }
            done.add(k to heard)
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
        val lead = if (near || kit.lang != "zh") a else maxOf(a - RATE * LEAD_TENTHS / 10, lastEnd, history.fed - RATE * HISTORY_SECONDS, 0L)
        val x = history.slice(lead, b) ?: return
        val none = FloatArray(0)
        // 只有和邻段紧挨着的那一侧才多带：前面 3 秒，后面最多 1.5 秒（到现在为止录到的）
        val before = if (near) history.slice(maxOf(a - RATE * BEFORE_SECONDS, history.fed - RATE * HISTORY_SECONDS, 0L), a) ?: none else none
        val after = if (keepOpen) history.slice(b, minOf(b + RATE * AFTER_SECONDS_X2 / 2, history.fed)) ?: none else none
        lastEnd = b
        val now = System.nanoTime() / 1_000_000
        // 切点后面已经又说了半秒以上，马上出下一段的草稿
        sinceDraft = if (cutter.open >= 0) minOf(history.fed - b, RATE / 2L).toInt() else 0
        onPiece(SmartPiece(x, before, after, keepOpen, when (why) {
            "pause-fast" -> SmartCut.WAIT_FAST
            "pause-slow" -> SmartCut.WAIT_SLOW
            "pause-mid", "pause-late", "pause-back" -> SmartCut.WAIT_MID
            else -> 0.0
        }.toFloat(), why, now - (history.fed - a) * 1000 / RATE, now - (history.fed - b) * 1000 / RATE, (history.fed - b).toInt(), cutter.said))
    }

    /** 朗读暂停过收音：前面的不接着算 */
    fun reset() {
        cutter.reset(); vad.reset(); faintGate.reset(); history.reset(); filled = 0; speaking = false; sinceDraft = 0; lastEnd = -1L; detected = false
        done.clear()
        synchronized(todo) { todo.clear() }
    }

    /** 收音停了：把没切的半句交出去 */
    fun finish() {
        drain()
        cutter.finish()
        closeIfDone()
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
    }
}
