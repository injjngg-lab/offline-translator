package com.offlinetranslator.app

import com.offlinetranslator.app.audio.ForceCut
import org.junit.Assert.assertEquals
import org.junit.Test

/** 连着说太久先切开（D-027L）。例子和数字同 tests/speech_e2e/app_chain.py 的 ForceCut（Python 算出来的） */
class ForceCutTest {
    private fun win(a: Float) = FloatArray(512) { a }

    @Test
    fun cutsAtQuietestRecentSpotOnceLongEnough() {
        val f = ForceCut(16000, 512)
        var fed = 0L
        var first = -1L
        var firstAt = -1
        for (k in 0 until 400) {
            val a = when {
                k in 300..302 -> 0.01f   // 停顿一小下（连着三窗都轻）
                k in 340..341 -> 0.002f  // 更轻，但只有两窗
                k >= 394 -> 0.001f       // 最后几窗最轻：不能当切点
                else -> 0.05f
            }
            f.feed(win(a))
            fed += 512
            val c = f.cutAt(0, fed)
            if (c >= 0 && first < 0) { first = c; firstAt = k }
        }
        // 满 12 秒（第 375 窗）才切，切在最近 4 秒里连着三窗最轻的地方（第 301 窗中间）
        assertEquals(374, firstAt)
        assertEquals(154368L, first)
        assertEquals(154368L, f.cutAt(0, fed))
        // 这段话才说了 5 秒：不切；录音不是整窗对齐：不切
        assertEquals(-1L, f.cutAt(fed - 16000 * 5, fed))
        assertEquals(-1L, f.cutAt(100, fed - 1))
    }
}
