package com.offlinetranslator.app.media

import com.offlinetranslator.app.i18n.tr

import android.util.Log
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.offlinetranslator.app.core.CaptionCut
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.LiveCaption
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
 * - 灰字用 [LiveCaption.GrayAgreement]：连续两次一致的部分正常显示，新尾巴淡色（不跳，又不多等一拍）。
 * - 识别只有一个“工人”：上一次没识别完，这一拍灰字就跳过；定稿排队，不会丢。
 * - 翻译走 [ConversationController.translateDetached]：按“文档”规则，不进亲密语境（R52★，普通视频不外溢），
 *   也不进对话记录。
 * - 声音只在内存里：没定稿的这段最长约 6 秒 + 0.5 秒前置，定稿完就丢（不落盘，用户 12-21）。
 *
 * 线程：[feed] 在内录线程调用；识别、翻译在后台协程；结果通过 [view] 给悬浮窗。
 */
class CaptionEngine(
    private val controller: ConversationController,
    vadModelPath: String,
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
    }

    /** 字幕开着时换语言（悬浮窗/设置里选）：null = 自动（从 [auto] 这种开始猜） */
    fun setSource(fixed: Lang?, auto: Lang) {
        autoLang = fixed == null
        val l = fixed ?: auto
        if (l != spoken) switchLang(l)
    }
    private val agreeLock = Any()
    data class Line(val original: String, val translation: String = "", val done: Boolean = false)

    /** 悬浮窗显示的内容 */
    data class View(
        /** 已定稿的最近几句（新的在后） */
        val lines: List<Line> = emptyList(),
        /** 正在说的这段：两次一致的部分 */
        val grayStable: String = "",
        /** 正在说的这段：新尾巴（淡色） */
        val grayTail: String = "",
        /** 正在说的这段：一致部分先翻出来的译文（定稿后换成正式译文） */
        val grayTranslation: String = "",
        val status: String = "",
    )

    private val _view = MutableStateFlow(View(status = tr("正在听…")))
    val view: StateFlow<View> = _view

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val vad = Vad(
        assetManager = null,
        config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = vadModelPath, threshold = 0.5f, minSilenceDuration = 0.5f,
                minSpeechDuration = 0.25f, windowSize = WINDOW, maxSpeechDuration = 25f,
            ),
            sampleRate = CaptionCut.RATE, numThreads = 1,
        ),
    )
    private val vadBuf = FloatArray(WINDOW)
    private var vadFill = 0

    /** 说话开始前的 0.5 秒（说话检测要 0.25 秒才确认开始，开头的字在这里） */
    private val pre = FloatArray(CaptionCut.RATE / 2)
    private var prePos = 0
    private var preFull = false

    /** 没定稿的这段 */
    private var open = FloatArray(CaptionCut.RATE * 8)
    private var openN = 0
    private var speaking = false
    private var sinceTick = 0

    private val busy = AtomicBoolean(false)
    /** 先翻灰字的那次翻译在跑（同一时间只跑一个；有定稿等着翻就不先翻） */
    private val speculating = AtomicBoolean(false)
    @Volatile private var pendingFinals = 0
    private val finalTranslating = java.util.concurrent.atomic.AtomicInteger(0)
    /** 定稿译文一次只翻一句（排队时只翻最新的） */
    private val trLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var skipped = 0
    private val finals = Channel<FloatArray>(Channel.UNLIMITED)
    private var agree = LiveCaption.GrayAgreement(spoken.code)
    @Volatile private var closed = false

    init {
        scope.launch { for (seg in finals) finalize(seg) }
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

    private fun onWindow(w: FloatArray) {
        vad.acceptWaveform(w.copyOf())
        while (!vad.empty()) vad.pop() // 只用“有没有在说话”，段落自己切
        val detected = vad.isSpeechDetected()
        if (detected && !speaking) {
            // 说话开始：把前置 0.5 秒放进这段开头
            openN = 0
            val n = if (preFull) pre.size else prePos
            val start = if (preFull) prePos else 0
            for (k in 0 until n) append(pre[(start + k) % pre.size])
            sinceTick = 0
        }
        if (detected || speaking) for (x in w) append(x)
        for (x in w) { pre[prePos] = x; prePos = (prePos + 1) % pre.size; if (prePos == 0) preFull = true }
        if (speaking && !detected) {
            // 停顿满 0.5 秒：定稿
            if (openN > CaptionCut.MIN_FINAL_MS * CaptionCut.RATE / 1000) submitFinal(open.copyOf(openN))
            openN = 0
        }
        speaking = detected
        if (!speaking) return
        // 一直不停：满 6 秒在最安静处切
        val cut = CaptionCut.forcedCut(open, openN)
        if (cut > 0) {
            submitFinal(open.copyOf(cut))
            System.arraycopy(open, cut, open, 0, openN - cut)
            openN -= cut
        }
        sinceTick += WINDOW
        if (sinceTick >= CaptionCut.TICK_MS * CaptionCut.RATE / 1000) {
            sinceTick = 0
            if (openN >= CaptionCut.MIN_GRAY_MS * CaptionCut.RATE / 1000 && busy.compareAndSet(false, true)) {
                val clip = open.copyOf(openN)
                scope.launch {
                    try {
                        val lang = spoken
                        val text = LiveCaption.dropFillers(runCatching { controller.recognizeClip(lang, clip).second }.getOrDefault(""), lang.code)
                        if (!closed) {
                            val (s0, t) = synchronized(agreeLock) { agree.feed(text) }
                            val s = withHeld(s0)
                            _view.value = _view.value.copy(grayStable = s, grayTail = t, status = "")
                            maybeSpeculate(s)
                        }
                    } finally {
                        busy.set(false)
                    }
                }
            }
        }
    }

    private fun append(x: Float) {
        if (openN == open.size) open = open.copyOf(open.size * 2)
        open[openN++] = x
    }

    private fun submitFinal(seg: FloatArray) {
        pendingFinals++
        finals.trySend(seg)
    }

    /**
     * 灰字里两次一致的部分够长（中日泰老 ≥8 字、其他 ≥4 词）就先翻出来显示（V2：定稿要等停顿或 6 秒，
     * 先翻一致部分让译文早出来；提前切段试过会多错 2–4 点，见 roadmap）。
     */
    private fun maybeSpeculate(stable: String) {
        val spoken = spoken
        val target = target
        if (!translateOn || spoken == target || pendingFinals > 0 || finalTranslating.get() > 0) return
        val units = LiveCaption.tokens(stable, spoken.code).count { LiveCaption.key(it).isNotEmpty() }
        if (units < (if (spoken.code in LiveCaption.CHAR_LANGS) 8 else 4)) return
        // 比上次先翻的多出至少 4 个字/2 个词才再翻（不然每 0.5 秒都占着翻译）
        val lastUnits = LiveCaption.tokens(lastSpeculated, spoken.code).count { LiveCaption.key(it).isNotEmpty() }
        if (units - lastUnits < (if (spoken.code in LiveCaption.CHAR_LANGS) 4 else 2)) return
        if (!speculating.compareAndSet(false, true)) return
        lastSpeculated = stable
        scope.launch {
            try {
                val out = runCatching { controller.translateDetached(stable, spoken, target) { } }.getOrNull()
                val v = _view.value
                // 还是同一段（灰字开头没变）才显示
                if (!out.isNullOrBlank() && v.grayStable.startsWith(stable)) _view.value = v.copy(grayTranslation = out)
            } finally {
                speculating.set(false)
            }
        }
    }

    @Volatile private var lastSpeculated = ""

    /** 判出来换了语言：灰字一致和碎句都按新语言从头来 */
    private fun switchLang(lang: Lang) {
        Log.i(TAG, "字幕语言 ${spoken.code} → ${lang.code}")
        spoken = lang
        synchronized(agreeLock) { agree = LiveCaption.GrayAgreement(lang.code) }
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

    private suspend fun finalize(seg: FloatArray) {
        // 定稿要等灰字那次识别做完（识别器同一时间只做一件事）
        // 空段 = 碎句等不到下一句，直接把它上屏
        val raw = if (seg.isEmpty()) "" else {
            while (!busy.compareAndSet(false, true)) kotlinx.coroutines.delay(20)
            try {
                // 自动判断语言：传 null = 在我的语言和对方语言之间判（ConversationController.recognizeClip）
                val (lang, heard) = runCatching { controller.recognizeClip(if (autoLang) null else spoken, seg, accurateFinal) }
                    .getOrDefault(spoken to "")
                if (lang != spoken && heard.isNotBlank()) switchLang(lang)
                LiveCaption.dropFillers(heard.trim(), lang.code)
            } finally {
                busy.set(false)
            }
        }
        synchronized(agreeLock) { agree.reset() }
        pendingFinals = maxOf(0, pendingFinals - 1)
        lastSpeculated = ""
        if (closed) return
        val text = withHeld(raw)
        heldFragment = ""
        if (text.isEmpty()) {
            _view.value = _view.value.copy(grayStable = "", grayTail = "", grayTranslation = "")
            return
        }
        // 太碎的一句（“好的”“Okay.”）先不单独成行，留在灰字里并到下一句；1.5 秒内没下一句就照常上
        if (raw.isNotEmpty() && LiveCaption.isFragment(text, spoken.code)) {
            heldFragment = text
            _view.value = _view.value.copy(grayStable = text, grayTail = "", grayTranslation = "")
            scope.launch {
                kotlinx.coroutines.delay(FRAGMENT_WAIT_MS)
                // 正在说下一句就等它定稿时一起上；最多再等 8 秒
                repeat(16) {
                    if (heldFragment != text) return@launch
                    if (pendingFinals == 0 && openN == 0) { submitFinal(FloatArray(0)); return@launch }
                    kotlinx.coroutines.delay(500)
                }
                if (heldFragment == text) submitFinal(FloatArray(0))
            }
            return
        }
        val lines = (_view.value.lines + Line(text)).takeLast(KEEP_LINES)
        // 先翻出来的灰字译文留着当这句的临时译文，正式译文出来再换
        val provisional = _view.value.grayTranslation
        val lines2 = if (provisional.isNotBlank()) lines.dropLast(1) + lines.last().copy(translation = provisional) else lines
        _view.value = _view.value.copy(lines = lines2, grayStable = "", grayTail = "", grayTranslation = "", status = "")
        scope.launch { translate(text) }
    }

    private suspend fun translate(text: String) {
        val spoken = spoken
        // 本来就是我的语言（如中文视频给中文用户）：不翻，直接显示
        val target = target
        // 原文放到译文那行（白色大字）、原文行空着：不会上下两行一样
        if (spoken == target) { update(text) { it.copy(original = "", translation = text, done = true) }; return }
        if (!translateOn) { update(text) { it.copy(done = true) }; return }
        finalTranslating.incrementAndGet()
        var err: Throwable? = null
        val t0 = System.currentTimeMillis()
        val out = try { trLock.withLock {
            // 排队期间后面又定了新句：这句已经过时，跳过，先翻最新的（不然翻得慢时越排越久、新句永远等不到译文）
            val ls = _view.value.lines
            val i = ls.indexOfLast { it.original == text && !it.done }
            if (i < 0 || i < ls.size - 1) { skipped++; update(text) { it.copy(done = true) }; return@withLock "" }
            runCatching {
            controller.translateDetached(text, spoken, target) { part ->
                // 先翻的临时译文比刚流出来的开头长：先留着，正式译文追上了再换（不闪）
                update(text) { if (part.length >= it.translation.length) it.copy(translation = part) else it }
            }
        }.onFailure { err = it; Log.w(TAG, "字幕翻译失败", it) }.getOrNull() } } finally { finalTranslating.decrementAndGet() }
        if (out == "" && err == null && _view.value.lines.none { it.original == text && !it.done }) return
        val ms = System.currentTimeMillis() - t0
        lastDiag = "${spoken.code}→${target.code} ${ms} ms，${when { err != null -> "出错 " + err!!.javaClass.simpleName + "：" + err?.message?.take(60); out.isNullOrBlank() -> "空"; else -> "${out.length} 字" }}；跳过过时句 $skipped"
        Log.i(TAG, "字幕翻译 $lastDiag")
        // 翻译出错/没出东西：在字幕上直接写出来（以前只有原文、看不出是哪一步坏了，用户 12-22 真机“没有翻译的字幕”）
        val shown = when {
            !out.isNullOrBlank() -> out
            err != null -> tr("（翻译出错：{0}）", err?.message?.take(40) ?: err!!.javaClass.simpleName)
            else -> tr("（没有翻译出来）")
        }
        update(text) { it.copy(translation = if (out.isNullOrBlank() && it.translation.isNotBlank()) it.translation else shown, done = true) }
    }

    private fun update(original: String, f: (Line) -> Line) {
        val v = _view.value
        val i = v.lines.indexOfLast { it.original == original && !it.done }
        if (i < 0) return
        val ls = v.lines.toMutableList()
        ls[i] = f(ls[i])
        _view.value = v.copy(lines = ls)
    }

    fun close() {
        closed = true
        finals.close()
        scope.cancel()
        runCatching { vad.release() }
    }

    companion object {
        /** 最近一句字幕翻译的情况（方向、耗时、出错原因），放进“复制诊断信息” */
        @Volatile var lastDiag: String = ""

        private const val TAG = "CaptionEngine"
        private const val WINDOW = 512
        private const val KEEP_LINES = 3
        private const val FRAGMENT_WAIT_MS = 1500L
    }
}
