package com.offlinetranslator.app

import com.offlinetranslator.app.screen.Box
import com.offlinetranslator.app.screen.ScreenItem
import com.offlinetranslator.app.screen.ScreenItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenItemsTest {
    private val screen = Box(0, 0, 1080, 2400)

    @Test
    fun containerThatRepeatsChildrenIsDropped() {
        val a = ScreenItem("Fried rice", Box(40, 300, 600, 360))
        val b = ScreenItem("Beef noodles", Box(40, 380, 600, 440))
        val outer = ScreenItem("Fried rice Beef noodles", Box(0, 280, 1080, 460))
        val got = ScreenItems.clean(listOf(outer, a, b), screen)
        assertEquals(listOf("Fried rice", "Beef noodles"), got.map { it.text })
    }

    @Test
    fun keepsContainerWithOwnText() {
        val a = ScreenItem("Add", Box(900, 300, 1040, 360))
        val outer = ScreenItem("Mango sticky rice 120 THB", Box(0, 280, 1080, 460))
        assertEquals(2, ScreenItems.clean(listOf(outer, a), screen).size)
    }

    @Test
    fun dropsOffscreenTinyAndSymbolOnly() {
        val got = ScreenItems.clean(listOf(
            ScreenItem("Below the fold", Box(0, 2500, 500, 2560)),
            ScreenItem("tiny", Box(0, 10, 100, 13)),
            ScreenItem("120.00", Box(0, 100, 200, 150)),
            ScreenItem("  Hello\n  world ", Box(0, 200, 400, 260)),
        ), screen)
        assertEquals(listOf("Hello world"), got.map { it.text })
    }

    @Test
    fun skipsPricesAndTargetLanguage() {
        val isZh = { s: String -> s.any { it.code in 0x4E00..0x9FFF } }
        assertFalse(ScreenItems.needsTranslation("$ 12.50", isZh))
        assertFalse(ScreenItems.needsTranslation("宫保鸡丁", isZh))
        assertTrue(ScreenItems.needsTranslation("Pad Thai", isZh))
        assertTrue(ScreenItems.needsTranslation("ผัดไทย", isZh))
    }

    @Test
    fun ordersNearFocusFirstAndOffscreenLast() {
        val items = listOf(
            ScreenItem("top", Box(0, 0, 100, 50)),
            ScreenItem("mid", Box(0, 940, 100, 990)),
            ScreenItem("off", Box(0, 3000, 100, 3050)),
        )
        assertEquals(listOf("mid", "top", "off"), ScreenItems.order(items, screen).map { it.text })
    }

    @Test
    fun shiftMovesOnlyInsideScrollingArea() {
        val area = Box(0, 200, 1080, 2200)
        val header = ScreenItem("Menu", Box(0, 50, 300, 120))
        val row = ScreenItem("Soup", Box(0, 1000, 300, 1060))
        val leaving = ScreenItem("Salad", Box(0, 210, 300, 270))
        val got = ScreenItems.shift(listOf(header, row, leaving), area, 0, 300)
        assertEquals(listOf("Menu", "Soup"), got.map { it.text })
        assertEquals(700, got[1].box.t)
        assertEquals(50, got[0].box.t)
    }

    @Test
    fun fitSizeShrinksUntilItFits() {
        val box = Box(0, 0, 300, 60)
        // 字号 ≥ 30 要两行，以下一行
        val size = ScreenItems.fitSize(box, 80f, 20f, 1.2f) { s -> if (s >= 30f) 2 else 1 }
        assertTrue(size in 29f..43.2f)
        assertEquals(20f, ScreenItems.fitSize(box, 80f, 20f, 1.2f) { 9 }, 0.01f)
    }

    @Test
    fun truncatedReadKeepsUnreadOldRows() {
        val old = listOf(ScreenItem("A", Box(0, 0, 100, 40)), ScreenItem("B", Box(0, 50, 100, 90)), ScreenItem("C", Box(0, 100, 100, 140)))
        val fresh = listOf(ScreenItem("A2", Box(0, 2, 100, 42)))
        val m = ScreenItems.mergeTruncated(fresh, old, newScreen = false)
        assertEquals(listOf("A2", "B", "C"), m.map { it.text })
        assertEquals(listOf("A2"), ScreenItems.mergeTruncated(fresh, old, newScreen = true).map { it.text })
    }

    @Test
    fun translationsDoNotCoverEachOther() {
        val screen = Box(0, 0, 1000, 2000)
        val a = Box(0, 100, 300, 140)      // 上一行
        val b = Box(0, 160, 300, 200)      // 紧挨着的下一行
        val c = Box(400, 100, 600, 140)    // 同一行右边
        val room = ScreenItems.room(listOf(a, b, c), screen)
        assertEquals(400 to 160, room[0])  // a 往右最多到 c，往下最多到 b
        assertEquals(1000 to 2000, room[1]) // b 下面和右边都空
        assertEquals(1000 to 2000, room[2])
        // 重叠的两块：至少保住自己原文那么大
        val d = Box(0, 100, 300, 160); val e = Box(0, 150, 300, 190)
        assertEquals(160, ScreenItems.room(listOf(d, e), screen)[0].second)
    }
}
