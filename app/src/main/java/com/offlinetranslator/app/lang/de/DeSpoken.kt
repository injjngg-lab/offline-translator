package com.offlinetranslator.app.lang.de

/**
 * 德语朗读前把数字写成德语词（D-001FD，和俄语、阿拉伯语同一思路）：只影响念的声音，屏幕上的译文不变。
 * 钟点 7:40 → „sieben Uhr vierzig“（整点只念小时），价格 3,80 € → „drei Euro achtzig“，
 * 38,5 → „achtunddreißig Komma fünf“，% → „Prozent“，其余整数按基数词（个位在前：einundzwanzig）。
 */
object DeSpoken {
    private val ONES = arrayOf(
        "null", "ein", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun", "zehn",
        "elf", "zwölf", "dreizehn", "vierzehn", "fünfzehn", "sechzehn", "siebzehn", "achtzehn", "neunzehn",
    )
    private val TENS = arrayOf("", "", "zwanzig", "dreißig", "vierzig", "fünfzig", "sechzig", "siebzig", "achtzig", "neunzig")

    /** 1–99，1 写成 ein（后面接 hundert/tausend/und 用）；单独结尾的 1 由调用方改成 eins */
    private fun below100(n: Int): String = when {
        n < 20 -> ONES[n]
        n % 10 == 0 -> TENS[n / 10]
        else -> ONES[n % 10] + "und" + TENS[n / 10]
    }

    /** 1–999 连写；lead=true 时开头的一百只说 hundert（hundertzwanzig），否则 einhundert（tausendeinhundert） */
    private fun below1000(n: Int, lead: Boolean): String {
        val h = n / 100
        val r = n % 100
        val sb = StringBuilder()
        if (h == 1) sb.append(if (lead) "hundert" else "einhundert")
        else if (h > 1) sb.append(ONES[h]).append("hundert")
        if (r > 0) sb.append(below100(r))
        return sb.toString()
    }

    /** 以单独的 1 结尾（…ein）时改成 eins：eins、hunderteins、tausendeins；einundzwanzig 不变 */
    private fun closeOne(s: String, r: Int): String = if (r % 100 == 1) s + "s" else s

    /** 非负整数 → 德语基数词；超过 999 999 999 999 的原样返回数字 */
    fun number(n: Long): String {
        if (n == 0L) return ONES[0]
        if (n > 999_999_999_999L) return n.toString()
        val parts = ArrayList<String>()
        val billions = (n / 1_000_000_000L).toInt()
        val millions = ((n / 1_000_000L) % 1000).toInt()
        val thousands = ((n / 1000L) % 1000).toInt()
        val rest = (n % 1000).toInt()
        if (billions > 0) parts += if (billions == 1) "eine Milliarde" else closeOne(below1000(billions, true), billions) + " Milliarden"
        if (millions > 0) parts += if (millions == 1) "eine Million" else closeOne(below1000(millions, true), millions) + " Millionen"
        val low = StringBuilder()
        if (thousands > 0) low.append(if (thousands == 1) "tausend" else below1000(thousands, true) + "tausend")
        if (rest > 0) low.append(closeOne(below1000(rest, thousands == 0), rest))
        if (low.isNotEmpty()) parts += low.toString()
        return parts.joinToString(" ")
    }

    /** 千位分隔（1 000、1.000、1 000）：前面最多三位、后面每组正好三位才算，避免把“2024 150”这种两个数并成一个 */
    private val GROUPED = Regex("""(?<![\d.,])\d{1,3}(?:[. \u00a0\u202f]\d{3})+(?![\d])""")
    private val CLOCK = Regex("""(?<!\d)(\d{1,2})[:.](\d{2})(?=\s?Uhr\b)|(?<!\d)(\d{1,2}):(\d{2})(?!\d)""")
    /** 日期里的“15. März”：念成 fünfzehnten（对话里前面多半是 am / den / vom / bis zum） */
    private val DAY = Regex("""(?<![\d.,])(\d{1,2})\.(?=\s?(?:Januar|Februar|März|April|Mai|Juni|Juli|August|September|Oktober|November|Dezember)\b)""")
    private val UHR_DUP = Regex("""\bUhr( \p{L}+)? Uhr\b""")
    private val PRICE = Regex("""(\d+),(\d{2})\s?(?:€|Euro\b)""")
    private val EURO = Regex("""(\d+)\s?€""")
    private val DECIMAL = Regex("""(\d+),(\d+)""")
    private val PERCENT = Regex("""(?<=\d)\s?%""")
    /** 字母和数字连写的编号（K43、A320、3G）：中间加空格，不然念成一个词 */
    private val GLUED = Regex("""(?<=\p{L})(?=\d)|(?<=\d)(?=\p{Lu})""")
    private val DIGITS = Regex("""\d+""")

    private fun n(s: String): String = s.toLongOrNull()?.let { number(it) } ?: s

    /** 钟点里的小时：1 → ein（ein Uhr），其余照常 */
    private fun hour(h: String): String = if (h.toIntOrNull() == 1) "ein" else n(h)

    private fun ordinalDay(d: Int): String = when {
        d == 1 -> "ersten"
        d == 3 -> "dritten"
        d == 7 -> "siebten"
        d == 8 -> "achten"
        d in 1..19 -> number(d.toLong()) + "ten"
        d in 20..31 -> number(d.toLong()) + "sten"
        else -> "$d."
    }

    fun verbalize(text: String): String {
        if (text.none { it.isDigit() }) return text
        var t = GROUPED.replace(text) { m -> m.value.filter { it.isDigit() } }
        t = DAY.replace(t) { m -> ordinalDay(m.groupValues[1].toInt()) }
        t = CLOCK.replace(t) { m ->
            val h = m.groupValues[1].ifEmpty { m.groupValues[3] }
            val mm = m.groupValues[2].ifEmpty { m.groupValues[4] }
            if (mm == "00") "${hour(h)} Uhr" else "${hour(h)} Uhr ${n(mm)}"
        }
        t = UHR_DUP.replace(t) { m -> "Uhr" + m.groupValues[1] }   // „7:40 Uhr“ → 上面已经带了 Uhr，去掉重复的
        t = PRICE.replace(t) { m ->
            val (a, b) = m.destructured
            if (b == "00") "${n(a)} Euro" else "${n(a)} Euro ${n(b)}"
        }
        t = EURO.replace(t) { m -> "${m.groupValues[1]} Euro" }
        t = DECIMAL.replace(t) { m -> "${n(m.groupValues[1])} Komma ${n(m.groupValues[2])}" }
        t = PERCENT.replace(t, " Prozent")
        t = GLUED.replace(t, " ")
        return DIGITS.replace(t) { m -> n(m.value) }
    }
}
