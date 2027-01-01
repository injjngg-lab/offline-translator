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

    /** 真机上的原句：mate 听成 Nate、in bulk 听成 in both、maps apps 多了逗号 */
    @Test
    fun commonMishearings() {
        assertEquals(
            "Listen, mate, I'm going to give it to you quick and messy like real life.",
            EnglishAsrFixer.fix("Listen, Nate, I'm going to give it to you quick and messy like real life."),
        )
        assertEquals("Cheers, mate.", EnglishAsrFixer.fix("Cheers Nate."))
        assertEquals(
            "his cousin in Leeds swears by buying in bulk only on Tuesdays.",
            EnglishAsrFixer.fix("his cousin in Leeds swears by buying in both only on Tuesdays."),
        )
        assertEquals(
            "this whole rant about how maps apps make people lazy.",
            EnglishAsrFixer.fix("this whole rant about how maps, apps make people lazy."),
        )
        // 真有人叫 Nate、真的是 both 的时候不动
        same("Hey, Nate, how are you?")
        same("Thanks, Nate.")
        same("I met Nate yesterday.")
        same("We buy in both stores.")
        same("You can buy it in both of them.")
        same("They sell in both the US and Canada.")
        same("I like maps, apps and games.".replace("maps, apps", "maps and apps"))
    }

    @Test
    fun mishearingsFromDateChat() {
        // 真机 12-14 第一、二组
        assertEquals("when you said you like being told what to do, joke or not. both Priya",
            EnglishAsrFixer.fix("when you said you like being told what to do, Jo or not. both Priya"))
        assertEquals("I was gonna come over, but you were with the manager",
            EnglishAsrFixer.fix("I was gonna to come over, but you were with the manager"))
        assertEquals("Why'd you ask", EnglishAsrFixer.fix("Whyd you ask"))
        // 不相干的不动
        assertEquals("Jo or Ann, not both", EnglishAsrFixer.fix("Jo or Ann, not both"))
        assertEquals("I'm going to go", EnglishAsrFixer.fix("I'm going to go"))
    }

    @Test
    fun echoedSyllablesAreDropped() {
        // 真机 12-14：词尾音节被听成两遍
        assertEquals("you were with the manager, and I didn't want to barge in",
            EnglishAsrFixer.fix("you were with the managerger, and I didn't want to barge in"))
        assertEquals("Max, you live in a flat, exactly wild night for the dog",
            EnglishAsrFixer.fix("Max, you live in a flat, exactlyly wild night for the dog"))
        assertEquals("if we end up going home together", EnglishAsrFixer.fix("if we end up goinging home together"))
        assertEquals("just a kiss tonight without it being a whole thing",
            EnglishAsrFixer.fix("just a kiss tonight night without it being a whole thing"))
        // 本来就是这样写的词不动
        for (s in listOf("She was bringing snacks", "a swinging door", "the murderer ran", "a banana split",
                "that hat is mine", "night night, sleep well", "I miss him, missing him", "the singing was nice",
                "somewhere where it's warm", "it's somewhere here", "cringing at it")) {
            assertEquals(s, EnglishAsrFixer.fix(s))
        }
    }

    @Test
    fun strayCommaAfterNegationIsDropped() {
        // 真机 12-25：否定词后顿一下被打了逗号，快模型把意思翻反
        assertEquals("because he isn't a famous singer. He is a teacher", EnglishAsrFixer.fix("because he isn't, a famous singer. He is a teacher"))
        assertEquals("The hotel isn't a long walk from here", EnglishAsrFixer.fix("The hotel isn't, a long walk from here"))
        assertEquals("He's not a bad guy", EnglishAsrFixer.fix("He's not, a bad guy"))
        // 逗号本来就该有的不动
        for (s in listOf("If it isn't, a new one costs twenty dollars", "He isn't, but a friend is", "It isn't, is it?", "No, it's not, thanks",
            "It's not, a coffee costs eight dollars", "He's not, a friend told me, coming tonight", "No, I'm not, a bit tired",
            "Some are not, a guide will tell you which", "When it isn't, a light flashes")) {
            assertEquals(s, EnglishAsrFixer.fix(s))
        }
    }
}
