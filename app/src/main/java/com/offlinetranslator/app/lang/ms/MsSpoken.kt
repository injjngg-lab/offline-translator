package com.offlinetranslator.app.lang.ms

/**
 * 马来语朗读前把数字写成读法（D-001MC，12-30 模型调用核对）。只影响念的声音，屏幕上的译文不变。
 * 和电脑上的对照实现 tests/lang/ms/ms_spoken.py 逐字一样（期望值 lang/ms/spoken_expected.json，MsModuleTest 核对）。
 * 起因：马来语借印尼语交给 Supertonic 3 念，阿拉伯数字原样给它时 40 句只有 10 句数字念对（念成听不懂的音），写成读法后 37/40。
 * 和印尼语不同：8 = lapan、逐位的 0 = kosong、十亿 = bilion；千位用逗号、小数用点；RM 念 ringgit/sen；% → peratus；
 * 钟点 7:40 都算，7.40 要前面是 jam/pukul 或后面是 pagi/tengah/petang/malam；0 开头共 9 位以上的电话逐位念。
 */
object MsSpoken {
    private val ONES = arrayOf("sifar", "satu", "dua", "tiga", "empat", "lima", "enam", "tujuh", "lapan", "sembilan")
    private val DIGIT = arrayOf("kosong") + ONES.drop(1)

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
        for ((div, name) in listOf(1_000_000_000L to "bilion", 1_000_000L to "juta")) {
            val q = (n / div % 1000).toInt()
            if (q > 0) parts.add(below1000(q) + " " + name)
        }
        val q = (n / 1000 % 1000).toInt()
        if (q == 1) parts.add("seribu") else if (q > 0) parts.add(below1000(q) + " ribu")
        val rest = (n % 1000).toInt()
        if (rest > 0) parts.add(below1000(rest))
        return parts.joinToString(" ")
    }

    fun digits(s: String): String = s.filter { it in '0'..'9' }.map { DIGIT[it - '0'] }.joinToString(" ")

    private val HAS = Regex("[0-9]")
    private val CLOCK_COLON = Regex("(?<![0-9:.,])([01]?[0-9]|2[0-3]):([0-5][0-9])(?![.,:]?[0-9])")
    private val CLOCK_DOT = Regex("(?i)(?:(?<=jam )|(?<=pukul ))([01]?[0-9]|2[0-3])\\.([0-5][0-9])(?![.,:]?[0-9])" +
        "|(?<![0-9.,])([01]?[0-9]|2[0-3])\\.([0-5][0-9])(?=\\s*(?:pagi|tengah|petang|malam)\\b)")
    private val RM = Regex("(?i)\\bRM\\s?([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:\\.([0-9]{1,2}))?(?![0-9])")
    private val PHONE = Regex("(?<![0-9.,])0[0-9]{1,3}(?:[- ][0-9]{2,8}){1,3}(?![0-9.,]?[0-9])")
    private val AFTER_LETTER = Regex("(?<=[A-Za-z])([0-9]+)")
    private val NUM = Regex("(?<![0-9.,])([0-9]{1,3}(?:,[0-9]{3})+(?![0-9])|[0-9]+)(?:\\.([0-9]+))?")
    private val PCT = Regex("[ \\t]*%")
    private val SPACES = Regex(" {2,}")

    /** 不带分隔的整数：0 开头或 9 位以上（电话、编号）逐位念 */
    private fun whole(s: String): String =
        if (s.length >= 9 || (s.length > 1 && s[0] == '0')) digits(s) else number(s.toLong())

    private fun amount(s: String): String = s.replace(",", "").let { if (it.length > 12) digits(it) else number(it.toLong()) }

    private fun clock(h: String, mi: String): String {
        val hh = h.toLong()
        val mm = mi.toLong()
        return if (mm == 0L) number(hh) else number(hh) + (if (mm < 10) " kosong " else " ") + number(mm)
    }

    fun verbalize(text: String): String {
        if (!HAS.containsMatchIn(text)) return text
        var t = CLOCK_COLON.replace(text) { m -> clock(m.groupValues[1], m.groupValues[2]) }
        t = CLOCK_DOT.replace(t) { m ->
            if (m.groupValues[1].isNotEmpty()) clock(m.groupValues[1], m.groupValues[2]) else clock(m.groupValues[3], m.groupValues[4])
        }
        t = RM.replace(t) { m ->
            val w = m.groupValues[1]
            val sen = m.groupValues[2]
            val c = if (sen.isEmpty()) 0L else (if (sen.length == 2) sen else sen + "0").toLong()
            if (w.replace(",", "").all { it == '0' } && c > 0) number(c) + " sen"
            else amount(w) + " ringgit" + (if (c > 0) " " + number(c) + " sen" else "")
        }
        // 电话（0 开头、几组数字用 - 或空格隔开、共 9 位以上）整串逐位念
        t = PHONE.replace(t) { m -> if (m.value.count { it in '0'..'9' } >= 9) digits(m.value) else m.value }
        t = AFTER_LETTER.replace(t) { m -> " " + digits(m.groupValues[1]) }
        t = NUM.replace(t) { m ->
            val w = m.groupValues[1]
            val frac = m.groupValues[2]
            // 带千位分隔的数一定是数量，不是电话：直接按基数词（太长的照样逐位）
            val head = if (',' in w) amount(w) else whole(w)
            head + (if (frac.isNotEmpty()) " perpuluhan " + digits(frac) else "")
        }
        t = PCT.replace(t, " peratus")
        return SPACES.replace(t, " ").trim()
    }
}
