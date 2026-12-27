package com.offlinetranslator.app.asr

/**
 * 英语识别结果的后处理（纯文本规则，不依赖模型）。
 *
 * 1. 口语里的钟点：人说 "six-forty"，识别出来是 "640"，翻译就当成编号（“在640号上”“改到715号”）。
 *    只在明显是在说时间的位置才改成 "6:40"：
 *    - by / until / till / at / before / after 后面，且数字后面是句末、标点或 am/pm、and、but 这类词
 *      （"at 215 Main Street" 这种后面跟着名词的不动）；
 *    - pushed back to / delayed to / moved to 这类改时间的说法后面；
 *    - "on the 640"（六点四十那一班）；
 *    - "640 is when …"；
 *    - 同一段话里已经认定是时间的数字，再单独出现时一并改（前面是 flight / gate / room 之类的不动）。
 *    数字要像个钟点：1–12 点、分钟 01–59（整点人们说 "six o'clock"，识别不出 600，不处理）。
 * 2. 常见专名被拆成普通词：Chicago O'Hare 识别成 "Chicago or Hare"，翻译成“芝加哥或哈雷”。
 * 3. 口语里常见、识别模型爱听错的说法（真机实测）：称呼 mate 听成人名 Nate（“听着，内特”）、
 *    buying in bulk 听成 "in both"、map apps 中间多出逗号。都只在很窄的上下文里改，别的地方不动。
 */
object EnglishAsrFixer {
    private const val NUM = "(\\d{3,4})"
    /** 数字后面是这些才算时间：句末、标点、am/pm 或一个不会被数字修饰的词 */
    private const val AFTER = "(?=\\s*(?:$|[.,;:!?)]|(?:a\\.?m\\.?|p\\.?m\\.?|and|but|or|so|then|if|when|is|was|tomorrow|today|tonight|sharp|instead|now|at|on|from|for|this|because)\\b))"
    private val I = RegexOption.IGNORE_CASE

    private val TIME_RULES = listOf(
        Regex("\\b(by|until|till|at|before|after)\\s+$NUM\\b$AFTER", I),
        Regex("\\b(pushed back to|pushed to|moved to|delayed to|delayed until|delayed till|rescheduled to|rescheduled for|brought forward to)\\s+$NUM\\b$AFTER", I),
        Regex("\\b(on the)\\s+$NUM\\b(?=\\s*(?:$|[.,;:!?)]|(?:flight|train|bus|ferry|one|and|but|or|so|if)\\b))", I),
    )
    private val TIME_IS_WHEN = Regex("\\b$NUM\\b(?=\\s+is when\\b)", I)
    /** 前面是这些词的数字是编号，不是时间 */
    private val LABEL_BEFORE = Regex("(?:flight|gate|room|number|no\\.|row|seat|platform|track|bus|route|page|code|pin|extension|ext\\.|[#$€£¥])\\s*$", I)
    private val UNIT_AFTER = Regex("^\\s*(?:%|percent|dollars?|bucks|euros?|pounds?|yuan|people|persons?|passengers?|miles?|kilometers?|km|meters?|metres?|feet|foot|degrees?|times|years?|months?|weeks?|days?|hours?|minutes?|seconds?|points?|pages?|grams?|kilos?|kg|lbs?|calories|[.:/-]?\\d)", I)

    private val NAME_RULES = listOf(
        Regex("\\bChicago('s)?,? (?:or|oh|o|a|all|of) ?hare\\b", I) to "Chicago$1 O'Hare",
        Regex("\\b(?:oh|o) ?hare (airport|international)\\b", I) to "O'Hare $1",
    )

    private val MISHEARD = listOf(
        // 英式/澳式口语的称呼 mate：只在 “Listen, / Cheers, / Sorry, …” 这类开场词后面改；Hi/Hey/Thanks 后面更可能真是人名，不动
        Regex("\\b(listen|look|cheers|sorry|oi|g'day|no worries|nah|come on|see ya|alright|all right|right),? Nate\\b", I) to "$1, mate",
        // buy in bulk：后面跟着复数名词（in both stores）才是真的 both
        Regex("\\b(buy|buys|buying|bought|purchase|purchases|purchased|purchasing|order|orders|ordered|ordering|sell|sells|selling|sold)( it| them| stuff| things)? in both\\b(?!\\s+(?:of\\b|the\\b|these\\b|those\\b|\\w+s\\b))", I) to "$1$2 in bulk",
        Regex("\\b(maps?), (apps?)\\b", I) to "$1 $2",
        // 真机 12-14：joke or not 被听成 Jo or not；gonna to come（多出 to）；Whyd you ask
        Regex("\\bJo,? or not\\b", I) to "joke or not",
        Regex("\\b(gonna|wanna|gotta) to (?=[a-z])", I) to "$1 ",
        Regex("\\bWhyd\\b", I) to "Why'd",
        // 真机 12-25：说话人在否定词后顿了一下，识别打了逗号（he isn't, a famous singer），快模型有时就翻反成“他只是个有名的歌手”。
        // 只在“a/an + 一两个词”后面这句就完了时去掉逗号；后面还有话的（it's not, a coffee costs eight dollars）逗号多半是真的，不动
        Regex(
            "(?<!\\bif )(?<!\\bunless )(?<!\\bwhen )(?<!\\bwhether )" +
            "(\\b(?!or\\b|and\\b|but\\b)[a-z]+ (?:is|are|was|were)(?:n't| not)|\\b[a-z]+(?:'s|'re) not), " +
            "(?=an? (?!(?:bit|little|lot|few|couple|pity|shame)\\b)[a-z]+(?: (?!(?:said|says|told|thinks|thought|is|was|has|had|will|can|did|does|came|went)\\b)[a-z]+)?" +
            "(?: from (?:here|there|home))?(?:[.!?]|\$|, (?:he|she|it|they|we|you|i)\\b))",
            I,
        ) to "$1 ",
    )

    /** 像钟点的数字 → "h:mm"；不像就返回 null */
    /**
     * 真机 12-14（高质量档 Parakeet，外放录音）：词尾音节被听成两遍 managerger、exactlyly、goinging、tonight night。
     * 只改很有把握的样子：
     * - 一个词末尾 ly / ing / 辅音+er 连着出现两次、前面至少还有两个字母（bringing、cringing 这类词干本来以 -ing 结尾的除外）；
     * - 两个词中间只隔一个空格，后一个词（≥4 个字母）正好是前一个词的结尾：tonight night。
     */
    internal fun dropEchoes(text: String): String {
        var t = ECHO_SUFFIX.replace(text) { m ->
            val stem = m.groupValues[1]
            val tail = m.groupValues[2]
            val word = (stem + tail).lowercase()
            if (tail.equals("ing", true) && ING_WORDS.any { word.endsWith(it) }) m.value else stem + tail
        }
        t = ECHO_WORD.replace(t) { m ->
            val a = m.groupValues[1]
            val b = m.groupValues[2]
            if (a.length > b.length && a.endsWith(b, ignoreCase = true) && b.lowercase() !in ECHO_KEEP) a else m.value
        }
        return t
    }

    private val ECHO_SUFFIX = Regex("\\b([A-Za-z]{2,}?)(ly|ing|[bcdgklmnpstvz]er)\\2\\b", I)
    private val ECHO_WORD = Regex("\\b([A-Za-z]{5,}) ([A-Za-z]{4,})\\b")
    /** somewhere where it's warm、it's somewhere here：这些本来就会这样连着说 */
    private val ECHO_KEEP = setOf("where", "here", "there", "ever", "more")
    private val ING_WORDS = setOf("bring", "sting", "swing", "cling", "fling", "sling", "string", "spring", "wring", "thing", "sing", "ring", "king", "wing", "ping", "ding", "zing")

    internal fun asTime(digits: String): String? {
        val n = digits.toIntOrNull() ?: return null
        val h = n / 100
        val m = n % 100
        if (h !in 1..12 || m !in 1..59) return null
        return "$h:${m.toString().padStart(2, '0')}"
    }

    // G5（12-27）：字母加数字的型号被念成单词（ET five T、MU five seven three five、SU seven Pro）→ ET5T、MU5735、SU7 Pro。
    // 只改三种：① 字母 + 一个数字词 + 单个大写字母；② 两到四个大写字母 + 两个以上数字词；③ 两到四个大写字母 + 一个数字词，
    // 后面是句末/标点或 Pro/Max/Plus 这类型号后缀。AD、PM、OK、TV、US 这类本身是词或缩写的不算（AD one 不改）。和 app_chain.py 同步
    private val MW = mapOf("zero" to "0", "oh" to "0", "one" to "1", "two" to "2", "three" to "3", "four" to "4", "five" to "5",
        "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9")
    private const val MW1 = "(?:one|two|three|four|five|six|seven|eight|nine)"
    private const val MWN = "(?:zero|oh|one|two|three|four|five|six|seven|eight|nine)"
    private val MODEL_STOP = setOf("AD", "BC", "AM", "PM", "OK", "TV", "US", "UK", "EU", "UN", "ID", "IT", "OR", "IN", "ON", "AT", "NO",
        "SO", "UP", "IS", "AS", "BY", "OF", "TO", "DO", "GO", "ME", "MY", "WE", "HE", "BE", "HI", "AN", "IF", "OH")
    private val MODEL_EN = Regex(
        "\\b([A-Z]{1,4})[ -]($MW1)[ -]([B-HJ-Z])\\b(?!['’]\\w)" +
            "|\\b([A-Z]{2,4})[ -]($MW1(?:[ -]$MWN){1,15})\\b" +
            "|\\b([A-Z]{2,4})[ -]($MW1)(?=\\s*(?:[.,!?;:]|$)|[ -](?:Pro|Max|Plus|Ultra|Mini|Lite|Turbo)\\b)"
    )

    internal fun modelsEn(t: String): String = MODEL_EN.replace(t) { m ->
        val g = m.groupValues
        if (g[1].isNotEmpty()) {
            if (g[1] == "I" || g[1] == "A" || g[1] in MODEL_STOP) m.value else g[1] + MW[g[2].lowercase()] + g[3]
        } else {
            val k = if (g[4].isNotEmpty()) 4 else 6
            if (g[k] in MODEL_STOP) m.value else g[k] + g[k + 1].split(' ', '-').joinToString("") { MW[it.lowercase()]!! }
        }
    }

    fun fix(text: String): String {
        if (text.isEmpty()) return text
        var t = text
        for ((re, rep) in NAME_RULES) t = re.replace(t, rep)
        for ((re, rep) in MISHEARD) t = re.replace(t, rep)
        t = dropEchoes(t)
        t = modelsEn(t)
        if (!t.any { it.isDigit() }) return t
        val times = LinkedHashSet<String>()
        for (re in TIME_RULES) {
            t = re.replace(t) { m ->
                val time = asTime(m.groupValues[2]) ?: return@replace m.value
                times += m.groupValues[2]
                m.value.substring(0, m.groups[2]!!.range.first - m.range.first) + time
            }
        }
        t = TIME_IS_WHEN.replace(t) { m ->
            val time = asTime(m.groupValues[1]) ?: return@replace m.value
            if (LABEL_BEFORE.containsMatchIn(t.substring(0, m.range.first))) return@replace m.value
            times += m.groupValues[1]
            time
        }
        // 这段话里已经认定是时间的数字，再单独出现时一并改
        for (d in times) {
            val time = asTime(d) ?: continue
            t = Regex("(?<![\\d:.])$d(?![\\d:])").replace(t) { m ->
                val before = t.substring(0, m.range.first)
                val after = t.substring(m.range.last + 1)
                if (LABEL_BEFORE.containsMatchIn(before) || UNIT_AFTER.containsMatchIn(after)) m.value else time
            }
        }
        return t
    }
}
