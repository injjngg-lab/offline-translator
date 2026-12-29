package com.offlinetranslator.app

import com.offlinetranslator.app.asr.FreshTail
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.LiveDraft
import org.junit.Assert.assertEquals
import org.junit.Test

/** D-013D：刚说出口的最后一两个字先不上屏；开头一个字换了认法不整段重来 */
class FreshTailTest {
    @Test
    fun countsOnlyWhatWasJustSaid() {
        val zh = arrayOf("我", "之", "前", "也", "看", "过")
        val t = floatArrayOf(0.2f, 0.4f, 0.6f, 0.8f, 1.0f, 1.3f)
        assertEquals(1, FreshTail.count(zh, t, 1.5f, Lang.ZH))
        assertEquals(0, FreshTail.count(zh, t, 1.9f, Lang.ZH))   // 停下来了：最后一个字照常显示
        assertEquals(0, FreshTail.count(zh, FloatArray(0), 1.5f, Lang.ZH))   // 模型给不出时刻
        assertEquals(0, FreshTail.count(emptyArray(), FloatArray(0), 1.5f, Lang.ZH))
        // 英语、日语只等 0.2 秒
        assertEquals(0, FreshTail.count(arrayOf("今", "日"), floatArrayOf(0.4f, 0.75f), 1.0f, Lang.JA))
        assertEquals(1, FreshTail.count(arrayOf("今", "日"), floatArrayOf(0.4f, 0.85f), 1.0f, Lang.JA))
        // 英语：词的后半截还新，整个词算新；标点不算
        val en = arrayOf(" It", "'", "s", " me", "s", "m", "er", "it", "e")
        val e = floatArrayOf(0.4f, 0.5f, 0.55f, 1.4f, 1.5f, 1.6f, 1.7f, 1.8f, 1.9f)
        assertEquals(1, FreshTail.count(en, e, 2.0f, Lang.EN))
    }

    @Test
    fun onlyWordsAfterTheCutAreKept() {
        val k = arrayOf(" the", " tri", "bal", " chief", ".", " Then", " he")
        val t = floatArrayOf(0.2f, 0.9f, 1.48f, 1.7f, 1.9f, 2.1f, 2.4f)
        assertEquals("chief. Then he", FreshTail.after(k, t, 1.5f, Lang.EN))   // tribal 从切口前开始：归上一段
        assertEquals("", FreshTail.after(k, t, 3f, Lang.EN))
        assertEquals("开放", FreshTail.after(arrayOf("点", "开", "放"), floatArrayOf(1.2f, 1.5f, 1.7f), 1.5f, Lang.ZH))
    }

    @Test
    fun freshWordIsHeldThenShown() {
        val d = LiveDraft(Lang.ZH, Lang.EN)
        d.feed("我好像之前也看过", fresh = 1)
        assertEquals("我好像之前也看", d.latest)
        d.feed("我好像之前也看周星驰", fresh = 1)
        assertEquals("我好像之前也看周星", d.latest)
        d.feed("我好像之前也看周星驰")
        assertEquals("我好像之前也看周星驰", d.latest)
        d.feed("我好像之前也看周星驰演的", fresh = 1)
        d.reveal()   // 切出去：藏着的补上
        assertEquals("我好像之前也看周星驰演的", d.latest)
        val one = LiveDraft(Lang.ZH, Lang.EN)
        one.feed("我", fresh = 1)
        assertEquals("", one.latest)
    }

    @Test
    fun translationStillGetsEverything() {
        val a = LiveDraft(Lang.ZH, Lang.EN)
        val b = LiveDraft(Lang.ZH, Lang.EN)
        for (s in listOf("我们今天下午", "我们今天下午去公园", "我们今天下午去公园散步，然后")) {
            assertEquals(a.feed(s).tail, b.feed(s, fresh = 1).tail)
            assertEquals(a.source, b.source)
        }
    }

    @Test
    fun firstCharacterChangeDoesNotRestart() {
        val d = LiveDraft(Lang.ZH, Lang.EN)
        d.feed("啊熊出没的那个电影我看")
        d.feed("哦熊出没的那个电影我也看就是")
        assertEquals("啊熊出没的那个电影我也看就是", d.latest)
        // 真换了一段话：照新的
        d.feed("今天天气怎么样啊大家好吗要不要出去走走")
        assertEquals("今天天气怎么样啊大家好吗要不要出去走走", d.latest)
    }
}
