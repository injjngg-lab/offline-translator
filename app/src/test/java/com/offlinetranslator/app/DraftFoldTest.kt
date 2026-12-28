package com.offlinetranslator.app

import com.offlinetranslator.app.core.Message
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.Para
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.core.SpeechHold
import com.offlinetranslator.app.core.Lang
import org.junit.Assert.assertEquals
import org.junit.Test

/** 准确版来时，后面那段的草稿已经挂上：这段的草稿译文要留在屏幕上（D-007D，屏幕跳动） */
class DraftFoldTest {
    private val body = Message(1, Side.ME, Lang.ZH, Lang.EN, source = "早上好，", translation = "Good morning.",
        tailSource = "我们九点开门，下午", tailTranslation = "We open at nine. In the afternoon", tailEpoch = 5,
        tailParas = listOf(Para("我们九点开门，", "We open at nine."), Para("下午", "In the afternoon")))

    @Test fun keepsThisDraftWhenNextOneIsAlreadyShown() {
        val m = body.foldDraft("我们九点开门，", "We open at nine.", listOf(Para("我们九点开门，", "We open at nine.")))
        assertEquals("早上好，我们九点开门，", m.source)
        assertEquals("Good morning. We open at nine.", m.translation)
        assertEquals(listOf("早上好，", "我们九点开门，"), m.paras.map { it.source })
        // 尾巴原样，由 settlePending 重排成只剩后面那段；重排后屏幕上的译文一个字没少
        assertEquals(body.tailTranslation, m.tailTranslation)
        val after = m.copy(tailSource = "下午", tailTranslation = "In the afternoon", tailParas = emptyList())
        assertEquals(body.fullTranslation, after.fullTranslation)
        assertEquals(body.fullSource, after.fullSource)
    }

    /** 另起气泡：草稿搬进空气泡；已经有字的气泡（灰字转正的）和没有草稿时不动（D-009D） */
    @Test fun newBubbleTakesItsDraft() {
        val blank = Message(2, Side.ME, Lang.ZH, Lang.EN)
        val ps = listOf(Para("我们九点开门，", "We open at nine."), Para("下午", "In the afternoon"))
        val m = blank.takeDraft("我们九点开门，下午", "We open at nine. In the afternoon", ps)
        assertEquals(body.fullSource, SpeechHold.join(body.source, m.source, Lang.ZH))
        assertEquals("We open at nine. In the afternoon", m.translation)
        assertEquals(ps, m.paras)
        assertEquals(true, m.draft)
        assertEquals(MsgStatus.TRANSLATING, m.status)
        assertEquals(blank, blank.takeDraft("", "", emptyList()))
        assertEquals(body, body.takeDraft("下午", "In the afternoon", emptyList()))
    }

    @Test fun nothingToKeep() = assertEquals(body, body.foldDraft("", "", emptyList()))
}
