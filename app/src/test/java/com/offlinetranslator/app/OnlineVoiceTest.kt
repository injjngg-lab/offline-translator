package com.offlinetranslator.app

import com.offlinetranslator.app.core.OnlineVoices
import com.offlinetranslator.app.tts.OnlineVoice
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.Base64

/** 小米 MiMo-V2.5-TTS 请求/流式响应格式（按 2026-12 官方文档：assistant 消息放要念的字，audio.format=pcm16，24kHz） */
class OnlineVoiceTest {
    @Test
    fun bodyFollowsMimoFormat() {
        val b = OnlineVoice.buildBody("你好", "冰糖", 1.0f)
        assertEquals(OnlineVoices.MODEL, b.getString("model"))
        assertTrue(b.getBoolean("stream"))
        assertEquals("pcm16", b.getJSONObject("audio").getString("format"))
        assertEquals("冰糖", b.getJSONObject("audio").getString("voice"))
        val msgs = b.getJSONArray("messages")
        assertEquals(1, msgs.length())
        assertEquals("assistant", msgs.getJSONObject(0).getString("role"))
        assertEquals("你好", msgs.getJSONObject(0).getString("content"))
        // 语速调快时多一条 user 风格要求，要念的字仍在最后的 assistant 消息
        val fast = OnlineVoice.buildBody("Hi", "Mia", 1.3f).getJSONArray("messages")
        assertEquals("user", fast.getJSONObject(0).getString("role"))
        assertEquals("Hi", fast.getJSONObject(1).getString("content"))
    }

    @Test
    fun parsesStreamAudio() {
        val pcm = byteArrayOf(1, 0, -1, 127)
        val b64 = Base64.getEncoder().encodeToString(pcm)
        val line = """data: {"choices":[{"index":0,"delta":{"role":"assistant","audio":{"id":"a1","data":"$b64"}}}]}"""
        assertArrayEquals(pcm, OnlineVoice.parseAudioLine(line))
        assertNull(OnlineVoice.parseAudioLine("""data: {"choices":[{"index":0,"delta":{"content":""}}]}"""))
        assertNull(OnlineVoice.parseAudioLine("data: [DONE]"))
        assertNull(OnlineVoice.parseAudioLine("""data: {"choices":[{"delta":{"audio":{"data":null}}}]}"""))
    }

    @Test
    fun errorIsExplained() {
        try {
            OnlineVoice.parseAudioLine("""data: {"error":{"code":401,"message":"invalid api key"}}""")
            fail()
        } catch (e: IOException) {
            assertTrue(e.message, e.message!!.contains("密钥"))
        }
    }

    @Test
    fun wholeWavResponseStripsHeader() {
        val pcm = ByteArray(10) { it.toByte() }
        val wav = java.io.ByteArrayOutputStream().apply {
            fun i32(v: Int) = write(byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()))
            fun i16(v: Int) = write(byteArrayOf(v.toByte(), (v shr 8).toByte()))
            write("RIFF".toByteArray()); i32(36 + pcm.size); write("WAVE".toByteArray())
            write("fmt ".toByteArray()); i32(16); i16(1); i16(1); i32(24000); i32(48000); i16(2); i16(16)
            write("data".toByteArray()); i32(pcm.size); write(pcm)
        }.toByteArray()
        val raw = """{"choices":[{"message":{"role":"assistant","audio":{"data":"${Base64.getEncoder().encodeToString(wav)}"}}}]}"""
        assertArrayEquals(pcm, OnlineVoice.parseWhole(raw))
    }

    @Test
    fun onlyChineseAndEnglishVoices() {
        assertEquals(4, OnlineVoices.ZH.size)
        assertEquals(4, OnlineVoices.EN.size)
    }
}
