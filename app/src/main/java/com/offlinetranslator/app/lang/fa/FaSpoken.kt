package com.offlinetranslator.app.lang.fa

import com.offlinetranslator.app.lang.shared.SpokenRules

/**
 * 波斯语朗读前把数字写成读法（12-30）。和电脑上的对照实现 tests/lang/fa/fa_spoken.py 逐字一样（期望值 lang/fa/spoken_expected.json，FaModuleTest 核对）。
 * MMS 波斯语朗读模型只认字母，数字整个跳过。各位之间用 « و »（هزار و دویست و پنجاه）；1000 → هزار，1000000 → یک میلیون；
 * 钟点 7:40 → هفت و چهل دقیقه、7:30 → هفت و نیم；小数 ممیز；10% → ده درصد。
 */
object FaSpoken : SpokenRules() {
    private val ONES = arrayOf("", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه")
    private val TEENS = arrayOf("ده", "یازده", "دوازده", "سیزده", "چهارده", "پانزده", "شانزده", "هفده", "هجده", "نوزده")
    private val TENS = arrayOf("", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود")
    private val HUNDREDS = arrayOf("", "صد", "دویست", "سیصد", "چهارصد", "پانصد", "ششصد", "هفتصد", "هشتصد", "نهصد")
    private const val AND = " و "
    override val digitWords = arrayOf("صفر") + ONES.copyOfRange(1, 10)
    override val pointWord = "ممیز"
    override val percentWord = "درصد"

    private fun below1000(n: Int): String {
        val out = ArrayList<String>()
        val h = n / 100
        val r = n % 100
        if (h > 0) out.add(HUNDREDS[h])
        when {
            r >= 20 -> out.add(TENS[r / 10] + (if (r % 10 > 0) AND + ONES[r % 10] else ""))
            r >= 10 -> out.add(TEENS[r - 10])
            r > 0 -> out.add(ONES[r])
        }
        return out.joinToString(AND)
    }

    override fun number(n: Long): String {
        if (n == 0L) return "صفر"
        if (n > 999_999_999_999L) return digits(n.toString())
        val out = ArrayList<String>()
        for ((div, name) in listOf(1_000_000_000L to "میلیارد", 1_000_000L to "میلیون", 1000L to "هزار")) {
            val q = (n / div % 1000).toInt()
            if (q > 0) out.add(if (div == 1000L && q == 1) name else below1000(q) + " " + name)
        }
        if (n % 1000 > 0) out.add(below1000((n % 1000).toInt()))
        return out.joinToString(AND)
    }

    override fun clock(h: Int, m: Int): String {
        val head = number(h.toLong())
        return when (m) {
            0 -> head
            30 -> "$head و نیم"
            else -> head + AND + number(m.toLong()) + " دقیقه"
        }
    }
}
