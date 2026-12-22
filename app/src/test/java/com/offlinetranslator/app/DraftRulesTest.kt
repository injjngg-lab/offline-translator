package com.offlinetranslator.app

import com.offlinetranslator.app.core.DraftRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** RW13 回放：长段话第二段起也要边说边出（用户 12-22 真机“下一段很长一段话它要等说完才显示”） */
class DraftRulesTest {
    @Test
    fun busyPipelineDoesNotBlockDraft() {
        // 前面有 2 段在排队、1 段在处理：草稿照出
        assertTrue(DraftRules.mayStart(drafting = false, queued = 2, processing = true))
        assertFalse(DraftRules.mayStart(drafting = true, queued = 0, processing = false))
    }

    @Test
    fun draftSurvivesUntilItsSpeechIsCut() {
        assertTrue(DraftRules.alive(3, 3, 5, 5))
        assertFalse(DraftRules.alive(3, 4, 5, 5))   // 这段话切出去了
        assertFalse(DraftRules.alive(3, 3, 5, 6))   // 停顿时提前识别接手
    }

    @Test
    fun draftAttachesToTheBubbleBeingExtended() {
        assertEquals(7L, DraftRules.hostOf(9, 7, recognizing = true))
        assertEquals(9L, DraftRules.hostOf(9, null, recognizing = false))
        assertNull(DraftRules.hostOf(9, null, recognizing = true))
    }
}
