package com.offlinetranslator.app.mt

import com.offlinetranslator.app.core.Lang

/**
 * 翻译前把口语里的时间、数字说法改写成阿拉伯数字（D-011L J5）。必须与 tests/bench/spoken_numbers.py 逐句一致
 * （SpokenNumbersTest 用 tests/bench/gen_spoken_numbers_expected.py 生成的期望值核对）。
 *
 * 时间数字用例里 1.8B 把泰语 หนึ่งทุ่มครึ่ง（晚上七点半）译成“晚上十点半”、越南语 ba trăm năm mươi nghìn（35 万）译成“三百五万”；
 * 换成 19:30 / 350.000 就都对了。B2（12-27）补韩语、日语、老挝语（cases_spoken_num.jsonl 里快模型把 칠백이 호、八時五分 等翻错）。
 *只改喂给翻译的文字，屏幕上的识别结果不变。规则和不动的情况见 Python 文件开头说明。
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
        if (prev == "mươi" && w in setOf("một", "năm")) return false   // 4 两种说法都有（hai mươi bốn / hai mươi tư）
        if (prev == "mười" && w in setOf("năm", "mốt")) return false   // 十四只有 mười bốn 一种说法
        if (prev in VI_DIGIT && w in VI_DIGIT) return false
        if (w in setOf("mốt", "lăm", "tư") && prev != "mươi" && prev != "mười") return false
        return true
    }

    /** 一个一个报数字时用的词 */
    private val VI_PLAIN = VI_DIGIT.filterKeys { it != "mốt" && it != "lăm" && it != "tư" }
    /** 数字词后面跟着这些，说明它属于一个“几十几百”的数，不是报号码 */
    private val VI_AFTER = setOf("mươi", "trăm", "mười") + VI_SCALE.keys
    /** 号码、房号、代码、电话、账号：后面三个以上数字词就是一串号 */
    private val VI_CODE_BEFORE = setOf("số", "phòng", "mã", "thoại", "khoản")

    /** 一个一个报的数字串（电话、房号）：至少 8 个词，或以 không 开头至少 4 个，或紧跟 số/phòng/mã/thoại/khoản 至少 3 个；
     *  号码里的 lẻ/linh 是 0（phòng ba lẻ năm = 305）。返回 (结束位置, 数字串)，不是就 (i, "")。和 Python _vi_digits 一致。 */
    private fun viDigits(low: List<String>, i: Int): Pair<Int, String> {
        val coded = i > 0 && low[i - 1] in VI_CODE_BEFORE
        var j = i
        val ds = StringBuilder()
        while (j < low.size) {
            val w = low[j]
            if (w in VI_PLAIN) ds.append(VI_PLAIN.getValue(w))
            else if (coded && ds.isNotEmpty() && (w == "lẻ" || w == "linh") && j + 1 < low.size && low[j + 1] in VI_PLAIN) ds.append('0')
            else break
            j++
        }
        if (j < low.size && low[j] in VI_AFTER && ds.isNotEmpty()) { j--; ds.setLength(ds.length - 1) }
        val n = ds.length
        return if (n >= 8 || (n >= 4 && ds[0] == '0') || (coded && n >= 3)) j to ds.toString() else i to ""
    }

    /** “năm” 后面按位报的年份：năm hai không hai lăm = năm 2025，năm hai nghìn hai ba = năm 2023，sinh năm chín tám = sinh năm 98。 */
    private fun viYear(low: List<String>, i: Int): Pair<Int, String> {
        if (low[i] != "năm") return i to ""
        val nx = low.subList(i + 1, minOf(low.size, i + 6))
        fun d(ws: List<String>) = ws.joinToString("") { VI_DIGIT.getValue(it).toString() }
        val free4 = nx.size < 5 || nx[4] !in VI_WORDS
        if (nx.size >= 4 && ((nx[0] == "một" && nx[1] == "chín") || (nx[0] == "hai" && nx[1] == "không")) &&
            nx[2] in VI_PLAIN && nx[3] in VI_DIGIT && free4
        ) return i + 5 to d(nx.subList(0, 4))
        if (nx.size >= 4 && nx[0] == "hai" && nx[1] == "nghìn" && nx[2] in setOf("không", "một", "hai", "ba") && nx[3] in VI_DIGIT && free4)
            return i + 5 to "20" + d(nx.subList(2, 4))
        if (i > 0 && low[i - 1] == "sinh" && nx.size >= 2 && nx[0] in VI_PLAIN && nx[1] in VI_DIGIT && (nx.size < 3 || nx[2] !in VI_WORDS))
            return i + 3 to d(nx.subList(0, 2))
        return i to ""
    }

    private fun vi(text: String): String {
        val toks = VI_TOKEN.findAll(text).map { Triple(it.range.first, it.range.last + 1, it.value) }.toList()
        val low = toks.map { it.third.lowercase() }
        val out = StringBuilder()
        var last = 0
        var i = 0
        while (i < toks.size) {
            val w = low[i]
            if (w !in VI_DIGIT && w != "mười") { i++; continue }
            val (yj, year) = viYear(low, i)
            if (year.isNotEmpty()) {   // “năm” 这个词留着，只换后面的数字
                out.append(text, last, toks[i + 1].first).append(year)
                last = toks[yj - 1].second
                i = yj
                continue
            }
            val (dj, digits) = viDigits(low, i)
            if (digits.isNotEmpty()) {
                out.append(text, last, toks[i].first).append(digits)
                last = toks[dj - 1].second
                i = dj
                continue
            }
            var j = i + 1
            while (j < toks.size && low[j] in VI_WORDS && viOkNext(low[j - 1], low[j], low.getOrNull(j + 1))) j++
            val ws = low.subList(i, j).toMutableList()
            while (ws.isNotEmpty() && (ws.last() == "linh" || ws.last() == "lẻ")) { ws.removeAt(ws.size - 1); j-- }
            val hasScale = ws.any { it == "mươi" || it == "trăm" || it in VI_SCALE }
            if (ws.size >= 2 && (hasScale || ws[0] == "mười")) {
                var v = viValue(ws)
                val unit = if (ws.last() == "trăm") 100L else VI_SCALE[ws.last()] ?: 0L
                if (unit > 0 && j < toks.size && low[j] == "rưỡi") { v += unit / 2; j++ }   // một triệu rưỡi = 1.500.000
                val isYear = i > 0 && low[i - 1] == "năm" && v in 1900..2099   // 年份不加千位点
                out.append(text, last, toks[i].first)
                out.append(if (isYear) v.toString() else "%,d".format(java.util.Locale.ROOT, v).replace(',', '.'))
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

    /** Python re.sub 的回调能看到整句（m.string）；Kotlin 的 MatchResult 看不到，所以把原句一起传进去 */
    private fun sub(re: Regex, text: String, f: (MatchResult, String) -> String): String = re.replace(text) { f(it, text) }

    // ------------------------------------------------------------ 韩语（B2，12-27）：规则和不动的情况见 Python 文件
    private val KO_DIGIT = mapOf('일' to 1, '이' to 2, '삼' to 3, '사' to 4, '오' to 5, '육' to 6, '칠' to 7, '팔' to 8, '구' to 9, '공' to 0)
    private val KO_SMALL = mapOf('십' to 10L, '백' to 100L, '천' to 1000L)
    private val KO_BIG = mapOf('만' to 10_000L, '억' to 100_000_000L)
    private val KO_UNIT = listOf("원", "번", "호", "년", "분", "층", "일", "월", "초", "달러", "미터", "킬로", "퍼센트", "개월", "주", "인분", "세", "호선", "번째", "등")
    private val KO_NATIVE_H = mapOf("한" to 1, "두" to 2, "세" to 3, "네" to 4, "다섯" to 5, "여섯" to 6, "일곱" to 7, "여덟" to 8, "아홉" to 9, "열" to 10, "열한" to 11, "열두" to 12)
    private const val KO_NUM = "(?:[일삼사오육칠팔구](?: (?=[십백천만억]))?|이|[십백천] ?|만 ?|억 ?)+"
    private val KO_RE = Regex("(?<![가-힣0-9])($KO_NUM) ?(" + KO_UNIT.sortedByDescending { it.length }.joinToString("|") + ")")
    private val KO_H = Regex("(?<![가-힣])(" + KO_NATIVE_H.keys.sortedByDescending { it.length }.joinToString("|") +
        ") 시(?!간|장|청|작|험|계|골|내|민|설|기|절|합|인|각|점|키|켜|도|선|대|원|체|외|즌|트|스|리|드|즈|킨)")
    private val DIGIT_BEFORE = Regex("[0-9] ?$")

    private fun koValue(t: String): Long {
        var total = 0L; var section = 0L; var cur = 0L
        for (ch in t.replace(" ", "")) {
            when (ch) {
                in KO_DIGIT -> cur = KO_DIGIT.getValue(ch).toLong()
                in KO_SMALL -> { section += (if (cur == 0L) 1L else cur) * KO_SMALL.getValue(ch); cur = 0 }
                in KO_BIG -> { total += (if (section + cur == 0L) 1L else section + cur) * KO_BIG.getValue(ch); section = 0; cur = 0 }
            }
        }
        return total + section + cur
    }

    private fun koNum(m: MatchResult, s: String): String {
        if (DIGIT_BEFORE.containsMatchIn(s.substring(0, m.range.first))) return m.value
        val core = m.groupValues[1].replace(" ", "")
        val unit = m.groupValues[2]
        if (core.length == 1 && (core[0] in KO_SMALL || core[0] in KO_BIG) && ' ' !in m.value && unit in setOf("호", "세", "번째", "등")) return m.value
        val multi = core.length >= 2 || core[0] in KO_SMALL || core[0] in KO_BIG
        if (!multi && (' ' !in m.value || core == "이" || (unit in setOf("일", "주", "세", "등") && core in setOf("이", "사", "오", "구")))) return m.value
        if (core.length >= 2 && core.all { it in KO_DIGIT } && unit !in setOf("번", "호", "호선")) return m.value
        return "${koValue(core)}$unit"
    }

    private fun ko(text: String): String =
        KO_H.replace(sub(KO_RE, text, ::koNum)) { "${KO_NATIVE_H.getValue(it.groupValues[1])}시" }

    // ------------------------------------------------------------ 日语（B2）
    private val JA_DIGIT = mapOf('〇' to 0, '零' to 0, '一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
    private val JA_SMALL = mapOf('十' to 10L, '百' to 100L, '千' to 1000L)
    private val JA_BIG = mapOf('万' to 10_000L, '億' to 100_000_000L)
    private val JA_UNIT = listOf("円", "号室", "号", "番線", "番", "階", "年", "歳", "人", "回", "分", "秒", "メートル", "キロ", "ドル", "ページ", "枚", "杯", "個",
        "本", "台", "泊", "日間", "日", "月", "パーセント", "%", "ヶ月", "か月", "カ月", "週間", "時間", "度", "グラム", "cm", "km")
    private const val JN = "〇零一二三四五六七八九十百千万億"
    private val JA_TIME = Regex("(?<![${JN}0-9０-９何数])([〇一二三四五六七八九十]{1,3})時(?!間)(?:([〇一二三四五六七八九十]{1,3})分|(半))?")
    private val JA_NUM = Regex("(?<![${JN}0-9０-９何数])([$JN]{2,})(?=(?:" + JA_UNIT.sortedByDescending { it.length }.joinToString("|") + "))")
    private val JA_SEQ = Regex("(?<![$JN])([〇一二三四五六七八九]{3,})(?![$JN])")
    private val JA_ICHIJI = listOf("停止", "的", "期", "保", "預", "金", "帰", "休", "退", "中断", "解", "払", "滞", "閉", "しのぎ", "代", "は")

    private fun jaValue(t: String): Long {
        if (t.all { it in JA_DIGIT }) return t.map { JA_DIGIT.getValue(it) }.joinToString("").toLong()
        var total = 0L; var section = 0L; var cur = 0L
        for (ch in t) {
            when (ch) {
                in JA_DIGIT -> cur = if (cur != 0L) cur * 10 + JA_DIGIT.getValue(ch) else JA_DIGIT.getValue(ch).toLong()
                in JA_SMALL -> { section += (if (cur == 0L) 1L else cur) * JA_SMALL.getValue(ch); cur = 0 }
                in JA_BIG -> { total += (if (section + cur == 0L) 1L else section + cur) * JA_BIG.getValue(ch); section = 0; cur = 0 }
            }
        }
        return total + section + cur
    }

    private fun jaTime(m: MatchResult, s: String): String {
        val min = m.groups[2]?.value
        val half = m.groups[3]?.value
        if (m.groupValues[1] == "一" && min == null && half == null && JA_ICHIJI.any { s.startsWith(it, m.range.last + 1) }) return m.value
        val h = jaValue(m.groupValues[1])
        if (h !in 0..24) return m.value
        if (min != null) {
            val mi = jaValue(min)
            return if (mi in 0..59) "${h}時%02d分".format(java.util.Locale.ROOT, mi) else m.value
        }
        return if (half != null) "${h}時半" else "${h}時"
    }

    private fun ja(text: String): String {
        var t = sub(JA_TIME, text, ::jaTime)
        t = JA_NUM.replace(t) { jaValue(it.groupValues[1]).toString() }
        return JA_SEQ.replace(t) { m -> m.groupValues[1].map { JA_DIGIT.getValue(it) }.joinToString("") }
    }

    // ------------------------------------------------------------ 老挝语（B2）
    private val LO_NUM = mapOf(
        "ໜຶ່ງ" to 1, "ນຶ່ງ" to 1, "ສອງ" to 2, "ສາມ" to 3, "ສີ່" to 4, "ຫ້າ" to 5, "ຫົກ" to 6, "ເຈັດ" to 7, "ແປດ" to 8, "ເກົ້າ" to 9, "ສິບ" to 10,
        "ສິບເອັດ" to 11, "ສິບສອງ" to 12,
    )
    private const val LN = "(ສິບເອັດ|ສິບສອງ|ສິບ|ໜຶ່ງ|ນຶ່ງ|ສອງ|ສາມ|ສີ່|ຫ້າ|ຫົກ|ເຈັດ|ແປດ|ເກົ້າ|[0-9]{1,2})"
    private const val LHALF = "(\\s?ເຄິ່ງ)?"
    private const val LMIN = "(?:\\s?(ສິບເອັດ|ສິບສອງ|ສິບ|ຊາວ|ສາມສິບ|ສີ່ສິບ|ຫ້າສິບ|ໜຶ່ງ|ສອງ|ສາມ|ສີ່|ຫ້າ|ຫົກ|ເຈັດ|ແປດ|ເກົ້າ)(?:(ເອັດ|ໜຶ່ງ|ສອງ|ສາມ|ສີ່|ຫ້າ|ຫົກ|ເຈັດ|ແປດ|ເກົ້າ))?\\s?ນາທີ)?"
    private val LO_DIG = mapOf("ສູນ" to 0, "ໜຶ່ງ" to 1, "ນຶ່ງ" to 1, "ເອັດ" to 1, "ສອງ" to 2, "ສາມ" to 3, "ສີ່" to 4, "ຫ້າ" to 5, "ຫົກ" to 6, "ເຈັດ" to 7, "ແປດ" to 8, "ເກົ້າ" to 9)
    private val LO_SCALE = mapOf("ສິບ" to 10L, "ຮ້ອຍ" to 100L, "ພັນ" to 1000L, "ໝື່ນ" to 10_000L, "ແສນ" to 100_000L, "ລ້ານ" to 1_000_000L)
    private const val LO_TOK_P = "ສູນ|ໜຶ່ງ|ນຶ່ງ|ເອັດ|ສອງ|ສາມ|ສີ່|ຫ້າ|ຫົກ|ເຈັດ|ແປດ|ເກົ້າ|ສິບ|ຊາວ|ຮ້ອຍ|ພັນ|ໝື່ນ|ແສນ|ລ້ານ"
    private val LO_TOK = Regex(LO_TOK_P)
    private val LO_BIG = Regex("((?:$LO_TOK_P)+)(?=\\s?(?:ກີບ|ບາດ|ໂດລາ|ແມັດ|ກິໂລ|ຄົນ|ປີ|ເທື່ອ|ມື້|ຊົ່ວໂມງ|ນາທີ|ວິນາທີ|ເປີເຊັນ|ໂຕ|ອັນ|ໃບ|ຈອກ|ໜ່ວຍ|ຫ້ອງ))")
    private val LO_AFTER = Regex("(ເບີ|ສາຍ|ປີ|ຊັ້ນ|ຫ້ອງ|ອາຍຸ)\\s?((?:$LO_TOK_P)+)")
    private val LO_NIGHT = Regex("ຄືນ|ແລງ|ຄ່ຳ|ທຸ່ມ")

    private fun loToks(t: String) = LO_TOK.findAll(t).map { it.value }.toList()

    private val LO_BIGSCALE = setOf("ພັນ", "ໝື່ນ", "ແສນ", "ລ້ານ")
    // D-001LO：讲价时常不带“基普”（ສາມແສນ ຕ່ຳສຸດແລ້ວ = 三十万最低了，模型翻成“三万”）：数字字开头、带 千/万/十万/百万 的一串也改
    private val LO_PRICE = Regex("(?:$LO_TOK_P)+")
    private val LO_DIGIT_NEXT = Regex("^ ?[0-9]")
    private fun loApprox(toks: List<String>) = toks.zipWithNext().any { (a, b) -> a in LO_DIG && b in LO_DIG }

    /** [short]：末尾省掉单位的口语说法 ສາມແສນຫ້າ = 35 万、ພັນຫ້າ = 1500（年份、房号不这么读，传 false） */
    private fun loValue(t: String, short: Boolean = true): Long {
        val toks = loToks(t)
        if (toks.size >= 2 && toks.all { it in LO_DIG }) return toks.joinToString("") { LO_DIG.getValue(it).toString() }.toLong()
        // ແສນໜຶ່ງ = 十万（“一”放在后面），不是 100001
        if (toks.size == 2 && toks[0] in LO_BIGSCALE && (toks[1] == "ໜຶ່ງ" || toks[1] == "ນຶ່ງ")) return LO_SCALE.getValue(toks[0])
        if (short && toks.size >= 2 && toks.last() in LO_DIG && toks.last() != "ສູນ" && toks[toks.size - 2] in LO_BIGSCALE)
            return loValue(toks.dropLast(1).joinToString(""), false) + LO_DIG.getValue(toks.last()) * LO_SCALE.getValue(toks[toks.size - 2]) / 10
        var total = 0L; var section = 0L; var cur = 0L
        for (w in toks) {
            when (w) {
                in LO_DIG -> cur = LO_DIG.getValue(w).toLong()
                "ຊາວ" -> section += 20
                "ສິບ" -> { section += (if (cur == 0L) 1L else cur) * 10; cur = 0 }
                "ຮ້ອຍ" -> { section += (if (cur == 0L) 1L else cur) * 100; cur = 0 }
                else -> {
                    val k = LO_SCALE.getValue(w)
                    // ພັນລ້ານ = 十亿、ສາມພັນລ້ານ = 三十亿（小单位在大单位前面是相乘）
                    if (section + cur == 0L && total > 0 && total < k) total *= k
                    else total += (if (section + cur == 0L) 1L else section + cur) * k
                    section = 0; cur = 0
                }
            }
        }
        return total + section + cur
    }

    private fun loN(s: String): Int = if (s.all { it in '0'..'9' }) s.toInt() else LO_NUM.getValue(s)
    private fun loMin(a: String?, b: String?): Int? = if (a.isNullOrEmpty()) null else loValue(a + (b ?: "")).toInt().takeIf { it in 0..59 }
    private fun loHm(h: Int, half: String?, mi: Int? = null): String =
        " %02d:%s ".format(java.util.Locale.ROOT, h, mi?.let { "%02d".format(java.util.Locale.ROOT, it) } ?: if (!half.isNullOrEmpty()) "30" else "00")

    private val LO_RULES: List<Pair<Regex, (MatchResult, String) -> String>> = listOf(
        Regex("ຕີ\\s?$LN$LHALF(?!\\s?(?:ເທື່ອ|ຄັ້ງ))") to { m, _ -> loN(m.groupValues[1]).let { if (it in 1..5) loHm(it, g(m, 2)) else m.value } },
        Regex("$LN\\s?ທຸ່ມ$LHALF$LMIN") to { m, _ -> loN(m.groupValues[1]).let { if (it in 1..5) loHm(18 + it, g(m, 2), loMin(g(m, 3), g(m, 4))) else m.value } },
        Regex("ບ່າຍ\\s?(?:$LN\\s?)?ໂມງ$LHALF$LMIN") to { m, _ ->
            val k = g(m, 1)?.let { loN(it) }
            if (k == null || k in 1..5) loHm(12 + (k ?: 1), g(m, 2), loMin(g(m, 3), g(m, 4))) else m.value
        },
        Regex("$LN\\s?ໂມງ\\s?ແລງ$LHALF") to { m, _ -> loN(m.groupValues[1]).let { if (it in 4..6) loHm(12 + it, g(m, 2)) else m.value } },
        Regex("$LN\\s?ໂມງ\\s?ເຊົ້າ$LHALF$LMIN") to { m, _ -> loN(m.groupValues[1]).let { if (it in 5..11) loHm(it, g(m, 2), loMin(g(m, 3), g(m, 4))) else m.value } },
        Regex("$LN\\s?ໂມງ$LHALF$LMIN\\s?(?:ກາງຄືນ|ຄືນ|ຄ່ຳ)(?!ນີ້)") to { m, _ ->
            loN(m.groupValues[1]).let { if (it in 6..12) loHm(if (it != 12) it % 12 + 12 else 0, g(m, 2), loMin(g(m, 3), g(m, 4))) else m.value }
        },
        Regex("$LN\\s?ໂມງ$LHALF$LMIN(?!\\s?(?:ເຊົ້າ|ແລງ|ກວ່າ|ບ່າຍ|[0-9]))") to { m, s ->
            var h = loN(m.groupValues[1])
            if (h !in 7..12) m.value else {
                if (h != 12 && LO_NIGHT.containsMatchIn(s.substring(maxOf(0, m.range.first - 12), m.range.first))) h += 12
                loHm(h, g(m, 2), loMin(g(m, 3), g(m, 4)))
            }
        },
        Regex("ທ່ຽງຄືນ") to { _, _ -> " 00:00 " },
        LO_BIG to { m, s ->
            val before = s.substring(maxOf(0, m.range.first - 4), m.range.first)
            val toks = loToks(m.groupValues[1])
            when {
                DIGIT_BEFORE.containsMatchIn(before) || before.endsWith("ຫຼາຍ") || before.endsWith("ຫລາຍ") -> m.value
                toks.all { it in LO_DIG } -> m.value
                loApprox(toks) -> m.value   // ສອງສາມພັນກີບ = 两三千基普，是约数
                toks.size >= 2 || m.groupValues[1] in LO_SCALE || m.groupValues[1] == "ຊາວ" -> " ${loValue(m.groupValues[1])} "
                else -> m.value
            }
        },
        LO_AFTER to { m, _ ->
            if (loToks(m.groupValues[2]).size >= 2 || m.groupValues[1] in setOf("ຊັ້ນ", "ເບີ", "ສາຍ")) "${m.groupValues[1]} ${loValue(m.groupValues[2], false)} " else m.value
        },
        LO_PRICE to { m, s ->
            val toks = loToks(m.value)
            val before = s.substring(maxOf(0, m.range.first - 4), m.range.first)
            when {
                // ສູນພັນ = 灭绝，不是数字
                toks.size < 2 || toks[0] in LO_BIGSCALE || toks[0] == "ສູນ" || toks.none { it in LO_BIGSCALE } -> m.value
                // 后面还接着阿拉伯数字（识别把一个数写成两半）：不动，免得更乱
                LO_DIGIT_NEXT.containsMatchIn(s.substring(m.range.last + 1, minOf(s.length, m.range.last + 3))) -> m.value
                loApprox(toks) -> m.value
                DIGIT_BEFORE.containsMatchIn(before) || before.endsWith("ຫຼາຍ") || before.endsWith("ຫລາຍ") -> m.value
                else -> " ${loValue(m.value)} "
            }
        },
    )

    private fun lo(text: String): String {
        var t = text
        for ((re, f) in LO_RULES) t = sub(re, t, f)
        return t.replace(Regex(" {2,}"), " ").trim()
    }

    // D-027E（R115 印度英语）：lakh = 10 万、crore = 1000 万。快模型把 fifty lakhs 译成“五千万”（应是 500 万）；
    // 改写成 5 million / 500,000 再翻就对。只改“数字 + lakh/crore”，没带数字的（lakhs of people）不动。
    private val EN_ONES = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen"
        .split(" ").withIndex().associate { (i, w) -> w to i }
    private val EN_TENS = "_ _ twenty thirty forty fifty sixty seventy eighty ninety".split(" ").withIndex().filter { it.value != "_" }.associate { (i, w) -> w to 10 * i }
    private val EN_SCALE = Regex("(?i)\\b(\\d+(?:\\.\\d+)?|a|(?:twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)(?:[- ](?:one|two|three|four|five|six|seven|eight|nine))?|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen)\\s+(lakhs?|lacs?|crores?)\\b")
    private val EN_DEC = Regex("\\d+(?:\\.\\d+)?")

    private fun enNum(w0: String): Double {
        val w = w0.lowercase()
        if (w == "a") return 1.0
        if (EN_DEC.matches(w)) return w.toDouble()
        return w.split('-', ' ').sumOf { EN_TENS[it] ?: EN_ONES[it] ?: 0 }.toDouble()
    }

    private fun enFmt(v: Double): String {
        fun short(x: Double) = "%.2f".format(java.util.Locale.ROOT, x).trimEnd('0').trimEnd('.')
        return when {
            v >= 1e9 -> short(v / 1e9) + " billion"
            v >= 1e6 -> short(v / 1e6) + " million"
            else -> "%,d".format(java.util.Locale.ROOT, Math.round(v))
        }
    }

    private fun en(text: String): String = EN_SCALE.replace(text) { m ->
        enFmt(enNum(m.groupValues[1]) * if (m.groupValues[2].lowercase().startsWith("c")) 1e7 else 1e5)
    }

    fun normalize(text: String, lang: Lang): String = when (lang) {
        Lang.EN -> en(text)
        Lang.RU -> ru(text)
        Lang.TH -> th(text)
        Lang.VI -> vi(text)
        Lang.KO -> ko(text)
        Lang.JA -> ja(text)
        Lang.LO -> lo(text)
        else -> com.offlinetranslator.app.lang.Langs.of(lang).spokenNumbers(text)   // 新接的语言写在各自的语言模块里（docs/lang/README.md）
    }
}
