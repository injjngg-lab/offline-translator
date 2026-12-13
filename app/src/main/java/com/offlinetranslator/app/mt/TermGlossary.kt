package com.offlinetranslator.app.mt

import android.content.Context
import com.offlinetranslator.app.core.Lang
import org.json.JSONObject

/**
 * 翻译术语表（成人/性话题多语词表 assets/lexicon/adult_lexicon.json）。
 * 匹配规则与 tests/bench/adult_lexicon.py 的 glossary() 完全一致（实测 Hy-MT3-1.8B 敏感词准确率 62%→84%，普通句子不受影响）：
 * - 原文小写；先把 blockers[源语言] 的普通词抹成等长空格；
 * - 英语/越南语按整词：非字母数字换空格、两边补空格，查 " 说法 "；
 * - 中日泰韩按子串，其中纯 ASCII 的说法（NTR、AV）要求前后不是 a-z0-9；
 * - 带 ~ 前缀的说法不触发；最长的说法优先，同一意思只取一次，命中后抹掉那段，最多 [LIMIT] 条；
 * - 译法取 target[目标语言]，没有就跳过。
 */
class TermGlossary private constructor(
    private val index: Map<String, List<Pair<String, Concept>>>,
    private val blockers: Map<String, List<String>>,
    private val hotwordsByLang: Map<String, List<String>>,
) {
    /** 可触发的说法（不带 ~），按词表顺序、忽略大小写去重；与 adult_lexicon.py 的 hotwords(lang) 一致 */
    fun hotwords(lang: Lang): List<String> = hotwordsByLang[lang.code].orEmpty()

    class Concept(val id: String, val target: Map<String, String>)

    fun lookup(text: String, from: Lang, to: Lang, limit: Int = LIMIT): List<Pair<String, String>> {
        val src = from.code
        val tgt = to.code
        val wordLang = src in WORD_LANGS
        var t = prep(text, src)
        val found = ArrayList<Pair<String, String>>()
        val used = HashSet<String>()
        for ((f, c) in index[src] ?: return found) {
            if (c.id in used) continue
            val translation = c.target[tgt] ?: continue
            if (!wordLang && f.all { it.code < 128 }) {
                // 中日泰韩里的拉丁字母说法要整词匹配，免得命中 Sintra 这种词的一部分
                val m = Regex("(?<![a-z0-9])" + Regex.escape(f) + "(?![a-z0-9])").find(t) ?: continue
                found += f to translation
                used += c.id
                t = t.substring(0, m.range.first) + " ".repeat(f.length) + t.substring(m.range.last + 1)
                if (found.size >= limit) break
                continue
            }
            val key = if (wordLang) " $f " else f
            if (key in t) {
                found += f to translation
                used += c.id
                t = t.replace(key, if (wordLang) "  " else " ".repeat(key.length))
                if (found.size >= limit) break
            }
        }
        return found
    }

    private fun prep(text: String, lang: String): String {
        var t = text.lowercase()
        for (b in blockers[lang].orEmpty()) t = t.replace(b, " ".repeat(b.length))
        if (lang in WORD_LANGS) t = " " + t.replace(NON_WORD, " ") + " "
        return t
    }

    companion object {
        const val LIMIT = 6
        private val WORD_LANGS = setOf("en", "vi")
        /** 对应 Python re 的 [^\w]+（Unicode 字母、数字、下划线以外） */
        private val NON_WORD = Regex("[^\\p{L}\\p{N}_]+")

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

        fun parse(json: String): TermGlossary {
            val root = JSONObject(json)
            val blockers = HashMap<String, List<String>>()
            root.optJSONObject("blockers")?.let { b ->
                for (lang in b.keys()) {
                    val arr = b.getJSONArray(lang)
                    blockers[lang] = (0 until arr.length()).map { arr.getString(it).lowercase() }.sortedByDescending { it.length }
                }
            }
            val index = HashMap<String, MutableList<Pair<String, Concept>>>()
            val hot = HashMap<String, MutableList<String>>()
            val hotSeen = HashMap<String, MutableSet<String>>()
            val concepts = root.getJSONArray("concepts")
            for (i in 0 until concepts.length()) {
                val c = concepts.getJSONObject(i)
                val targetObj = c.getJSONObject("target")
                val target = targetObj.keys().asSequence().associateWith { targetObj.getString(it) }
                val concept = Concept(c.getString("id"), target)
                val forms = c.getJSONObject("forms")
                for (lang in forms.keys()) {
                    val arr = forms.getJSONArray(lang)
                    for (j in 0 until arr.length()) {
                        val f = arr.getString(j)
                        if (!f.startsWith("~")) {
                            index.getOrPut(lang) { ArrayList() } += f.lowercase() to concept
                            if (hotSeen.getOrPut(lang) { HashSet() }.add(f.lowercase())) hot.getOrPut(lang) { ArrayList() } += f
                        }
                    }
                }
            }
            // 稳定排序：同长度保持词表顺序，与 Python sort 一致
            index.values.forEach { list -> list.sortByDescending { it.first.length } }
            return TermGlossary(index, blockers, hot)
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
