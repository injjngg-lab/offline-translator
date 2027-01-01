package com.offlinetranslator.app.lang.fr

/**
 * 法语朗读前把数字写成法语词（D-001FD，和俄语、阿拉伯语同一思路）：只影响念的声音，屏幕上的译文不变。
 * 钟点 7:40 → « sept heures quarante »（整点只念小时），价格 2,50 € → « deux euros cinquante »，
 * 38,5 → « trente-huit virgule cinq »，% → « pour cent »，其余整数按基数词（soixante-dix、quatre-vingts 这套法国读法）。
 */
object FrSpoken {
    private val ONES = arrayOf(
        "zéro", "un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf", "dix",
        "onze", "douze", "treize", "quatorze", "quinze", "seize", "dix-sept", "dix-huit", "dix-neuf",
    )
    private val TENS = arrayOf("", "", "vingt", "trente", "quarante", "cinquante", "soixante")

    /** 0–99 */
    private fun below100(n: Int): String = when {
        n < 20 -> ONES[n]
        n < 70 -> {
            val t = TENS[n / 10]
            when (val u = n % 10) {
                0 -> t
                1 -> "$t et un"
                else -> "$t-${ONES[u]}"
            }
        }
        n < 80 -> if (n == 71) "soixante et onze" else "soixante-${ONES[n - 60]}"
        n == 80 -> "quatre-vingts"
        else -> "quatre-vingt-${ONES[n - 80]}"
    }

    /** 0–999；last=false 表示后面还跟着别的数（cents、quatre-vingts 去掉 s） */
    private fun below1000(n: Int, last: Boolean = true): String {
        val h = n / 100
        val r = n % 100
        val parts = ArrayList<String>(2)
        if (h == 1) parts += "cent"
        else if (h > 1) parts += ONES[h] + if (r == 0 && last) " cents" else " cent"
        if (r > 0) parts += if (r == 80 && !last) "quatre-vingt" else below100(r)
        return parts.joinToString(" ")
    }

    /** 非负整数 → 法语基数词；超过 999 999 999 999 的原样返回数字 */
    fun number(n: Long): String {
        if (n == 0L) return ONES[0]
        if (n > 999_999_999_999L) return n.toString()
        val parts = ArrayList<String>()
        val billions = (n / 1_000_000_000L).toInt()
        val millions = ((n / 1_000_000L) % 1000).toInt()
        val thousands = ((n / 1000L) % 1000).toInt()
        val rest = (n % 1000).toInt()
        if (billions > 0) parts += below1000(billions) + if (billions > 1) " milliards" else " milliard"
        if (millions > 0) parts += below1000(millions) + if (millions > 1) " millions" else " million"
        if (thousands > 0) parts += if (thousands == 1) "mille" else below1000(thousands, last = false) + " mille"
        if (rest > 0) parts += below1000(rest)
        return parts.joinToString(" ")
    }

    /** 千位分隔（1 000、1.000、1 000）：前面最多三位、后面每组正好三位才算，避免把“2024 150”这种两个数并成一个 */
    private val GROUPED = Regex("""(?<![\d.,])\d{1,3}(?:[. \u00a0\u202f]\d{3})+(?![\d])""")
    private val CLOCK = Regex("""(?<!\d)(\d{1,2})\s?(?::|h)\s?(\d{2})(?!\d)""")
    private val CLOCK_H = Regex("""(?<!\d)(\d{1,2})\s?h(?![\p{L}\d])""")
    private val PRICE = Regex("""(\d+)[,.](\d{2})\s?(?:€|euros?\b)""")
    private val EURO = Regex("""(\d+)\s?€""")
    private val DECIMAL = Regex("""(\d+),(\d+)""")
    private val PERCENT = Regex("""(?<=\d)\s?%""")
    /** 字母和数字连写的编号（K43、A320、3G）：中间加空格，不然念成一个词 */
    private val GLUED = Regex("""(?<=\p{L})(?=\d)|(?<=\d)(?=\p{Lu})""")
    private val DIGITS = Regex("""\d+""")

    private fun n(s: String): String = s.toLongOrNull()?.let { number(it) } ?: s

    private fun hours(h: String): String = when (h.toIntOrNull()) {
        1 -> "une heure"
        null -> h
        else -> "${n(h)} heures"
    }

    fun verbalize(text: String): String {
        if (text.none { it.isDigit() }) return text
        var t = GROUPED.replace(text) { m -> m.value.filter { it.isDigit() } }
        t = CLOCK.replace(t) { m ->
            val (h, mm) = m.destructured
            if (mm == "00") hours(h) else "${hours(h)} ${n(mm)}"
        }
        t = CLOCK_H.replace(t) { m -> hours(m.groupValues[1]) }
        t = PRICE.replace(t) { m ->
            val (a, b) = m.destructured
            val unit = if (a.toLongOrNull() == 1L) "euro" else "euros"
            if (b == "00") "${n(a)} $unit" else "${n(a)} $unit ${n(b)}"
        }
        t = EURO.replace(t) { m -> "${m.groupValues[1]} euros" }
        t = DECIMAL.replace(t) { m -> "${n(m.groupValues[1])} virgule ${n(m.groupValues[2])}" }
        t = PERCENT.replace(t, " pour cent")
        t = GLUED.replace(t, " ")
        return DIGITS.replace(t) { m -> n(m.value) }
    }
}
