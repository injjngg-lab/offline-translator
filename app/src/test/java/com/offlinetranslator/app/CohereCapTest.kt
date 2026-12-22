package com.offlinetranslator.app

import com.offlinetranslator.app.asr.CohereCap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CohereCapTest {
    @Test
    fun capIsSixTokensPerSecond() {
        assertEquals(60, CohereCap.cap(16000 * 10))
        assertTrue(CohereCap.truncated(59, 16000 * 10))
        assertFalse(CohereCap.truncated(40, 16000 * 10))
    }

    @Test
    fun retriesOnlyWhenTruncated() {
        val wav = FloatArray(16000 * 5) { 0.1f }
        // 没被截：只解一次
        var calls = 0
        CohereCap.decode(wav, { it }) { calls++; 10 }
        assertEquals(1, calls)
        // 一句真正有 45 个词元的话：原长上限 30 → 补到 2 倍（上限 60）就解全了
        val lens = mutableListOf<Int>()
        val r = CohereCap.decode(wav, { it }) { x -> lens += x.size; minOf(45, CohereCap.cap(x.size)) }
        assertEquals(45, r)
        assertEquals(listOf(wav.size, wav.size * 2), lens)
        // 补出来的部分是极轻底噪，原音频不变
        val p = CohereCap.padded(wav, 2)
        assertEquals(0.1f, p[wav.size - 1])
        assertTrue(p.drop(wav.size).all { kotlin.math.abs(it) < 1e-3f })
    }

    @Test
    fun stopsAtFourTimes() {
        val wav = FloatArray(16000)
        val lens = mutableListOf<Int>()
        CohereCap.decode(wav, { it }) { x -> lens += x.size; CohereCap.cap(x.size) }
        assertEquals(listOf(wav.size, wav.size * 2, wav.size * 4), lens)
    }
}
