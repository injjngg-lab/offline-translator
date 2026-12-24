package com.offlinetranslator.app

import com.offlinetranslator.app.asr.TinyText
import com.offlinetranslator.app.asr.TinyText.Piece
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TinyTextTest {
    @Test
    fun joinMarksAreRespected() {
        // join = 和前一片连写：不看它韩语会变成逐字空格
        assertEquals("세계 경제가 많이", TinyText.join(listOf(Piece("세계", false), Piece("경제", false), Piece("가", true), Piece("많이", false))))
        assertEquals("ເປັນໄປໄດ້", TinyText.join(listOf(Piece("ເປັນ", false), Piece("ໄປ", true), Piece("ໄດ້", true))))
        assertEquals("", TinyText.join(emptyList()))
    }

    @Test
    fun koreanWhisperRescue() {
        assertTrue("整段没出字、不是纯噪声：补听", TinyText.koNeedsRescue("", 3.0, 16.0))
        assertTrue("5 秒只出 3 个字也补", TinyText.koNeedsRescue("그래서.", 5.0, 16.0))
        assertFalse("正常语速不补", TinyText.koNeedsRescue("그렇게 해야 되는데", 1.8, 40.0))
        assertFalse("很吵、多半是噪声", TinyText.koNeedsRescue("", 3.0, 6.0))
        assertFalse(TinyText.koNeedsRescue("", 0.1, null))
        assertTrue(TinyText.koRescueBetter("", "박준영 돈 안되는"))
        assertFalse("噪声里常冒出的单字不要", TinyText.koRescueBetter("", "그."))
        assertFalse("写成别的语言不要", TinyText.koRescueBetter("", "嗯那个什么"))
        assertFalse("没比原来多", TinyText.koRescueBetter("네 알겠어요", "네"))
    }
}
