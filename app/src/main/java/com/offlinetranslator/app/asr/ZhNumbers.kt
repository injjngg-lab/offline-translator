package com.offlinetranslator.app.asr

/**
 * 中文识别结果里的汉字数字改写成阿拉伯数字（D-017L）。和 tests/bench/zh_numbers.py 逐条一致
 * （ZhNumbersTest 用 zh_numbers_expected.json 核对），改规则两边一起改。
 *
 * 为什么：普通话高质量档的 Qwen3-ASR 把数字全写成汉字，快速档 SenseVoice 写阿拉伯数字；翻译模型拿到汉字数字
 * 更容易把金额、时间译错。只改有把握的三类：带“十百千万”的多位数、四位年份、个位数 + 明确量词和钟点。
 * “一下子”“十分”“千万”“三千五”“一万二”、约数（二十来个）都不动。
 * D-035L：小米普通话模型的数字全是汉字，再补一位一位念的号码（幺六幺八 → 1618）、百分之几、小数、日期、几号会议室。
 */
object ZhNumbers {
    /**
     * 不许动的说法（人名地名、成语、新词：五十岚、八千代、明十三陵、双十一、十八禁……），整词原样保留。
     * 清单 assets/asr/zh_num_keep.txt（tests/bench/gen_zh_num_keep.py 生成），长的在前。没加载时只是不保留，不影响别的。
     */
    @Volatile var keep: List<String> = emptyList()

    fun parseKeep(text: String): List<String> =
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.distinct()
            .sortedWith(compareBy<String> { -it.length }.thenBy { it }).toList()

    fun load(context: android.content.Context) {
        if (keep.isNotEmpty()) return
        runCatching { keep = parseKeep(context.assets.open("asr/zh_num_keep.txt").bufferedReader().use { it.readText() }) }
            .onFailure { android.util.Log.w("ZhNumbers", "保留词清单加载失败", it) }
    }

    /** 译文/识别结果是中文时统一数字写法（R87）；日语只改字母加数字型号（G5，M十六 → M16）；其他语言原样 */
    fun out(lang: com.offlinetranslator.app.core.Lang, text: String): String = when (lang) {
        com.offlinetranslator.app.core.Lang.ZH -> runCatching { normalize(text) }.getOrDefault(text)
        com.offlinetranslator.app.core.Lang.JA -> runCatching { models(text) }.getOrDefault(text)
        else -> text
    }

    private const val PUA = 0xE000
    private val TAIL = Regex("(?:百分之|[零〇一二两三四五六七八九十]+月)?[零〇一二两三四五六七八九幺十百千万点半]+[\\s\\S]{0,2}$")

    /**
     * 译文一个字一个字往外出时用：末尾还没出完的数字（数字后面不足 2 个字，量词/“多、来”还没看到）先不显示，
     * 前面的照常统一写法——已经显示的字不会回头改。整句出完再用 [normalize]。
     */
    fun streamSafe(partial: String): String {
        val m = TAIL.find(partial) ?: return normalize(partial)
        return normalize(partial.substring(0, m.range.first))
    }

    fun normalize(text: String): String {
        if (text.isEmpty() || !HAS_NUM.containsMatchIn(text)) return text
        var t = text
        val held = ArrayList<String>()
        for (w in keep) {
            if (held.size < 6000 && t.contains(w)) {
                t = t.replace(w, (PUA + held.size).toChar().toString())
                held += w
            }
        }
        var out = normalizeRaw(t)
        for ((i, w) in held.withIndex()) out = out.replace((PUA + i).toChar().toString(), w)
        return out
    }

    private val D = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
    private val U = mapOf('十' to 10, '百' to 100, '千' to 1000)
    private const val DIG = "零〇一二两三四五六七八九"
    private const val NUM = "[${DIG}十百千万]"
    private val HAS_NUM = Regex("$NUM|幺")

    // G5（12-27 真机 S九T、ET五T）：字母加数字的型号（车型、手机、航班、座位），和 zh_numbers.py 同步。
    // ① 两边都是字母一律改；② 只有前面是字母：两位或带“十”的后面不接数字、“十百千万”、量词就改，单独一位要前面是大写字母、
    // 后面只能是结尾/标点/字母/“号型款”（一），二～九只要后面不接数字、“十百千万”、量词，免得 DIY一批、FBI一步、AI一键 被改；
    // ③ 只有后面是单个大写字母（五G、四S店、三D）：前面不能是数字或字母，T恤不算
    private const val MD = "零〇幺一二三四五六七八九"
    private const val MP = "[\\s，。！？、；：,.!?;:）)」』\"'…~-]"
    private const val MULTI = "(十[一二三四五六七八九]?|[二三四五六七八九]十[一二三四五六七八九]?|[$MD]{2})"
    private val MODEL_BOTH = Regex("(?<=[A-Za-z])(十[一二三四五六七八九]?|[二三四五六七八九]十[一二三四五六七八九]?|[$MD]{1,2})(?=[A-Za-z])")
    private val MODEL_PRE = Regex(
        "(?<=[A-Z])([二三四五六七八九])(?![${DIG}十百千万亿幺点个只件台部张块元岁天年月倍层位人分维日回腰又])" +
            "|(?<=[A-Z])([一幺零〇])(?=$MP|\$|[A-Za-z号型款])" +
            "|(?<=[A-Za-z])$MULTI(?![${DIG}十百千万亿幺点个只件台部张块元岁天年月倍层位人分维腰又])"
    )
    private val MODEL_POST = Regex("(?<![${DIG}十百千万亿幺第点0-9A-Za-z])([一二三四五六七八九])(?=[A-Z](?![A-Za-z]))(?!T恤)")

    private fun model(m: MatchResult): String {
        val g = m.groupValues.drop(1).first { it.isNotEmpty() }
        return if ('十' in g) sect(g).toString() else code(g)
    }
    private val HAS_UNIT = Regex("[十百千万]")
    private val COMPOUND = Regex("(?<![${DIG}十百千万亿第幺])($NUM{2,})(?![${DIG}十百千万亿])")
    private const val SKIP_AFTER = "来多几余把"
    private val SKIP_WORDS = setOf("十分", "千万", "万一", "百万", "十万", "一十", "万千", "千百", "百千", "万万", "十百", "百十", "千千", "百百", "十十")
    private const val UNITS = "(?:分钟|小时|秒钟|公斤|公里|公分|厘米|毫米|毫升|英寸|英里|块钱|号线|块|元|岁|寸|度|楼|排|折|斤|米|克|页|路)"
    // “一”只在不会撞词的量词前改（一块儿、一度、一路、一排不动）
    private const val UNITS_ONE = "(?:分钟|小时|秒钟|公斤|公里|公分|厘米|毫米|毫升|英寸|英里|块钱|号线)"
    private val SINGLE = Regex("(?<![${DIG}十百千万亿第幺点])(?:([二两三四五六七八九])(?=$UNITS)|(一)(?=$UNITS_ONE))")
    private val YEAR = Regex("(?<![${DIG}幺])([$DIG]{4})(?=年)")
    /** 挨着数（三四五个、三二一开始）：约数、数数，不是号码 */
    private val RUNS: Set<String> = buildSet {
        val all = "一二三四五六七八九"
        for (i in 0 until 9) for (j in i + 3..9) { add(all.substring(i, j)); add(all.substring(i, j).reversed()) }
    }
    private val CODE = Regex("(?<![${DIG}十百千万亿第幺点])([零〇幺一二三四五六七八九]{3,})(?![${DIG}十百千万亿幺])")
    private const val DEC_UNIT = "(?:倍|万|亿|公斤|公里|公分|千克|千米|厘米|毫米|毫升|平米|平方|英寸|英里|斤|米|克|吨|升|寸|元|块钱|级|折|度|赫兹|个百分点|G|g|K|k|M|%)"
    private val PCT = Regex("百分之([${DIG}十百]+?)(?:点([$DIG]+?))?(?=(?:一[般些样下直起定点旦共])|[^${DIG}十百千万亿几多]|$)")
    private val DEC = Regex(
        "(?<![${DIG}十百千万亿第幺有点])(?:([零〇])点([$DIG]+)(?![${DIG}到过刚])|([${DIG}十百]+)点([一二三四五六七八九][$DIG]+)|" +
            "([${DIG}十百]+)点([一二三四五六七八九])(?=$DEC_UNIT))(?![${DIG}十百千点])",
    )
    private val DATE = Regex(
        "(?<![${DIG}十百千万亿第幺个\\d])(十[一二]?|[一二三四五六七八九]|1[0-2]|[1-9])月" +
            "(?:(三十一?|二?十[一二三四五六七八九]?|[一二三四五六七八九](?=日|号))(日|号|)|(?=份|底|初|中旬|上旬|下旬|\\d))",
    )
    private val YEAR_MONTH = Regex("(?<=\\d年)(十[一二]?|[一二三四五六七八九])(?=月)")
    private val NO = Regex("(?<![${DIG}十百千万亿第幺\\d])([一二三四五六七八九])(?=号[会楼桌房门车登柜窗机馆厅院库船])")
    private val TEN = Regex("(?<![${DIG}十百千万亿第幺几数\\d])十(?=$UNITS_ONE|元)")
    // 钟点：N点半、N点M（M 是两位以上的分钟数，或后面明写“分”）；“一点都不”“三点一四”“有一点”不动
    private val CLOCK = Regex(
        "(?<![${DIG}十百千万亿第幺有])([一二两三四五六七八九]|十[一二]?)(点)" +
            "(半|[一二三四五]?十[一二三四五六七八九]?|[零〇][一二三四五六七八九]|[一二三四五六七八九](?=分))(?![${DIG}十百千万亿])",
    )
    // 整点：前面有时间词（下午三点、到三点），或后面是“钟/整/左右/前/后/见/出发/开会/开始”或句末才改；“这三点很重要”“第三点”不动
    private val HOUR_PRE = Regex("(?:(?<=上午|下午|早上|晚上|中午|凌晨|傍晚|今晚|明晚|明早)|(?<=到|从))(十[一二]?|[一二两三四五六七八九])点(?![${DIG}十百千万亿\\d])")
    private val HOUR_POST = Regex("(?<![${DIG}十百千万亿第幺有这那几\\d])(十[一二]?|[二两三四五六七八九])点(?=钟|整|左右|之前|之后|以前|以后|前|后|见|出发|开会|开始|[，。！？,.!?]|$)")
    private val HOUR_ONLY = Regex("(?<![${DIG}十百千万亿第幺有\\d])([一二两三四五六七八九])(?=点(?:\\d|半))")

    /** 万以内的汉字数 → 整数；一位一位念的号码、“三千五”这类省略说法返回 null */
    private fun sect(t: String): Int? {
        if (t.isEmpty()) return 0
        var tot = 0
        var cur: Int? = null
        var lastUnit = 10000
        var zero = false
        for ((i, ch) in t.withIndex()) {
            val d = D[ch]
            if (d != null) {
                if (cur != null) return null
                if (d == 0) {
                    if (zero || i == t.length - 1) return null
                    zero = true
                    continue
                }
                cur = d
            } else {
                val u = U[ch] ?: return null
                if (u >= lastUnit) return null
                if (cur == null) {
                    if (ch != '十' || (i != 0 && !zero)) return null
                    cur = 1
                }
                tot += cur * u
                lastUnit = u
                cur = null
                zero = false
            }
        }
        if (cur != null) {
            if (lastUnit > 10 && lastUnit != 10000 && !zero) return null
            tot += cur
        }
        return tot
    }

    private fun value(s: String): Int? {
        val k = s.indexOf('万')
        if (k < 0) return sect(s)
        val a = s.substring(0, k)
        val b = s.substring(k + 1)
        if ('万' in b || a.isEmpty() || (b.length == 1 && b[0] in D)) return null
        val va = sect(a) ?: return null
        val vb = sect(b) ?: return null
        if (va == 0) return null
        return va * 10000 + vb
    }

    private fun clockHour(h: String): String = if (h.length == 1 && h[0] in D) D[h[0]].toString() else sect(h).toString()

    private fun code(s: String): String = s.map { if (it == '幺') 1 else D[it] }.joinToString("")

    /** 整数部分：二十三 → 23、八零二 → 802；说不准的返回 null */
    private fun num(s: String): String? =
        if ('十' in s || '百' in s) sect(s)?.toString()
        else if (s.length == 1 || (s.length >= 3 && s !in RUNS)) code(s) else null

    /** 只做字母加数字型号（S九T → S9T）；日语识别结果也用 */
    fun models(text0: String): String {
        if (text0.isEmpty()) return text0
        val text = MODEL_PRE.replace(MODEL_BOTH.replace(text0, ::model), ::model)
        return MODEL_POST.replace(text) { m -> code(m.groupValues[1]) }
    }

    private fun normalizeRaw(text0: String): String {
        val text = models(text0)
        var out = YEAR.replace(text) { m -> code(m.groupValues[1]) }
        out = PCT.replace(out) { m ->
            val v = num(m.groupValues[1])
            val f = m.groupValues[2]
            if (v == null || m.groupValues[1] == "百") m.value else v + (if (f.isEmpty()) "" else "." + code(f)) + "%"
        }
        // 钟点先做（“十点十分”“十一点二十”里的“十分”“二十”要跟着钟点一起改）
        out = CLOCK.replace(out) { m ->
            val h = m.groupValues[1]
            val mm = m.groupValues[3]
            if (mm == "半") return@replace clockHour(h) + "点半"
            val zero = mm[0] == '零' || mm[0] == '〇'
            val v = if (mm.length == 1 && mm[0] in D) D[mm[0]] else sect(if (zero) mm.substring(1) else mm)
            if (v == null || v >= 60) m.value else "${clockHour(h)}点${if (zero) "0" else ""}$v"
        }
        out = DEC.replace(out) { m ->
            val g = m.groupValues
            val i = if (g[1].isNotEmpty()) 1 else if (g[3].isNotEmpty()) 3 else 5
            val v = num(g[i])
            if (v == null || g[i + 1] in RUNS) m.value else v + "." + code(g[i + 1])
        }
        out = CODE.replace(out) { m -> m.groupValues[1].let { if (it in RUNS) it else code(it) } }
        out = YEAR_MONTH.replace(out) { m -> clockHour(m.groupValues[1]) }
        out = DATE.replace(out) { m ->
            val (mon, day, suffix) = m.destructured
            (if (mon[0] in '0'..'9') mon else clockHour(mon)) + "月" + (if (day.isEmpty()) "" else clockHour(day) + suffix)
        }
        out = NO.replace(out) { m -> D[m.groupValues[1][0]].toString() }
        out = TEN.replace(out, "10")
        out = HOUR_PRE.replace(out) { m -> clockHour(m.groupValues[1]) + "点" }
        out = HOUR_POST.replace(out) { m -> clockHour(m.groupValues[1]) + "点" }
        val base = out
        out = COMPOUND.replace(base) { m ->
            val s = m.groupValues[1]
            if (!HAS_UNIT.containsMatchIn(s) || s in SKIP_WORDS || s == "十") return@replace s
            val end = m.range.last + 1
            val nxt = if (end < base.length) base[end] else null
            if (nxt != null && nxt in SKIP_AFTER) return@replace s
            if (s.startsWith("十分") && nxt != '钟') return@replace s
            if (s == "一千零一" && nxt == '夜') return@replace s
            val before = base.substring(maxOf(0, m.range.first - 3), m.range.first)
            if (nxt == '之' || before == "百分之" || before == "千分之") return@replace s
            val v = value(s)
            if (v == null || v < 10) s else if (s.endsWith("万")) "${v / 10000}万" else v.toString()
        }
        out = HOUR_ONLY.replace(out) { m -> D[m.groupValues[1][0]].toString() }
        out = SINGLE.replace(out) { m -> D[(m.groupValues[1].ifEmpty { m.groupValues[2] })[0]].toString() }
        return model(out)
    }

    // 12-27 真机包 3f091bd：型号里紧挨英文字母的汉字数字（S九T → S9T、ET五 → ET5、一T五 → 1T5、A四纸 → A4纸）。
    // 字母在前、数字在句中：单个“一”后面接汉字不改（FBI一步、X一代、Sam一起），其他数字后面是量词不改；
    // 数字在字母前：前面不是汉字（句首、空格、标点）或“数字-字母-数字”才改（“唯一ID”不动）。和 zh_numbers._model 一致。
    private val MODEL = Regex("(?<![${DIG}十百千万亿第幺])([零〇一二三四五六七八九]{1,3})(?![${DIG}十百千万亿幺])")
    private const val MODEL_MEASURE = "个下些点样次种件位只条张句遍把份会天周起直定般共倍岁步代分人口年月号维"
    private fun isLat(c: Char) = c in 'a'..'z' || c in 'A'..'Z'
    private fun isCjk(c: Char) = c in '\u4e00'..'\u9fff'

    private fun model(text: String): String = MODEL.replace(text) { m ->
        val a = m.range.first
        val b = m.range.last + 1
        val prev = if (a > 0) text[a - 1] else null
        val nxt = if (b < text.length) text[b] else null
        val left = prev != null && isLat(prev)
        val right = nxt != null && isLat(nxt)
        val ok = when {
            left && (right || (nxt != null && nxt in '0'..'9')) -> true
            left -> if (m.value == "一") nxt == null || !isCjk(nxt) else nxt == null || nxt !in MODEL_MEASURE
            right -> {
                var k = b
                while (k < text.length && isLat(text[k])) k++
                val after = if (k < text.length) text[k] else null
                (prev != null && prev in '0'..'9') || prev == null || !isCjk(prev) ||
                    (after != null && (after in '0'..'9' || after in D))
            }
            else -> false
        }
        if (ok) m.value.map { D[it] }.joinToString("") else m.value
    }
}
