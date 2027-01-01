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
    private class Rule(val src: String, val match: Regex, val context: Regex?, val target: Map<String, String>,
                       val accept: Map<String, Regex> = emptyMap(), val ctxName: String = "")

    /** 返回 (原文说法, 译法)：每条规则最多一次，按表里的顺序；同一处文字只给第一条命中的规则 */
    fun lookup(text: String, from: Lang, to: Lang): List<Pair<String, String>> {
        val found = ArrayList<Pair<String, String>>()
        val taken = ArrayList<IntRange>()
        for (r in rules) {
            if (r.src != from.code) continue
            val t = r.target[to.code] ?: continue
            if (r.context != null && r.ctxName !in forcedContexts && !r.context.containsMatchIn(text)) continue
            for (m in r.match.findAll(text)) {
                if (taken.any { m.range.first <= it.last && it.first <= m.range.last }) continue
                taken += m.range
                found += m.value.lowercase() to t
                break
            }
        }
        return found
    }

    /** 命中的规则和它在原文里的每一处（同一处只给第一条命中的规则）。与 scene_terms.py _hit_rules 一致 */
    private fun hitRules(text: String, from: Lang, to: Lang): List<Pair<Rule, List<MatchResult>>> {
        val hits = ArrayList<Pair<Rule, List<MatchResult>>>()
        val taken = ArrayList<IntRange>()
        for (r in rules) {
            if (r.src != from.code || r.target[to.code] == null) continue
            if (r.context != null && r.ctxName !in forcedContexts && !r.context.containsMatchIn(text)) continue
            val ms = r.match.findAll(text).filter { m -> taken.none { m.range.first <= it.last && it.first <= m.range.last } }.toList()
            if (ms.isEmpty()) continue
            ms.forEach { taken += it.range }
            hits += r to ms
        }
        return hits
    }

    /**
     * N1（12-27）：快速档小模型不认术语表（机场 gate→“门”、connection→“连接”）。译完查命中的场景术语译法在不在译文里
     * （规则的 accept 是可接受的别的说法），返回少了的原文说法。与 scene_terms.py missing 一致
     */
    fun missing(out: String, text: String, from: Lang, to: Lang): List<String> {
        val low = out.lowercase()
        return hitRules(text, from, to).mapNotNull { (r, ms) ->
            val want = r.target.getValue(to.code)
            if (low.contains(want.lowercase()) || r.accept[to.code]?.containsMatchIn(out) == true) null else ms[0].value.lowercase()
        }
    }

    /** 命中的场景术语在原文里全部换成目标语言译法（gate 12 → 登机口 12），给小模型再翻一次用。与 scene_terms.py mix 一致 */
    fun mix(text: String, from: Lang, to: Lang): String {
        val spans = hitRules(text, from, to).flatMap { (r, ms) -> ms.map { Triple(it.range.first, it.range.last + 1, r.target.getValue(to.code)) } }
            .sortedBy { it.first }
        if (spans.isEmpty()) return text
        val sb = StringBuilder()
        var last = 0
        for ((a, b, t) in spans) { sb.append(text, last, a).append(t); last = b }
        return sb.append(text.substring(last)).toString()
    }

    companion object {
        /** 诊断记录：快速档译文少了场景术语、写进原文再翻的句数，和再翻还少、交混元的句数 */
        @Volatile var vnxRetried = 0
        @Volatile var vnxToHy = 0
        @Volatile private var shared: SceneTerms? = null
        /**
         * 场景模式（12-31）选了的场景：表里这些命名语境当作一直成立（比如“交通出行”时 air：gate→登机口不用等句子里出现 flight）。
         * 默认空，和以前完全一样。与 scene_terms.py FORCED 一致。
         */
        @Volatile var forcedContexts: Set<String> = emptySet()

        /** 场景模式 → 当作成立的命名语境 */
        fun contextsForScene(scene: String): Set<String> = when (scene) { "transit" -> setOf("air"); else -> emptySet() }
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
                val acc = o.optJSONObject("accept")?.let { a -> a.keys().asSequence().associateWith { Regex(a.getString(it), RegexOption.IGNORE_CASE) } }
                Rule(o.getString("src"), Regex(o.getString("match"), RegexOption.IGNORE_CASE),
                    ctx[c] ?: if (c.isEmpty()) null else Regex(c, RegexOption.IGNORE_CASE), tgt, acc ?: emptyMap(), if (c in ctx) c else "")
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
