package com.offlinetranslator.app.ocr

import org.json.JSONObject
import java.text.Normalizer

/**
 * 拍照翻译：菜单页的菜名/饮品词表（D-001P 合并前补）。离线 1.8B 不认识很多菜名（Quẩy→“狂欢”、라볶이→“炒饭”），
 * 菜单页上命中词表的说法按混元术语干预格式“X 翻译成 Y”加进提示词。
 * 词表 assets/lexicon/menu_terms.json；规则与 tests/ocr/menu_terms.py 一致（G-mirror，期望值 menu_terms_expected.json）：
 *  - 原文 NFC、小写后匹配；英/越/马来/印地要求命中处前后不是字母/附加符号/数字，其余语言按包含；
 *  - 长的说法优先、不重叠，按出现先后输出，最多 [LIMIT] 条。
 */
class MenuTerms private constructor(private val langs: Map<String, Pair<String, List<Pair<String, String>>>>) {

    private val exactMap: Map<String, Map<String, String>> = langs.mapValues { (_, v) ->
        HashMap<String, String>().also { m -> v.second.forEach { (s, t) -> m.putIfAbsent(s, t) } }
    }

    /** 整块原文（NFC、去首尾空格/制表符、小写）正好是词表里的一条：直接用词表译名，不调翻译模型（与 menu_terms.py exact 相同） */
    fun exact(text: String, src: String, tgt: String): String? {
        val (target, _) = langs[src] ?: return null
        if (target != tgt) return null
        val key = Normalizer.normalize(text, Normalizer.Form.NFC).trim(' ', '\t').lowercase()
        return exactMap[src]?.get(key)
    }

    /**
     * 菜名后面跟着份量/价格（“고로케 6개”“오징어볶음 15,000원”“등심(200g)”）或前面有编号时，去掉这些数字小段后正好是词表里的一条：
     * 词表译名 + 换成中文单位的数字（编号丢掉），不调翻译模型。只在译成中文时用；尾巴认不得就返回 null 照旧走模型。
     * 与 menu_terms.py exact_tail 相同（D-008P，真实韩文菜单实拍 600 道里多 38 道直接用词表）。
     */
    fun exactTail(text: String, src: String, tgt: String): String? {
        if (tgt != "zh") return null
        var t = Normalizer.normalize(text, Normalizer.Form.NFC).trim(' ', '\t')
        t = LEAD_INDEX.replaceFirst(t, "")
        val parts = ArrayList<String>()
        while (true) {
            val m = TAIL_TOKEN.find(t) ?: break
            if (m.range.first == 0) break
            val g = m.groupValues
            parts += when {
                m.groups[1] != null -> "(" + g[1] + unitZh(g[2]) + ")"
                m.groups[3] != null -> g[4] + CUR_PREFIX_ZH.getValue(g[3])
                else -> g[5] + unitZh(g[6])
            }
            t = t.substring(0, m.range.first).trimEnd(' ', '\t', '_', '-', '/', '·', ':')
        }
        if (parts.isEmpty() || t.isEmpty()) return null
        val name = exact(t, src, tgt) ?: return null
        return name + " " + parts.asReversed().joinToString(" ")
    }

    /** 返回 (原文里命中的那段, 译名) */
    fun lookup(text: String, src: String, tgt: String, limit: Int = LIMIT): List<Pair<String, String>> {
        val (target, rows) = langs[src] ?: return emptyList()
        if (target != tgt) return emptyList()
        var norm = Normalizer.normalize(text, Normalizer.Form.NFC)
        val low = norm.lowercase()
        if (low.length != norm.length) norm = low
        val word = src in WORD_LANGS
        val taken = ArrayList<IntRange>()
        val hits = ArrayList<Triple<Int, String, String>>()
        for ((s, t) in rows) {
            var start = 0
            while (true) {
                val i = low.indexOf(s, start)
                if (i < 0) break
                val j = i + s.length
                start = i + 1
                if (word && ((i > 0 && isWordChar(low[i - 1])) || (j < low.length && isWordChar(low[j])))) continue
                if (taken.any { i < it.last + 1 && it.first < j }) continue
                taken += i until j
                hits += Triple(i, norm.substring(i, j), t)
                break
            }
        }
        return hits.sortedWith(compareBy({ it.first }, { it.second }, { it.third })).take(limit).map { it.second to it.third }
    }

    companion object {
        const val LIMIT = 8
        /** 菜单页加场景说明的原文语言（D-001P 菜名对比实测有提升的；其余只用词表） */
        val HINT_LANGS = setOf<String>()
        private val WORD_LANGS = setOf("en", "vi", "ms", "hi")

        @Volatile private var shared: MenuTerms? = null
        val current: MenuTerms? get() = shared

        fun load(context: android.content.Context) {
            if (shared != null) return
            shared = runCatching { parse(context.assets.open("lexicon/menu_terms.json").bufferedReader().use { it.readText() }) }
                .onFailure { android.util.Log.w("MenuTerms", "菜名词表加载失败", it) }.getOrNull()
        }

        fun parse(json: String): MenuTerms {
            val root = JSONObject(json).getJSONObject("langs")
            val out = HashMap<String, Pair<String, List<Pair<String, String>>>>()
            root.keys().forEach { lang ->
                val o = root.getJSONObject(lang)
                val arr = o.getJSONArray("terms")
                val rows = (0 until arr.length()).map { i ->
                    val r = arr.getJSONArray(i)
                    Normalizer.normalize(r.getString(0), Normalizer.Form.NFC).lowercase() to r.getString(1)
                }.sortedWith(compareBy({ -it.first.length }, { it.first }))
                out[lang] = o.getString("target") to rows
            }
            return MenuTerms(out)
        }

        // ---- D-008P：菜名后的数字尾巴、价格货币（与 menu_terms.py 相同） ----
        private val UNIT_ZH = mapOf("개" to "个", "인분" to "人份", "그릇" to "碗", "잔" to "杯", "병" to "瓶", "마리" to "只", "접시" to "盘", "원" to "韩元",
            "個" to "个", "人前" to "人份", "皿" to "盘", "円" to "日元", "đ" to "越南盾", "₫" to "越南盾", "vnd" to "越南盾",
            "บาท" to "泰铢", "ชิ้น" to "个", "ກີບ" to "基普", "kip" to "基普", "pcs" to "个", "pc" to "个")
        private val CUR_PREFIX_ZH = mapOf("₩" to "韩元", "￦" to "韩元", "฿" to "泰铢", "₭" to "基普", "₫" to "越南盾")
        private val KEEP_UNITS = listOf("g", "kg", "ml", "l", "cc", "oz", "杯")
        private val UNIT_RE = (UNIT_ZH.keys + KEEP_UNITS).sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        private const val NUM = "[0-9][0-9.,]*"
        /** 一个尾巴小段：(200g) / ₩15,000 / 15,000원 / 6개 / 5,000 —— 组 1/2 括号里的数和单位，3/4 货币符号和数，5/6 数和单位 */
        private val TAIL_TOKEN = Regex("(?iu)(?:[\\(（]\\s*($NUM)\\s*($UNIT_RE)?\\s*[\\)）]|([₩￦฿₭₫])\\s*($NUM)|($NUM)\\s*($UNIT_RE)?)\\s*$")
        private val LEAD_INDEX = Regex("^\\s*[0-9]{1,2}[.)]?\\s+(?=\\D)")

        private fun unitZh(u: String): String = if (u.isEmpty()) "" else UNIT_ZH[u.lowercase()] ?: UNIT_ZH[u] ?: u

        private val CUR_ZH = listOf(
            "韩元" to Regex("[0-9]\\s*원|[₩￦]\\s*[0-9]"), "日元" to Regex("[0-9]\\s*円"),
            "泰铢" to Regex("[0-9]\\s*บาท|฿\\s*[0-9]"), "基普" to Regex("[0-9]\\s*ກີບ|₭\\s*[0-9]"),
            "越南盾" to Regex("[0-9]\\s*[đ₫]"))
        private val YUAN = Regex("([0-9][0-9.,]*)\\s*元")

        /**
         * 译成中文后：原文是当地货币（15,000원、980円、60บาท…）而译文写成“15,000元”（成了人民币）→ 改成“15,000韩元”。
         * 实拍韩文菜单 19 处带 원 的价格里 4 处这样错；原文只有一种当地货币时才改。与 menu_terms.py fix_currency 相同（D-008P）。
         * 先试过往提示词里加货币术语：4 处改对了，却多出 2 处菜名原样留韩文，所以改成翻完再修。
         */
        fun fixCurrency(src: String, out: String, srcLang: String, tgt: String): String {
            if (tgt != "zh") return out
            val hits = CUR_ZH.filter { it.second.containsMatchIn(src) }
            if (hits.size != 1) return out
            val name = hits[0].first
            return YUAN.replace(out) { it.groupValues[1] + name }
        }

        /** 和 Python unicodedata 的字母、附加符号、数字三大类一样 */
        private fun isWordChar(c: Char): Boolean = when (Character.getType(c).toByte()) {
            Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER, Character.MODIFIER_LETTER,
            Character.OTHER_LETTER, Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK,
            Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
            else -> false
        }

        /** 带货币的金额（与 menu_terms.py PRICE_TOKEN_RE 相同，只用 ASCII 数字和普通空格） */
        private val PRICE_TOKEN = Regex("[0-9][0-9.,]* ?(?:RM|Rp|VND|vnd|บาท|ກີບ|[Kk]ip|[$€£¥￥₩₫₭฿₹đĐ円元원])|(?:RM|Rp|[$€£¥￥₩₫₭฿₹]) ?[0-9]")
        const val PRICE_TOKENS_MIN = 8

        /** 是不是菜单/价目表页：价格块 ≥3 且占全部块 ≥15%，或全页带货币金额 ≥8 处（菜名和价格在同一块里时） */
        fun isMenuPage(prices: List<Boolean>, texts: List<String> = emptyList()): Boolean {
            val p = prices.count { it }
            if (p >= 3 && p >= 0.15 * prices.size) return true
            return texts.sumOf { PRICE_TOKEN.findAll(it).count() } >= PRICE_TOKENS_MIN
        }
    }
}
