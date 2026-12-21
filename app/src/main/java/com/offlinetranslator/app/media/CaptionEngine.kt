package com.offlinetranslator.app.media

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
    /** 视频里说的语言（默认对方语言） */
    private val spoken: Lang,
    /** 翻成什么（默认自己的语言） */
    private val target: Lang,
) {
    data class Line(val original: String, val translation: String = "", val done: Boolean = false)

    /** 悬浮窗显示的内容 */
    data class View(
        /** 已定稿的最近几句（新的在后） */
        val lines: List<Line> = emptyList(),
        /** 正在说的这段：两次一致的部分 */
        val grayStable: String = "",
        /** 正在说的这段：新尾巴（淡色） */
        val grayTail: String = "",
        val status: String = "",
    )

    private val _view = MutableStateFlow(View(status = "正在听…"))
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
    private val finals = Channel<FloatArray>(Channel.UNLIMITED)
    private val agree = LiveCaption.GrayAgreement(spoken.code)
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
                        val text = runCatching { controller.recognizeClip(spoken, clip).second }.getOrDefault("")
                        if (!closed) {
                            val (s, t) = synchronized(agree) { agree.feed(text) }
                            _view.value = _view.value.copy(grayStable = s, grayTail = t, status = "")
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
        finals.trySend(seg)
    }

    private suspend fun finalize(seg: FloatArray) {
        // 定稿要等灰字那次识别做完（识别器同一时间只做一件事）
        while (!busy.compareAndSet(false, true)) kotlinx.coroutines.delay(20)
        val text = try {
            runCatching { controller.recognizeClip(spoken, seg).second }.getOrDefault("").trim()
        } finally {
            busy.set(false)
        }
        synchronized(agree) { agree.reset() }
        if (closed) return
        if (text.isEmpty()) {
            _view.value = _view.value.copy(grayStable = "", grayTail = "")
            return
        }
        val lines = (_view.value.lines + Line(text)).takeLast(KEEP_LINES)
        _view.value = _view.value.copy(lines = lines, grayStable = "", grayTail = "", status = "")
        scope.launch { translate(text) }
    }

    private suspend fun translate(text: String) {
        if (spoken == target) { update(text) { it.copy(translation = text, done = true) }; return }
        val out = runCatching {
            controller.translateDetached(text, spoken, target) { part -> update(text) { it.copy(translation = part) } }
        }.onFailure { Log.w(TAG, "字幕翻译失败", it) }.getOrNull()
        update(text) { it.copy(translation = out ?: it.translation, done = true) }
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
        private const val TAG = "CaptionEngine"
        private const val WINDOW = 512
        private const val KEEP_LINES = 3
    }
}
