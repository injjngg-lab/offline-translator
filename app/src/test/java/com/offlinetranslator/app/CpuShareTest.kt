package com.offlinetranslator.app

import com.offlinetranslator.app.core.CpuShare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CpuShareTest {
    @Test
    fun recognitionThreadsAddUpAndAreGivenBack() {
        val seen = mutableListOf<Int>()
        CpuShare.attach { seen += it }
        val r = CpuShare.recognizing(4) { CpuShare.recognizing(2) { "好" } }
        assertEquals("好", r)
        // 识别出错也要还回去，不然翻译一直慢
        assertThrows(IllegalStateException::class.java) { CpuShare.recognizing(3) { error("识别失败") } }
        assertEquals(listOf(0, 4, 6, 4, 0, 3, 0), seen)
    }
}
