package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.OpenTail
import org.junit.Assert.assertEquals
import org.junit.Test

/** D-027E：停在半句上的最后一片，送翻译前句号换省略号，译文末尾省略号去掉（12-28 真机 b70b46e 半句被补出原文没有的话） */
class OpenTailTest {
    @Test
    fun marksHalfSentence() {
        assertEquals("If you want to make money in these rooms, you have to...", OpenTail.mark("If you want to make money in these rooms, you have to.", Lang.EN))
        assertEquals("So when the host gets on the stage and...", OpenTail.mark("So when the host gets on the stage and", Lang.EN))
        assertEquals("所以我觉得最重要的是……", OpenTail.mark("所以我觉得最重要的是。", Lang.ZH))
        assertEquals("他说……", OpenTail.mark("他说，", Lang.ZH))
        // 问号、感叹号、已经是省略号的不动
        assertEquals("Are you going to?", OpenTail.mark("Are you going to?", Lang.EN))
        assertEquals("我觉得……", OpenTail.mark("我觉得……", Lang.ZH))
        assertEquals("I think...", OpenTail.mark("I think...", Lang.EN))
        assertEquals("", OpenTail.mark("", Lang.EN))
    }

    @Test
    fun unmarksTranslation() {
        assertEquals("如果你想在这些房间里赚钱，你就必须", OpenTail.unmark("如果你想在这些房间里赚钱，你就必须......"))
        assertEquals("So I think the most important thing is", OpenTail.unmark("So I think the most important thing is……"))
        assertEquals("You must", OpenTail.unmark("You must…"))
        assertEquals("You must", OpenTail.unmark("You must ... "))
        assertEquals("他们这么做的原因在于", OpenTail.unmark("他们这么做的原因在于。。。"))
        assertEquals("好的。", OpenTail.unmark("好的。"))
        assertEquals("……", OpenTail.unmark("……"))
    }
}
