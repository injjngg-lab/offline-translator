package com.offlinetranslator.app.mt

import com.offlinetranslator.app.i18n.tr
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * Google Gemini 原生接口（generateContent / streamGenerateContent）。
 *
 * 为什么不用它的 OpenAI 兼容地址：兼容地址不能设置安全过滤，成人口语常被拦成空结果；
 * 原生接口可以把四类过滤都设成 BLOCK_NONE（只剩谷歌不可关的底线拦截，拦了就退回离线）。
 * 2026-12-14 免费档可用 gemini-3.5-flash-lite（默认思考档为 minimal，不用另外关思考）。
 */
object GeminiApi {
    private const val HOST = "generativelanguage.googleapis.com"

    /** 地址是谷歌原生接口（不是 /openai 兼容地址）就走原生协议 */
    fun isNative(baseUrl: String): Boolean {
        val u = baseUrl.trim().trimEnd('/')
        return HOST in u && !u.endsWith("/openai")
    }

    fun streamUrl(baseUrl: String, model: String): String =
        baseUrl.trim().trimEnd('/') + "/models/" + model.trim().removePrefix("models/") + ":streamGenerateContent?alt=sse"

    fun url(baseUrl: String, model: String): String =
        baseUrl.trim().trimEnd('/') + "/models/" + model.trim().removePrefix("models/") + ":generateContent"

    private val CATEGORIES = listOf(
        "HARM_CATEGORY_HARASSMENT",
        "HARM_CATEGORY_HATE_SPEECH",
        "HARM_CATEGORY_SEXUALLY_EXPLICIT",
        "HARM_CATEGORY_DANGEROUS_CONTENT",
    )

    /**
     * [temperature] 为 null 时不传，用模型默认值（D-001M 核对 12-23）：谷歌 Gemini 3 开发者指南写明“所有 Gemini 3 模型强烈建议把温度留在默认 1.0，
     * 调低可能出现循环重复或效果变差”，以前这里固定传 0.3。默认预设 gemini-3.5-flash-lite 属于 Gemini 3 系列，所以默认不传。
     */
    fun buildBody(system: String, text: String, temperature: Double? = null, maxTokens: Int = 1024): JSONObject {
        val safety = JSONArray()
        CATEGORIES.forEach { safety.put(JSONObject().put("category", it).put("threshold", "BLOCK_NONE")) }
        return JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put(
                "contents", JSONArray().put(
                    JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", text)))
                )
            )
            .put("generationConfig", JSONObject().put("maxOutputTokens", maxTokens).also { g -> temperature?.let { g.put("temperature", it) } })
            .put("safetySettings", safety)
    }

    /** 被安全过滤拦下（换成离线翻译，不显示任何东西） */
    class BlockedException(reason: String) : IOException(tr("联网模型拦截了这句（{0}），已改用离线翻译", reason))

    private val BLOCK_FINISH = setOf("SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII", "RECITATION", "IMAGE_SAFETY")

    /**
     * 解析一个响应对象（流式每个 data 行、或非流式的整个 JSON），返回这一块带来的译文文字；没有文字返回 ""。
     * 被拦截抛 [BlockedException]；接口返回错误对象抛 IOException（中文说明）。
     */
    fun parseChunk(obj: JSONObject): String {
        obj.optJSONObject("error")?.let { throw IOException(OnlineErrors.describe(it.optInt("code"), it.toString())) }
        obj.optJSONObject("promptFeedback")?.optString("blockReason")?.takeIf { it.isNotEmpty() }?.let {
            throw BlockedException(it)
        }
        val cands = obj.optJSONArray("candidates") ?: return ""
        if (cands.length() == 0) return ""
        val c = cands.getJSONObject(0)
        val finish = c.optString("finishReason")
        val sb = StringBuilder()
        c.optJSONObject("content")?.optJSONArray("parts")?.let { parts ->
            for (i in 0 until parts.length()) {
                val p = parts.getJSONObject(i)
                if (p.optBoolean("thought", false)) continue // 思考过程不显示
                if (!p.isNull("text")) sb.append(p.optString("text"))
            }
        }
        if (finish in BLOCK_FINISH) throw BlockedException(finish)
        return sb.toString()
    }

    /** 解析一行 SSE；不是数据行返回 null */
    fun parseStreamLine(line: String): String? {
        if (!line.startsWith("data:")) return null
        val data = line.removePrefix("data:").trim()
        if (data.isEmpty() || data == "[DONE]") return null
        return parseChunk(JSONObject(data)).ifEmpty { null }
    }

    /** 非流式结果（也用于服务端忽略 alt=sse 时）；返回整理后的译文 */
    fun parseContent(raw: String): String {
        val t = raw.trim()
        val text = if (t.startsWith("[")) {
            // streamGenerateContent 不带 alt=sse 时返回 JSON 数组
            val arr = JSONArray(t)
            buildString { for (i in 0 until arr.length()) append(parseChunk(arr.getJSONObject(i))) }
        } else parseChunk(JSONObject(t))
        return OnlineGuard.cleanFinal(text)
    }
}

/** 联网接口出错时给用户看的中文说明 */
object OnlineErrors {
    fun describe(code: Int, raw: String): String {
        val r = raw.take(300)
        val why = when {
            "API_KEY_INVALID" in r || "API key not valid" in r || code == 401 -> tr("密钥不对，请到设置里检查")
            code == 429 || "RESOURCE_EXHAUSTED" in r || "quota" in r.lowercase() -> tr("免费额度暂时用完了（每分钟/每天有上限），稍后自动恢复")
            "location is not supported" in r || "FAILED_PRECONDITION" in r -> tr("这个服务商不支持当前所在地区")
            code == 403 -> tr("密钥没有权限（可能没开通这个模型）")
            code == 404 -> tr("模型名称不对或已下线，请到设置里改")
            code in 500..599 -> tr("服务商暂时出错")
            code == 400 -> tr("请求被拒绝")
            else -> tr("联网出错")
        }
        return tr("大模型接口返回错误 {0}：{1}（{2}）", code, why, r.take(120))
    }
}
