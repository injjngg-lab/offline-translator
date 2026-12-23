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

    fun normalize(text: String, lang: Lang): String = when (lang) {
        Lang.TH -> th(text)
        Lang.VI -> vi(text)
        else -> text
    }
}
