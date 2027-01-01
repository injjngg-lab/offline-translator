package com.offlinetranslator.app.lang.shared

import com.offlinetranslator.app.core.Lang

/**
 * 阿拉伯字母（阿拉伯语、波斯语、乌尔都语共用一套，只存一份，三个语言模块引用）：打字猜语言时按各自特有的字母再分（12-30）。
 */
object ArabicScript {
    val RANGES: List<IntRange> = listOf(0x0600..0x06FF, 0x0750..0x077F, 0x08A0..0x08FF, 0xFB50..0xFDFF, 0xFE70..0xFEFF)

    /** 乌尔都语才用的字母（ٹ ڈ ڑ ں ے ۓ ہ ھ） */
    private val UR_MARKS = Regex("[\\u0679\\u0688\\u0691\\u06BA\\u06D2\\u06D3\\u06C1\\u06BE]")
    /** 波斯语、乌尔都语用、阿拉伯语不用的字母（پ چ ژ گ，和波斯写法的 ی ک） */
    private val FA_MARKS = Regex("[\\u067E\\u0686\\u0698\\u06AF\\u06CC\\u06A9]")
    /** 阿拉伯语才用的写法（ة、阿拉伯写法的 ي ك、ى） */
    private val AR_MARKS = Regex("[\\u0629\\u064A\\u0643\\u0649]")

    /**
     * 有乌尔都语特有字母就是乌尔都语；有波斯语字母（乌尔都语也用）、没有阿拉伯语写法的是波斯语；其余阿拉伯语。
     * 短句看不出时，[prefer] 里有这三种之一的按它（通常是这次对话选的语言）。
     */
    fun resolve(text: String, prefer: List<Lang>): Lang {
        val ur = UR_MARKS.findAll(text).count()
        val fa = FA_MARKS.findAll(text).count()
        val ar = AR_MARKS.findAll(text).count()
        val pref = prefer.firstOrNull { it == Lang.AR || it == Lang.FA || it == Lang.UR }
        return when {
            ur > 0 -> Lang.UR
            fa > ar -> if (pref == Lang.UR) Lang.UR else Lang.FA
            ar > 0 -> Lang.AR
            else -> pref ?: Lang.AR
        }
    }
}
