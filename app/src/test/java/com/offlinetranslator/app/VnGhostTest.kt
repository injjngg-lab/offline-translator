package com.offlinetranslator.app

import com.offlinetranslator.app.asr.VnGhost
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** I3：越南语只出一个没意思的语气词、又占了很长一段才当噪声；有意思的短回答不挡（和 app_chain.vn_ghost 同一组例子） */
class VnGhostTest {
    @Test fun fillerOverLongSegmentIsGhost() {
        assertTrue(VnGhost.isGhost("ĐÂY", 1.2))
        assertTrue(VnGhost.isGhost("ĐẤY", 0.8))
        assertTrue(VnGhost.isGhost("EM", 2.0))
        assertTrue(VnGhost.isGhost("Đây", 3.0))
        assertTrue(VnGhost.isGhost("<", 1.0))
    }

    @Test fun shortFillerSaidQuicklyIsKept() {
        assertFalse(VnGhost.isGhost("ĐÂY", 0.5))   // 每秒 2 个词：真说了“Đây”
        assertFalse(VnGhost.isGhost("", 2.0))
    }

    @Test fun meaningfulShortRepliesAreKept() {
        for (t in listOf("DẠ", "Ừ", "KHÔNG", "RỒI", "THÔI", "VÂNG", "OK EM", "CHỐT KÈO", "ĐÂY LÀ NHÀ EM")) {
            assertFalse(t, VnGhost.isGhost(t, 2.0))
        }
    }
}
