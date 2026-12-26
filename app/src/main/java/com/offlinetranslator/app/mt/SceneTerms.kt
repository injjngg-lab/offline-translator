package com.offlinetranslator.app.mt

import android.content.Context
import com.offlinetranslator.app.core.Lang
import org.json.JSONObject

/**
 * 场景术语表（普通对话用，和成人词表 [TermGlossary] 并列）：比如机场里 gate→登机口、standby→候补、connection→转机。
 * 规则在 assets/lexicon/scene_terms.json；评测对照实现 tests/bench/scene_terms.py 读同一个文件，
 * 匹配结果必须与 app/src/test/resources/scene_terms_expected.json（gen_scene_terms_expected.py 生成）逐句一致。
 * 12-14 实测（Hy-MT3-1.8B，普通对话回归集）：机场 11 条 3/11 → 11/11，约会/闲聊不触发。
 */
class SceneTerms private constructor(private val rules: List<Rule>) {
    private class Rule(val src: String, val match: Regex, val context: Regex?, val target: Map<String, String>)

    /** 返回 (原文说法, 译法)：每条规则最多一次，按表里的顺序；同一处文字只给第一条命中的规则 */
    fun lookup(text: String, from: Lang, to: Lang): List<Pair<String, String>> {
        val found = ArrayList<Pair<String, String>>()
        val taken = ArrayList<IntRange>()
        for (r in rules) {
            if (r.src != from.code) continue
            val t = r.target[to.code] ?: continue
            if (r.context != null && !r.context.containsMatchIn(text)) continue
            for (m in r.match.findAll(text)) {
                if (taken.any { m.range.first <= it.last && it.first <= m.range.last }) continue
                taken += m.range
                found += m.value.lowercase() to t
                break
            }
        }
        return found
    }

    companion object {
        @Volatile private var shared: SceneTerms? = null
        val current: SceneTerms? get() = shared

        fun load(context: Context) {
            if (shared != null) return
            shared = runCatching { parse(context.assets.open("lexicon/scene_terms.json").bufferedReader().use { it.readText() }) }
                .onFailure { android.util.Log.w("SceneTerms", "场景术语表加载失败", it) }.getOrNull()
        }

        internal fun install(s: SceneTerms?) { shared = s }

        fun parse(json: String): SceneTerms {
            val root = JSONObject(json)
            val ctx = HashMap<String, Regex>()
            root.optJSONObject("contexts")?.let { c -> c.keys().forEach { k -> ctx[k] = Regex(c.getString(k), RegexOption.IGNORE_CASE) } }
            val arr = root.getJSONArray("rules")
            val rules = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val c = o.optString("context", "")
                val tgt = o.getJSONObject("target").let { t -> t.keys().asSequence().associateWith { t.getString(it) } }
                Rule(o.getString("src"), Regex(o.getString("match"), RegexOption.IGNORE_CASE),
                    ctx[c] ?: if (c.isEmpty()) null else Regex(c, RegexOption.IGNORE_CASE), tgt)
            }
            return SceneTerms(rules)
        }

        /**
         * 词表命中在前，场景术语补在后面，总数不超过 [limit]，同一说法不重复；最后再补新词表（[NewWords.merge]，另算最多 4 条）。
         * 与 scene_terms.merge 一致。
         */
        fun merge(terms: List<Pair<String, String>>, text: String, from: Lang, to: Lang, limit: Int): List<Pair<String, String>> =
            NewWords.merge(mergeScene(terms, text, from, to, limit), text, from, to)

        private fun mergeScene(terms: List<Pair<String, String>>, text: String, from: Lang, to: Lang, limit: Int): List<Pair<String, String>> {
            val extra = current?.lookup(text, from, to).orEmpty()
            if (extra.isEmpty()) return terms
            val out = terms.toMutableList()
            val seen = terms.mapTo(HashSet()) { it.first.lowercase() }
            for (p in extra) {
                if (out.size >= limit) break
                if (seen.add(p.first)) out += p
            }
            return out
        }
    }
}
