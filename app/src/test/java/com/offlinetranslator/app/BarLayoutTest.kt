package com.offlinetranslator.app

import androidx.compose.ui.unit.dp
import com.offlinetranslator.app.ui.BarItem
import com.offlinetranslator.app.ui.barButtonsWidth
import com.offlinetranslator.app.ui.barItems
import com.offlinetranslator.app.ui.PaneFit
import com.offlinetranslator.app.ui.barSlots
import com.offlinetranslator.app.ui.listenShort
import com.offlinetranslator.app.ui.paneFit
import com.offlinetranslator.app.ui.shortLangName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 顶栏放得下几个按钮（用户 12-25 真机截图：加了旁听按钮后顶栏挤坏） */
class BarLayoutTest {
    @Test
    fun neverMoreThanFits() {
        for (w in 40..600) {
            val n = barSlots(w.dp)
            assertTrue("$w dp 放 $n 个加“更多”放不下", w < 84 || barButtonsWidth(n + 1) <= w.dp)
        }
    }

    /** 用户那台手机：屏宽 384dp、字体 1.2 倍，语言胶囊约 181dp，右边剩约 178dp */
    @Test
    fun userPhone() {
        assertEquals(setOf(BarItem.MODE, BarItem.PHOTO, BarItem.LISTEN), barItems(barSlots(178.dp), listenOn = false, flip = false))
    }

    /** 正开着的模式一定看得到，才找得到怎么退出 */
    @Test
    fun activeModeStays() {
        assertTrue(BarItem.LISTEN in barItems(1, listenOn = true, flip = false))
        assertTrue(BarItem.FLIP in barItems(1, listenOn = false, flip = true))
    }

    @Test
    fun shortNamesKeepTheTellingPart() {
        assertEquals("Trung", shortLangName("Tiếng Trung"))
        assertEquals("อังกฤษ", shortLangName("ภาษาอังกฤษ"))
        assertEquals("ລາວ", shortLangName("ພາສາລາວ"))
        assertEquals("老挝语", shortLangName("老挝语"))
        assertEquals("English", shortLangName("English"))
    }

    @Test
    fun paneDropsExtrasBeforeSquashingButton() {
        // 用户手机：大按钮、提示、朗读开关都在
        assertEquals(PaneFit(bigMic = true, coach = true, chip = true, header = true), paneFit(320.dp, 1.2f, tools = true, chip = true))
        // 外语提示排两行就放不下了：收掉提示，保住朗读开关
        assertEquals(PaneFit(bigMic = true, coach = false, chip = true, header = true), paneFit(320.dp, 1.2f, tools = true, chip = true, coachLines = 2))
        // 窄屏大字体：小按钮，不出提示气泡
        val narrow = paneFit(205.dp, 1.5f, tools = true, chip = true)
        assertTrue(!narrow.bigMic && !narrow.coach && narrow.header)
        // 分屏：再收掉朗读开关
        val split = paneFit(135.dp, 1.2f, tools = true, chip = true)
        assertTrue(!split.bigMic && !split.chip)
    }

    @Test
    fun listenPageGoesShortOnlyWhenShort() {
        assertTrue(!listenShort(853.dp, 1.2f))
        assertTrue(listenShort(441.dp, 1.2f))
        assertTrue(listenShort(640.dp, 1.5f))
    }
}
