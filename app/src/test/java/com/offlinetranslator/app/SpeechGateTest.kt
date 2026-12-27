package com.offlinetranslator.app

import com.offlinetranslator.app.audio.ClipGain
import com.offlinetranslator.app.cut.SpeechGate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** 实时字幕、文件翻译的说话判断和整段放大（H3，D-002D）；期望值由 tests/media_cap/front_bench.py 的 speech_gate、level 算出 */
class SpeechGateTest {
    private val probs = listOf(.1f to 5, .6f to 3, .2f to 3, .7f to 20, .4f to 30, .2f to 10, .8f to 5, .1f to 20, .9f to 12)
        .flatMap { (p, n) -> List(n) { p } }

    private fun run(g: SpeechGate): Pair<List<Int>, List<Pair<Long, Long>>> {
        val flips = ArrayList<Int>()
        val segs = ArrayList<LongRange>()
        var was = false
        probs.forEachIndexed { i, p ->
            g.push(p)?.let { segs += it }
            if (g.speaking != was) { flips += i; was = g.speaking }
        }
        g.finish()?.let { segs += it }
        return flips to segs.map { it.first to it.last + 1 }
    }

    @Test
    fun shortBurstsAndDipsDoNotCount() {
        assertEquals(listOf(19, 92, 104) to listOf(5216L to 39616L, 48736L to 55296L), run(SpeechGate(0.5f, 0.5f)))
        assertEquals(listOf(19, 86, 104) to listOf(5216L to 39744L, 48736L to 55296L), run(SpeechGate(0.4f, 0.3f)))
    }

    @Test
    fun longSpeechIsCutAtTheNextDip() =
        assertEquals(listOf(19, 45, 104) to listOf(5216L to 21952L, 48736L to 55296L), run(SpeechGate(0.5f, 0.6f, maxSpeech = 1f)))

    /** 半秒 1000 Hz + 半秒静音 */
    private fun tone(a: Float) =
        FloatArray(16000) { if (it < 8000) (a * Math.sqrt(2.0) * Math.sin(2 * Math.PI * 1000 * it / 16000)).toFloat() else 0f }

    @Test
    fun quietClipIsRaisedAsAWholeNormalOneIsNot() {
        assertEquals(10.0589f, ClipGain.of(tone(0.005f)), 0.001f)
        val loud = tone(0.1f)
        val before = loud.copyOf()
        assertEquals(1f, ClipGain.apply(loud), 0f)
        assertArrayEquals(before, loud, 0f)
        // 里面有一下很响的：最响的采样不超过 0.7
        assertEquals(3.5f, ClipGain.of(tone(0.005f).also { it[100] = 0.2f }), 0.001f)
    }

    /** 文件长度几乎不会正好是整窗：最后不满一窗的补 0，不能越界；没有声音就没有句子 */
    @Test fun fileEndingInsideAWindow() {
        val bin = listOf("src/main/assets/cut/ten-vad.bin", "app/src/main/assets/cut/ten-vad.bin").map { java.io.File(it) }.first { it.exists() }
        for (n in listOf(1, 511, 512, 513, 16000)) {
            val out = com.offlinetranslator.app.file.FileSegmenter.segment(com.offlinetranslator.app.cut.TenVad.read(bin.readBytes()), FloatArray(n))
            assertEquals(0, out.size)
        }
    }
}
