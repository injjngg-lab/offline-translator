package com.offlinetranslator.app.mt

import android.content.Context
import com.offlinetranslator.app.core.Lang
import org.json.JSONObject

/**
 * 翻译术语表（成人/性话题多语词表 assets/lexicon/adult_lexicon.json，由 tests/bench/lexicon/build.py 生成）。
 * 匹配规则与 tests/bench/adult_lexicon.py 的 glossary() 完全一致（TermGlossaryTest 逐句比对）：
 * - 原文小写；先把 blockers[源语言] 的普通词抹成等长空格；
 * - 英语/越南语按整词：非字母数字换空格、两边补空格，查 " 说法 "（说法本身也同样去标点，don't → don t）；
 * - 中日泰韩按子串，其中纯 ASCII 的说法（NTR、AV）要求前后不是 a-z0-9；日语片假名短说法（≤3 字：イク、バック、ゴム）
 *   要求前一个字不是片假名、后一个字不是片假名大字（ッ/ァィゥェォ/ャュョ/ー 和同一说法重复可以），マイク、フィードバック 不再误中；
 * - 阿拉伯语（[AFFIX_LANGS]）也按整词，但第一个词前允许连写的 و/ف、ب/ل、ال 及其组合，最后一个词后允许连写的代词
 *   ني/ك/ه/ها/نا/كم/كن/هم/هن/و（ونيكني、بالزب、كسها 能认，ميكانيكي、عكس、كسر 不误中；见 [affixRegex]）；
 *   匹配前统一写法：去元音符号和拉长线、أإآٱ→ا、ى→ي、ة→ه（只用于匹配，显示不变）；屏蔽词在分词后按整词抹；
 * - 说法分三级（降级表 term_only / ctx_only 按语言列出，来源 tests/bench/lexicon/everyday.json）：
 *   · 明确的床上话（不带前缀、不在两张表里）：总是给译法，并且单凭它就进入成人语境；
 *   · 话题词 term_only（怀孕、避孕套、同性恋、性骚扰、妓女、阴道、卧槽……看病、买药、报警、聊新闻时也会说）：
 *     总是给译法，但不单凭它进入成人语境；已经在成人语境里时算一处命中；
 *   · 撞车词 ctx_only（上床→上床睡觉、快餐、harder、turn on、자기야）、带 @ 的，以及带 ~ 的（中日泰韩单字和 ctx_exclude 里的除外）：
 *     只在“成人语境”里才给译法；
 * - 没有明确床上话的句子，一句里凑齐两处证据也算成人话（[isAdult] / [evidence]）：韩语、日语很多床上话本身和日常词撞车
 *   （보지、자지、入れて），只能靠两处同时出现来认。证据 = 只在成人语境才算数的说法里不在 weak 表的，加上 pair_terms 表里的话题词；
 *   weak 表是日常高频的撞车词和称呼（오빠、パパ、爸爸、harder、baby）。没有 weak 表的语言（印地、马来）不启用（老挝语 D-007 起有）；
 * - D-001K：成人语境（亲密模式开）里，日常常用的撞车词（intimate_gate 表：weak 里 Tatoeba 日常句常出现的，一起去、套、出して、baby）
 *   只有本句另有成人/话题说法（[isAdult] 或 [contextHits] ≥2）、或前面几句有明确成人说法（[AdultContext.warm]）才给成人译法；
 *   亲密模式关时这些词本来就不给；
 * - 最长的说法优先，同一意思只取一次，命中后抹掉那段，最多 [LIMIT]（成人语境 [LIMIT_ADULT]）条；
 * - 译法取 target[目标语言]，没有就跳过。
 */
class TermGlossary private constructor(
    private val index: Map<String, List<Entry>>,
    private val blockers: Map<String, List<String>>,
    private val hotwordsByLang: Map<String, List<String>>,
    private val weak: Map<String, Set<String>> = emptyMap(),
    private val pairTerms: Map<String, Set<String>> = emptyMap(),
    /** D-022：骂人/身体两个意思共用的说法（asshole、bitch、twat）按前一个词取舍：语言 → (两可说法, insult_before, body_before)；见 everyday.json dual_insult */
    private val dualInsult: Map<String, Triple<Set<String>, Set<String>, Set<String>>> = emptyMap(),
    /** D-001K：亲密模式里本句另有成人说法才给成人译法的日常常用撞车词（everyday.json intimate_gate） */
    private val intimateGate: Map<String, Set<String>> = emptyMap(),
    /** D-009W：交叉评审后只在这个方向去掉的译法：方向（zh-th）→ 说法（小写）+ "\t" + 译法；与 adult_lexicon.py _PAIR_DROP 一致 */
    private val pairDrop: Map<String, Set<String>> = emptyMap(),
) {
    /** 可触发的说法（不带 ~），按词表顺序、忽略大小写去重；与 adult_lexicon.py 的 hotwords(lang) 一致（不含 ~ 和 @ 说法） */
    fun hotwords(lang: Lang): List<String> = hotwordsByLang[lang.code].orEmpty()

    class Concept(val id: String, val target: Map<String, String>, val cat: String = "")

    /**
     * key：匹配用（已规范化）；display：放进提示词的原文说法；adultOnly：只在成人语境触发；
     * termOnly：话题词，总是给译法，但不单凭它进入成人语境
     */
    class Entry(val key: String, val display: String, val concept: Concept, val adultOnly: Boolean, val termOnly: Boolean = false) {
        /** 中日泰韩里的纯 ASCII 说法要整词匹配（前后不是 a-z0-9），日语片假名短说法按片假名边界（见 [boundRegex]）：正则只编一次 */
        internal var ascii: Regex? = null
        /** 阿拉伯语：带前缀/代词后缀的整词匹配（见 [affixRegex]），正则只编一次 */
        internal var affix: Regex? = null
    }

    /**
     * D-017 提速：每次匹配不再把这语言几千条说法挨个在句子里找一遍，先按“说法的第一个词（英越马）/ 开头两个字（其余）
     * 在不在这句里”挑出候选，再按原来的顺序、原来的规则逐条核对。句子里没有说法开头那个词/那两个字，说法就不可能在句子里，
     * 所以结果和逐条找完全一样（TermGlossaryTest 照旧逐句和 adult_lexicon.py 比对），只是少做很多次查找。
     */
    private class LangIndex(val entries: List<Entry>, val byHead: Map<String, IntArray>, val wordLang: Boolean, val affixLang: Boolean = false) {
        /** 可能命中的说法，按词表顺序（长说法在前） */
        fun candidates(t: String): List<Entry> {
            val idx = java.util.BitSet(entries.size)
            if (affixLang) {
                // 阿拉伯语的词可能连着前缀/后缀（ونيكني），句子里的词不等于说法的第一个词：改成看第一个词是否作为子串出现
                for ((h, ks) in byHead) if (h in t) ks.forEach { idx.set(it) }
            } else if (wordLang) {
                for (w in t.split(' ')) if (w.isNotEmpty()) byHead[w]?.forEach { idx.set(it) }
            } else {
                var i = 0
                while (i < t.length) {
                    val n = Character.charCount(t.codePointAt(i))
                    byHead[t.substring(i, i + n)]?.forEach { idx.set(it) }
                    if (i + n < t.length) {
                        val n2 = n + Character.charCount(t.codePointAt(i + n))
                        byHead[t.substring(i, i + n2)]?.forEach { idx.set(it) }
                    }
                    i += n
                }
            }
            val out = ArrayList<Entry>(idx.cardinality())
            var k = idx.nextSetBit(0)
            while (k >= 0) { out += entries[k]; k = idx.nextSetBit(k + 1) }
            return out
        }
    }

    private val langIndex: Map<String, LangIndex> = index.mapValues { (lang, list) ->
        val wordLang = lang in WORD_LANGS
        val heads = HashMap<String, MutableList<Int>>()
        val adultOnlyKeys = list.filter { it.adultOnly }.mapTo(HashSet()) { it.key }
        list.forEachIndexed { i, e ->
            if (!wordLang) e.ascii = boundRegex(e.key, lang, e.key in adultOnlyKeys)
            if (lang in AFFIX_LANGS) e.affix = affixRegex(e.key)
            // 英越马按第一个词；其余按前两个字（只有一个字的说法按那个字）——泰文、老挝文好多说法开头同一个字，只按一个字挑剩下太多
            val head = if (wordLang) e.key.substringBefore(' ') else {
                val n1 = Character.charCount(e.key.codePointAt(0))
                if (n1 >= e.key.length) e.key else e.key.substring(0, n1 + Character.charCount(e.key.codePointAt(n1)))
            }
            heads.getOrPut(head) { ArrayList() } += i
        }
        LangIndex(list, heads.mapValues { it.value.toIntArray() }, wordLang, lang in AFFIX_LANGS)
    }

    /** 这句（已 [prep]）可能命中的说法，按词表顺序 */
    private fun cands(t: String, src: String): List<Entry> = langIndex[src]?.candidates(t).orEmpty()

    /**
     * 这句话本身算不算成人话：有明确的床上话；或者一句里凑齐两处证据（见 [evidence]）。话题词、撞车词单独一处不算。
     * 用来判断是否进入成人语境。与 adult_lexicon.py 的 is_adult 一致。
     */
    fun isAdult(text: String, from: Lang): Boolean {
        val src = from.code
        val t = prep(text, src)
        if (cands(t, src).any { !it.adultOnly && !it.termOnly && hit(t, it, src, text) }) return true
        return evidence(text, from) >= 2
    }

    /**
     * 一句话里有几处够当证据的说法（按意思去重，数到 [max] 为止）。与 adult_lexicon.py 的 evidence 一致。
     * 证据 = 只在成人语境才算数的说法（@ / ~ / 撞车词）里不在 weak 表的，加上 pair_terms 里的话题词；
     * weak 表里的和其余话题词不算，但照样占位（长说法优先、命中后抹掉）。这种语言没有 weak 表时不启用，返回 0。
     */
    fun evidence(text: String, from: Lang, max: Int = 2): Int {
        val src = from.code
        val weakForms = weak[src] ?: return 0
        val pair = pairTerms[src].orEmpty()
        val wordLang = src in WORD_LANGS
        var t = prep(text, src)
        val used = HashSet<String>()
        var n = 0
        if (src !in index) return 0
        for (e in cands(t, src)) {
            if (!(e.adultOnly || e.termOnly) || e.concept.id in used) continue
            val f = e.key
            val ax = e.affix
            if (ax != null) {
                if (!ax.containsMatchIn(t)) continue
                t = ax.replace(t, " ")
            } else if (e.ascii != null) {
                val m = e.ascii!!.find(t) ?: continue
                t = t.substring(0, m.range.first) + " ".repeat(f.length) + t.substring(m.range.last + 1)
            } else {
                val key = if (wordLang) " $f " else f
                if (!inText(key, t, src, text)) continue
                t = t.replace(key, if (wordLang) "  " else " ".repeat(key.length))
            }
            used += e.concept.id
            if (if (e.adultOnly) f !in weakForms else f in pair) {
                n++
                if (n >= max) break
            }
        }
        return n
    }

    /**
     * 这句话里有几处“只在成人语境才算数”的说法（@ / ~ / 撞车词 / 话题词，按意思去重，数到 [max] 为止）。
     * 用来判断一句本身没有明确成人说法的话，是否还属于前面那场亲密对话（见 [AdultContext]）。
     * 与 adult_lexicon.py 的 context_hits 一致。
     */
    fun contextHits(text: String, from: Lang, max: Int = 2): Int {
        val src = from.code
        val wordLang = src in WORD_LANGS
        var t = prep(text, src)
        val used = HashSet<String>()
        if (src !in index) return 0
        for (e in cands(t, src)) {
            if (!(e.adultOnly || e.termOnly) || e.concept.id in used) continue
            val f = e.key
            val ax = e.affix
            if (ax != null) {
                if (!ax.containsMatchIn(t)) continue
                t = ax.replace(t, " ")
            } else if (e.ascii != null) {
                val m = e.ascii!!.find(t) ?: continue
                t = t.substring(0, m.range.first) + " ".repeat(f.length) + t.substring(m.range.last + 1)
            } else {
                val key = if (wordLang) " $f " else f
                if (!inText(key, t, src, text)) continue
                t = t.replace(key, if (wordLang) "  " else " ".repeat(key.length))
            }
            used += e.concept.id
            if (used.size >= max) break
        }
        return used.size
    }

    fun lookup(
        text: String, from: Lang, to: Lang, adult: Boolean = false,
        limit: Int = if (adult) LIMIT_ADULT else LIMIT,
        /** D-001K：前面几句有明确成人说法（[AdultContext.warm]），日常常用撞车词照给成人译法；与 adult_lexicon.py glossary(warm=) 一致 */
        warm: Boolean = AdultContext.warm,
    ): List<Pair<String, String>> {
        val src = from.code
        val tgt = to.code
        val wordLang = src in WORD_LANGS
        var t = prep(text, src)
        val found = ArrayList<Pair<String, String>>()
        val used = HashSet<String>()
        if (src !in index) return found
        val gate = intimateGate[src].orEmpty()
        var ev: Boolean? = null
        for (e in cands(t, src)) {
            if (e.adultOnly && !adult) continue
            if (e.adultOnly && e.key in gate) {
                // 亲密模式里的日常常用撞车词：本句没有别的成人/话题说法就不给（“一起去吃饭”不该提示成高潮）
                if (ev == null) ev = warm || isAdult(text, from) || contextHits(text, from, 3) >= 2
                if (ev != true) continue
            }
            val c = e.concept
            if (c.id in used) continue
            val translation = c.target[tgt] ?: continue
            if (pairDrop["$src-$tgt"]?.contains(e.display + "\t" + translation) == true) continue
            val f = e.key
            if (wordLang && dualSkip(t, f, c, src)) continue
            val ax = e.affix
            if (ax != null) {
                if (!ax.containsMatchIn(t)) continue
                found += e.display to translation
                used += c.id
                t = ax.replace(t, " ")
                if (found.size >= limit) break
                continue
            }
            if (e.ascii != null) {
                // 中日泰韩里的拉丁字母说法要整词匹配，免得命中 Sintra 这种词的一部分；日语片假名短说法同理（マイク≠イク）
                val m = e.ascii!!.find(t) ?: continue
                found += e.display to translation
                used += c.id
                t = t.substring(0, m.range.first) + " ".repeat(f.length) + t.substring(m.range.last + 1)
                if (found.size >= limit) break
                continue
            }
            val key = if (wordLang) " $f " else f
            if (inText(key, t, src, text)) {
                found += e.display to translation
                used += c.id
                t = t.replace(key, if (wordLang) "  " else " ".repeat(key.length))
                if (found.size >= limit) break
            }
        }
        return found
    }

    /**
     * 骂人/身体两可的说法（D-022，与 adult_lexicon._dual_skip 逐字一样）：说法在句首或前一个词在 insult_before → 取骂人类意思；
     * 前一个词在 body_before → 取非骂人类意思；其余照词表顺序。返回 true = 这条（意思 c）让给另一个意思。
     */
    private fun dualSkip(t: String, f: String, c: Concept, src: String): Boolean {
        val d = dualInsult[src] ?: return false
        if (f !in d.first) return false
        val i = t.indexOf(" $f ")
        if (i < 0) return false
        val before = t.substring(0, i).trim()
        val prev = if (before.isEmpty()) "" else before.substring(before.lastIndexOf(' ') + 1)
        val insult = c.cat == "骂人"
        if (prev.isEmpty() || prev in d.second) return !insult
        if (prev in d.third) return insult
        return false
    }

    private fun hit(t: String, e: Entry, src: String, text: String): Boolean =
        e.affix?.containsMatchIn(t) ?: e.ascii?.containsMatchIn(t) ?: inText(if (src in WORD_LANGS) " ${e.key} " else e.key, t, src, text)

    /**
     * 说法 [key] 在不在 [t] 里。中文没有空格（D-009W，用户 12-25“词表不能影响这个要求”）：只是常见长词里的一截、或两个词中间凑出来的
     * （诵【经期】间、结【伴游】泳、我的手【指交】叉）不算，泰老日韩同理（[LongWords]）；[text] = 原句（[t] 是抹掉屏蔽词、已命中说法后的，位置不变）。与 adult_lexicon._in 一致。
     */
    private fun inText(key: String, t: String, src: String, text: String): Boolean {
        var i = t.indexOf(key)
        if (src in WORD_LANGS || src in AFFIX_LANGS) return i >= 0
        val low = text.lowercase().let { if (it.length == t.length) it else t }
        while (i >= 0) {
            if (!(if (src == "zh") ZhWords.accident(low, i, i + key.length) else LongWords.inside(low, i, i + key.length, src))) return true
            i = t.indexOf(key, i + 1)
        }
        return false
    }

    private fun prep(text: String, lang: String): String {
        var t = lower(text, lang)
        if (lang in AFFIX_LANGS || lang in BLOCK_WORD_LANGS) {
            // 阿拉伯语和 12-29 新语言：先分好词，屏蔽词按整词抹（与 adult_lexicon.py 的 BLOCK_WORD_LANGS 一致）
            t = " " + t.replace(NON_WORD, " ") + " "
            for (b in blockers[lang].orEmpty()) t = t.replace(" $b ", " ".repeat(b.length + 2))
            return t
        }
        for (b in blockers[lang].orEmpty()) t = t.replace(b, " ".repeat(b.length))
        if (lang in WORD_LANGS) t = " " + t.replace(NON_WORD, " ") + " "
        return t
    }

    companion object {
        const val LIMIT = 6
        const val LIMIT_ADULT = 8
        private val WORD_LANGS = setOf("en", "vi", "ms", "ar", "ru", "es", "pt", "fr", "de", "id", "tl", "tr", "it", "fa", "ur")
        /** 整词匹配但允许连写前缀和代词后缀的语言（阿拉伯语），与 adult_lexicon.py 的 AFFIX_LANGS 一致 */
        private val AFFIX_LANGS = setOf("ar")
        /** 屏蔽词去标点、按整词抹的语言（pique-nique、n'arrête pas de），与 adult_lexicon.py 的 BLOCK_WORD_LANGS 一致 */
        private val BLOCK_WORD_LANGS = setOf("ru", "es", "pt", "fr", "de", "id", "tl")
        /**
         * 前缀：و/ف（和）可再接 ب/ل（介词；ب 也是口语现在时 بنيكك）或冠词 ال（بال、لل）；不收 ك（ك+سكس=كسكس 古斯米）、ه/ح。
         * 后缀：宾格/所有格代词；不收 ي（سكسي 性感、جنسي 性的 这种形容词以 ي 结尾，زبي、كسي 直接写进词表）。与 adult_lexicon.py 逐字一致。
         */
        private const val AR_PRE = "(?:[\u0648\u0641]?(?:\u0628\u0627\u0644|\u0627\u0644|\u0644\u0644|[\u0628\u0644])?)"
        private const val AR_SUF = "(?:\u0646\u064a|\u0647\u0627|\u0647\u0645|\u0647\u0646|\u0646\u0627|\u0643\u0645|\u0643\u0646|[\u0643\u0647\u0648])?"
        /** 去元音符号、拉长线 */
        private val AR_MARKS = Regex("[\u064b-\u065f\u0670\u0640]")
        private val AR_MAP = mapOf('\u0623' to '\u0627', '\u0625' to '\u0627', '\u0622' to '\u0627', '\u0671' to '\u0627',
            '\u0649' to '\u064a', '\u0629' to '\u0647', '\u06cc' to '\u064a', '\u06a9' to '\u0643')

        private val KATA = Regex("[\u30a1-\u30fa\u30fc]+")
        private const val KATA_BIG = "[\u30a2\u30a4\u30a6\u30a8\u30aa-\u30c2\u30c4-\u30e2\u30e4\u30e6\u30e8-\u30fa]"

        /**
         * 要按边界匹配的说法（中日泰韩里的纯 ASCII 说法；日语 ≤3 字、只在成人语境触发的片假名撞车词，如 イク、バック）的正则，其余 null。
         * 明确/话题词（ゲイ、レイプ、フェチ）不限，セカンドレイプ、メガネフェチ 照认。与 adult_lexicon.py 的 _bound 逐字一致
         */
        internal fun boundRegex(f: String, lang: String, adultOnly: Boolean = true): Regex? {
            if (f.all { it.code < 128 }) return Regex("(?<![a-z0-9])" + Regex.escape(f) + "(?![a-z0-9])")
            if (lang == "ja" && adultOnly && f.length <= 3 && KATA.matches(f)) {
                val e = Regex.escape(f)
                return Regex("(?<![\u30a1-\u30fa\u30fc])$e(?!(?!$e)$KATA_BIG)")
            }
            return null
        }

        /** 阿拉伯语说法（已规范化、词间一个空格）的匹配正则；与 adult_lexicon.py 的 _affix_rx 逐字一致 */
        internal fun affixRegex(f: String): Regex =
            Regex("(?<= )" + AR_PRE + f.split(' ').joinToString(" ") { Regex.escape(it) } + AR_SUF + "(?= )")
        /** 对应 Python re 的 [^\w]+（Unicode 字母、数字、下划线以外） */
        private val NON_WORD = Regex("[^\\p{L}\\p{N}_]+")

        /**
         * 与 adult_lexicon.py 的 _lower 一致：小写；老挝文同一个字的两种写法（ຳ 和拆开的 ໍ+າ、ໜ/ໝ/ຫຼ 和 ຫ+ນ/ມ/ລ）
         * 统一成合一写法（网页语料、人工转写多是拆开的，识别模型多是合一的）
         */
        internal fun lower(s: String, lang: String): String {
            var t = s.lowercase()
            if (lang == "lo") {
                t = LO_AM.replace(t, "$1\u0eb3")
                for ((a, b) in LO_NORM) t = t.replace(a, b)
                t = LO_SP.replace(t, "")
            } else if (lang == "ar") {
                t = AR_MARKS.replace(t, "")
                t = buildString(t.length) { for (ch in t) append(AR_MAP[ch] ?: ch) }
            }
            return t
        }
        /** 老挝文按词断开的识别结果（“ອ້າຍ ງຽນ ຫຼາຍ”）：老挝字之间的空格去掉再匹配（老挝文书写本来不按词空格） */
        private val LO_SP = Regex("(?<=[\u0e80-\u0eff])\\s+(?=[\u0e80-\u0eff])")
        /** 拆开写时声调符号可能在 ໍ 前也可能夹在 ໍ 和 າ 中间：ນ້ໍາ、ນໍ້າ → ນ້ຳ */
        private val LO_AM = Regex("\u0ecd([\u0ec8-\u0ecb]?)\u0eb2")
        private val LO_NORM = listOf("\u0eab\u0e99" to "\u0edc", "\u0eab\u0ea1" to "\u0edd", "\u0eab\u0ea5" to "\u0eab\u0ebc")

        /** 与 adult_lexicon.py 的 _norm_form 一致 */
        internal fun normForm(f: String, lang: String): String {
            val low = lower(f, lang)
            return if (lang in WORD_LANGS) low.replace(NON_WORD, " ").trim().split(Regex(" +")).filter { it.isNotEmpty() }.joinToString(" ") else low
        }

        @Volatile private var shared: TermGlossary? = null
        /** 最近一次加载失败的原因（诊断用） */
        @Volatile var loadError: Throwable? = null
            private set

        /** App 启动后在后台调用一次；加载前或加载失败时 [current] 为 null，翻译照常（不加术语） */
        fun load(context: Context) {
            if (shared != null) return
            shared = runCatching {
                parse(context.assets.open("lexicon/adult_lexicon.json").bufferedReader().use { it.readText() })
            }.onFailure { loadError = it; android.util.Log.w("TermGlossary", "术语表加载失败", it) }.getOrNull()
        }

        val current: TermGlossary? get() = shared

        /** 单元测试用：直接装入一个词表 */
        internal fun install(g: TermGlossary?) { shared = g }

        fun parse(json: String): TermGlossary {
            val root = JSONObject(json)
            val blockers = HashMap<String, List<String>>()
            root.optJSONObject("blockers")?.let { b ->
                for (lang in b.keys()) {
                    val arr = b.getJSONArray(lang)
                    // 阿拉伯语的屏蔽词按整词，规范化成和说法一样的写法
                    blockers[lang] = (0 until arr.length()).map { if (lang in AFFIX_LANGS || lang in BLOCK_WORD_LANGS) normForm(arr.getString(it), lang) else lower(arr.getString(it), lang) }
                        .sortedByDescending { it.length }
                }
            }
            val ctxExclude = HashMap<String, Set<String>>()
            root.optJSONObject("ctx_exclude")?.let { b ->
                for (lang in b.keys()) {
                    val arr = b.getJSONArray(lang)
                    ctxExclude[lang] = (0 until arr.length()).map { normForm(arr.getString(it), lang) }.toHashSet()
                }
            }
            val termOnly = formSet(root, "term_only")
            val ctxOnly = formSet(root, "ctx_only")
            val index = HashMap<String, MutableList<Entry>>()
            val hot = HashMap<String, MutableList<String>>()
            val hotSeen = HashMap<String, MutableSet<String>>()
            val concepts = root.getJSONArray("concepts")
            for (i in 0 until concepts.length()) {
                val c = concepts.getJSONObject(i)
                val targetObj = c.getJSONObject("target")
                val target = targetObj.keys().asSequence().associateWith { targetObj.getString(it) }
                val concept = Concept(c.getString("id"), target, c.optString("cat"))
                val forms = c.getJSONObject("forms")
                for (lang in forms.keys()) {
                    val arr = forms.getJSONArray(lang)
                    for (j in 0 until arr.length()) {
                        val f = arr.getString(j)
                        if (!f.startsWith("~") && !f.startsWith("@") && hotSeen.getOrPut(lang) { HashSet() }.add(f.lowercase())) hot.getOrPut(lang) { ArrayList() } += f
                        val prefixed = f.startsWith("@") || f.startsWith("~")
                        val raw = if (prefixed) f.substring(1) else f
                        val key = normForm(raw, lang)
                        if (key.isEmpty()) continue
                        if (f.startsWith("~")) {
                            val ok = (lang in WORD_LANGS || key.length >= 2) && key !in ctxExclude[lang].orEmpty()
                            if (!ok) continue
                        }
                        val ctx = prefixed || key in ctxOnly[lang].orEmpty()
                        index.getOrPut(lang) { ArrayList() } +=
                            Entry(key, raw.lowercase(), concept, ctx, !ctx && key in termOnly[lang].orEmpty())
                    }
                }
            }
            // 稳定排序：同长度保持词表顺序，与 Python sort 一致
            index.values.forEach { list -> list.sortByDescending { it.key.length } }
            // D-022：两类共用的说法 = 这语言里既出现在骂人类意思又出现在别的类意思的说法（只对按词分写的语言）
            val dual = HashMap<String, Triple<Set<String>, Set<String>, Set<String>>>()
            root.optJSONObject("dual_insult")?.let { b ->
                for (lang in b.keys()) {
                    val cfg = b.optJSONObject(lang) ?: continue
                    if (lang !in WORD_LANGS) continue
                    val cats = HashMap<String, HashSet<Boolean>>()
                    for (e in index[lang].orEmpty()) cats.getOrPut(e.key) { HashSet() }.add(e.concept.cat == "骂人")
                    fun arr(n: String) = cfg.optJSONArray(n)?.let { a -> (0 until a.length()).map { a.getString(it) }.toHashSet() } ?: HashSet()
                    dual[lang] = Triple(cats.filterValues { it.size == 2 }.keys.toHashSet(), arr("insult_before"), arr("body_before"))
                }
            }
            val pairDrop = HashMap<String, Set<String>>()
            root.optJSONObject("pair_drop")?.let { pd ->
                for (d in pd.keys()) {
                    val a = pd.getJSONArray(d)
                    pairDrop[d] = (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getString(0).lowercase() + "\t" + p.getString(1) } }.toHashSet()
                }
            }
            return TermGlossary(index, blockers, hot, formSet(root, "weak"), formSet(root, "pair_terms"), dual, formSet(root, "intimate_gate"), pairDrop)
        }

        /** 词表里按语言列出的说法表（term_only / ctx_only / weak / pair_terms），规范化成匹配用的写法；旧词表没有这些表时为空 */
        private fun formSet(root: JSONObject, name: String): Map<String, Set<String>> {
            val out = HashMap<String, Set<String>>()
            root.optJSONObject(name)?.let { b ->
                for (lang in b.keys()) {
                    val arr = b.getJSONArray(lang)
                    out[lang] = (0 until arr.length()).map { normForm(arr.getString(it), lang) }.toHashSet()
                }
            }
            return out
        }

        /** 混元官方术语干预格式；没有命中时返回空串（提示词完全不变） */
        fun promptPrefix(terms: List<Pair<String, String>>): String =
            if (terms.isEmpty()) "" else buildString {
                append("参考下面的翻译：\n")
                terms.forEach { (s, t) -> append(s).append(" 翻译成 ").append(t).append('\n') }
                append('\n')
            }
    }
}
