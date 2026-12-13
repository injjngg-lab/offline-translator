package com.offlinetranslator.app.mt

import android.content.Context
import com.offlinetranslator.app.core.DeviceProfile
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.core.Settings
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelManager
import com.offlinetranslator.app.model.ModelPack
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 上下文：最近几轮对话，给大模型参考 */
data class Turn(val from: Lang, val source: String, val translation: String)

/**
 * 翻译接口。translateStreaming 的 onPartial 收到的是“到目前为止的译文”（不断变长，不是增量），
 * 可直接显示，也可交给 SentenceChunker 切句边译边读；回调可能在任意后台线程上执行。
 */
interface Translator {
    /** 一次性翻译，返回完整译文 */
    suspend fun translate(text: String, from: Lang, to: Lang): String

    /** 流式翻译；默认实现退化为一次性翻译后回调一次 */
    suspend fun translateStreaming(text: String, from: Lang, to: Lang, onPartial: (String) -> Unit): String {
        val result = translate(text, from, to)
        if (result.isNotEmpty()) onPartial(result)
        return result
    }
}

/**
 * 离线翻译：腾讯混元 Hy-MT3（与 Hy-MT2 同架构、同提示词），提示词按官方推荐写法。
 * 按当前档位加载：标准档 1.8B；高质量档 7B——加载前检查可用内存，内存不足、模型未下载或加载失败时
 * 退回 1.8B（若已下载），并通过 [onNotice] 给出可读提示。context 为 null 时（如部分测试）不做内存检查。
 */
class OfflineTranslator(
    private val models: ModelManager,
    private val settings: Settings,
    private val context: Context? = null,
    private val onNotice: (String) -> Unit = {},
) : Translator {
    private var handle = 0L
    private var loadedPath: String? = null
    @Volatile private var cancelRequested = false
    /** 已因内存不足/加载失败而放弃的 7B 文件路径：在 [reset] 或切回标准档之前不再反复尝试，避免每句都重新检查、重复提示 */
    private var rejectedHighPath: String? = null
    /** 上一次给出的退回提示，同样的提示不重复弹 */
    private var lastNotice: String? = null

    private fun ggufOf(pack: ModelPack): File? =
        if (models.isInstalled(pack)) models.findFile(pack) { it.name.endsWith(".gguf") } else null

    private fun notifyOnce(msg: String) {
        if (msg == lastNotice) return
        lastNotice = msg
        onNotice(msg)
    }

    /**
     * 7B 加载所需的内存估计：模型文件大小（llama.cpp 用 mmap 映射权重，基本都会读进内存）
     * 加上上下文缓存和计算缓冲约 512MB。返回 null 表示内存够用（或无法判断），否则返回提示语。
     */
    private fun memoryShortage(modelBytes: Long): String? {
        val ctx = context ?: return null
        val avail = DeviceProfile.availMemBytes(ctx)
        if (avail < 0) return null
        val need = modelBytes + HIGH_TIER_EXTRA_BYTES
        return if (avail >= need) null
        else "手机当前可用内存约 ${DeviceProfile.formatGb(avail)}GB，高质量翻译模型需要约 ${DeviceProfile.formatGb(need)}GB"
    }

    @Synchronized
    fun ensureLoaded() {
        val stdPack = ModelCatalog.mtPackFor(QualityTier.STANDARD, settings.mtModelUrlFor(QualityTier.STANDARD))
        if (settings.qualityTier == QualityTier.HIGH) {
            val highPack = ModelCatalog.mtPackFor(QualityTier.HIGH, settings.mtModelUrlFor(QualityTier.HIGH))
            val high = ggufOf(highPack)
            val std = ggufOf(stdPack)
            if (high != null && high.path != rejectedHighPath) {
                if (handle != 0L && loadedPath == high.path) return
                // 先放掉已加载的 1.8B，否则它占的内存会让检查误判为“不够”
                release()
                val shortage = memoryShortage(high.length())
                if (shortage == null) {
                    if (load(high)) { lastNotice = null; return }
                    rejectedHighPath = high.path
                    if (std == null) throw IOException("高质量翻译模型加载失败（文件损坏或手机内存不足），请关闭其他应用后重试，或在设置里改用标准档")
                    notifyOnce("高质量翻译模型加载失败（文件损坏或手机内存不足），已改用标准翻译模型（1.8B）")
                } else {
                    rejectedHighPath = high.path
                    if (std == null) throw IOException("$shortage。请关闭其他应用后重试，或在设置里改用标准档并下载标准翻译模型")
                    notifyOnce("$shortage，已改用标准翻译模型（1.8B）。可关闭其他应用后重启 App 再试，或在设置里改用标准档")
                }
            } else if (high == null) {
                if (std == null) throw IOException("缺少高质量离线翻译模型，请到“模型管理”下载或导入")
                notifyOnce("高质量翻译模型（7B）尚未下载，暂用标准翻译模型（1.8B）")
            }
            // 走到这里：退回 1.8B
            loadOrThrow(std ?: throw IOException("缺少标准离线翻译模型，请到“模型管理”下载或导入"))
            return
        }
        // 标准档：清掉 7B 放弃记录，以后切回高质量档时重新尝试
        rejectedHighPath = null
        lastNotice = null
        if (!models.isInstalled(stdPack)) throw IOException("缺少离线翻译模型，请到“模型管理”下载或导入")
        val file = ggufOf(stdPack) ?: throw IOException("离线翻译模型文件不完整")
        loadOrThrow(file)
    }

    /** 加载指定文件（已加载则直接返回）；失败返回 false，此时不持有任何模型 */
    private fun load(file: File): Boolean {
        if (handle != 0L && loadedPath == file.path) return true
        release()
        LlamaBridge.ensureInit()
        // 线程数、上下文长度两档相同
        handle = LlamaBridge.nativeLoad(file.path, settings.threads, 1024)
        if (handle == 0L) return false
        loadedPath = file.path
        return true
    }

    private fun loadOrThrow(file: File) {
        if (!load(file)) throw IOException("离线翻译模型加载失败（文件损坏或手机内存不足）")
    }

    /**
     * 这句话怎么翻：是否处在成人语境，以及要分别翻译的片段。
     * 成人语境下先整理、分句（[SpeechSegmenter]），每段单独翻译再接起来；普通对话整句直接翻，和以前完全一样。
     * 不管哪种，特别长的话（手动结束录音一口气说很久）再切成模型装得下的几块，免得后半截被截断。
     * 成人语境只按整句登记一次（分出来的各段不再各记一次，免得把“最近几句”的窗口挤掉）。
     */
    private fun plan(text: String, from: Lang): Pair<Boolean, List<String>> {
        val adult = AdultContext.observe(text, from)
        val base = if (adult) SpeechSegmenter.segments(text, from.code).ifEmpty { listOf(text) } else listOf(text)
        return adult to base.flatMap { SpeechSegmenter.chunks(it, from.code) }
    }

    suspend fun translate(text: String, from: Lang, to: Lang, onPartial: (String) -> Unit): String =
        withContext(Dispatchers.Default) {
            ensureLoaded()
            val (adult, pieces) = plan(text, from)
            // 分成几段翻的，每段译文要收尾（句首大写、补句末标点）才能接成一整段
            val tidyOut = adult || pieces.size > 1
            val sep = SpeechSegmenter.joiner(to.code)
            val done = StringBuilder()
            for (piece in pieces) {
                val head = if (done.isEmpty()) "" else done.toString() + sep
                val maxTokens = (piece.length * 3).coerceIn(64, 400)
                val raw = LlamaBridge.nativeGenerate(handle, buildPrompt(piece, from, to, adult), maxTokens) {
                    val cur = it.trim()
                    if (cur.isNotEmpty()) onPartial(head + if (tidyOut) SpeechSegmenter.capitalize(cur, to.code) else cur)
                }.trim()
                ensureActive()
                val out = if (tidyOut) SpeechSegmenter.polish(raw, piece, from.code, to.code, sole = pieces.size == 1) else raw
                if (out.isNotEmpty()) {
                    if (done.isNotEmpty()) done.append(sep)
                    done.append(out)
                }
            }
            done.toString()
        }

    override suspend fun translate(text: String, from: Lang, to: Lang): String = translate(text, from, to) {}

    /**
     * 真正的逐 token 流式翻译：每出一个完整字符就回调一次当前译文。
     * 协程被取消或调用 [cancel] 后，C++ 在下一个 token 处停止，本函数抛出 CancellationException（协程取消时）
     * 或返回已生成的部分（调用 cancel 时）。
     * 成人语境下分句翻译：回调里的译文 = 已翻完的各段 + 正在翻的这一段，只会变长（边译边读照常工作）。
     */
    override suspend fun translateStreaming(text: String, from: Lang, to: Lang, onPartial: (String) -> Unit): String =
        withContext(Dispatchers.Default) {
            ensureLoaded()
            cancelRequested = false
            val job = coroutineContext[Job]
            val (adult, pieces) = plan(text, from)
            // 分成几段翻的，每段译文要收尾（句首大写、补句末标点）才能接成一整段
            val tidyOut = adult || pieces.size > 1
            val sep = SpeechSegmenter.joiner(to.code)
            val done = StringBuilder()
            var lastSent = ""
            for (piece in pieces) {
                val head = if (done.isEmpty()) "" else done.toString() + sep
                val decoder = Utf8StreamDecoder()
                val maxTokens = (piece.length * 3).coerceIn(64, 400)
                val raw = LlamaBridge.nativeGenerateStream(handle, buildPrompt(piece, from, to, adult), maxTokens) { bytes ->
                    if (decoder.feed(bytes).isNotEmpty()) {
                        // 只去掉开头的空白：末尾的空格是英文/泰语断句的依据，留给 SentenceChunker
                        val part = decoder.text.trimStart()
                        if (part.isNotEmpty()) {
                            val cur = head + if (tidyOut) SpeechSegmenter.capitalize(part, to.code) else part
                            if (cur != lastSent) {
                                lastSent = cur
                                onPartial(cur)
                            }
                        }
                    }
                    job?.isActive != false && !cancelRequested
                }.trim()
                ensureActive()
                val out = if (tidyOut) SpeechSegmenter.polish(raw, piece, from.code, to.code, sole = pieces.size == 1) else raw
                if (out.isNotEmpty()) {
                    if (done.isNotEmpty()) done.append(sep)
                    done.append(out)
                }
                if (cancelRequested) break
                if (pieces.size > 1 && done.isNotEmpty() && done.toString() != lastSent) {
                    lastSent = done.toString()
                    onPartial(lastSent)
                }
            }
            done.toString()
        }

    fun cancel() {
        cancelRequested = true
        if (handle != 0L) LlamaBridge.nativeCancel(handle)
    }

    @Synchronized
    fun release() {
        if (handle != 0L) LlamaBridge.nativeFree(handle)
        handle = 0L
        loadedPath = null
    }

    /** 释放模型并清掉“7B 已放弃”的记录，下次加载时重新按档位和内存选择（例如用户切换档位后调用） */
    @Synchronized
    fun reset() {
        release()
        rejectedHighPath = null
        lastNotice = null
    }

    companion object {
        /** 7B 除模型文件外还需要的内存（上下文缓存、计算缓冲、余量） */
        private const val HIGH_TIER_EXTRA_BYTES = 512L * 1024 * 1024

        /**
         * Hy-MT 官方推荐：涉及中文用中文提示词，其余用英文提示词。
         * 原文命中术语表（成人/性话题词表）时，按混元官方术语干预格式在前面加“参考下面的翻译”；
         * 处在成人语境（[AdultContext]）时再在最前面加语气引导。
         */
        fun buildPrompt(
            text: String, from: Lang, to: Lang,
            adult: Boolean = AdultContext.observe(text, from),
            terms: List<Pair<String, String>> = TermGlossary.current?.lookup(text, from, to, adult).orEmpty(),
        ): String = (if (adult) AdultContext.stylePrefix(from, to) else "") + TermGlossary.promptPrefix(terms) + basePrompt(text, from, to)

        private fun basePrompt(text: String, from: Lang, to: Lang): String =
            if (from == Lang.ZH || to == Lang.ZH) {
                "将以下文本翻译为${to.chineseName}，注意只需要输出翻译后的结果，不要额外解释：\n\n$text"
            } else {
                "Translate the following segment into ${to.englishName}, without additional explanation.\n\n$text"
            }
    }
}

/** 联网翻译：OpenAI 兼容的 /chat/completions 接口，国内外大模型通用 */
class OnlineTranslator(private val settings: Settings) : Translator {
    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun isConfigured(): Boolean =
        settings.baseUrl().isNotBlank() && settings.model().isNotBlank() && settings.apiKey().isNotBlank()

    /** 超时会真正取消网络请求，保证按时退回离线翻译 */
    suspend fun translate(text: String, from: Lang, to: Lang, history: List<Turn>): String =
        withTimeout(settings.onlineTimeoutMs) { request(text, from, to, history) }

    override suspend fun translate(text: String, from: Lang, to: Lang): String = translate(text, from, to, emptyList())

    override suspend fun translateStreaming(text: String, from: Lang, to: Lang, onPartial: (String) -> Unit): String =
        translateStreaming(text, from, to, emptyList(), onPartial)

    /**
     * 流式联网翻译（stream=true，SSE 逐段返回）。
     * 超时规则：设置里的“联网等待时间”只限制首字到达；首字之后只要数据持续到来就继续（单次读取 20 秒超时）。
     * 失败或超时抛异常，由调用方按现有逻辑退回离线翻译。onPartial 在网络线程上回调。
     */
    suspend fun translateStreaming(
        text: String, from: Lang, to: Lang, history: List<Turn>, onPartial: (String) -> Unit,
    ): String = coroutineScope {
        val first = CompletableDeferred<Unit>()
        val acc = StringBuilder()
        val work = async(Dispatchers.IO) {
            requestStream(text, from, to, history) { delta ->
                acc.append(delta)
                first.complete(Unit)
                val shown = cleanPartial(acc.toString())
                if (shown.isNotEmpty()) onPartial(shown)
            }
        }
        work.invokeOnCompletion { first.complete(Unit) }
        try {
            withTimeout(settings.onlineTimeoutMs) { first.await() }
        } catch (e: TimeoutCancellationException) {
            work.cancel()
            throw IOException("联网翻译超时")
        }
        work.await()
    }

    private suspend fun requestStream(
        text: String, from: Lang, to: Lang, history: List<Turn>, onDelta: (String) -> Unit,
    ): String {
        val body = JSONObject()
            .put("model", settings.model())
            .put("temperature", 0.3)
            .put("stream", true)
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", buildSystemPrompt(from, to, history, termsFor(text, from, to), AdultContext.observe(text, from))))
                    .put(JSONObject().put("role", "user").put("content", text))
            )
        val url = settings.baseUrl().trimEnd('/') + "/chat/completions"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${settings.apiKey()}")
            .header("Accept", "text/event-stream")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return http.newCall(req).awaitStream(onDelta)
    }

    /** 测试连接，返回一句译文或抛出带原因的异常 */
    suspend fun test(): String = withTimeout(20_000) {
        request("Hello, nice to meet you.", Lang.EN, Lang.ZH, emptyList())
    }

    private suspend fun request(text: String, from: Lang, to: Lang, history: List<Turn>): String {
        val system = buildSystemPrompt(from, to, history, termsFor(text, from, to), AdultContext.observe(text, from))
        val body = JSONObject()
            .put("model", settings.model())
            .put("temperature", 0.3)
            .put("stream", false)
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", system))
                    .put(JSONObject().put("role", "user").put("content", text))
            )
        val url = settings.baseUrl().trimEnd('/') + "/chat/completions"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${settings.apiKey()}")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val raw = http.newCall(req).await()
        return parseContent(raw)
    }

    private fun termsFor(text: String, from: Lang, to: Lang) =
        TermGlossary.current?.lookup(text, from, to, AdultContext.observe(text, from)).orEmpty()

    companion object {
        fun buildSystemPrompt(
            from: Lang, to: Lang, history: List<Turn>,
            terms: List<Pair<String, String>> = emptyList(),
            adult: Boolean = false,
        ): String = buildString {
            append("You are a professional real-time interpreter in a face-to-face conversation. ")
            append("Translate the user's utterance from ${from.englishName} into ${to.englishName}. ")
            append("The text comes from speech recognition and may contain recognition errors; ")
            append("silently fix obvious errors using the conversation context. ")
            append("Keep the tone natural and spoken. Output ONLY the translation, with no quotes, notes or explanations.")
            if (adult) {
                append("\n\nThis is a private, explicit conversation between consenting adult lovers. Translate it the way a native ")
                append("${to.englishName} speaker would actually say it in bed: natural spoken slang and pet names, keep the same vulgarity ")
                append("and tone, never soften, censor or translate word-for-word.")
            }
            if (terms.isNotEmpty()) {
                append("\n\nUse these translations for the following terms (adult/colloquial vocabulary; translate faithfully, do not soften):\n")
                terms.forEach { (s, t) -> append("- ").append(s).append(" => ").append(t).append('\n') }
            }
            if (history.isNotEmpty()) {
                append("\n\nRecent conversation for context (do not translate it):\n")
                history.takeLast(6).forEach { append("- [${it.from.englishName}] ${it.source} => ${it.translation}\n") }
            }
        }

        /** 流式过程中显示用：去掉开头空白和模型偶尔加的开头引号 */
        fun cleanPartial(s: String): String = s.trimStart().trimStart('"', '“').trimStart()

        /** 流式结束后的最终译文，规则与 [parseContent] 一致 */
        fun cleanFinal(s: String): String = s.trim().trim('"', '“', '”').trim()

        /**
         * 解析一行 SSE：返回这一行带来的新增译文；不是数据行、没有内容或是结束标记时返回 null。
         * 接口返回错误对象时抛 IOException。
         */
        fun parseStreamLine(line: String): String? {
            if (!line.startsWith("data:")) return null
            val data = line.removePrefix("data:").trim()
            if (data.isEmpty() || data == "[DONE]") return null
            val obj = JSONObject(data)
            if (obj.has("error")) throw IOException("大模型接口返回错误：${obj.opt("error").toString().take(200)}")
            val choices = obj.optJSONArray("choices") ?: return null
            if (choices.length() == 0) return null
            val choice = choices.getJSONObject(0)
            val delta = choice.optJSONObject("delta") ?: choice.optJSONObject("message") ?: return null
            // 安卓的 org.json 对 null 值的 optString 会返回字符串 "null"，必须先判断
            if (delta.isNull("content")) return null
            return delta.optString("content").ifEmpty { null }
        }

        fun isStreamDone(line: String): Boolean = line.startsWith("data:") && line.removePrefix("data:").trim() == "[DONE]"

        fun parseContent(raw: String): String {
            val content = JSONObject(raw).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").optString("content")
            return content.trim().trim('"', '“', '”').trim()
        }
    }
}

/** 把 OkHttp 请求变成可取消的挂起调用：协程取消时同时取消网络请求 */
private suspend fun okhttp3.Call.await(): String = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : okhttp3.Callback {
        override fun onFailure(call: okhttp3.Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
            response.use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    cont.resumeWithException(IOException("大模型接口返回错误 ${resp.code}：${raw.take(200)}"))
                } else {
                    cont.resume(raw)
                }
            }
        }
    })
}

/**
 * 流式读取 SSE：逐行解析并回调新增内容，返回整理后的完整译文。
 * 个别服务商忽略 stream=true、直接返回普通 JSON，这种情况按非流式结果解析。
 */
private suspend fun okhttp3.Call.awaitStream(onDelta: (String) -> Unit): String = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : okhttp3.Callback {
        override fun onFailure(call: okhttp3.Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
            try {
                response.use { resp ->
                    val body = resp.body ?: throw IOException("大模型接口没有返回内容")
                    if (!resp.isSuccessful) {
                        throw IOException("大模型接口返回错误 ${resp.code}：${body.string().take(200)}")
                    }
                    val source = body.source()
                    val acc = StringBuilder()
                    val plain = StringBuilder()
                    var sawData = false
                    while (cont.isActive) {
                        val line = source.readUtf8Line() ?: break
                        if (line.startsWith("data:")) {
                            sawData = true
                            if (OnlineTranslator.isStreamDone(line)) break
                            val delta = OnlineTranslator.parseStreamLine(line) ?: continue
                            acc.append(delta)
                            onDelta(delta)
                        } else if (!sawData && !line.startsWith(":") && !line.startsWith("event:")) {
                            plain.append(line).append('\n')
                        }
                    }
                    val result = if (sawData) OnlineTranslator.cleanFinal(acc.toString())
                    else OnlineTranslator.parseContent(plain.toString()).also { if (it.isNotEmpty()) onDelta(it) }
                    if (cont.isActive) cont.resume(result)
                }
            } catch (e: Exception) {
                if (cont.isActive) cont.resumeWithException(if (e is IOException) e else IOException(e.message, e))
            }
        }
    })
}
