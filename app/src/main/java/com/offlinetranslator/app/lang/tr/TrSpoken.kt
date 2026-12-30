package com.offlinetranslator.app.lang.tr

import com.offlinetranslator.app.lang.shared.SpokenRules

/**
 * 土耳其语朗读前把数字写成读法（12-30）。和电脑上的对照实现 tests/lang/tr/tr_spoken.py 逐字一样（期望值 lang/tr/spoken_expected.json，TrModuleTest 核对）。
 * 数词按正字法分开写（1250 → bin iki yüz elli，100 → yüz，1000 → bin）；钟点 7:40 → yedi kırk、7:30 → yedi buçuk、7:05 → yedi sıfır beş；
 * 小数 virgül；百分比写在前面（%10、10% → yüzde on）。
 */
object TrSpoken : SpokenRules() {
    private val ONES = arrayOf("", "bir", "iki", "üç", "dört", "beş", "altı", "yedi", "sekiz", "dokuz")
    private val TENS = arrayOf("", "on", "yirmi", "otuz", "kırk", "elli", "altmış", "yetmiş", "seksen", "doksan")
    override val digitWords = arrayOf("sıfır") + ONES.copyOfRange(1, 10)
    override val pointWord = "virgül"
    override val percentWord = "yüzde"
    override val percentBefore get() = true

    private fun below1000(n: Int): String {
        val out = ArrayList<String>()
        val h = n / 100
        val r = n % 100
        if (h > 0) out.add(if (h == 1) "yüz" else ONES[h] + " yüz")
        if (r >= 10) out.add(TENS[r / 10])
        if (r % 10 > 0) out.add(ONES[r % 10])
        return out.joinToString(" ")
    }

    override fun number(n: Long): String {
        if (n == 0L) return "sıfır"
        if (n > 999_999_999_999L) return digits(n.toString())
        val out = ArrayList<String>()
        for ((div, name) in listOf(1_000_000_000L to "milyar", 1_000_000L to "milyon", 1000L to "bin")) {
            val q = (n / div % 1000).toInt()
            if (q > 0) out.add(if (div == 1000L && q == 1) name else below1000(q) + " " + name)
        }
        if (n % 1000 > 0) out.add(below1000((n % 1000).toInt()))
        return out.joinToString(" ")
    }

    override fun clock(h: Int, m: Int): String {
        val head = number(h.toLong())
        return when {
            m == 0 -> head
            m == 30 -> "$head buçuk"
            else -> head + " " + (if (m < 10) "sıfır " + ONES[m] else number(m.toLong()))
        }
    }
}
