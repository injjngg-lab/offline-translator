package com.offlinetranslator.app.mt

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Settings
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelManager
import kotlinx.coroutines.Dispatchers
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

/** 离线翻译：腾讯混元 Hy-MT2，提示词按官方推荐写法 */
class OfflineTranslator(private val models: ModelManager, private val settings: Settings) {
    private var handle = 0L
    private var loadedPath: String? = null

    @Synchronized
    fun ensureLoaded() {
        val pack = ModelCatalog.mtPack(settings.mtModelUrl)
        if (!models.isInstalled(pack)) throw IOException("缺少离线翻译模型，请到“模型管理”下载或导入")
        val file = models.findFile(pack) { it.name.endsWith(".gguf") } ?: throw IOException("离线翻译模型文件不完整")
        if (handle != 0L && loadedPath == file.path) return
        release()
        LlamaBridge.ensureInit()
        handle = LlamaBridge.nativeLoad(file.path, settings.threads, 1024)
        if (handle == 0L) throw IOException("离线翻译模型加载失败（文件损坏或手机内存不足）")
        loadedPath = file.path
    }


    suspend fun translate(text: String, from: Lang, to: Lang, onPartial: (String) -> Unit): String =
        withContext(Dispatchers.Default) {
            ensureLoaded()
            val maxTokens = (text.length * 3).coerceIn(64, 400)
            LlamaBridge.nativeGenerate(handle, buildPrompt(text, from, to), maxTokens) { onPartial(it.trim()) }.trim()
        }

    fun cancel() {
        if (handle != 0L) LlamaBridge.nativeCancel(handle)
    }

    @Synchronized
    fun release() {
        if (handle != 0L) LlamaBridge.nativeFree(handle)
        handle = 0L
        loadedPath = null
    }

    companion object {
        /** Hy-MT 官方推荐：涉及中文用中文提示词，其余用英文提示词 */
        fun buildPrompt(text: String, from: Lang, to: Lang): String =
            if (from == Lang.ZH || to == Lang.ZH) {
                "将以下文本翻译为${to.chineseName}，注意只需要输出翻译后的结果，不要额外解释：\n\n$text"
            } else {
                "Translate the following segment into ${to.englishName}, without additional explanation.\n\n$text"
            }
    }
}

/** 联网翻译：OpenAI 兼容的 /chat/completions 接口，国内外大模型通用 */
class OnlineTranslator(private val settings: Settings) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun isConfigured(): Boolean =
        settings.baseUrl().isNotBlank() && settings.model().isNotBlank() && settings.apiKey().isNotBlank()

    /** 超时会真正取消网络请求，保证按时退回离线翻译 */
    suspend fun translate(text: String, from: Lang, to: Lang, history: List<Turn>): String =
        withTimeout(settings.onlineTimeoutMs) { request(text, from, to, history) }

    /** 测试连接，返回一句译文或抛出带原因的异常 */
    suspend fun test(): String = withTimeout(20_000) {
        request("Hello, nice to meet you.", Lang.EN, Lang.ZH, emptyList())
    }

    private suspend fun request(text: String, from: Lang, to: Lang, history: List<Turn>): String {
        val system = buildSystemPrompt(from, to, history)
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

    companion object {
        fun buildSystemPrompt(from: Lang, to: Lang, history: List<Turn>): String = buildString {
            append("You are a professional real-time interpreter in a face-to-face conversation. ")
            append("Translate the user's utterance from ${from.englishName} into ${to.englishName}. ")
            append("The text comes from speech recognition and may contain recognition errors; ")
            append("silently fix obvious errors using the conversation context. ")
            append("Keep the tone natural and spoken. Output ONLY the translation, with no quotes, notes or explanations.")
            if (history.isNotEmpty()) {
                append("\n\nRecent conversation for context (do not translate it):\n")
                history.takeLast(6).forEach { append("- [${it.from.englishName}] ${it.source} => ${it.translation}\n") }
            }
        }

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
