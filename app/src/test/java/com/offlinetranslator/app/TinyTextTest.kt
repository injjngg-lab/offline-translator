package com.offlinetranslator.app

import com.offlinetranslator.app.asr.TinyText
import com.offlinetranslator.app.asr.TinyText.Piece
import org.junit.Assert.assertEquals
import org.junit.Test

class TinyTextTest {
    @Test
    fun joinMarksAreRespected() {
        // join = 和前一片连写：不看它韩语会变成逐字空格
        assertEquals("세계 경제가 많이", TinyText.join(listOf(Piece("세계", false), Piece("경제", false), Piece("가", true), Piece("많이", false))))
        assertEquals("ເປັນໄປໄດ້", TinyText.join(listOf(Piece("ເປັນ", false), Piece("ໄປ", true), Piece("ໄດ້", true))))
        assertEquals("", TinyText.join(emptyList()))
    }
}
