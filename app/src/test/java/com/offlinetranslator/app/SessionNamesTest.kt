package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.SessionNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** J6：点原文改人名后，本次对话后面自动换成改过的写法 */
class SessionNamesTest {
    // 测试用的小拼音表（App 里用 ChineseHomophoneFixer 的拼音表）
    private val py = mapOf('张' to "zhang", '章' to "zhang", '伟' to "wei", '维' to "wei", '玮' to "wei", '我' to "wo",
        '叫' to "jiao", '是' to "shi", '同' to "tong", '事' to "shi")
    private val names = SessionNames { s -> s.map { py[it] ?: return@SessionNames null } }

    @Test
    fun learnsReplacedNameChinese() {
        val got = names.learn("我同事章维明天到", "我同事张伟明天到", Lang.ZH)
        assertEquals(listOf(SessionNames.Name(Lang.ZH, "章维", "张伟")), got)
        assertEquals("张伟说他到了", names.apply("章维说他到了", Lang.ZH))
        // 同音别的写法也换
        assertEquals("我是张伟", names.apply("我是张玮", Lang.ZH))
        // 别的语言不动
        assertEquals("章维", names.apply("章维", Lang.JA))
    }

    @Test
    fun ignoresPureInsertionAndTinySpans() {
        val n = SessionNames()
        assertTrue(n.learn("we go tomorrow", "we go there tomorrow", Lang.EN).isEmpty())
        assertTrue(n.learn("I am A", "I am B", Lang.EN).isEmpty())
    }

    @Test
    fun englishWholeWordAndCloseSpelling() {
        val n = SessionNames()
        n.learn("I'm meeting Jon Smyth at the hotel", "I'm meeting John Smith at the hotel", Lang.EN)
        assertEquals(listOf("Jon Smyth" to "John Smith"), n.all.map { it.wrong to it.right })
        assertEquals("Tell John Smith I'm late", n.apply("Tell Jon Smyth I'm late", Lang.EN))
        assertEquals("Hi John Smith!", n.apply("Hi John Smit!", Lang.EN))
        // 普通词不被换
        assertEquals("Join the smith shop", n.apply("Join the smith shop", Lang.EN))
    }

    @Test
    fun vietnameseNameReplacedExactly() {
        val n = SessionNames()
        n.learn("anh Tuan den roi", "anh Tuấn đến rồi", Lang.VI)
        assertEquals("anh Tuấn đến rồi nhé", n.apply("anh Tuan den roi nhé", Lang.VI))
    }

    @Test
    fun newestWinsAndCapped() {
        val n = SessionNames()
        n.learn("见老王", "见老黄", Lang.ZH)
        n.learn("见老黄", "见老汪", Lang.ZH)
        assertEquals("见老汪", n.apply("见老王", Lang.ZH))
        for (i in 0 until 60) n.learn("A$i 号", "B$i 号", Lang.EN)
        assertTrue(n.all.size <= SessionNames.MAX)
    }
}
