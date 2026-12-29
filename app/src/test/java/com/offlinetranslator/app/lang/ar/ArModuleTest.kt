package com.offlinetranslator.app.lang.ar

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.LiveDraft
import com.offlinetranslator.app.core.TurnWindow
import com.offlinetranslator.app.lang.Langs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 阿拉伯语模块的钩子（D-001AR）：否定词把关、从右往左、草稿断句认阿拉伯文标点 */
class ArModuleTest {
    @Test
    fun registeredAndRightToLeft() {
        assertEquals(ArModule, Langs.of(Lang.AR))
        assertTrue(Langs.of(Lang.AR).rtl)
    }

    @Test
    fun negationWordsAreWholeWords() {
        val neg = ArModule.negation
        fun n(s: String) = neg.findAll(s).count()
        assertEquals(1, n("أنا لا أريد هذا"))
        assertEquals(1, n("مش عايز"))
        assertEquals(1, n("ولم يأتِ أحد"))
        assertEquals(1, n("ما بعرف حدا هون"))
        assertEquals(0, n("السلام عليكم"))      // السلام 里的 لا 不算
        assertEquals(0, n("ماشي يا باشا"))      // ماشي 里的 ما 不算
        assertEquals(0, n("المشكلة كبيرة"))
    }

    @Test
    fun reRecognitionMayNotDropNegation() {
        // 整轮重识别把“我不要这个”改成“我要这个”（否定词少了）→ 换回原来的；别的改动照用新的
        val old = "أنا لا أريد هذا الطبق"
        assertEquals(old, TurnWindow.keepStable("أنا أريد هذا الطبق", listOf(old), Lang.AR))
        assertEquals("أنا لا أريد هذا الطبق الحار", TurnWindow.keepStable("أنا لا أريد هذا الطبق الحار", listOf(old), Lang.AR))
    }

    @Test
    fun draftBreaksKnowArabicPunctuation() {
        assertTrue('؟' in LiveDraft.SENTENCE_BREAKS)
        "؟،؛".forEach { assertTrue(it in LiveDraft.breaksFor(Lang.AR)) }
        assertFalse('،' in LiveDraft.SENTENCE_BREAKS)
    }
}
