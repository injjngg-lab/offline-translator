package com.offlinetranslator.app.media

import com.offlinetranslator.app.i18n.tr

import android.util.Log
import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.audio.AutoGain
import com.offlinetranslator.app.audio.SmartLine
import com.offlinetranslator.app.audio.SmartPiece
import com.offlinetranslator.app.cut.SpeechGate
import com.offlinetranslator.app.core.CaptionCut
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.LiveCaption
import com.offlinetranslator.app.core.LiveDraft
import com.offlinetranslator.app.mt.Turn
import com.offlinetranslator.app.core.TurnWindow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 实时字幕引擎（R55 V1）：内录到的声音 → 说话检测 → 边听边识别（灰字）→ 停顿或满 6 秒定稿 → 翻译。
 *
 * - 节奏和 caption_bench 的 roll 做法一样（[CaptionCut]）：云端基线出字中位 0.3–0.7 秒。
 * - 中文改按意思切段（D-006D，[SmartLine]，和对话页同一套，切得快一些）：句子说完才定稿，一直不停地说时在句末回头切。
 * - 灰字用 [LiveCaption.GrayAgreement]：连续两次一致的部分正常显示，新尾巴淡色（不跳，又不多等一拍）。
 * - 识别只有一个“工人”：上一次没识别完，这一拍灰字就跳过；定稿排队，不会丢。
 * - 翻译走 [ConversationController.translateLive] / [ConversationController.translatePolish]，亲密语境跟随亲密模式开关
 *   （R55，用户 12-24“实时字幕跟随亲密模式开关”，见 ConversationController.captionScope）：开着从第一句起按成人语境，
 *   关着按“文档”规则（只认这句自己的明确成人说法，普通视频不外溢，R52★）；都不进对话记录。
 * - 声音只在内存里：没定稿的这段最长约 6 秒 + 0.5 秒前置，定稿完就丢（不落盘，用户 12-21）。
 *
 * 线程：[feed] 在内录线程调用；识别、翻译在后台协程；结果通过 [view] 给悬浮窗。
 */
class CaptionEngine(
    private val controller: ConversationController,
    /** 视频里说的语言（默认对方语言）；[autoLang] 时只是开头的猜测，之后每句定稿时自动判断 */
    spoken: Lang,
    /** 翻成什么（默认自己的语言；字幕开着时可换，见 [setTarget]） */
    target: Lang,
    /** 在“对方语言”和“我的语言”之间每句自动判断（同对话页自动模式；不猜这两种以外的语言） */
    autoLang: Boolean = true,
    /** 定稿那次用高质量档识别（灰字仍用快的）：字幕定稿不急，准一点更要紧 */
    private val accurateFinal: Boolean = false,
) {
    /** 现在按哪种语言听（自动判断时 = 上一句定稿判出来的语言） */
    @Volatile private var spoken: Lang = spoken
    @Volatile private var autoLang: Boolean = autoLang
    @Volatile private var target: Lang = target

    /** 只出原文时不翻（省电）；改回来后新的句子照常翻 */
    @Volatile var translateOn: Boolean = true

    /** 字幕开着时换“翻成哪种语言”：之后的句子按新语言翻（已显示的不重翻） */
    fun setTarget(lang: Lang) {
        if (lang == target) return
        Log.i(TAG, "字幕译文语言 ${target.code} → ${lang.code}")
        target = lang
        lastSpeculated = ""
        synchronized(draftLock) { draft = null }
    }

    /** 字幕开着时换语言（悬浮窗/设置里选）：null = 自动（从 [auto] 这种开始猜） */
    fun setSource(fixed: Lang?, auto: Lang) {
        autoLang = fixed == null
        val l = fixed ?: auto
        if (l != spoken) switchLang(l)
    }
    private val agreeLock = Any()
    /** [seg]：第几段话（悬浮窗用来认“还是不是同一句”） */
    data class Line(val original: String, val translation: String = "", val done: Boolean = false, val seg: Int = 0)

    /** 悬浮窗显示的内容 */
    data class View(
        /** 已定稿的最近几句（新的在后） */
        val lines: List<Line> = emptyList(),
        /** 正在说的这段：两次一致的部分 */
        val grayStable: String = "",
        /** 正在说的这段：新尾巴（淡色） */
        val grayTail: String = "",
        /** 正在说的这段：边说边出的译文（说完的小半句固定不再改，见 [LiveDraft]；定稿后只补没翻的） */
        val grayTranslation: String = "",
        /** [grayTranslation] 末尾多少个字符是还会变的尾巴（悬浮窗用淡色） */
        val grayFaint: Int = 0,
        /** 正在说的是第几段话（定稿后这段变成 [Line.seg] 相同的一行） */
        val seg: Int = 0,
        val status: String = "",
        /** 要用户知道的提示（如“这个软件不让录声音”），显示在字幕最下面一行；空 = 没有 */
        val notice: String = "",
    )

    private val _view = MutableStateFlow(View(status = tr("正在听…")))
    val view: StateFlow<View> = _view

    /** 显示/清掉字幕最下面的提示行（CaptureService 判到禁录时调用） */
    fun setNotice(text: String) { _view.value = _view.value.copy(notice = text) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /**
     * 说话检测（H3，D-002D 从两只 Silero 换成一只 TEN + 自动放大）：[AutoGain] 逐窗放大过的声音给检测听，识别用原声
     * （[ConversationController.recognizeClip] 里整段乘一个倍数）。双门槛照旧（D-011V）：高门槛判“说完了”，低门槛判“开始有人说话”，
     * 压在背景音乐下的话也能抓到。量尺 tests/media_cap/front_bench.py 同一套规则。
     */
    private val ten = controller.newVad()
    private val autoGain = AutoGain()
    private val gateHigh = SpeechGate(CaptionCut.VAD_HIGH, 0.5f)
    private val gateLow = SpeechGate(CaptionCut.VAD_LOW, 0.5f)
    /** 这段里高门槛认出过说话（之后高门槛一停就定稿） */
    private var highSeen = false
    private val vadBuf = FloatArray(WINDOW)
    private var vadFill = 0

    /** 说话开始前的 0.5 秒（说话检测要 0.25 秒才确认开始，开头的字在这里） */
    private val pre = FloatArray(CaptionCut.RATE / 2)
    private var prePos = 0
    private var preFull = false

    /** 中文按意思切段用的那条路（D-006D）；不是中文、模型没下载时是 null，照旧按停顿切。[feed] 和 [close] 不在一个线程，用 [lineLock] */
    private var line: SmartLine? = null
    /** 上次给哪种语言试过建 [line]：建不出来不用每窗都试 */
    private var lineFor: Lang? = null
    private val lineLock = Any()
    /** 按意思切段时有没有人正在说 */
    @Volatile private var lineOpen = false
    /** 前一段定稿的原文：紧接着切开的下一段拿它对切口上的字 */
    private var lastFinal = ""

    /** 等着定稿的一段；[piece] = 按意思切出来的 */
    private class Clip(val samples: FloatArray, val piece: SmartPiece? = null)

    /** 没定稿的这段 */
    private var open = FloatArray(CaptionCut.RATE * 8)
    private var openN = 0
    private var speaking = false
    private var sinceTick = 0

    private val busy = AtomicBoolean(false)
    /** 先翻灰字的那次翻译在跑（同一时间只跑一个；有定稿等着翻就不先翻） */
    private val speculating = AtomicBoolean(false)
    // 多个协程加减：用原子计数（审查 D1：丢一次更新后草稿和润色长期失效）
    private val pendingFinalsN = java.util.concurrent.atomic.AtomicInteger(0)
    private val pendingFinals get() = pendingFinalsN.get()
    private fun finalDone() { pendingFinalsN.updateAndGet { maxOf(0, it - 1) } }
    private val finalTranslating = java.util.concurrent.atomic.AtomicInteger(0)
    /** 定稿译文一次只翻一句（排队时只翻最新的） */
    private val trLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var skipped = 0
    @Volatile private var keptAll = 0
    private val finals = Channel<Clip>(Channel.UNLIMITED)
    private var agree = LiveCaption.GrayAgreement(spoken.code)
    /** 正在说的这段的译文草稿（R68 同传式：说到半句就出译文，出了不再改）；和对话页共用 [LiveDraft]。每段一个，定稿时收尾换新 */
    private var draft: LiveDraft? = null
    private val draftLock = Any()
    /** 最近一次灰字识别、定稿识别各用了多久（毫秒），进诊断信息 */
    @Volatile private var grayAsrMs = 0L
    @Volatile private var finalAsrMs = 0L
    @Volatile private var closed = false
    /** 诊断用（一键上传诊断数据里的“实时字幕”逐句记录）：这段话开始的时间、每段排进定稿队列时的时间、这段第一次出草稿译文的时间 */
    @Volatile private var segOpenAt = 0L
    /** 高门槛刚说完、低门槛还亮着：现在攒的是尾巴 */
    private var tailOnly = false
    @Volatile private var draftFirstAt = 0L
    private val segTimes = java.util.concurrent.ConcurrentLinkedQueue<LongArray>()

    init {
        scope.launch {
            for (clip in finals) {
                val times = segTimes.poll() ?: System.currentTimeMillis().let { longArrayOf(it, it) }
                // 识别跟不上、后面已经又排了两段以上（手机慢，或拖了进度条后一下子换了内容）：
                // 放下最旧的这段，先做新的——实时字幕宁可少一句，也不能越落越远
                if (clip.samples.isNotEmpty() && pendingFinals > MAX_WAITING_FINALS) {
                    finalDone()
                    droppedFinals++
                    synchronized(draftLock) { draft = null }
                    synchronized(agreeLock) { agree.reset() }
                    continue
                }
                // 一段出了意外不能让后面的都停：记下来，接着做下一段
                val before = pendingFinals
                runCatching { finalize(clip, times) }.onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    Log.w(TAG, "字幕这一段处理出错，跳过", it)
                    if (pendingFinals >= before) finalDone()
                    segErrors++
                }
            }
        }
    }

    /** 内录线程：16 kHz 单声道 16 位 */
    fun feed(pcm: ShortArray, n: Int) {
        if (closed) return
        for (i in 0 until n) {
            val f = pcm[i] / 32768f
            vadBuf[vadFill++] = f
            if (vadFill == WINDOW) { vadFill = 0; onWindow(vadBuf) }
        }
    }

    /** 语言变了就换切段的路：中文按意思切，其他照旧。返回 true = 这一窗已经交给按意思切的那条路 */
    private fun smart(w: FloatArray): Boolean = synchronized(lineLock) {
        if (closed) return true
        val lang = spoken
        if (lineFor != lang) {
            lineFor = lang
            line?.finish()
            line = null
            lineOpen = false
            val next = controller.captionLine(lang,
                onOpen = { lineOpen = true; segOpenAt = System.currentTimeMillis() - 500 },
                onPiece = { p ->
                    val now = System.nanoTime() / 1_000_000
                    segOpenAt = System.currentTimeMillis() - (now - p.startMs)
                    submitFinal(p.samples, p)
                    segOpenAt = System.currentTimeMillis() - (now - p.endMs)
                },
                onClosed = { lineOpen = false },
                onDraft = { x -> if (busy.compareAndSet(false, true)) gray(x, smart = true) })
            if (next != null) {
                // 按停顿切的那条路没说完的先交出去，状态清掉
                if (speaking && openN > CaptionCut.MIN_FINAL_MS * CaptionCut.RATE / 1000) submitFinal(open.copyOf(openN))
                openN = 0; speaking = false; highSeen = false; tailOnly = false; prePos = 0; preFull = false
                gateHigh.reset(); gateLow.reset()
                line = next
            }
        }
        val l = line ?: return false
        autoGain.push(w)
        l.push(w, w.size, autoGain.boost >= AudioCapture.QUIET_GAIN, autoGain.need >= AutoGain.FAINT_NEED)
        true
    }

    private fun onWindow(w: FloatArray) {
        if (smart(w)) return
        val p = ten.window(w.copyOf().also { autoGain.push(it) })
        gateHigh.push(p) // 只用“有没有在说话”，段落自己切
        gateLow.push(p)
        val high = gateHigh.speaking
        val low = gateLow.speaking || high
        // 高门槛这段说完了（高门槛停顿满 0.5 秒）：定稿，哪怕低门槛还觉得有声（背景音乐常让低门槛一直亮着）
        if (speaking && highSeen && !high) {
            if (openN > CaptionCut.MIN_FINAL_MS * CaptionCut.RATE / 1000) submitFinal(open.copyOf(openN))
            openN = 0
            highSeen = false
            tailOnly = true
            segOpenAt = System.currentTimeMillis()
        }
        if (high) { highSeen = true; tailOnly = false }
        val detected = low
        if (detected && !speaking) {
            highSeen = high
            tailOnly = false
            // 说话开始：把前置 0.5 秒放进这段开头
            openN = 0
            val n = if (preFull) pre.size else prePos
            segOpenAt = System.currentTimeMillis() - n * 1000L / CaptionCut.RATE
            val start = if (preFull) prePos else 0
            for (k in 0 until n) append(pre[(start + k) % pre.size])
            sinceTick = 0
        }
        if (detected || speaking) for (x in w) append(x)
        for (x in w) { pre[prePos] = x; prePos = (prePos + 1) % pre.size; if (prePos == 0) preFull = true }
        if (speaking && !detected) {
            // 低门槛也停了：剩下的交出去。高门槛说完后剩的尾巴要满 1 秒才交（多半是音乐、回声）；高门槛整段没认出来的（小声）满 0.25 秒就交
            val min = if (tailOnly) CaptionCut.RATE else if (highSeen) CaptionCut.MIN_FINAL_MS * CaptionCut.RATE / 1000 else CaptionCut.RATE / 4
            if (openN > min) submitFinal(open.copyOf(openN))
            openN = 0
            highSeen = false
            tailOnly = false
        }
        speaking = detected
        if (!speaking) return
        // 一直不停：满 6 秒在最安静处切
        val cut = CaptionCut.forcedCut(open, openN)
        if (cut > 0) {
            submitFinal(open.copyOf(cut))
            System.arraycopy(open, cut, open, 0, openN - cut)
            openN -= cut
            segOpenAt = System.currentTimeMillis() - openN * 1000L / CaptionCut.RATE
        }
        sinceTick += WINDOW
        // 到点了但上一次灰字识别还没做完：不再干等下一个整拍（原来要多等最多 0.5 秒），做完的下一个 32 毫秒窗马上补这一拍
        if (sinceTick >= CaptionCut.TICK_MS * CaptionCut.RATE / 1000) {
            if (openN >= CaptionCut.MIN_GRAY_MS * CaptionCut.RATE / 1000 && busy.compareAndSet(false, true)) {
                sinceTick = 0
                gray(open.copyOf(openN), smart = false)
            }
        }
    }

    /** 正在说的这段出一次灰字（调用方已经占住 [busy]，做完放开）；[smart] = 按意思切段，和切段共用一次识别 */
    private fun gray(clip: FloatArray, smart: Boolean) {
        val no = segCount
        scope.launch {
            try {
                val lang = spoken
                val t0 = System.currentTimeMillis()
                // 喘息、尖叫这类没有内容的声音：当成什么都没听到（不显示、不送翻译）
                val text = LiveCaption.dropFillers(runCatching { if (smart) controller.captionDraft(lang, clip) else controller.recognizeClip(lang, clip, source = ConversationController.CLIP_CAPTION).second }.getOrDefault(""), lang.code)
                    .let { if (LiveCaption.isNoise(it, lang.code)) "" else it }
                grayAsrMs = System.currentTimeMillis() - t0
                // 按意思切段是回头切的：认到一半这段切走了，这次的灰字里有已经定稿的字，不要了
                if (!closed && !(smart && no != segCount)) {
                    val (s0, t) = synchronized(agreeLock) { agree.feed(text) }
                    val s = withHeld(s0)
                    _view.value = _view.value.copy(grayStable = s, grayTail = t, status = "")
                    maybeDraft(text, lang)
                }
            } finally {
                busy.set(false)
            }
        }
    }

    private fun append(x: Float) {
        if (openN == open.size) open = open.copyOf(open.size * 2)
        open[openN++] = x
    }

    /** 交出去过几段 */
    @Volatile private var segCount = 0

    private fun submitFinal(seg: FloatArray, piece: SmartPiece? = null) {
        segCount++
        val now = System.currentTimeMillis()
        segTimes.add(longArrayOf(if (seg.isEmpty() || segOpenAt == 0L) now else segOpenAt, now))
        pendingFinalsN.incrementAndGet()
        finals.trySend(Clip(seg, piece))
    }

    /**
     * 边说边出译文（R68，用户 12-22：“实时字幕功能也是保证准确，自然，流畅情况下尽量做到同声传译水平”）：
     * 灰字每刷新一次喂给 [LiveDraft]——说完的小半句只翻一次就固定，没说完的尾巴先翻出来淡色显示。
     * 云端真人录音重放（tests/media_cap/caption_mt.py，日/英→中、中→英）：译文第一次出现早 0.3–0.6 秒，
     * 固定部分的改写率 0.03–0.07（原来整句每次重翻 0.7–1.0）。有定稿等着翻就让路；同一时间只跑一个。
     */
    /** 紧跟模式（设置“译文出字方式”）：最新听到的话不等确认就翻；云端重放译文落后原话中位约 0.8 秒，淡色部分每秒会变两次左右 */
    @Volatile var eager = false
        set(v) { if (field != v) { field = v; synchronized(draftLock) { draft = null } } }

    private fun maybeDraft(text: String, lang: Lang) {
        val target = target
        // 有定稿在等识别就让路；定稿在翻译、修正时不让（以前让：连着说话时新的一段要等前一句翻完才开始出译文）
        if (!translateOn || lang == target || pendingFinals > 0) return
        if (!speculating.compareAndSet(false, true)) return
        val (d, todo) = synchronized(draftLock) {
            val cur = draft?.takeIf { it.from == lang && it.to == target } ?: LiveDraft(lang, target, eager = eager).also { draft = it }   // 日语、韩语只在句末固定（LiveDraft.breaksFor）
            cur to cur.feed(text)
        }
        if (todo.fixed.isEmpty() && todo.tail.isEmpty()) { speculating.set(false); return }
        scope.launch {
            try {
                for (c in todo.fixed) {
                    val out = runCatching { controller.translateLive(c, lang, target) { } }.getOrNull().orEmpty()
                    if (pendingFinals > 0) return@launch      // 定稿来了：剩下的交给定稿补
                    synchronized(draftLock) { if (draft === d) d.putFixed(c, out) }
                    showDraft(d)
                }
                if (todo.tail.isNotEmpty() && pendingFinals == 0) {
                    val out = runCatching { controller.translateLive(todo.tail, lang, target) { } }.getOrNull().orEmpty()
                    if (out.isNotBlank()) synchronized(draftLock) { if (draft === d) d.putTail(out) }
                    showDraft(d)
                }
            } finally {
                speculating.set(false)
            }
        }
    }

    private fun showDraft(d: LiveDraft) {
        synchronized(draftLock) {
            if (draft !== d) return
            val (all, faint) = d.translation()
            if (all.isNotBlank()) {
                if (draftFirstAt == 0L) draftFirstAt = System.currentTimeMillis()
                _view.value = _view.value.copy(grayTranslation = all, grayFaint = faint)
            }
        }
    }

    @Volatile private var lastSpeculated = ""

    /** 判出来换了语言：灰字一致和碎句都按新语言从头来 */
    private fun switchLang(lang: Lang) {
        Log.i(TAG, "字幕语言 ${spoken.code} → ${lang.code}")
        spoken = lang
        synchronized(agreeLock) { agree = LiveCaption.GrayAgreement(lang.code) }
        synchronized(draftLock) { draft = null }
        heldFragment = ""
    }
    /** 等着并到下一句的碎句（见 LiveCaption.isFragment） */
    @Volatile private var heldFragment = ""

    private fun withHeld(s: String): String {
        val h = heldFragment
        return when {
            h.isEmpty() -> s
            s.isEmpty() -> h
            spoken.code in LiveCaption.CHAR_LANGS -> h + s
            else -> "$h $s"
        }
    }

    /** [times] = 这段话开始、排进队列（说完/强制切）的时间，诊断记录用 */
    private suspend fun finalize(clip: Clip, times: LongArray) {
        val seg = clip.samples
        val startAt = System.currentTimeMillis()
        // 定稿要等灰字那次识别做完（识别器同一时间只做一件事）
        // 空段 = 碎句等不到下一句，直接把它上屏
        val raw = if (seg.isEmpty()) "" else {
            while (!busy.compareAndSet(false, true)) kotlinx.coroutines.delay(20)
            try {
                // 自动判断语言：传 null = 在我的语言和对方语言之间判（ConversationController.recognizeClip）
                val t0 = System.currentTimeMillis()
                val (lang, heard) = runCatching { controller.recognizeClip(if (autoLang) null else spoken, seg, accurateFinal, source = ConversationController.CLIP_CAPTION, piece = clip.piece, prev = lastFinal) }
                    .getOrDefault(spoken to "")
                finalAsrMs = System.currentTimeMillis() - t0
                lastFinal = heard
                if (lang != spoken && heard.isNotBlank()) switchLang(lang)
                LiveCaption.dropFillers(heard.trim(), lang.code).let { if (LiveCaption.isNoise(it, lang.code)) { noiseDropped++; "" } else it }
            } finally {
                busy.set(false)
            }
        }
        synchronized(agreeLock) { agree.reset() }
        val draftAt = draftFirstAt.also { draftFirstAt = 0L }
        val asrMs = if (seg.isEmpty()) 0L else finalAsrMs
        // 这段的译文草稿收尾：原文没变的小半句沿用已经显示的译文（不再跳一次），只翻剩下的
        val had = heldFragment.isNotEmpty()
        val parts = synchronized(draftLock) {
            val d = draft
            draft = null
            if (d == null || had || raw.isEmpty() || d.from != spoken || d.to != target) null else d.finish(raw)
        }
        finalDone()
        lastSpeculated = ""
        if (closed) return
        val text = withHeld(raw)
        heldFragment = ""
        if (text.isEmpty()) {
            _view.value = _view.value.copy(grayStable = "", grayTail = "", grayTranslation = "", grayFaint = 0)
            return
        }
        // 太碎的一句（“好的”“Okay.”）先不单独成行，留在灰字里并到下一句；1.5 秒内没下一句就照常上
        if (raw.isNotEmpty() && LiveCaption.isFragment(text, spoken.code)) {
            heldFragment = text
            _view.value = _view.value.copy(grayStable = text, grayTail = "", grayTranslation = "", grayFaint = 0)
            scope.launch {
                kotlinx.coroutines.delay(FRAGMENT_WAIT_MS)
                // 正在说下一句就等它定稿时一起上；最多再等 8 秒
                repeat(16) {
                    if (heldFragment != text) return@launch
                    if (pendingFinals == 0 && openN == 0 && !lineOpen) { submitFinal(FloatArray(0)); return@launch }
                    kotlinx.coroutines.delay(500)
                }
                if (heldFragment == text) submitFinal(FloatArray(0))
            }
            return
        }
        val segNo = _view.value.seg
        val lines = (_view.value.lines + Line(text, seg = segNo)).takeLast(KEEP_LINES)
        // 已经固定的小半句译文接着用；后面没翻的（和识别改了的）才翻
        val kept = parts?.takeWhile { it.second != null }.orEmpty()
        val keptTr = kept.fold("") { a, p -> TurnWindow.joinTranslation(a, p.second!!, target) }
        val rest = if (parts == null || kept.isEmpty()) text
        else parts.drop(kept.size).joinToString(if (spoken.code in LiveCaption.CHAR_LANGS) "" else " ") { it.first }
        // 没有可沿用的：先翻出来的草稿留着当这句的临时译文，正式译文出来再换
        val provisional = if (kept.isEmpty()) _view.value.grayTranslation else keptTr
        val lines2 = if (provisional.isNotBlank()) lines.dropLast(1) + lines.last().copy(translation = provisional) else lines
        _view.value = _view.value.copy(lines = lines2, grayStable = "", grayTail = "", grayTranslation = "", grayFaint = 0, status = "", seg = segNo + 1)
        val from = spoken
        val to = target
        val shownAt = System.currentTimeMillis()
        scope.launch {
            val (how, mtMs) = translate(text, rest, if (kept.isEmpty()) "" else keptTr)
            val fastAt = System.currentTimeMillis()
            val fast = _view.value.lines.lastOrNull { it.seg == segNo }?.translation.orEmpty()
            val (pMs, pHow) = polish(segNo, text, from, to)
            // 关了字幕才翻完的这句不记：清除历史和诊断数据后不能再写回来（R92）
            if (closed) return@launch
            if (pHow != "skipped") polishMissed()
            val finalTr = _view.value.lines.lastOrNull { it.seg == segNo }?.translation.orEmpty()
            // 一键上传诊断数据（R71）：每句字幕的原文、译文和各段耗时（毫秒）。字幕的声音只在内存里，不存
            val openAt = times[0]
            com.offlinetranslator.app.diag.DiagJournal.record("caption", mapOf(
                "from" to from.code, "to" to to.code, "auto" to autoLang, "eager" to eager,
                "src" to text, "dst" to finalTr, "fastDst" to fast.takeIf { it != finalTr },
                "segMs" to seg.size * 1000L / CaptionCut.RATE,
                "queueMs" to (startAt - times[1]).takeIf { times[1] > 0 },
                "asrMs" to asrMs, "grayAsrMs" to grayAsrMs,
                "openToDraftMs" to (draftAt - openAt).takeIf { draftAt > 0 && openAt > 0 },
                "endToLineMs" to (shownAt - times[1]).takeIf { times[1] > 0 },
                "endToTrMs" to (fastAt - times[1]).takeIf { times[1] > 0 },
                "openToTrMs" to (fastAt - openAt).takeIf { openAt > 0 },
                "mt" to how, "mtMs" to mtMs, "polish" to pHow, "polishMs" to pMs.takeIf { it >= 0 },
                "kept" to kept.isNotEmpty(), "waiting" to pendingFinals,
            ))
        }
    }

    /** [text] 这句定稿的原文；[rest] 其中还要翻的部分（空 = 全都翻过了）；[head] 已经固定、接着用的译文 */
    /** 返回（结果：same/off/kept/skipped/ok/empty/error，翻译用了多少毫秒），诊断记录用 */
    private suspend fun translate(text: String, rest: String = text, head: String = ""): Pair<String, Long> {
        val spoken = spoken
        // 本来就是我的语言（如中文视频给中文用户）：不翻，直接显示
        val target = target
        // 原文放到译文那行（白色大字）、原文行空着：不会上下两行一样
        if (spoken == target) { update(text) { it.copy(original = "", translation = text, done = true) }; return "same" to 0L }
        if (!translateOn) { update(text) { it.copy(done = true) }; return "off" to 0L }
        if (rest.isBlank() && head.isNotBlank()) { update(text) { it.copy(translation = head, done = true) }; keptAll++; return "kept" to 0L }
        finalTranslating.incrementAndGet()
        var err: Throwable? = null
        val t0 = System.currentTimeMillis()
        val out = try { trLock.withLock {
            // 排队期间后面又定了新句：这句已经过时，跳过，先翻最新的（不然翻得慢时越排越久、新句永远等不到译文）
            val ls = _view.value.lines
            val i = ls.indexOfLast { it.original == text && !it.done }
            // 只跳过已经有草稿译文的；一个字译文都没有的照样翻（不然这句就永远没有译文）
            if (i < 0 || (i < ls.size - 1 && ls[i].translation.isNotBlank())) { skipped++; update(text) { it.copy(done = true) }; return@withLock "" }
            runCatching {
            val tail = controller.translateLive(rest, spoken, target) { part ->
                val cur = TurnWindow.joinTranslation(head, part, target)
                // 先翻的临时译文比刚流出来的开头长：先留着，正式译文追上了再换（不闪）
                update(text) { if (cur.length >= it.translation.length) it.copy(translation = cur) else it }
            }
            if (tail.isBlank()) tail else TurnWindow.joinTranslation(head, tail, target)
        }.onFailure {
                // 字幕关了：不是翻译出错，别往下写（清除历史时会把旧句子写回来）
                if (it is kotlinx.coroutines.CancellationException && closed) throw it
                err = it; Log.w(TAG, "字幕翻译失败", it)
            }.getOrNull() } } finally { finalTranslating.decrementAndGet() }
        if (closed) throw kotlinx.coroutines.CancellationException("字幕已关")
        val ms = System.currentTimeMillis() - t0
        if (out == "" && err == null && _view.value.lines.none { it.original == text && !it.done }) return "skipped" to ms
        lastDiag = "${spoken.code}→${target.code} ${ms} ms，${when { err != null -> "出错 " + err!!.javaClass.simpleName + "：" + err?.message?.take(60); out.isNullOrBlank() -> "空"; else -> "${out.length} 字" }}；跳过过时句 $skipped，沿用半句译文 ${if (head.isNotBlank()) "是" else "否"}（整句全沿用 $keptAll 次）；识别：灰字 $grayAsrMs ms、定稿 $finalAsrMs ms"
        Log.i(TAG, "字幕翻译 $lastDiag")
        // 翻译出错/没出东西：在字幕上直接写出来（以前只有原文、看不出是哪一步坏了，用户 12-22 真机“没有翻译的字幕”）
        val shown = when {
            !out.isNullOrBlank() -> out
            err != null -> tr("（翻译出错：{0}）", err?.message?.take(40) ?: err!!.javaClass.simpleName)
            else -> tr("（没有翻译出来）")
        }
        update(text) { it.copy(translation = if (out.isNullOrBlank() && it.translation.isNotBlank()) it.translation else shown, done = true) }
        return when { err != null -> "error:" + err!!.javaClass.simpleName; out.isNullOrBlank() -> "empty"; else -> "ok" } to ms
    }

    /**
     * 一句说完、快的译文已经在屏幕上之后，再用准一点的模型带着前面几句整句重翻一遍，出来就换掉
     * （用户 12-22：“快速模式先出然后快速修正”）。后面已经有新句子在等就不修这句，先顾新的。
     */
    /** 返回（用了多少毫秒，-1 = 没修；结果：none/skipped/same/changed/empty） */
    private suspend fun polish(seg: Int, text: String, from: Lang, to: Lang, late: Boolean = false): Pair<Long, String> {
        if (from == to || !translateOn || closed) return -1L to "none"
        // C2（12-27）：英→中快的那份是 VoxNexus，混元带前文重翻不比它好（长段测评人工参考 COMET 81.66 对 81.16），处理器时间多约 4 倍，不修
        if (from to to in NO_POLISH) return -1L to "none"
        return trLock.withLock {
            val ls = _view.value.lines
            if (pendingFinals > 0 || (!late && ls.lastOrNull()?.seg != seg)) {
                if (!late) polishSkipped++
                missed = Missed(seg, text, from, to)
                return@withLock -1L to "skipped"
            }
            val hist = ls.takeWhile { it.seg != seg }.takeLast(5)   // 真正带几句由设置“翻译时参考前文”定（翻译那边再截）
                .filter { it.original.isNotBlank() && it.translation.isNotBlank() && !it.translation.startsWith("（") }
                .map { Turn(from, it.original, it.translation) }
            val t0 = System.currentTimeMillis()
            val out = runCatching { controller.translatePolish(text, from, to, hist) }.getOrNull().orEmpty().trim()
            polishMs = System.currentTimeMillis() - t0
            if (out.isBlank() || closed) return@withLock polishMs to "empty"
            val v = _view.value
            val i = v.lines.indexOfLast { it.seg == seg && it.original == text }
            if (i < 0) return@withLock polishMs to "gone"
            val changed = v.lines[i].translation != out
            if (changed) {
                polished++
                _view.value = v.copy(lines = v.lines.toMutableList().also { it[i] = it[i].copy(translation = out, done = true) })
            }
            lastDiag = lastDiag.substringBefore("；修正：") + "；修正：$polishMs ms，改了 $polished 句，来不及修 $polishSkipped 句（后来补上 $polishLate 句），识别跟不上放下 $droppedFinals 段，无内容声音滤掉 $noiseDropped 段，出错跳过 $segErrors 段"
            polishMs to (if (changed) "changed" else "same")
        }
    }
    /** 来不及修的那句（只记最近一句） */
    private class Missed(val seg: Int, val text: String, val from: Lang, val to: Lang)
    @Volatile private var missed: Missed? = null

    /** 刚才为了让路没修的那句，现在没有新句子在等、它还在屏幕上，就补修（D-003N）；又来新句子就再让路 */
    private suspend fun polishMissed() {
        val m = missed ?: return
        missed = null
        val ls = _view.value.lines
        val i = ls.indexOfLast { it.seg == m.seg && it.original == m.text }
        if (i < 0 || i < ls.size - 2 || pendingFinals > 0) return
        if (polish(m.seg, m.text, m.from, m.to, late = true).second == "changed") polishLate++
    }
    @Volatile private var polishLate = 0
    @Volatile private var droppedFinals = 0
    @Volatile private var segErrors = 0
    @Volatile private var noiseDropped = 0
    @Volatile private var polishMs = 0L
    @Volatile private var polished = 0
    @Volatile private var polishSkipped = 0

    private fun update(original: String, f: (Line) -> Line) {
        val v = _view.value
        val i = v.lines.indexOfLast { it.original == original && !it.done }
        if (i < 0) return
        val ls = v.lines.toMutableList()
        ls[i] = f(ls[i])
        _view.value = v.copy(lines = ls)
    }

    fun close() {
        if (!closed) com.offlinetranslator.app.diag.DiagJournal.record("caption_end", mapOf(
            "from" to spoken.code, "to" to target.code, "droppedFinals" to droppedFinals, "noiseDropped" to noiseDropped,
            "segErrors" to segErrors, "skipped" to skipped, "keptAll" to keptAll, "polished" to polished, "polishSkipped" to polishSkipped, "polishLate" to polishLate,
        ))
        closed = true
        synchronized(lineLock) { line?.release(); line = null }
        finals.close()
        scope.cancel()
    }

    companion object {
        /** 不再用混元重翻修正的方向（C2，12-27 量过不值） */
        val NO_POLISH = setOf(Lang.EN to Lang.ZH)
        /** 最近一句字幕翻译的情况（方向、耗时、出错原因），放进“复制诊断信息” */
        @Volatile var lastDiag: String = ""

        private const val TAG = "CaptionEngine"
        private const val WINDOW = 512
        private const val KEEP_LINES = 6
        /** 等着识别的定稿最多留几段（含正在轮到的这段）；再多就放下最旧的 */
        private const val MAX_WAITING_FINALS = 2
        private const val FRAGMENT_WAIT_MS = 1500L
    }
}
