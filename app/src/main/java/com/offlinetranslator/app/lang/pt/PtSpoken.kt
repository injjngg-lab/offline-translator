package com.offlinetranslator.app.lang.pt

/**
 * 葡萄牙语（巴西写法）朗读前把数字写成葡语词（D-001SP，思路同 俄语 RussianSpoken）。只影响念的声音，屏幕上的译文不变。
 *
 * 规则和对照实现 tests/lang/shared/es_pt_spoken.py 一样（那边和 num2words pt_BR 逐个比过 0–10 万）：
 * 钟点 7:40 → «sete e quarenta»（整点只念小时）；千位分隔 1.250 → 1250；小数 38,5 → «trinta e oito vírgula cinco»
 * （写点的念 ponto）；% → «por cento»；整数：mil e um、mil e cem、mil duzentos e cinquenta、dois milhões e quinhentos mil。
 */
object PtSpoken {
    private val ONES = arrayOf(
        "zero", "um", "dois", "três", "quatro", "cinco", "seis", "sete", "oito", "nove", "dez", "onze", "doze", "treze",
        "catorze", "quinze", "dezesseis", "dezessete", "dezoito", "dezenove",
    )
    private val TENS = arrayOf("", "", "vinte", "trinta", "quarenta", "cinquenta", "sessenta", "setenta", "oitenta", "noventa")
    private val HUNDREDS = arrayOf("", "cento", "duzentos", "trezentos", "quatrocentos", "quinhentos", "seiscentos",
        "setecentos", "oitocentos", "novecentos")

    private fun below1000(n: Int): String {
        if (n == 100) return "cem"
        val out = ArrayList<String>(2)
        val h = n / 100
        val r = n % 100
        if (h > 0) out += HUNDREDS[h]
        if (r in 1..19) out += ONES[r]
        else if (r >= 20) out += TENS[r / 10] + if (r % 10 > 0) " e " + ONES[r % 10] else ""
        return out.joinToString(" e ")
    }

    /** 非负整数 → 葡语基数词；超过 999 999 999 999 的原样返回数字 */
    fun number(n: Long): String {
        if (n == 0L) return ONES[0]
        if (n < 0 || n > 999_999_999_999L) return n.toString()
        val groups = ArrayList<Pair<Int, String>>(4)   // (这一段的值, 说法)，从高到低
        val bi = ((n / 1_000_000_000L) % 1000).toInt()
        val mi = ((n / 1_000_000L) % 1000).toInt()
        val th = ((n / 1000L) % 1000).toInt()
        val u = (n % 1000L).toInt()
        if (bi > 0) groups += bi to (if (bi == 1) "um bilhão" else below1000(bi) + " bilhões")
        if (mi > 0) groups += mi to (if (mi == 1) "um milhão" else below1000(mi) + " milhões")
        if (th > 0) groups += th to (if (th == 1) "mil" else below1000(th) + " mil")
        if (u > 0) groups += u to below1000(u)
        val sb = StringBuilder(groups[0].second)
        for (i in 1 until groups.size) {
            val (g, w) = groups[i]
            val last = i == groups.size - 1
            // 后一段不超过一百、或最后一段是整百才加 e
            sb.append(if (g <= 100 || (last && g % 100 == 0)) " e " else " ").append(w)
        }
        return sb.toString()
    }

    /** 航班号、门牌这类字母后面紧跟的数字：一个一个念（AM583 → AM cinco ocho tres） */
    private val CODE = Regex("""(?<=[A-Za-z])(\d+)""")
    private val PERCENT = Regex("""(?<=\d)\s?%""")
    private val CLOCK = Regex("""(?<!\d)(\d{1,2}):(\d{2})(?!\d)""")
    private val THOUSANDS = Regex("""(?<![\d.,])(\d{1,3})((?:[.,]\d{3})+)(?!\d)""")
    private val DECIMAL = Regex("""(\d+)([.,])(\d{1,2})(?!\d)""")
    private val DIGITS = Regex("""\d+""")
    private val SEP = Regex("""[.,]""")

    private fun n(s: String): String = if (s.length <= 12) s.toLongOrNull()?.let { number(it) } ?: s else s

    fun verbalize(text: String): String {
        if (text.none { it.isDigit() }) return text
        var t = CODE.replace(text) { m -> " " + m.value.map { ONES[it - '0'] }.joinToString(" ") }
        if (t.none { it.isDigit() }) return t
        t = PERCENT.replace(t, " por cento")
        t = CLOCK.replace(t) { m ->
            val (h, mm) = m.destructured
            if (mm == "00") n(h) else "${n(h)} e ${n(mm)}"
        }
        t = THOUSANDS.replace(t) { m -> m.groupValues[1] + SEP.replace(m.groupValues[2], "") }
        t = DECIMAL.replace(t) { m -> "${n(m.groupValues[1])} ${if (m.groupValues[2] == ",") "vírgula" else "ponto"} ${n(m.groupValues[3])}" }
        return DIGITS.replace(t) { m -> n(m.value) }
    }
}
