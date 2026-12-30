package com.offlinetranslator.app.lang.it

import com.offlinetranslator.app.lang.shared.SpokenRules

/**
 * 意大利语朗读前把数字写成读法（12-30）。和电脑上的对照实现 tests/lang/it/it_spoken.py 逐字一样（期望值 lang/it/spoken_expected.json，ItModuleTest 核对）。
 * 数词连写（1250 → milleduecentocinquanta），venti/trenta… 碰到 uno、otto 去掉尾元音（ventuno、ventotto），尾巴是 tre 的合成数写 tré
 * （ventitré、centotré、milletré），cento 碰到 otto/ottanta 去掉 o（centotto）；百万以上分开写（un milione duecentomila）；
 * 钟点 7:40 → sette e quaranta、7:30 → sette e mezza、7:15 → sette e un quarto；小数 virgola；10% → dieci per cento。
 */
object ItSpoken : SpokenRules() {
    private val UNITS = arrayOf("zero", "uno", "due", "tre", "quattro", "cinque", "sei", "sette", "otto", "nove", "dieci", "undici", "dodici",
        "tredici", "quattordici", "quindici", "sedici", "diciassette", "diciotto", "diciannove")
    private val TENS = arrayOf("", "", "venti", "trenta", "quaranta", "cinquanta", "sessanta", "settanta", "ottanta", "novanta")
    override val digitWords = UNITS.copyOfRange(0, 10)
    override val pointWord = "virgola"
    override val percentWord = "per cento"

    private fun below100(n: Int): String {
        if (n < 20) return UNITS[n]
        val u = n % 10
        var w = TENS[n / 10]
        if (u == 1 || u == 8) w = w.dropLast(1)
        if (u == 3) return w + "tré"
        return w + (if (u > 0) UNITS[u] else "")
    }

    private fun below1000(n: Int): String {
        val h = n / 100
        val r = n % 100
        var s = if (h > 0) (if (h == 1) "cento" else UNITS[h] + "cento") else ""
        if (r == 0) return s
        if (h > 0 && (r / 10 == 8 || r == 8)) s = s.dropLast(1)
        return s + below100(r)
    }

    override fun number(n: Long): String {
        if (n == 0L) return "zero"
        if (n > 999_999_999_999L) return digits(n.toString())
        val out = ArrayList<String>()
        for ((div, names) in listOf(1_000_000_000L to ("un miliardo" to "miliardi"), 1_000_000L to ("un milione" to "milioni"))) {
            val q = (n / div % 1000).toInt()
            if (q > 0) out.add(if (q == 1) names.first else below1000(q) + " " + names.second)
        }
        val q = (n / 1000 % 1000).toInt()
        val rest = (n % 1000).toInt()
        var tail = if (q > 0) (if (q == 1) "mille" else below1000(q) + "mila") else ""
        if (rest > 0) tail += below1000(rest)
        if (tail.isNotEmpty()) out.add(tail)
        val s = out.joinToString(" ")
        // 尾巴是 tre 的合成数写 tré（ventitré、centotré、milletré），单独成词的 tre（3、un milione tre）不加
        return if (s.endsWith("tre") && s.split(" ").last() != "tre") s.dropLast(3) + "tré" else s
    }

    override fun clock(h: Int, m: Int): String {
        val head = number(h.toLong())
        return when (m) {
            0 -> head
            30 -> "$head e mezza"
            15 -> "$head e un quarto"
            else -> head + " e " + below100(m)
        }
    }
}
