package com.offlinetranslator.app.refine

import android.content.Context
import android.net.Uri
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.file.AudioFileDecoder
import com.offlinetranslator.app.file.FileSegmenter
import com.offlinetranslator.app.history.Session
import com.offlinetranslator.app.i18n.tr
import com.offlinetranslator.app.mt.Turn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * 对话后生成精确记录（R110，D-001R；用户 12-27：“用户在使用完之后可能有时间或者想看更准确的详细对话记录”，
 * 同意“用户手动点，也可以从录音记录里点”）。
 *
 * 一次只整理一段对话，在 App 自己的后台作用域里跑：离开对话记录页照样继续（App 被系统关掉才会停）。
 * 1. 读出这段对话的录音（[ConvAudio]，按时间对上），每个文件解码成 16 kHz、太小声的先放大（[RefinePlan.gainFor]）；
 * 2. 用说话检测切句（和文件翻译同一套，停顿 0.6 秒、一句最长 12 秒），被换文件切断的那句接到下一个文件一起切；
 * 3. 每句：算声纹（区分说话人模型下了才算）、用准确优先的识别（高质量档模型；两种语言自动判断，判断不了按对话记录时间对上）；
 * 4. 看完全部再分人（[RefineCluster]），按语言兜底（[RefinePlan.speakers]），起名“我/对方/说话人 N”；
 * 5. 同一个人连着说的并成一行，带前两行当上文重新翻译（准确优先、联网增强开着时联网优先；亲密语境跟随开关）。
 * 对话正在收音时先暂停（不和对话抢识别、翻译），停了再接着做。
 */
object RefineJobs {
    data class Progress(val sessionId: String, val phase: String, val fraction: Float, val error: String? = null, val done: Boolean = false)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow<Progress?>(null)
    /** 正在整理（或刚整理完/出错）的那一段；null = 没有 */
    val state: StateFlow<Progress?> = _state
    @Volatile private var job: Job? = null

    fun running(): Boolean = job?.isActive == true

    fun cancel() { job?.cancel() }

    /** 出错/完成的提示看过了 */
    fun dismiss(sessionId: String) { if (!running() && _state.value?.sessionId == sessionId) _state.value = null }

    fun span(s: Session) = RecordPlan.Span(s.id, s.startedAt, s.lastActiveAt)

    fun start(context: Context, controller: ConversationController, session: Session) {
        if (running()) return
        val ctx = context.applicationContext
        _state.value = Progress(session.id, tr("准备中…"), 0f)
        job = scope.launch {
            val t0 = System.currentTimeMillis()
            // 切到后台、锁屏照样整理（前台服务 + 唤醒锁；再审查 cb24401 第 9 条）
            val watch = launch { _state.collect { RefineService.refresh(ctx) } }
            RefineService.start(ctx)
            try {
                val rec = run(ctx, controller, session)
                RefineStore.get(ctx).save(rec.copy(tookMs = System.currentTimeMillis() - t0))
                _state.value = Progress(session.id, tr("已生成"), 1f, done = true)
            } catch (e: CancellationException) {
                _state.value = null
            } catch (e: OutOfMemoryError) {
                _state.value = Progress(session.id, "", 0f, error = tr("录音太长，手机内存不够"))
            } catch (e: Throwable) {
                _state.value = Progress(session.id, "", 0f,
                    error = e.message?.takeIf { com.offlinetranslator.app.i18n.L10n.looksFriendly(it) } ?: tr("整理失败，请再试一次"))
            } finally {
                watch.cancel()
                RefineService.stop(ctx)
            }
        }
    }

    private fun report(id: String, phase: String, f: Float) { _state.value = Progress(id, phase, f.coerceIn(0f, 1f)) }

    /** 对话正在收音、或实时字幕/翻译录音正在识别时等一等（共用同一个识别器，不抢；再审查 cb24401 第 9 条） */
    private suspend fun waitIdle(controller: ConversationController, id: String, phase: String, f: Float) {
        while (true) {
            when {
                controller.micActive() -> report(id, tr("正在对话，先暂停，停下后自动继续"), f)
                controller.clipBusy() -> report(id, tr("实时字幕或翻译录音正在用，先暂停，用完自动继续"), f)
                else -> break
            }
            delay(1000)
        }
        report(id, phase, f)
    }

    private class Heard(val start: Long, val end: Long, val lang: Lang, val text: String, val emb: FloatArray?)

    private suspend fun run(ctx: Context, controller: ConversationController, s: Session): RefinedRecord {
        val id = s.id
        val vad = controller.vadModelPath() ?: throw java.io.IOException(tr("请先到“模型管理”下载说话检测模型"))
        if (!controller.canTranslateOffline() && !controller.settings.onlineEnabled) {
            throw java.io.IOException(tr("还没下载离线翻译模型，请先打开 App 到“模型管理”下载"))
        }
        ConvAudio.sync()
        val span = span(s)
        val chunks = RecordPlan.forSession(ConvAudio.chunks(), span)
        if (chunks.isEmpty()) throw java.io.IOException(tr("这段对话没有录音"))
        val audioMs = chunks.sumOf { it.durMs }
        val a = s.langA; val b = s.langB
        val auto = controller.canAutoDetect(a, b)
        val voice = controller.hasSpeakerModel()
        val heard = ArrayList<Heard>()
        var doneMs = 0L
        // 识别占前 70%，翻译占后 30%
        fun hearFraction(ms: Long) = 0.7f * ms / audioMs.coerceAtLeast(1)

        var carry = FloatArray(0)
        chunks.forEachIndexed { ci, c ->
            coroutineContext.ensureActive()
            val f = ConvAudio.file(c) ?: return@forEachIndexed
            if (!f.isFile) return@forEachIndexed
            val hasNext = chunks.getOrNull(ci + 1)?.let { it.micWall == c.micWall } == true
            val decoded = withContext(Dispatchers.IO) { if (ConvAudio.isPcm(c)) ConvAudio.readPcm(f) else AudioFileDecoder.decode(ctx, Uri.fromFile(f)).samples }
            val buf = if (carry.isEmpty()) decoded else carry + decoded
            val bufStart = c.start - carry.size * 1000L / AudioFileDecoder.TARGET_RATE
            carry = FloatArray(0)
            RefinePlan.applyGain(buf, RefinePlan.gainFor(buf))
            var pieces = withContext(Dispatchers.Default) { FileSegmenter.segment(vad, buf) }
            val last = pieces.lastOrNull()
            RefinePlan.carryFrom(last?.start, last?.end, buf.size / AudioFileDecoder.TARGET_RATE.toDouble(), hasNext)?.let { from ->
                carry = buf.copyOfRange((from * AudioFileDecoder.TARGET_RATE).toInt().coerceIn(0, buf.size), buf.size)
                pieces = pieces.dropLast(1)
            }
            for (p in pieces) {
                coroutineContext.ensureActive()
                val st = bufStart + (p.start * 1000).toLong()
                val en = bufStart + (p.end * 1000).toLong()
                val phase = tr("识别、分人：{0} / {1}", RefinePlan.clock((doneMs + (st - c.start)).coerceAtLeast(0)), RefinePlan.clock(audioMs))
                waitIdle(controller, id, phase, hearFraction(doneMs))
                report(id, phase, hearFraction(doneMs + (st - c.start).coerceIn(0, c.durMs)))
                if (en < span.from || st > span.to) continue
                val hint = if (auto) null else (RefinePlan.langHint(s, st, en) ?: b)
                val (lang, text) = withContext(Dispatchers.Default) { controller.recognizeClip(hint, p.samples, accurate = true, pair = a to b, refine = true) }
                if (text.isBlank()) continue
                val emb = if (voice) withContext(Dispatchers.Default) { controller.speakerEmbedding(p.samples) } else null
                heard += Heard(st, en, if (lang == a || lang == b) lang else (hint ?: b), text, emb)
            }
            doneMs += c.durMs
        }
        if (heard.isEmpty()) throw java.io.IOException(tr("录音里没有听到说话声"))

        report(id, tr("区分说话人…"), 0.7f)
        val durs = heard.map { (it.end - it.start) / 1000.0 }
        val langs = heard.map { it.lang }
        val byVoice = voice && heard.any { it.emb != null }
        val clusters = if (byVoice) RefineCluster.cluster(heard.map { it.emb }, durs) else null
        val labels = RefinePlan.speakers(clusters, langs, durs)
        val my = RefinePlan.myLang(s, controller.settings.myLang)
        val speakers = RefinePlan.name(labels, langs, durs, my)
        val merged = RefinePlan.merge(heard.mapIndexed { i, h -> RefinePlan.Piece(h.start, h.end, h.lang, h.text, labels[i]) })

        val lines = ArrayList<RefinedLine>()
        merged.forEachIndexed { i, p ->
            coroutineContext.ensureActive()
            val phase = tr("翻译第 {0}/{1} 段", i + 1, merged.size)
            val f = 0.7f + 0.3f * i / merged.size
            waitIdle(controller, id, phase, f)
            report(id, phase, f)
            val to = RefinePlan.target(p.lang, a, b)
            val history = lines.filter { !it.failed && it.source.isNotBlank() }.takeLast(com.offlinetranslator.app.file.FilePlan.CONTEXT_LINES)
                .map { Turn(it.lang, it.source, it.translation) }
            val out = try {
                controller.translateRefine(p.text, p.lang, to, history)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                ""
            }
            lines += RefinedLine(p.start, p.end, p.speaker, p.lang, p.text, out.trim(), failed = out.isBlank())
        }
        return RefinedRecord(id, System.currentTimeMillis(), audioMs, 0L, a, b, byVoice, speakers, lines)
    }
}
