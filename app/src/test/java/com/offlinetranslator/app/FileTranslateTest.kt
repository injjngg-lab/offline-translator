package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.file.FileExport
import com.offlinetranslator.app.file.FileLine
import com.offlinetranslator.app.file.FilePlan
import com.offlinetranslator.app.file.Pcm
import com.offlinetranslator.app.file.Resampler
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** F6 文件翻译的纯计算部分：声道合并、重采样到 16 kHz（分块喂和整块喂结果一样）、字幕导出 */
class FileTranslateTest {
    @Test fun downmixStereo() {
        assertArrayEquals(floatArrayOf(0.5f, 0f), Pcm.downmix(floatArrayOf(1f, 0f, 0.5f, -0.5f), 2), 1e-6f)
        assertEquals(0.5f, Pcm.toFloat(shortArrayOf(16384))[0], 1e-6f)
    }

    private fun tone(rate: Int, seconds: Double, hz: Double = 440.0) =
        FloatArray((rate * seconds).toInt()) { sin(2 * PI * hz * it / rate).toFloat() * 0.5f }

    @Test fun resampleLengthAndChunking() {
        for (rate in listOf(8000, 16000, 22050, 44100, 48000)) {
            val x = tone(rate, 2.0)
            val whole = Resampler(16000).apply { push(x, rate) }
            val chunked = Resampler(16000).apply { x.toList().chunked(1153).forEach { push(it.toFloatArray(), rate) } }
            val a = whole.take(Int.MAX_VALUE)
            val b = chunked.take(Int.MAX_VALUE)
            assertTrue("$rate 长度 ${a.size}", abs(a.size - 32000) <= 3)
            assertTrue("$rate 分块长度一致 ${a.size} vs ${b.size}", abs(a.size - b.size) <= 1)
            // 440 Hz 正弦重采样后幅度基本不变（盒式低通在 440 Hz 只压低很少）
            val peak = b.drop(100).maxOrNull()!!
            assertTrue("$rate 幅度 $peak", peak in 0.4f..0.51f)
        }
    }

    /** 审查遗留 C8：边解码边切句时每块取走（drain）再接着喂，拼起来要和一直攒着一样，缓冲不随录音变长 */
    @Test fun resampleDrainMatchesWhole() {
        for (rate in listOf(16000, 44100, 48000)) {
            val x = tone(rate, 3.0)
            val whole = Resampler(16000).apply { x.toList().chunked(1153).forEach { push(it.toFloatArray(), rate) } }.take(Int.MAX_VALUE)
            val r = Resampler(16000)
            val parts = ArrayList<FloatArray>()
            x.toList().chunked(1153).forEach { r.push(it.toFloatArray(), rate); parts += r.drain(); assertEquals(0, r.size) }
            val joined = FloatArray(parts.sumOf { it.size }).also { out -> var o = 0; parts.forEach { System.arraycopy(it, 0, out, o, it.size); o += it.size } }
            assertArrayEquals("$rate drain 拼起来和整段一样", whole, joined, 1e-6f)
        }
    }

    @Test fun srtAndText() {
        val lines = listOf(
            FileLine(1.2, 3.5, Lang.EN, "Where is the gate?", "登机口在哪里？"),
            FileLine(3661.0, 3662.0, Lang.EN, "Thanks", ""),
            FileLine(4000.0, 4001.0, Lang.EN, "", ""),
        )
        val srt = FileExport.srt(lines, bilingual = true)
        assertTrue(srt.startsWith("1\n00:00:01,200 --> 00:00:03,500\n登机口在哪里？\nWhere is the gate?\n\n2\n01:01:01,000 --> 01:01:02,000\nThanks\n"))
        assertEquals(2, srt.split("-->").size - 1)
        val t = FileExport.text("《a》翻译", lines)
        assertTrue(t.contains("[00:01] Where is the gate?\n    登机口在哪里？"))
        assertTrue(t.contains("[1:01:01] Thanks"))
    }

    /** R60：翻一句带前面 2 句当上文（跳过失败的） */
    @Test fun historyTakesLastTwo() {
        val ls = listOf(
            FileLine(0.0, 1.0, Lang.ZH, "你是咋弄的？", "What happened?"),
            FileLine(1.0, 2.0, Lang.ZH, "明天上午钱到", "Money arrives tomorrow morning"),
            FileLine(2.0, 3.0, Lang.ZH, "坏的", "", failed = true),
            FileLine(3.0, 4.0, Lang.ZH, "到了", "It's here"),
        )
        val h = FilePlan.history(ls)
        assertEquals(listOf("明天上午钱到", "到了"), h.map { it.source })
        assertEquals("It's here", h.last().translation)
    }
}
