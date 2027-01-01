package com.offlinetranslator.app

import com.offlinetranslator.app.ocr.LiveTrack
import com.offlinetranslator.app.ocr.LiveTrack.Spot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 实时取景重认后新旧块对上（D-012P）：同一块沿用旧译文不闪，认字差一两个字母也算同一块，换了位置或内容的不算 */
class LiveTrackTest {
    @Test fun similarIgnoresSpaceAndCase() {
        assertEquals(1f, LiveTrack.similar("Pho Bo", "phobo"), 1e-6f)
        assertTrue(LiveTrack.similar("Phở bò tái", "Phở bò tài") > 0.85f)
        assertTrue(LiveTrack.similar("돼지국밥", "순대국밥") < LiveTrack.SAME_TEXT)
        assertEquals(0f, LiveTrack.similar("", "abc"), 1e-6f)
    }

    @Test fun matchesAfterPanWithSmallOcrDifferences() {
        val old = listOf(Spot(100f, 100f, 30f), Spot(100f, 200f, 30f), Spot(100f, 300f, 30f))
        val oldText = listOf("Bún chả Hà Nội", "Phở bò tái", "Cơm tấm")
        // 画面往右下挪了 (40, 25)；第二行这次少认了一个声调，第三行这次没认出来，多了一行新的
        val new = listOf(Spot(141f, 126f, 31f), Spot(139f, 224f, 30f), Spot(140f, 420f, 30f))
        val newText = listOf("Bún chả Hà Nội", "Phở bo tái", "Gỏi cuốn")
        val m = LiveTrack.match(old, oldText, new, newText, 40f, 25f)
        assertEquals(0, m[0]); assertEquals(1, m[1]); assertNull(m[2])
    }

    @Test fun sameTextFarAwayIsNotMatched() {
        // 一页菜单里重复的字（两个“小份”）：位置差了好几行，不能把上面那块的译文借给下面
        val m = LiveTrack.match(listOf(Spot(100f, 100f, 20f)), listOf("小份"), listOf(Spot(100f, 260f, 20f)), listOf("小份"), 0f, 0f)
        assertNull(m[0])
    }

    @Test fun oneOldBlockGoesToNearestNewBlock() {
        val m = LiveTrack.match(listOf(Spot(100f, 100f, 20f)), listOf("Latte"),
            listOf(Spot(110f, 104f, 20f), Spot(102f, 101f, 20f)), listOf("Latte", "Latte"), 0f, 0f)
        assertNull(m[0]); assertEquals(0, m[1])
    }
}
