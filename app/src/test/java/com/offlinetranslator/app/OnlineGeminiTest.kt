package com.offlinetranslator.app

import com.offlinetranslator.app.core.LlmProviders
import com.offlinetranslator.app.mt.GeminiApi
import com.offlinetranslator.app.mt.OnlineTranslator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** Gemini 原生接口的请求/响应格式（按 2026-12 官方文档的 generateContent / streamGenerateContent 格式） */
class OnlineGeminiTest {
    @Test
    fun defaultProviderIsGeminiNative() {
        val g = LlmProviders.byId(LlmProviders.DEFAULT_ID)
        assertEquals("gemini", g.id)
        assertTrue(GeminiApi.isNative(g.baseUrl))
        assertTrue(g.defaultModel.isNotBlank())
        assertTrue(g.keyUrl.startsWith("https://"))
        // 旧版的 OpenAI 兼容地址不算原生
        assertFalse(GeminiApi.isNative(LlmProviders.OLD_GEMINI_COMPAT_URL))
        assertFalse(GeminiApi.isNative("https://api.deepseek.com/v1"))
    }

    @Test
    fun urls() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:streamGenerateContent?alt=sse",
            GeminiApi.streamUrl("https://generativelanguage.googleapis.com/v1beta/", "gemini-3.5-flash-lite"),
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/x:generateContent",
            GeminiApi.url("https://generativelanguage.googleapis.com/v1beta", "models/x"),
        )
    }

    @Test
    fun bodyTurnsSafetyFiltersOff() {
        val b = GeminiApi.buildBody("SYS", "你好")
        assertEquals("SYS", b.getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text"))
        val c = b.getJSONArray("contents").getJSONObject(0)
        assertEquals("user", c.getString("role"))
        assertEquals("你好", c.getJSONArray("parts").getJSONObject(0).getString("text"))
        val safety = b.getJSONArray("safetySettings")
        assertEquals(4, safety.length())
        val cats = (0 until safety.length()).map { safety.getJSONObject(it) }
        assertTrue(cats.all { it.getString("threshold") == "BLOCK_NONE" })
        assertTrue(cats.any { it.getString("category") == "HARM_CATEGORY_SEXUALLY_EXPLICIT" })
        // D-001M：Gemini 3 官方建议温度用默认 1.0，默认不传温度
        assertTrue(!b.getJSONObject("generationConfig").has("temperature"))
    }

    @Test
    fun parsesStreamChunks() {
        val line = """data: {"candidates":[{"content":{"parts":[{"text":"你好，"}],"role":"model"},"index":0}]}"""
        assertEquals("你好，", GeminiApi.parseStreamLine(line))
        assertNull(GeminiApi.parseStreamLine(""))
        assertNull(GeminiApi.parseStreamLine(": keep-alive"))
        // 思考过程不显示
        val thought = """data: {"candidates":[{"content":{"parts":[{"text":"let me think","thought":true},{"text":"很高兴"}]}}]}"""
        assertEquals("很高兴", GeminiApi.parseStreamLine(thought))
        // 最后一块只有 finishReason=STOP 和用量
        assertNull(GeminiApi.parseStreamLine("""data: {"candidates":[{"content":{"parts":[{"text":""}]},"finishReason":"STOP"}],"usageMetadata":{}}"""))
    }

    @Test
    fun blockedBecomesException() {
        for (line in listOf(
            """data: {"promptFeedback":{"blockReason":"PROHIBITED_CONTENT"}}""",
            """data: {"candidates":[{"finishReason":"SAFETY"}]}""",
        )) {
            try {
                GeminiApi.parseStreamLine(line); fail("应当抛出拦截异常：$line")
            } catch (e: GeminiApi.BlockedException) {
                assertTrue(e.message!!.contains("离线"))
            }
        }
    }

    @Test
    fun errorsAreExplainedInChinese() {
        try {
            GeminiApi.parseContent("""{"error":{"code":429,"message":"Resource has been exhausted","status":"RESOURCE_EXHAUSTED"}}""")
            fail()
        } catch (e: IOException) {
            assertTrue(e.message, e.message!!.contains("额度"))
        }
        try {
            GeminiApi.parseContent("""{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT"}}""")
            fail()
        } catch (e: IOException) {
            assertTrue(e.message, e.message!!.contains("密钥"))
        }
    }

    @Test
    fun parsesWholeResponseAndArray() {
        val one = """{"candidates":[{"content":{"parts":[{"text":"\"你好，很高兴见到你。\""}]},"finishReason":"STOP"}]}"""
        assertEquals("你好，很高兴见到你。", GeminiApi.parseContent(one))
        val arr = """[{"candidates":[{"content":{"parts":[{"text":"你好，"}]}}]},{"candidates":[{"content":{"parts":[{"text":"朋友"}]},"finishReason":"STOP"}]}]"""
        assertEquals("你好，朋友", GeminiApi.parseContent(arr))
    }

    @Test
    fun openAiErrorObjectExplained() {
        try {
            OnlineTranslator.parseStreamLine("""data: {"error":{"code":401,"message":"Invalid API Key"}}""")
            fail()
        } catch (e: IOException) {
            assertTrue(e.message, e.message!!.contains("密钥"))
        }
    }

    @Test
    fun detectsProviderFromKey() {
        assertEquals("gemini", LlmProviders.detectByKey("AIzaSyD-xxxxxxxx")?.id)
        assertEquals("groq", LlmProviders.detectByKey(" gsk_abc ")?.id)
        assertEquals("claude", LlmProviders.detectByKey("sk-ant-api03-x")?.id)
        assertNull(LlmProviders.detectByKey("sk-1234"))
    }
}
