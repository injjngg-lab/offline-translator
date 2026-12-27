package com.offlinetranslator.app.mt

import com.offlinetranslator.app.core.Lang

/**
 * 翻译前把口语里的时间、数字说法改写成阿拉伯数字（D-011L J5）。必须与 tests/bench/spoken_numbers.py 逐句一致
 * （SpokenNumbersTest 用 tests/bench/gen_spoken_numbers_expected.py 生成的期望值核对）。
 *
 * 时间数字用例里 1.8B 把泰语 หนึ่งทุ่มครึ่ง（晚上七点半）译成“晚上十点半”、越南语 ba trăm năm mươi nghìn（35 万）译成“三百五万”；
 * 换成 19:30 / 350.000 就都对了。只改喂给翻译的文字，屏幕上的识别结果不变。规则和不动的情况见 Python 文件开头说明。
 */
object SpokenNumbers {
    private val TH_NUM = mapOf(
        "หนึ่ง" to 1, "สอง" to 2, "สาม" to 3, "สี่" to 4, "ห้า" to 5, "หก" to 6, "เจ็ด" to 7, "แปด" to 8, "เก้า" to 9,
        "สิบ" to 10, "สิบเอ็ด" to 11, "สิบสอง" to 12,
    )
    private const val N = "(สิบเอ็ด|สิบสอง|สิบ|หนึ่ง|สอง|สาม|สี่|ห้า|หก|เจ็ด|แปด|เก้า|[0-9]{1,2})"
    private const val HALF = "(\\s?ครึ่ง)?(?!\\s?\\S{0,12}นาที)"

    private fun n(s: String): Int = s.toIntOrNull() ?: TH_NUM.getValue(s)
    private fun hm(h: Int, half: String?): String = " %02d:%s ".format(java.util.Locale.ROOT, h, if (!half.isNullOrEmpty()) "30" else "00")
    private fun g(m: MatchResult, i: Int): String? = m.groups[i]?.value

    private val TH_RULES: List<Pair<Regex, (MatchResult) -> String>> = listOf(
        Regex("ตี\\s?$N$HALF(?!\\s?(?:ครั้ง|ที|หน))") to { m -> n(g(m, 1)!!).let { if (it in 1..5) hm(it, g(m, 2)) else m.value } },
        Regex("ทุ่มหนึ่ง$HALF") to { m -> hm(19, g(m, 1)) },
        Regex("$N\\s?ทุ่ม$HALF") to { m -> n(g(m, 1)!!).let { if (it in 1..5) hm(18 + it, g(m, 2)) else m.value } },
        Regex("บ่าย\\s?(?:$N\\s?)?โมง$HALF") to { m ->
            val k = g(m, 1)?.let { n(it) }
            if (k == null || k in 1..4) hm(12 + (k ?: 1), g(m, 2)) else m.value
        },
        Regex("$N\\s?โมง\\s?เย็น$HALF") to { m -> n(g(m, 1)!!).let { if (it in 4..6) hm(12 + it, g(m, 2)) else m.value } },
        Regex("$N\\s?โมง\\s?เช้า$HALF") to { m -> n(g(m, 1)!!).let { if (it in 6..11) hm(it, g(m, 2)) else m.value } },
        Regex("เที่ยงคืน") to { _ -> " 00:00 " },
        Regex("เที่ยงวัน") to { _ -> " 12:00 " },
    )

    private fun th(text: String): String {
        var t = text
        for ((re, f) in TH_RULES) t = re.replace(t, f)
        return t.replace(Regex(" {2,}"), " ").trim()
    }

    private val VI_DIGIT = mapOf(
        "không" to 0, "một" to 1, "mốt" to 1, "hai" to 2, "ba" to 3, "bốn" to 4, "tư" to 4, "năm" to 5, "lăm" to 5,
        "sáu" to 6, "bảy" to 7, "tám" to 8, "chín" to 9,
    )
    private val VI_SCALE = mapOf("nghìn" to 1000L, "ngàn" to 1000L, "triệu" to 1_000_000L, "tỷ" to 1_000_000_000L, "tỉ" to 1_000_000_000L)
    private val VI_WORDS = VI_DIGIT.keys + VI_SCALE.keys + setOf("mười", "mươi", "trăm", "linh", "lẻ")
    /** 只取字母组成的词（Python 是 [^\W\d_]+），标点不粘在词上 */
    private val VI_TOKEN = Regex("\\p{L}+")

    private fun viValue(ws: List<String>): Long {
        var total = 0L; var section = 0L; var cur = 0L
        for (w in ws) {
            when {
                w in VI_DIGIT -> cur = VI_DIGIT.getValue(w).toLong()
                w == "mười" -> section += 10
                w == "mươi" -> { section += cur * 10; cur = 0 }
                w == "trăm" -> { section += cur * 100; cur = 0 }
                w in VI_SCALE -> { total += (section + cur) * VI_SCALE.getValue(w); section = 0; cur = 0 }
            }
        }
        return total + section + cur
    }

    private fun viOkNext(prev: String, w: String, nxt: String?): Boolean {
        if ((prev == "trăm" || prev in VI_SCALE) && w in VI_DIGIT && nxt !in setOf("mươi", "trăm") && nxt !in VI_SCALE) return false
        if (prev == "mươi" && w in setOf("một", "năm", "bốn")) return false
        if (prev == "mười" && w in setOf("năm", "mốt", "bốn")) return false
        if (prev in VI_DIGIT && w in VI_DIGIT) return false
        if (w in setOf("mốt", "lăm", "tư") && prev != "mươi" && prev != "mười") return false
        return true
    }

    private fun vi(text: String): String {
        val toks = VI_TOKEN.findAll(text).map { Triple(it.range.first, it.range.last + 1, it.value) }.toList()
        val out = StringBuilder()
        var last = 0
        var i = 0
        while (i < toks.size) {
            val w = toks[i].third.lowercase()
            if (w !in VI_DIGIT && w != "mười") { i++; continue }
            var j = i + 1
            while (j < toks.size && toks[j].third.lowercase() in VI_WORDS &&
                viOkNext(toks[j - 1].third.lowercase(), toks[j].third.lowercase(), toks.getOrNull(j + 1)?.third?.lowercase())
            ) j++
            val ws = toks.subList(i, j).map { it.third.lowercase() }.toMutableList()
            while (ws.isNotEmpty() && (ws.last() == "linh" || ws.last() == "lẻ")) { ws.removeAt(ws.size - 1); j-- }
            val hasScale = ws.any { it == "mươi" || it == "trăm" || it in VI_SCALE }
            if (ws.size >= 2 && (hasScale || ws[0] == "mười")) {
                out.append(text, last, toks[i].first)
                out.append("%,d".format(java.util.Locale.ROOT, viValue(ws)).replace(',', '.'))
                last = toks[j - 1].second
                i = j
            } else i++
        }
        out.append(text, last, text.length)
        return out.toString()
    }

    // ---- 俄语“往前数”的钟点（H4，12-27）：полвосьмого / половине восьмого = 7:30，четверть восьмого = 7:15，без четверти восемь = 7:45。
    // 规则和不动的情况见 Python 文件开头。安卓的正则（ICU）不认 (?U)，所以词边界直接写 \p{L}\p{N}_（等于 Python 的 \w），忽略大小写用 IGNORE_CASE。
    private val RU_ORD = mapOf(
        "первого" to 1, "второго" to 2, "третьего" to 3, "четвёртого" to 4, "четвертого" to 4, "пятого" to 5, "шестого" to 6,
        "седьмого" to 7, "восьмого" to 8, "девятого" to 9, "десятого" to 10, "одиннадцатого" to 11, "двенадцатого" to 12,
    )
    private val RU_CARD = mapOf(
        "час" to 1, "одна" to 1, "один" to 1, "два" to 2, "три" to 3, "четыре" to 4, "пять" to 5, "шесть" to 6, "семь" to 7,
        "восемь" to 8, "девять" to 9, "десять" to 10, "одиннадцать" to 11, "двенадцать" to 12,
    )
    private val RU_MIN = mapOf("пяти" to 5, "десяти" to 10, "четверти" to 15, "пятнадцати" to 15, "двадцати" to 20, "двадцати пяти" to 25)
    private val RU_ORD_P = "(" + RU_ORD.keys.sortedByDescending { it.length }.joinToString("|") + ")"
    private val RU_CARD_P = "(" + RU_CARD.keys.sortedByDescending { it.length }.joinToString("|") + "|1[0-2]|[1-9])"
    private const val RU_MIN_P = "(двадцати пяти|двадцати|пятнадцати|четверти|десяти|пяти)"
    private const val RU_END = "(?![\\p{L}\\p{N}_-])"
    private const val RU_NOT_UNIT = "(?!\\s+(?:рубл|доллар|евро|юан|тысяч|сот|процент|человек|штук|минут|секунд|метр|километр|лет|год|век|раз|дн|недел|месяц|копе|граммов|кило))"
    private val RU_TIME_NEXT = setOf(
        "утра", "вечера", "дня", "ночи", "она", "я", "мы", "вы", "они", "когда", "тогда", "сегодня", "завтра",
        "вчера", "и", "а", "или", "тебя", "меня", "его", "её", "ее", "уже", "ровно", "где", "там", "тут",
    )
    private val RU_GEN_NEXT = Regex("^\\s+([а-яё]+)", RegexOption.IGNORE_CASE)
    private val RU_GEN_END = Regex("[а-яё]*(?:а|я|и|ы|ов|ей)")
    private val RU_BEZ = Regex("(?<![\\p{L}\\p{N}_-])без\\s+$RU_MIN_P\\s+$RU_CARD_P$RU_END$RU_NOT_UNIT", RegexOption.IGNORE_CASE)
    private val RU_HALF = Regex("(?<![\\p{L}\\p{N}_-])(?:пол(-?)(?=[а-яё])|(?:пол|половин[аеуы])\\s+)$RU_ORD_P$RU_END$RU_NOT_UNIT", RegexOption.IGNORE_CASE)
    private val RU_QUARTER = Regex("(?<![\\p{L}\\p{N}_-])четверть()\\s+$RU_ORD_P$RU_END$RU_NOT_UNIT", RegexOption.IGNORE_CASE)

    private fun ruNounNext(text: String, end: Int): Boolean {
        val m = RU_GEN_NEXT.find(text.substring(end)) ?: return false
        val w = m.groupValues[1].lowercase()
        return w !in RU_TIME_NEXT && RU_GEN_END.matches(w)
    }

    private fun ruPrev(h: Int) = if (h == 1) 12 else h - 1

    private fun ru(text: String): String {
        var t = RU_BEZ.replace(text) { m ->
            val h = RU_CARD[m.groupValues[2].lowercase()] ?: m.groupValues[2].toInt()
            "${ruPrev(h)}:%02d".format(java.util.Locale.ROOT, 60 - RU_MIN.getValue(m.groupValues[1].lowercase()))
        }
        t = RU_HALF.replace(t) { m ->
            if (m.groups[1] == null && ruNounNext(t, m.range.last + 1)) m.value
            else "${ruPrev(RU_ORD.getValue(m.groupValues[2].lowercase()))}:30"
        }
        t = RU_QUARTER.replace(t) { m ->
            if (ruNounNext(t, m.range.last + 1)) m.value else "${ruPrev(RU_ORD.getValue(m.groupValues[2].lowercase()))}:15"
        }
        return t
    }

    fun normalize(text: String, lang: Lang): String = when (lang) {
        Lang.RU -> ru(text)
        Lang.TH -> th(text)
        Lang.VI -> vi(text)
        else -> text
    }
}
