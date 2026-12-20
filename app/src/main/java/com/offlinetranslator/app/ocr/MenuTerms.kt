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
