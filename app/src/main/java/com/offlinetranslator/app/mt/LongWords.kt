package com.offlinetranslator.app.mt

import android.content.Context
import org.json.JSONObject

/**
 * 泰、老挝、日、韩、越语：词表命中的一段是不是更长的词里的一截（D-009W，用户 12-25“词表不能影响这个要求”：整句意思没错最重要）。
 * 中文按分词判断（[ZhWords]）；这几种语言用事先算好的清单 assets/lexicon/long_words.json（tests/bench/long_words/build.py 拿现成词典算出）：
 * 写法 → 它落在长词里时前后多出来的字，如 스포 → |츠（스포츠 体育，不是“剧透”）、จกตา → กระ|（กระจกตา 眼角膜）。前后正好是这些字就不算命中。
 * 对照实现 tests/bench/long_words.py，结果必须与 app/src/test/resources/long_words_expected.json 一致（LongWordsTest）。
 */
object LongWords {
    private val GAPPY = setOf("th", "lo")
    private const val SPAN = 40

    @Volatile private var words: Map<String, Map<String, List<Pair<String, String>>>> = emptyMap()

    /** [low] = 小写的整句；[low] 的 [a, b) 是更长的词里的一截（不算命中）返回 true */
    fun inside(low: String, a: Int, b: Int, lang: String): Boolean {
        val d = words[lang] ?: return false
        var f = low.substring(a, b)
        val gappy = lang in GAPPY
        if (gappy) f = squeeze(f)
        val v = d[f] ?: return false
        var left = low.substring(maxOf(0, a - SPAN), a)
        var right = low.substring(b, minOf(low.length, b + SPAN))
        if (gappy) {   // 写法前后紧挨空格：空格本身就是断句，那一边不算连着长词
            left = if (a > 0 && low[a - 1].isWhitespace()) "" else squeeze(left)
            right = if (b < low.length && low[b].isWhitespace()) "" else squeeze(right)
        }
        return v.any { left.endsWith(it.first) && right.startsWith(it.second) }
    }

    private fun squeeze(s: String) = s.filterNot { it.isWhitespace() }

    internal fun install(json: String) {
        val o = JSONObject(json).getJSONObject("words")
        val m = HashMap<String, Map<String, List<Pair<String, String>>>>()
        for (l in o.keys()) {
            val d = o.getJSONObject(l)
            val r = HashMap<String, List<Pair<String, String>>>()
            for (f in d.keys()) {
                val a = d.getJSONArray(f)
                r[f] = List(a.length()) { i -> a.getString(i).let { it.substringBefore('|') to it.substringAfter('|') } }
            }
            m[l] = r
        }
        words = m
    }

    /** 启动时（后台线程）最先读，后面各词表都要用 */
    fun load(context: Context) {
        runCatching { install(context.assets.open("lexicon/long_words.json").bufferedReader().use { it.readText() }) }
            .onFailure { android.util.Log.w("LongWords", "长词清单加载失败", it) }
    }
}
