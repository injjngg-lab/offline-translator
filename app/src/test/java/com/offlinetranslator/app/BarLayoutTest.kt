package com.offlinetranslator.app

import androidx.compose.ui.unit.dp
import com.offlinetranslator.app.ui.BarItem
import com.offlinetranslator.app.ui.barButtonsWidth
import com.offlinetranslator.app.ui.barItems
import com.offlinetranslator.app.ui.PaneFit
import com.offlinetranslator.app.ui.barSlots
import com.offlinetranslator.app.ui.DEFAULT_BAR
import com.offlinetranslator.app.ui.parseBar
import com.offlinetranslator.app.ui.dropdownLangs
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.ui.barToString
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

    /** 顶栏自定义（用户 12-27）：照用户排的顺序放，放不下的从后面收；没设过=默认；存取来回一样 */
    @Test
    fun customBarOrder() {
        val mine = listOf(BarItem.SPEAK, BarItem.PHOTO, BarItem.CAPTION, BarItem.MODE)
        assertEquals(listOf(BarItem.SPEAK, BarItem.PHOTO, BarItem.CAPTION), barItems(3, false, false, mine).toList())
        // 面对面开着但用户没挑它：顶替最后一个位置，方便退出，个数不变、前面不动
        assertEquals(listOf(BarItem.SPEAK, BarItem.FLIP), barItems(2, false, true, mine).toList())
        assertEquals(listOf(BarItem.SPEAK, BarItem.PHOTO, BarItem.CAPTION, BarItem.MODE, BarItem.LISTEN), barItems(9, true, false, mine).toList())
        // 用户 12-31：进旁听/耳机同传后顶栏按钮个数、顺序和平时一样（以前少了说话方式、旁听挪到最前）
        for (slots in 3..6) assertEquals(barItems(slots, false, false).toList(), barItems(slots, true, false).toList())
        for (slots in 4..6) assertEquals(barItems(slots, false, false).toList(), barItems(slots, false, true).toList())
        // 用户那台手机放 3 个：面对面时 说话方式、拍照 不动，最后一个换成面对面
        assertEquals(listOf(BarItem.MODE, BarItem.PHOTO, BarItem.FLIP), barItems(3, false, true).toList())
        // 开着的模式排在放不下的位置：顶替最后一个能放的位置，个数不变
        assertEquals(listOf(BarItem.MODE, BarItem.LISTEN), barItems(2, true, false).toList())
        assertEquals(DEFAULT_BAR, parseBar(null))
        assertEquals(emptyList<BarItem>(), parseBar(""))
        assertEquals(listOf(BarItem.PHOTO, BarItem.MODE), parseBar("PHOTO,OLD_GONE,MODE,PHOTO"))
        assertEquals(mine, parseBar(barToString(mine)))
        // 默认：说话方式、拍照、旁听、面对面（R125 嘈杂环境开关默认在对话页底下那排，不占顶栏；设置里可以加到顶栏）
        assertEquals(listOf(BarItem.MODE, BarItem.PHOTO, BarItem.LISTEN, BarItem.FLIP), barItems(9, false, false).toList())
        assertEquals(listOf(BarItem.NOISY, BarItem.MODE), barItems(2, false, false, listOf(BarItem.NOISY, BarItem.MODE, BarItem.PHOTO)).toList())
    }

    /** 顶上语言列表（用户 12-28）：常用的在前，再补最常用的几种（中英越泰老挝日韩）里没勾的，不重复 */
    @Test
    fun langDropdown() {
        val l = dropdownLangs(setOf(Lang.ZH, Lang.EN, Lang.AR), Lang.EN)
        assertEquals(listOf(Lang.ZH, Lang.EN, Lang.AR), l.filter { it.second }.map { it.first })
        assertEquals(listOf(Lang.VI, Lang.TH, Lang.LO, Lang.JA, Lang.KO), l.filter { !it.second }.map { it.first })
        assertEquals(l.size, l.map { it.first }.toSet().size)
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
