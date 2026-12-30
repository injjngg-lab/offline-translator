package com.offlinetranslator.app.lang.ur

import com.offlinetranslator.app.lang.shared.SpokenRules

/**
 * 乌尔都语朗读前把数字写成读法（12-30）。和电脑上的对照实现 tests/lang/ur/ur_spoken.py 逐字一样（期望值 lang/ur/spoken_expected.json，UrModuleTest 核对）。
 * MMS 乌尔都语朗读模型只认字母，数字整个跳过。0–99 每个数各有说法（查表）；百 سو（ایک سو），按南亚习惯分 ہزار（千）、لاکھ（十万）、کروڑ（千万）、ارب（十亿）；
 * 钟点 7:40 → سات بج کر چالیس منٹ、7:00 → سات بجے（原文后面本来就有 بجے 的不重复）；小数 اعشاریہ；10% → دس فیصد。
 */
object UrSpoken : SpokenRules() {
    /** 0–99 */
    private val UR = arrayOf(
        "صفر", "ایک", "دو", "تین", "چار", "پانچ", "چھ", "سات", "آٹھ", "نو",
        "دس", "گیارہ", "بارہ", "تیرہ", "چودہ", "پندرہ", "سولہ", "سترہ", "اٹھارہ", "انیس",
        "بیس", "اکیس", "بائیس", "تئیس", "چوبیس", "پچیس", "چھبیس", "ستائیس", "اٹھائیس", "انتیس",
        "تیس", "اکتیس", "بتیس", "تینتیس", "چونتیس", "پینتیس", "چھتیس", "سینتیس", "اڑتیس", "انتالیس",
        "چالیس", "اکتالیس", "بیالیس", "تینتالیس", "چوالیس", "پینتالیس", "چھیالیس", "سینتالیس", "اڑتالیس", "انچاس",
        "پچاس", "اکاون", "باون", "ترپن", "چون", "پچپن", "چھپن", "ستاون", "اٹھاون", "انسٹھ",
        "ساٹھ", "اکسٹھ", "باسٹھ", "تریسٹھ", "چونسٹھ", "پینسٹھ", "چھیاسٹھ", "سڑسٹھ", "اڑسٹھ", "انہتر",
        "ستر", "اکہتر", "بہتر", "تہتر", "چوہتر", "پچھتر", "چھہتر", "ستتر", "اٹھہتر", "اناسی",
        "اسی", "اکیاسی", "بیاسی", "تراسی", "چوراسی", "پچاسی", "چھیاسی", "ستاسی", "اٹھاسی", "نواسی",
        "نوے", "اکانوے", "بانوے", "ترانوے", "چورانوے", "پچانوے", "چھیانوے", "ستانوے", "اٹھانوے", "ننانوے",
    )
    override val digitWords = UR.copyOfRange(0, 10)
    override val pointWord = "اعشاریہ"
    override val percentWord = "فیصد"

    private fun below1000(n: Int): String {
        val out = ArrayList<String>()
        val h = n / 100
        val r = n % 100
        if (h > 0) out.add(UR[h] + " سو")
        if (r > 0) out.add(UR[r])
        return out.joinToString(" ")
    }

    override fun number(n: Long): String {
        if (n == 0L) return UR[0]
        if (n > 999_999_999_999L) return digits(n.toString())
        val out = ArrayList<String>()
        val arab = (n / 1_000_000_000L).toInt()
        if (arab > 0) out.add(below1000(arab) + " ارب")
        for ((div, name) in listOf(10_000_000L to "کروڑ", 100_000L to "لاکھ", 1000L to "ہزار")) {
            val q = (n / div % 100).toInt()
            if (q > 0) out.add(UR[q] + " " + name)
        }
        if (n % 1000 > 0) out.add(below1000((n % 1000).toInt()))
        return out.joinToString(" ")
    }

    override fun clock(h: Int, m: Int): String =
        if (m == 0) UR[h] + " بجے" else UR[h] + " بج کر " + UR[m] + " منٹ"

    // 原文本来就写了“7:00 بجے”：念成 سات بجے بجے 会重复，去掉一个
    override fun tidy(t: String): String = t.replace(" بجے بجے", " بجے").replace(" منٹ بجے", " منٹ")
}
