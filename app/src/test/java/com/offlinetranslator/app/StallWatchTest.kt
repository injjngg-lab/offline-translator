package com.offlinetranslator.app

import com.offlinetranslator.app.core.StallWatch
import org.junit.Assert.assertEquals
import org.junit.Test

class StallWatchTest {
    @Test
    fun recordsOnlyWhenSourceMovesAndTranslationStaysOverFiveSeconds() {
        val rec = ArrayList<Pair<String, Map<String, Any?>>>()
        val w = StallWatch { k, f -> rec += k to f }
        w.sample(0, "你好", "Hello", StallWatch.CUT)
        w.sample(6000, "你好", "Hello", StallWatch.CUT)   // 原文没变：不是卡住
        assertEquals(0, rec.size)
        w.sample(6500, "你好，我想", "Hello", StallWatch.RECOGNIZE)
        w.sample(10000, "你好，我想", "Hello", StallWatch.TRANSLATE)
        assertEquals(0, rec.size)   // 原文 6.5 秒才变，到这里只落后 3.5 秒
        w.sample(12000, "你好，我想去", "Hello", StallWatch.TRANSLATE)
        assertEquals(1, rec.size)
        assertEquals("mt_stall", rec[0].first)
        assertEquals(StallWatch.TRANSLATE, rec[0].second["why"])
        w.sample(13000, "你好，我想去", "Hello, I want to go", StallWatch.CUT)
        assertEquals("mt_stall_end", rec[1].first)
        assertEquals(6500L, rec[1].second["ms"])
        assertEquals("翻译1", rec[1].second["why"])
    }
}
