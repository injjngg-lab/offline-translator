package com.offlinetranslator.app.mt

/**
 * 成人语境下翻译前的整理：去掉口头重复、补上识别漏掉的断句、把长话拆成短句分别翻译，再把译文接起来。
 * 必须与 tests/adult_dialogue/segment.py 逐条一致（SpeechSegmenterTest 用 segment_expected.json 核对）。
 *
 * 为什么要拆：1.8B 翻译模型遇到一长串没有主语的短句（床上说话就是这样）会把人称、结构搅在一起，
 * 词表提示一多还互相打架；一句一句翻，每句只带自己的提示，结果稳得多。只在成人语境用，普通对话不动。
 */
object SpeechSegmenter {
    /** 一句超过这么多字（英/越/韩按 3 个字母算 1）才按逗号再拆 */
    const val SOFT_OVER = 18
    /** 整句不超过这么多字就不拆 */
    const val WHOLE_MAX = 20

    private val NOSPACE = setOf("zh", "ja", "th")
    private const val HARD = "。？！?!…；;؟؛\n"
    private const val SOFT = "，,、،"
    private const val CJK = "\\u4e00-\\u9fff"
    private const val Q_START = "能不能|可不可以|可以不可以|有没有|是不是|想不想|要不要"
    private const val NO_BREAK_BEFORE = "你我他她它您们这那的地得不要想看问说道知就都还才也又但可总于只算正真若如既老却便倒需重主所没"
    private const val TAIL = "啊呀哇哦噢嗯呃"
    private const val WS = " \\t\\r\\n\\u00a0\\u3000"

    private val RE_REPEAT = Regex("([$CJK]{3,12}?)(?:[，,、 ]*\\1)+(?=[$CJK])(?![$TAIL])")
    private val RE_HM = Regex("(?<=[$CJK])(?<![${TAIL}哼])嗯(?=[$CJK])(?![${TAIL}哼])")
    private val RE_MA = Regex("吗(?=[$CJK])(?!啡)")
    private val RE_QQ = Regex("(?<=[$CJK]{5})(?<![$NO_BREAK_BEFORE])(?=$Q_START)")
    private val RE_Q_TAIL = Regex(
        "(?<![$CJK])((?:$Q_START|是[$CJK]+?还是)[$CJK]{2,}?)(?<![$NO_BREAK_BEFORE])((?:有|能|可以)[$CJK]{1,6}吗)(?![$CJK])",
    )
    private const val PARTS = "龟头|蛋蛋|乳头|奶头|屁眼|阴蒂|奶子"
    /** 一串不带标点的指令（龟头舔蛋蛋吸蛋蛋）：部位名后面紧跟“动作+部位”时断开 */
    private val RE_PART_VERB = Regex("(?<=$PARTS)(?=[舔吸含亲揉咬](?:我的|你的|爸爸的)?(?:$PARTS|鸡巴|逼))")
    private val RE_OPEN_MOUTH = Regex("(?<=嘴张开)(?=[$CJK])(?![点些了啊呀吧嘛着])")
    private val RE_SENT_NOSPACE = Regex("[^。？！?!…；;؟؛\\n]+[。？！?!…；;؟؛\\n]*")
    private val RE_SENT_SPACE = Regex("(?<=[.?!…;؟؛])[$WS]+|\\n+")
    private val RE_PART_NOSPACE = Regex("[^，,、]+[，,、]*")
    private val RE_TAIL = Regex("(.*?[$CJK]{3})[$TAIL]+([${Regex.escape(HARD)}]*)", RegexOption.DOT_MATCHES_ALL)
    private val RE_Q_END = Regex("(吗|呢|么|没有)$")
    private val RE_A_NOT_A = Regex("([$CJK])不\\1")
    private val RE_Q_BEGIN = Regex("^($Q_START)")

    /**
     * 只处理中文识别结果：
     * 1. 说到一半重来的重复并成一次（想不想要想不想要爸爸的… → 想不想要爸爸的…）。只并 3–12 个汉字的单位，
     *    两个字的（爸爸爸爸）不动；重复完就结束的（我要到了我要到了！）是强调，不动；
     * 2. 句中单独的“嗯”是说话人的停顿，换成逗号；
     * 3. “吗”后面还接着话，补一个问号；
     * 4. 一口气连着问两句，第二个问句前补逗号。
     */
    fun tidy(text: String, lang: String): String {
        if (lang != "zh") return text
        var t = text
        while (true) {
            val next = RE_REPEAT.replace(t, "$1")
            if (next == t) break
            t = next
        }
        t = RE_HM.replace(t, "，")
        t = RE_MA.replace(t, "吗？")
        t = RE_QQ.replace(t, "，")
        t = RE_Q_TAIL.replace(t, "$1，$2")
        t = RE_PART_VERB.replace(t, "，")
        t = RE_OPEN_MOUTH.replace(t, "，")
        return t
    }

    /** 一句话有多少“字”：中日泰按字数，英/越/韩等按 3 个字母算 1 */
    fun units(text: String, lang: String): Int = len(text.pyStrip(), lang)

    private fun len(s: String, lang: String): Int {
        val n = s.codePointCount(0, s.length)
        return if (lang in NOSPACE) n else (n + 2) / 3
    }

    private fun String.rstrip(chars: String) = trimEnd { it in chars }
    private fun String.strip(chars: String) = trim { it in chars }
    /** Python 的 str.strip()：去掉首尾的空白 */
    private fun isPySpace(c: Char) = c.isWhitespace() || c == '\u001c' || c == '\u001d' || c == '\u001e' || c == '\u001f' || c == '\u0085'
    private fun String.pyStrip() = trim { isPySpace(it) }
    private fun String.pyRstrip() = trimEnd { isPySpace(it) }

    /**
     * 整句不超过 [wholeMax] 个字（英/越/韩按 3 个字母算 1）就不拆：短短两三句连在一起翻，上下文更完整。
     * 超过了先按句末标点拆；中文里一句超过 [softOver] 个字再按逗号拆，不到 3 个字的小片段并到后一段（最后一段并到前一段）。
     * 只有中文按逗号拆：中文口语一串短句都不带主语，其他语言没有这个问题，拆了反而丢上下文。
     */
    fun split(text: String, lang: String, softOver: Int = SOFT_OVER, wholeMax: Int = WHOLE_MAX): List<String> {
        val t = text.pyStrip()
        if (t.strip("$SOFT$HARD ").isEmpty()) return emptyList()
        if (len(t, lang) <= wholeMax) return listOf(t)
        val sents = if (lang in NOSPACE) RE_SENT_NOSPACE.findAll(t).map { it.value }.toList() else t.split(RE_SENT_SPACE)
        val out = ArrayList<String>()
        for (raw in sents) {
            val s = raw.pyStrip()
            if (s.strip("$SOFT$HARD ").isEmpty()) continue
            if (lang != "zh" || len(s, lang) <= softOver) {
                out += s
                continue
            }
            var cur = ""
            for (m in RE_PART_NOSPACE.findAll(s)) {
                val p = m.value
                if (cur.isEmpty()) {
                    cur = p
                } else if (len(cur.rstrip("$SOFT "), lang) < 3) {
                    cur += p
                } else {
                    out += cur
                    cur = p
                }
            }
            if (cur.isNotEmpty()) {
                if (out.isNotEmpty() && len(cur.rstrip("$SOFT$HARD "), lang) < 3 && out.last().last() in SOFT) {
                    out[out.size - 1] = out.last() + cur
                } else {
                    out += cur
                }
            }
        }
        return out
    }

    /** 送去翻译的片段：去掉末尾的逗号；中文再去掉句尾的语气字（屁股抬起来啊 → 屁股抬起来），剩下不到 3 个字的不去 */
    fun cleanPiece(piece: String, lang: String): String {
        var p = piece.pyStrip().rstrip("$SOFT ")
        if (lang == "zh") {
            val m = RE_TAIL.matchEntire(p)
            if (m != null && m.groupValues[1].last() !in TAIL) p = m.groupValues[1] + m.groupValues[2]
        }
        return p
    }

    fun isQuestion(piece: String, lang: String): Boolean {
        var p = piece.trimEnd(' ')
        if (p.endsWith("?") || p.endsWith("？")) return true
        if (lang != "zh") return false
        p = p.rstrip(HARD + TAIL)
        return RE_Q_END.containsMatchIn(p) || RE_A_NOT_A.containsMatchIn(p) || RE_Q_BEGIN.containsMatchIn(p)
    }

    /** 英语/越南语句首字母大写（流式显示时每段开头也用） */
    fun capitalize(t: String, tgt: String): String =
        if ((tgt == "en" || tgt == "vi") && t.isNotEmpty() && t[0].isLowerCase()) t.substring(0, 1).uppercase() + t.substring(1) else t

    /**
     * 一段译文的收尾：去掉首尾空白和结尾的逗号；句首大写；原文是问句而译文没有问号就补上。
     * 分成几段翻的（[sole] 为 false）每段没有句末标点还要补句号，好接成一整段；整句只有一段时不补句号。
     * D-007E（真机诊断 340c67d：长句在逗号处切开后每块补句号，译文中间断成两句）：原文这一块以逗号结尾（切块时在句中逗号处切开的），
     * 不补句号；后面还有块（[more]）就补逗号接上。中文译文统一全角标点、金额满万按“万/亿”写（[zhTidy]）。
     */
    fun polish(out: String, srcPiece: String, src: String, tgt: String, sole: Boolean = false, more: Boolean = false): String {
        var t = out.pyStrip()
        while (t.isNotEmpty() && t.last() in ",，、") t = t.dropLast(1).pyRstrip()
        if (t.isEmpty()) return t
        t = capitalize(t, tgt)
        if (tgt == "zh") t = zhTidy(t)
        val q = isQuestion(srcPiece, src)
        val wide = tgt == "zh" || tgt == "ja"
        if (q && t.last() in ".。" && !t.endsWith("..") && !t.endsWith("。。")) {
            t = t.dropLast(1).pyRstrip()
            if (t.isEmpty()) return t
        }
        val mid = !sole && endsSoft(srcPiece)
        if (mid && !q) {
            if (t.last() in ".。" && !t.endsWith("..") && !t.endsWith("。。") && !t.endsWith("...")) {
                t = t.dropLast(1).pyRstrip()
                if (t.isEmpty()) return t
            }
            if (more && t.last() !in "$END_OK—") t += if (wide) "，" else ","
            return t
        }
        if (t.last() !in END_OK) {
            if (q) t += if (wide) "？" else "?"
            else if (!sole) t += if (wide) "。" else "."
        }
        return t
    }

    /** 原文这一块是不是在句中逗号处切开的（以逗号、顿号、冒号结尾；切块时逗号留在前一块） */
    fun endsSoft(piece: String): Boolean {
        val p = piece.trim { it in " \t\r\n\u00a0\u3000" }
        return p.isNotEmpty() && p.last() in ",，、:：،"
    }

    private const val ZH_CLOSE = "”’）」』"
    private val RE_ZH_COMMA = Regex("(?<=[$CJK$ZH_CLOSE])[ ]*,[ ]*|(?<![0-9]),[ ]*(?=[$CJK“‘（「『])")
    private val RE_ZH_Q = Regex("(?<=[$CJK${ZH_CLOSE}0-9%])[ ]*\\?")
    private val RE_ZH_EX = Regex("(?<=[$CJK$ZH_CLOSE])[ ]*!")
    private val RE_ZH_COLON = Regex("(?<=[$CJK])[ ]*:[ ]*")
    private val RE_ZH_SEMI = Regex("(?<=[$CJK])[ ]*;[ ]*")
    private val RE_ZH_DOTS = Regex("\\.{3,}|。{3,}|…+")
    private val RE_ZH_PERIOD = Regex("(?<=[$CJK$ZH_CLOSE])\\.(?![0-9.])")
    private val RE_ZH_MONEY = Regex(
        "(?<![0-9.,])([0-9]{1,3}(?:,[0-9]{3})+|[0-9]{5,})(?![0-9.,])(?=[ ]*(?:元|美元|人民币|欧元|英镑|日元|港元|港币|韩元|泰铢|越南盾|澳元|加元|新元|卢比|块钱|块))",
    )

    /** 中文译文：半角标点换全角（快模型出半角、混元出全角，同一气泡里混着）；省略号统一“……”；金额满万写成“2.8万美元”“21亿元” */
    fun zhTidy(text: String): String {
        var t = RE_ZH_DOTS.replace(text, "……")
        t = RE_ZH_COMMA.replace(t, "，")
        t = RE_ZH_Q.replace(t, "？")
        t = RE_ZH_EX.replace(t, "！")
        t = RE_ZH_COLON.replace(t, "：")
        t = RE_ZH_SEMI.replace(t, "；")
        t = RE_ZH_PERIOD.replace(t, "。")
        return RE_ZH_MONEY.replace(t) { m ->
            val n = m.groupValues[1].replace(",", "").toBigInteger()
            var res = m.value
            for ((unit, div) in listOf("亿" to 100_000_000L, "万" to 10_000L)) {
                val d = div.toBigInteger()
                val step = (div / 100).toBigInteger()
                if (n >= d && n.mod(step).signum() == 0) {
                    val v = n.divide(step)
                    val whole = v.divide(100.toBigInteger())
                    val frac = v.mod(100.toBigInteger()).toInt()
                    res = "$whole" + (if (frac != 0) ".%02d".format(java.util.Locale.ROOT, frac).trimEnd('0') else "") + unit
                    break
                }
            }
            res
        }
    }

    private const val END_OK = ".?!。？！…~～♡♥\"'”’)）"

    fun joiner(tgt: String): String = if (tgt == "zh" || tgt == "ja") "" else " "

    fun join(pieces: List<String>, tgt: String): String = pieces.filter { it.isNotEmpty() }.joinToString(joiner(tgt))

    /**
     * 很长的一段话（手动结束录音可以一口气说几分钟）不能整段塞给翻译模型：会超出它的上下文、后半截被截断。
     * 超过 [longMax] 个字（英/越/韩按 3 个字母算 1）就切成每块不超过 [chunkMax] 的几块，尽量在句末断，
     * 一句话本身太长再按逗号、空格断，实在没处断才硬切。不超过 [longMax] 的原样返回。
     */
    fun chunks(text: String, lang: String, longMax: Int = LONG_MAX, chunkMax: Int = CHUNK_MAX): List<String> {
        val t = text.pyStrip()
        if (len(t, lang) <= longMax) return listOf(text)
        val tight = lang == "zh" || lang == "ja"
        val sep = if (tight) "" else " "
        val atoms = ArrayList<String>()
        val sents = if (lang in NOSPACE) RE_SENT_NOSPACE.findAll(t).map { it.value }.toList() else t.split(RE_SENT_SPACE)
        for (raw in sents) {
            val s = raw.pyStrip()
            if (s.isEmpty()) continue
            if (len(s, lang) <= longMax) {   // D-007E：单句不超过 longMax 整句送，不在逗号处切（原来按 chunkMax）
                atoms += s
                continue
            }
            // 一句话本身就太长：按逗号断
            val parts = if (tight) RE_PART_NOSPACE.findAll(s).map { it.value }.toList() else s.split(RE_SOFT_SPACE)
            for (rawPart in parts) {
                val p = rawPart.pyStrip()
                if (p.isEmpty()) continue
                if (len(p, lang) <= chunkMax) {
                    atoms += p
                } else if (tight) {
                    // 中日文没有空格：硬切
                    val cps = p.codePoints().toArray()
                    var i = 0
                    while (i < cps.size) {
                        val j = minOf(cps.size, i + chunkMax)
                        atoms += String(cps, i, j - i)
                        i = j
                    }
                } else {
                    // 按空格（词）断
                    var cur = ""
                    for (w in p.split(RE_SPACES)) {
                        if (w.isEmpty()) continue
                        if (cur.isNotEmpty() && len("$cur $w", lang) > chunkMax) {
                            atoms += cur
                            cur = w
                        } else {
                            cur = if (cur.isEmpty()) w else "$cur $w"
                        }
                    }
                    if (cur.isNotEmpty()) atoms += cur
                }
            }
        }
        val out = ArrayList<String>()
        var cur = ""
        for (a in atoms) {
            if (cur.isEmpty()) {
                cur = a
            } else if (len(cur + sep + a, lang) <= chunkMax) {
                cur += sep + a
            } else {
                out += cur
                cur = a
            }
        }
        if (cur.isNotEmpty()) out += cur
        return if (out.isEmpty()) listOf(text) else out
    }

    /** 超过这么多字的话要切块翻译 */
    const val LONG_MAX = 100
    /** 切块翻译时每块最多这么多字 */
    const val CHUNK_MAX = 70
    private val RE_SOFT_SPACE = Regex("(?<=[,;:،])[$WS]+")
    private val RE_SPACES = Regex("[$WS]+")

    /** 整理并拆成要分别翻译的片段 */
    fun segments(text: String, lang: String, softOver: Int = SOFT_OVER): List<String> =
        split(tidy(text, lang), lang, softOver).map { cleanPiece(it, lang) }.filter { it.isNotEmpty() }
}
