package com.offlinetranslator.app.mt

import org.json.JSONObject

/**
 * 看上下文的亲密程度打分（D-009）：微调过的 multilingual-e5-small，把这句话和前面一两句一起看，
 * 补字面打分（[IntimacyScorer]，只看这一句的字）认不出的暗示句——床上短句单看字面和普通话没区别。
 *
 * 只接在调规则台词上过了线的语言（ft-meta.json 的 langs）：入口用 max(字面分, 这个分)，热度扣分用这语言自己的 off。
 * 模型（约 130 MB 的 GGUF）随模型包下载，推理用 llama.cpp（app/src/main/cpp/intimacy_core.cpp，经 [IntimacyBridge]）；
 * 没下载、加载失败或这语言没接时 [score] 返回 null，入口照旧只用字面打分。
 *
 * 对照实现：tests/bench/intimacy_ft.py（分数来自同一份 C++ 代码：tests/host/intimacy_cli）。
 */
class ContextScorer(private val raw: RawScorer, private val langs: Map<String, LangCal>) {

    /** 原始分（线性头输出）；出错返回 NaN。ctx 是前面的话，按先后。 */
    fun interface RawScorer {
        fun logit(text: String, ctx: List<String>): Float
    }

    /** 每语的校准（普通句里最像的 1% / 万分之一处的原始分）和热度扣分 */
    data class LangCal(val q2: Double, val q4: Double, val off: Double)

    fun enabled(lang: String): Boolean = lang in langs

    /** 这语言接了时热度用的扣分；没接返回 null */
    fun off(lang: String): Double? = langs[lang]?.off

    /** 校准分 c（0≈普通句里最像的 1%，1≈万分之一）；这语言没接或出错返回 null */
    fun score(text: String, lang: String, ctx: List<String>): Double? {
        val cal = langs[lang] ?: return null
        if (!scriptOk(text, lang)) return null
        val r = runCatching { raw.logit(text, ctx.takeLast(CTX_TURNS)) }.getOrNull() ?: return null
        if (r.isNaN()) return null
        return (r - cal.q2) / (cal.q4 - cal.q2)
    }

    /** ft-meta.json 里的模型参数 */
    class Meta(val modelFile: String, val w: FloatArray, val b: Float, val langs: Map<String, LangCal>)

    companion object {
        /**
         * 每种语言自己的文字（码位范围）。打分模型按这语言的文字训练和校准；识别结果是别的文字时不用它的分
         * （D-009：老挝语还用泰语识别模型、出泰文，老挝的校准套在泰文上，嘈杂录音的纯普通对话被判成人话 0→3/301）。
         * 和 tests/bench/intimacy_ft.py 的 SCRIPTS / script_ok 一致。
         */
        private val SCRIPTS: Map<String, List<IntRange>> = mapOf(
            "lo" to listOf(0x0E80..0x0EFF),
            "th" to listOf(0x0E00..0x0E7F),
            "zh" to listOf(0x4E00..0x9FFF, 0x3400..0x4DBF, 0xF900..0xFAFF),
            "ja" to listOf(0x3040..0x30FF, 0x4E00..0x9FFF, 0x3400..0x4DBF),
            "ko" to listOf(0xAC00..0xD7AF, 0x1100..0x11FF, 0x3130..0x318F),
            "en" to listOf(0x41..0x5A, 0x61..0x7A, 0xC0..0x24F),
            "vi" to listOf(0x41..0x5A, 0x61..0x7A, 0xC0..0x24F, 0x1E00..0x1EFF),
        )

        /** 这句话的字母里至少一半是这语言的文字（没有字母算不符；这语言没登记文字算符合） */
        fun scriptOk(text: String, lang: String): Boolean {
            val rs = SCRIPTS[lang] ?: return true
            var letters = 0
            var hit = 0
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                i += Character.charCount(cp)
                if (!Character.isLetter(cp)) continue
                letters++
                if (rs.any { cp in it }) hit++
            }
            return letters > 0 && hit * 2 >= letters
        }

        /** 带前面几句（和训练时一样） */
        const val CTX_TURNS = 2
        const val META_ASSET = "intimacy/ft-meta.json"

        fun parseMeta(json: String): Meta {
            val o = JSONObject(json)
            val head = o.getJSONObject("head")
            val wa = head.getJSONArray("w")
            val w = FloatArray(wa.length()) { wa.getDouble(it).toFloat() }
            val ls = o.getJSONObject("langs")
            val langs = HashMap<String, LangCal>()
            for (k in ls.keys()) {
                val l = ls.getJSONObject(k)
                langs[k] = LangCal(l.getDouble("q2"), l.getDouble("q4"), l.getDouble("off"))
            }
            return Meta(o.getString("model"), w, head.getDouble("b").toFloat(), langs)
        }

        @Volatile private var shared: ContextScorer? = null

        /** 加载好后由模型管理那边装上；没装时入口只用字面打分 */
        val current: ContextScorer? get() = shared

        fun install(s: ContextScorer?) { shared = s }
    }
}
