package com.offlinetranslator.app

import com.offlinetranslator.app.mt.OnlineTranslator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class StreamParseTest {
    @Test
    fun parsesOpenAiDeltaLines() {
        assertEquals("你好", OnlineTranslator.parseStreamLine("""data: {"choices":[{"index":0,"delta":{"content":"你好"}}]}"""))
        assertEquals("x", OnlineTranslator.parseStreamLine("""data:{"choices":[{"delta":{"content":"x"}}]}"""))
    }

    @Test
    fun ignoresNonContentLines() {
        assertNull(OnlineTranslator.parseStreamLine(""))
        assertNull(OnlineTranslator.parseStreamLine(": keep-alive"))
        assertNull(OnlineTranslator.parseStreamLine("event: message"))
        assertNull(OnlineTranslator.parseStreamLine("data: [DONE]"))
        assertNull(OnlineTranslator.parseStreamLine("""data: {"choices":[{"delta":{"role":"assistant"}}]}"""))
        assertNull(OnlineTranslator.parseStreamLine("""data: {"choices":[{"delta":{"content":null}}]}"""))
        assertNull(OnlineTranslator.parseStreamLine("""data: {"choices":[]}"""))
        assertNull(OnlineTranslator.parseStreamLine("""data: {"choices":[{"delta":{"content":""},"finish_reason":"stop"}]}"""))
    }

    @Test
    fun doneMarker() {
        assertTrue(OnlineTranslator.isStreamDone("data: [DONE]"))
        assertTrue(OnlineTranslator.isStreamDone("data:[DONE]"))
        assertFalse(OnlineTranslator.isStreamDone("""data: {"choices":[]}"""))
    }

    @Test(expected = IOException::class)
    fun errorObjectThrows() {
        OnlineTranslator.parseStreamLine("""data: {"error":{"message":"invalid key"}}""")
    }

    @Test
    fun cleaning() {
        assertEquals("Hello ", OnlineTranslator.cleanPartial("  “Hello "))
        assertEquals("Hello", OnlineTranslator.cleanFinal(" “Hello” "))
    }
}
