package com.offlinetranslator.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.EnSound
import com.offlinetranslator.app.mt.NewWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 新词表、英语读音纠错在手机上真能加载（D-004W）：安卓的正则是 ICU，和电脑上的 Java 不完全一样，
 * 电脑单测过了手机上也可能编不过（12-23 查出 (?U) 写法在手机上报错，整张新词表加载失败）。
 * 这里用 App 自带的词表在模拟器上走一遍：加载、查词、纠错、生词占位。
 */
@RunWith(AndroidJUnit4::class)
class LexiconDeviceTest {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun newWordsAndEnSoundLoadOnDevice() {
        val text = ctx.assets.open("lexicon/new_words.json").bufferedReader().use { it.readText() }
        val nw = NewWords.parse(text)
        assertTrue("新词表条数 ${nw.size}", nw.size > 8000)
        NewWords.load(ctx)
        assertNull("新词表加载出错：${NewWords.loadError}", NewWords.loadError)
        assertTrue(nw.lookup("我昨晚看团播看到两点", Lang.ZH, Lang.EN).isNotEmpty())
        EnSound.load(ctx)
        assertTrue("英语词频表没加载", EnSound.loaded)
        assertEquals("We watched a tuanbo live stream last night.", nw.fixAsr("We watched a Twan Bull live stream last night.", Lang.EN))
        assertEquals("The douyin livestream had big tips.", nw.fixAsr("The pornogium livestream had big tips.", Lang.EN))
        assertEquals("I had a twin bowl of soup for lunch.", nw.fixAsr("I had a twin bowl of soup for lunch.", Lang.EN))
        assertEquals("The XQZ livestream had big tips.", EnSound.oovMask("The pornogium livestream had big tips.").first)
    }
}
