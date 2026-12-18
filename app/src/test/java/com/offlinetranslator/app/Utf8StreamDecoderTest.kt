package com.offlinetranslator.app

import com.offlinetranslator.app.mt.Utf8StreamDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Utf8StreamDecoderTest {
    private val samples = listOf(
        "你好，世界！",
        "Hello, world.",
        "こんにちは、ようこそ。",
        "Xin chào, chào mừng bạn.",
        "สวัสดีครับ ยินดีต้อนรับ",
        "表情😀与组合字符 é 混排 🇨🇳",
    )

    @Test
    fun everySplitPointDecodesExactly() {
        // 任意切成两段喂入，结果都必须与原文完全一致，且每次吐出的都是完整字符（不出现替换符）
        for (s in samples) {
            val bytes = s.toByteArray(Charsets.UTF_8)
            for (cut in 0..bytes.size) {
                val d = Utf8StreamDecoder()
                val a = d.feed(bytes.copyOfRange(0, cut))
                val b = d.feed(bytes.copyOfRange(cut, bytes.size))
                assertEquals(s, a + b)
                assertEquals(s, d.text)
                assertTrue(a.none { it == '�' } && b.none { it == '�' })
                assertEquals("", d.flush())
            }
        }
    }

    @Test
    fun byteByByteNeverEmitsHalfCharacter() {
        for (s in samples) {
            val d = Utf8StreamDecoder()
            val out = StringBuilder()
            for (byte in s.toByteArray(Charsets.UTF_8)) {
                val piece = d.feed(byteArrayOf(byte))
                assertTrue("吐出了半个字符：$piece", piece.none { it == '�' })
                // 代理对必须成对出现
                if (piece.isNotEmpty()) assertTrue(!piece.last().isHighSurrogate())
                out.append(piece)
            }
            assertEquals(s, out.toString())
        }
    }

    @Test
    fun emptyInputIsHarmless() {
        val d = Utf8StreamDecoder()
        assertEquals("", d.feed(ByteArray(0)))
        assertEquals("", d.flush())
        assertEquals("", d.text)
    }

    @Test
    fun incompleteTailIsHeldThenFlushed() {
        val d = Utf8StreamDecoder()
        val zhong = "中".toByteArray(Charsets.UTF_8)  // 3 字节
        assertEquals("a", d.feed(byteArrayOf('a'.code.toByte(), zhong[0], zhong[1])))
        assertEquals("a", d.text)
        // 流在半个字符处结束：flush 用替换符表示，不抛异常
        assertEquals("�", d.flush())
    }

    @Test
    fun invalidBytesAreReplacedNotThrown() {
        val d = Utf8StreamDecoder()
        val out = d.feed(byteArrayOf(0xFF.toByte(), 'x'.code.toByte())) + d.flush()
        assertEquals("�x", out)
    }

    @Test
    fun completePrefixLengthMatchesCppRule() {
        val e = "é".toByteArray(Charsets.UTF_8)      // 2 字节
        val emoji = "😀".toByteArray(Charsets.UTF_8) // 4 字节
        assertEquals(0, Utf8StreamDecoder.completePrefixLength(byteArrayOf(e[0])))
        assertEquals(2, Utf8StreamDecoder.completePrefixLength(e))
        assertEquals(1, Utf8StreamDecoder.completePrefixLength(byteArrayOf('a'.code.toByte()) + emoji.copyOfRange(0, 3)))
        assertEquals(5, Utf8StreamDecoder.completePrefixLength(byteArrayOf('a'.code.toByte()) + emoji))
    }

    @Test
    fun resetClearsState() {
        val d = Utf8StreamDecoder()
        d.feed("中".toByteArray(Charsets.UTF_8).copyOfRange(0, 2))
        d.reset()
        assertEquals("好", d.feed("好".toByteArray(Charsets.UTF_8)))
        assertEquals("好", d.text)
    }
}
