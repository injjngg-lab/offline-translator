package com.offlinetranslator.app.tts

/**
 * 俄语朗读前把数字写成俄语词（D-001R，同 [ArabicSpoken] 的思路）。
 *
 * 实测（tests/bench/russian_tts.py，52 句旅行/日常句，Supertonic 3 念、GigaAM 回听）：直接念 回听错 4.0%、
 * 带数字的句子 26.8%（钟点、价格、门牌常念错）；先写成词 3.4%、数字句 4.9%。只影响念的声音，屏幕上的译文不变。
 * 规则和测试脚本的 spoken() 一样：钟点 7:40 → «семь сорок»（整点只念小时），38,5 → «тридцать восемь и пять»，
 * 其余整数按主格基数词（和 num2words 俄语一致：1000 → «одна тысяча»）。
 */
object RussianSpoken {
    private val ONES = arrayOf(
        "ноль", "один", "два", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять",
        "десять", "одиннадцать", "двенадцать", "тринадцать", "четырнадцать", "пятнадцать", "шестнадцать",
        "семнадцать", "восемнадцать", "девятнадцать",
    )
    private val TENS = arrayOf("", "", "двадцать", "тридцать", "сорок", "пятьдесят", "шестьдесят", "семьдесят", "восемьдесят", "девяносто")
    private val HUNDREDS = arrayOf("", "сто", "двести", "триста", "четыреста", "пятьсот", "шестьсот", "семьсот", "восемьсот", "девятьсот")

    /** 0–999，feminine=true 时 1/2 用阴性（тысяча 前） */
    private fun below1000(n: Int, feminine: Boolean = false): List<String> {
        val out = ArrayList<String>(3)
        val h = n / 100
        val r = n % 100
        if (h > 0) out += HUNDREDS[h]
        if (r in 1..19) out += unit(r, feminine)
        else if (r >= 20) {
            out += TENS[r / 10]
            if (r % 10 > 0) out += unit(r % 10, feminine)
        }
        return out
    }

    private fun unit(n: Int, feminine: Boolean): String = when {
        feminine && n == 1 -> "одна"
        feminine && n == 2 -> "две"
        else -> ONES[n]
    }

    /** 1 → form1，2–4 → form2，其余 → form5（11–14 都是 form5） */
    private fun plural(n: Int, form1: String, form2: String, form5: String): String {
        val r100 = n % 100
        val r10 = n % 10
        return when {
            r100 in 11..14 -> form5
            r10 == 1 -> form1
            r10 in 2..4 -> form2
            else -> form5
        }
    }

    /** 非负整数 → 俄语基数词；超过 999 999 999 999 的原样返回数字 */
    fun number(n: Long): String {
        if (n == 0L) return ONES[0]
        if (n > 999_999_999_999L) return n.toString()
        val parts = ArrayList<String>()
        val billions = (n / 1_000_000_000L).toInt()
        val millions = ((n / 1_000_000L) % 1000).toInt()
        val thousands = ((n / 1000L) % 1000).toInt()
        val rest = (n % 1000).toInt()
        if (billions > 0) { parts += below1000(billions); parts += plural(billions, "миллиард", "миллиарда", "миллиардов") }
        if (millions > 0) { parts += below1000(millions); parts += plural(millions, "миллион", "миллиона", "миллионов") }
        if (thousands > 0) { parts += below1000(thousands, feminine = true); parts += plural(thousands, "тысяча", "тысячи", "тысяч") }
        if (rest > 0) parts += below1000(rest)
        return parts.joinToString(" ")
    }

    private val CLOCK = Regex("""(?<!\d)(\d{1,2}):(\d{2})(?!\d)""")
    private val DECIMAL = Regex("""(\d+),(\d+)""")
    private val DIGITS = Regex("""\d+""")

    private fun n(s: String): String = s.toLongOrNull()?.let { number(it) } ?: s

    fun verbalize(text: String): String {
        if (text.none { it.isDigit() }) return text
        var t = CLOCK.replace(text) { m ->
            val (h, mm) = m.destructured
            if (mm == "00") n(h) else "${n(h)} ${n(mm)}"
        }
        t = DECIMAL.replace(t) { m -> "${n(m.groupValues[1])} и ${n(m.groupValues[2])}" }
        return DIGITS.replace(t) { m -> n(m.value) }
    }
}
