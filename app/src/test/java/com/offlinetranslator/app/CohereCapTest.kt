package com.offlinetranslator.app

import com.offlinetranslator.app.asr.CohereCap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CohereCapTest {
    @Test
    fun capIsTwelveTokensPerSecondAtLeast32() {
        // D-010E：自编库每秒 12 个、短句至少 32 个
        assertEquals(120, CohereCap.cap(16000 * 10))
        assertTrue(CohereCap.truncated(119, 16000 * 10))
        assertFalse(CohereCap.truncated(80, 16000 * 10))
        assertEquals(32, CohereCap.cap(16000))
        assertFalse(CohereCap.truncated(12, 16000))   // 1 秒说 12 个词元以前算被截，现在不算
    }

    @Test
    fun retriesOnlyWhenTruncated() {
        val wav = FloatArray(16000 * 5) { 0.1f }
        // 没被截：只解一次
        var calls = 0
        CohereCap.decode(wav, { it }) { calls++; 10 }
        assertEquals(1, calls)
        // 一句真正有 90 个词元的话：原长上限 60 → 补到 2 倍（上限 120）就解全了
        val lens = mutableListOf<Int>()
        val r = CohereCap.decode(wav, { it }) { x -> lens += x.size; minOf(90, CohereCap.cap(x.size)) }
        assertEquals(90, r)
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
