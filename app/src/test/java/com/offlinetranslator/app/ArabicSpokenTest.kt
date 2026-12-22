package com.offlinetranslator.app

import com.offlinetranslator.app.tts.ArabicSpoken
import org.junit.Assert.assertEquals
import org.junit.Test

/** 阿拉伯语朗读前展开数字/编号（D-001A：Supertonic 念阿拉伯数字和拉丁字母几乎全错） */
class ArabicSpokenTest {
    private fun v(s: String) = ArabicSpoken.verbalize(s)

    @Test
    fun flightAndGate() {
        assertEquals("رحلتي رقم إي كيه ثلاثمئة وسبعة إلى دبي، البوابة بي اثنا عشر.", v("رحلتي رقم EK 307 إلى دبي، البوابة B12."))
    }

    @Test
    fun timesPricesDecimalsPhones() {
        assertEquals("الصعود الساعة تسعة وخمسة وأربعون دقيقة", v("الصعود الساعة 9:45"))
        assertEquals("الساعة سبعة والنصف", v("7:30"))
        assertEquals("السعر ألف ومئتان وخمسون درهم", v("السعر 1,250 درهم"))
        assertEquals("الحرارة ثمانية وثلاثون فاصلة خمسة", v("الحرارة 38.5"))
        assertEquals("اتصل على صفر خمسة صفر واحد اثنان ثلاثة أربعة خمسة ستة سبعة", v("اتصل على 0501234567"))
        assertEquals("غرفة أربعمئة واثنا عشر", v("غرفة ٤١٢"))
    }

    @Test
    fun numberWords() {
        assertEquals("واحد وعشرون", ArabicSpoken.number(21))
        assertEquals("ألفان وستة وعشرون", ArabicSpoken.number(2026))
        assertEquals("أحد عشر ألف", ArabicSpoken.number(11000))
        assertEquals("ثلاثة ملايين", ArabicSpoken.number(3_000_000))
        assertEquals("بدون أرقام", v("بدون أرقام"))
    }
}
