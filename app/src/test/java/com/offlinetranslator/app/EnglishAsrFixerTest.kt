package com.offlinetranslator.app

import com.offlinetranslator.app.asr.EnglishAsrFixer
import org.junit.Assert.assertEquals
import org.junit.Test

class EnglishAsrFixerTest {
    private fun same(s: String) = assertEquals(s, EnglishAsrFixer.fix(s))

    /** 真机上的原句：six-forty 被识别成 640，翻译成“在640号上” */
    @Test
    fun spokenTimesBecomeClockTimes() {
        assertEquals(
            "you're still on the 6:40. If it's New York JFK, that one's been pushed back to 7:15 and the gates changed twice since lunch.",
            EnglishAsrFixer.fix("you're still on the 640. If it's New York JFK, that one's been pushed back to 715 and the gates changed twice since lunch."),
        )
        assertEquals(
            "Gate 30. 13 was this morning. 33 is Boston and you'll want to be at 30 by 6:10. 6:40 is when the plane leaves. Okay, gate 30 by 6:10.",
            EnglishAsrFixer.fix("Gate 30. 13 was this morning. 33 is Boston and you'll want to be at 30 by 610. 640 is when the plane leaves. Okay, gate 30 by 610."),
        )
        assertEquals("The train leaves at 11:45 and gets in at 1:05.", EnglishAsrFixer.fix("The train leaves at 1145 and gets in at 105."))
        assertEquals("Be there by 9:30 pm.", EnglishAsrFixer.fix("Be there by 930 pm."))
        // 同一段话里认定是时间的数字，后面单独再出现也改
        assertEquals("Meet me at 5:45. 5:45, don't forget.", EnglishAsrFixer.fix("Meet me at 545. 545, don't forget."))
    }

    /** 编号、数量、价钱、年份、门牌不能动 */
    @Test
    fun ordinaryNumbersAreLeftAlone() {
        same("Flight 462 to Chicago, now boarding at gate 12.")
        same("My bag tag ends in 2816. I've got 2861 here.")
        same("It's at 215 Main Street.")
        same("We should be done by 2030.")
        same("The room is 315 and the code is 1145.")
        same("It costs 250 dollars.")
        same("We're at 350 degrees.")
        same("There were 640 people on the 640 bus route.".replace("on the 640 bus", "on bus 640"))
        same("Be there by 600.")
        same("Flight 640 is when I met her.")
        same("He was born in 1215.")
    }

    @Test
    fun ohare() {
        assertEquals(
            "this is a revised boarding announcement for Flight 462 with service to Chicago O'Hare. Now invited to continue boarding through Gate 12.",
            EnglishAsrFixer.fix("this is a revised boarding announcement for Flight 462 with service to Chicago or Hare. Now invited to continue boarding through Gate 12."),
        )
        assertEquals("We land at O'Hare airport.", EnglishAsrFixer.fix("We land at oh hare airport."))
        same("Do you want Chicago or Houston?")
    }
}
