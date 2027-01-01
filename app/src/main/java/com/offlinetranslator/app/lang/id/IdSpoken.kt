package com.offlinetranslator.app.lang.id

/**
 * 印尼语朗读前把数字写成读法（D-001IT）。只影响念的声音，屏幕上的译文不变。
 * 和电脑上的对照实现 tests/lang/id/id_spoken.py 逐字一样（期望值 lang/id/spoken_expected.json，IdModuleTest 核对）。
 * 规则：钟点 7:40 / 18.30；千位分隔 25.000；小数 38,5 → koma；字母后面的数字、0 开头或 9 位以上的逐位念；% → persen。
 */
object IdSpoken {
    private val ONES = arrayOf("nol", "satu", "dua", "tiga", "empat", "lima", "enam", "tujuh", "delapan", "sembilan")

    private fun below1000(n: Int): String {
        val out = ArrayList<String>()
        val h = n / 100
        val r = n % 100
        if (h == 1) out.add("seratus") else if (h > 1) out.add(ONES[h] + " ratus")
        when {
            r == 10 -> out.add("sepuluh")
            r == 11 -> out.add("sebelas")
            r in 12..19 -> out.add(ONES[r - 10] + " belas")
            else -> {
                val t = r / 10
                val u = r % 10
                if (t > 1) out.add(ONES[t] + " puluh")
                if (u > 0) out.add(ONES[u])
            }
        }
        return out.joinToString(" ")
    }

    fun number(n: Long): String {
        if (n == 0L) return ONES[0]
        if (n > 999_999_999_999L) return digits(n.toString())
        val parts = ArrayList<String>()
        for ((div, name) in listOf(1_000_000_000L to "miliar", 1_000_000L to "juta")) {
            val q = (n / div % 1000).toInt()
            if (q > 0) parts.add(below1000(q) + " " + name)
        }
        val q = (n / 1000 % 1000).toInt()
        if (q == 1) parts.add("seribu") else if (q > 0) parts.add(below1000(q) + " ribu")
        val rest = (n % 1000).toInt()
        if (rest > 0) parts.add(below1000(rest))
        return parts.joinToString(" ")
    }

    fun digits(s: String): String = s.filter { it in '0'..'9' }.map { ONES[it - '0'] }.joinToString(" ")

    private val HAS = Regex("[0-9]")
    private val CLOCK = Regex("(?<![0-9:])(?<![0-9][.,])([01]?[0-9]|2[0-3])[:.]([0-5][0-9])(?![.,:]?[0-9])")
    private val AFTER_LETTER = Regex("(?<=[A-Za-z])([0-9]+)")
    private val NUM = Regex("(?<![0-9.,])([0-9]{1,3}(?:\\.[0-9]{3})+(?![0-9])|[0-9]+)(?:[.,]([0-9]+))?")
    private val PCT = Regex("[ \\t]*%")
    private val SPACES = Regex(" {2,}")

    /** 不带分隔的整数：0 开头或 9 位以上（电话、编号）逐位念 */
    private fun whole(s: String): String =
        if (s.length >= 9 || (s.length > 1 && s[0] == '0')) digits(s) else number(s.toLong())

    fun verbalize(text: String): String {
        if (!HAS.containsMatchIn(text)) return text
        var t = CLOCK.replace(text) { m ->
            val h = m.groupValues[1].toLong()
            val mi = m.groupValues[2].toLong()
            if (mi == 0L) number(h) else number(h) + (if (mi < 10) " nol " else " ") + number(mi)
        }
        t = AFTER_LETTER.replace(t) { m -> " " + digits(m.groupValues[1]) }
        t = NUM.replace(t) { m ->
            val w = m.groupValues[1]
            val frac = m.groupValues[2]
            // 带千位分隔的数一定是数量，不是电话：直接按基数词（太长的照样逐位）
            val head = if ('.' in w) w.replace(".", "").let { if (it.length > 12) digits(it) else number(it.toLong()) } else whole(w)
            head + (if (frac.isNotEmpty()) " koma " + digits(frac) else "")
        }
        t = PCT.replace(t, " persen")
        return SPACES.replace(t, " ").trim()
    }
}
