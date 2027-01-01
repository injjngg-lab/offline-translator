package com.offlinetranslator.app

import com.offlinetranslator.app.tts.RussianSpoken
import org.junit.Assert.assertEquals
import org.junit.Test

/** 俄语朗读前把数字写成词（D-001R）：只影响念的声音，屏幕上的译文不变 */
class RussianSpokenTest {
    private fun v(s: String) = RussianSpoken.verbalize(s)

    @Test fun cardinals() {
        assertEquals("ноль", RussianSpoken.number(0))
        assertEquals("двадцать один", RussianSpoken.number(21))
        assertEquals("сто двенадцать", RussianSpoken.number(112))
        assertEquals("одна тысяча", RussianSpoken.number(1000))
        assertEquals("две тысячи двадцать шесть", RussianSpoken.number(2026))
        assertEquals("пять тысяч", RussianSpoken.number(5000))
        assertEquals("тридцать одна тысяча", RussianSpoken.number(31000))
        assertEquals("одиннадцать тысяч", RussianSpoken.number(11000))
        assertEquals("один миллион пятьсот тысяч", RussianSpoken.number(1_500_000))
        assertEquals("три миллиарда", RussianSpoken.number(3_000_000_000))
    }

    @Test fun clockDecimalAndText() {
        assertEquals("Поезд в семь сорок.", v("Поезд в 7:40."))
        assertEquals("Встречаемся в девять.", v("Встречаемся в 9:00."))
        assertEquals("Температура тридцать восемь и пять.", v("Температура 38,5."))
        assertEquals("Это стоит пятьсот рублей.", v("Это стоит 500 рублей."))
        assertEquals("Без цифр.", v("Без цифр."))
    }
}
