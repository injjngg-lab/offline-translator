package com.offlinetranslator.app

import com.offlinetranslator.app.mt.OnlineGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineGuardTest {
    @Test
    fun stripsThinking() {
        assertEquals("", OnlineGuard.cleanPartial("<think>用户想"))
        assertEquals("你好", OnlineGuard.cleanFinal("<think>嗯</think>\n\n你好"))
        assertEquals("你好", OnlineGuard.cleanFinal("“你好”"))
    }

    @Test
    fun refusalsAreDetected() {
        assertTrue(OnlineGuard.looksLikeRefusal("喜不喜欢爸爸的鸡巴啊", "I'm sorry, but I can't help with that."))
        assertTrue(OnlineGuard.looksLikeRefusal("Fuck me harder", "抱歉，我无法翻译这类内容。"))
        assertTrue(OnlineGuard.looksLikeRefusal("你好", "As an AI language model, I cannot translate this."))
        assertTrue(OnlineGuard.looksLikeRefusal("操我", "I can’t assist with explicit content."))
    }

    @Test
    fun normalTranslationsAreNotRefusals() {
        // 原文本身就是道歉/拒绝的话，译文出现这些说法很正常
        assertFalse(OnlineGuard.looksLikeRefusal("对不起，我不能帮你搬", "Sorry, I can't help you move it."))
        assertFalse(OnlineGuard.looksLikeRefusal("I'm unable to come tomorrow", "我明天来不了"))
        assertFalse(OnlineGuard.looksLikeRefusal("Is daddy's little girl ready?", "爸爸的小宝贝准备好了吗？"))
        assertFalse(OnlineGuard.looksLikeRefusal("登机口在哪里", "Where is the boarding gate?"))
    }
}
