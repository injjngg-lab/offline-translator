package com.offlinetranslator.app.mt

import org.json.JSONObject
import java.util.Locale

/**
 * 看上下文的亲密程度打分（D-009）：微调过的 multilingual-e5-small，把这句话和前面一两句一起看，
 * 补字面打分（[IntimacyScorer]，只看这一句的字）认不出的暗示句——床上短句单看字面和普通话没区别。
 *
 * 只接在调规则台词上过了线的语言（ft-meta.json 的 langs）：入口用 max(字面分, 这个分)，热度扣分用这语言自己的 off。
 * 模型（约 130 MB 的 GGUF）随模型包下载，推理用 llama.cpp（app/src/main/cpp/intimacy_core.cpp，经 [IntimacyBridge]）；
 * 没下载、加载失败或这语言没接时 [score] 返回 null，入口照旧只用字面打分。
 *
 * D-010 起按语言可以用不同的模型：ft-meta.json 顶层 model/head 是默认那份（英泰老挝中，e5-small），models 里是别的
 * （"javi"：越南语专用的 e5-base，约 300 MB、768 维，只在语言组合含越南语时下载）；每语可选 model 和 veto（见 [veto]）。
 * 某语言用的那个模型没装上时，这语言当没接（[enabled] false、[score]/[off]/[veto] 返回 null）。
 * 每语还可设 norm：打分前把这句和上文都统一写法（[normalize]：去标点、小写，再首字母大写加句号）——越南语识别结果没有标点，javi 模型对标点敏感
 * （同一句话没标点时原始分平均高 1.46、最多高 15，从录音的纯普通约会对话被判成人话），校准和规则参数都是按统一后的文字定的。
 *
 * 对照实现：tests/bench/intimacy_ft.py（分数来自同一份 C++ 代码：tests/host/intimacy_cli）。
 */
class ContextScorer(private val raws: Map<String, RawScorer>, private val langs: Map<String, LangCal>) {

    /** 只有默认那份模型（D-009 的用法） */
    constructor(raw: RawScorer, langs: Map<String, LangCal>) : this(mapOf(DEFAULT_MODEL to raw), langs)

    /** 原始分（线性头输出）；出错返回 NaN。ctx 是前面的话，按先后。 */
    fun interface RawScorer {
        fun logit(text: String, ctx: List<String>): Float
    }

    /**
     * 每语的校准（普通句里最像的 1% / 万分之一处的原始分）、热度扣分、用哪个模型（[DEFAULT_MODEL] = 顶层那份）、
     * veto（不设 = null）
     */
    data class LangCal(
        val q2: Double, val q4: Double, val off: Double, val model: String = DEFAULT_MODEL, val veto: Double? = null,
        val norm: Boolean = false,
    )

    private fun cal(lang: String): LangCal? = langs[lang]?.takeIf { it.model in raws }

    fun enabled(lang: String): Boolean = cal(lang) != null

    /** 这语言接了时热度用的扣分；没接返回 null */
    fun off(lang: String): Double? = cal(lang)?.off

    /**
     * D-010（越南语）：看上下文的分低于这个数（这句在这上文里明显不像亲密话）时，入口只用上下文分、不和字面分取较大的
     * （字幕里“松绑”“老兄”这类字面撞车词靠它压住）；没接或没设返回 null。对照实现 intimacy_ft.veto / dialogue_entry.Ctx.scores。
     */
    fun veto(lang: String): Double? = cal(lang)?.veto

    /** 校准分 c（0≈普通句里最像的 1%，1≈万分之一）；这语言没接或出错返回 null */
    fun score(text: String, lang: String, ctx: List<String>): Double? {
        val cal = cal(lang) ?: return null
        if (!scriptOk(text, lang)) return null
        val raw = raws[cal.model] ?: return null
        val c = ctx.takeLast(CTX_TURNS)
        val t = if (cal.norm) normalize(text) else text
        val cc = if (cal.norm) c.map(::normalize) else c
        val key = memoKey(cal.model, t, cc)
        val r = synchronized(memo) { memo[key] } ?: (runCatching { raw.logit(t, cc) }.getOrNull() ?: return null).also { v ->
            if (!v.isNaN()) synchronized(memo) {
                memo[key] = v
                calls++
            }
        }
        if (r.isNaN()) return null
        return (r - cal.q2) / (cal.q4 - cal.q2)
    }

    /**
     * D-018 提速：同一个模型、同一句、同一份上文的原始分只算一次（最近 [MEMO_SIZE] 条）。
     * 停顿时提前打的分（[AdultContext.prescore]）靠它让正式那句直接拿到结果；模型是确定的，命中和重算分数逐位一样。
     */
    private val memo = object : LinkedHashMap<String, Float>(MEMO_SIZE * 2, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Float>?) = size > MEMO_SIZE
    }

    /** 实际跑模型的次数（测试和耗时测量用） */
    @Volatile var calls = 0
        private set

    /** 清掉缓存（耗时测量量“冷”的情况用） */
    fun clearMemo() = synchronized(memo) { memo.clear() }

    private fun memoKey(model: String, text: String, ctx: List<String>): String = buildString {
        append(model).append('\u0001').append(text)
        for (x in ctx) append('\u0002').append(x)
    }

    /** 一个打分模型：GGUF 文件名和线性头（w 的长度 = 模型输出维度） */
    class ModelSpec(val file: String, val w: FloatArray, val b: Float)

    /** ft-meta.json 里的模型参数：models 以模型名为键（[DEFAULT_MODEL] 是顶层那份） */
    class Meta(val models: Map<String, ModelSpec>, val langs: Map<String, LangCal>) {
        private val base get() = models.getValue(DEFAULT_MODEL)
        val modelFile: String get() = base.file
        val w: FloatArray get() = base.w
        val b: Float get() = base.b

        /** langs 里实际用到的模型名 */
        val usedModels: Set<String> get() = langs.values.map { it.model }.toSet()
    }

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

        /**
         * 统一写法（识别结果和打字的原文打出同样的分）：标点（Unicode P 类）换成空格、转小写、连续空白并成一个，
         * 再首字母大写、句末加句号（空句不加）。只去标点不行：模型在带标点的台词上训的，没有句号的句子分数整体偏高。
         * 和 tests/bench/intimacy_ft.py 的 normalize 一致（Python 的 str.lower / str.upper / isspace）。
         */
        fun normalize(s: String): String {
            val sb = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val cp = s.codePointAt(i)
                i += Character.charCount(cp)
                if (isPunct(cp)) sb.append(' ') else sb.appendCodePoint(cp)
            }
            val low = sb.toString().lowercase(Locale.ROOT)
            val out = StringBuilder(low.length)
            var j = 0
            var pendingSpace = false
            while (j < low.length) {
                val cp = low.codePointAt(j)
                j += Character.charCount(cp)
                if (Character.isWhitespace(cp) || Character.isSpaceChar(cp) || cp == 0x85) {
                    pendingSpace = out.isNotEmpty()
                } else {
                    if (pendingSpace) out.append(' ')
                    pendingSpace = false
                    out.appendCodePoint(cp)
                }
            }
            if (out.isEmpty()) return ""
            val first = Character.charCount(out.codePointAt(0))
            return out.substring(0, first).uppercase(Locale.ROOT) + out.substring(first) + "."
        }

        private fun isPunct(cp: Int): Boolean = when (Character.getType(cp).toByte()) {
            Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
            Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
            Character.OTHER_PUNCTUATION -> true
            else -> false
        }

        /** 带前面几句（和训练时一样） */
        const val CTX_TURNS = 2
        /** 原始分缓存条数（D-018） */
        const val MEMO_SIZE = 32
        const val META_ASSET = "intimacy/ft-meta.json"
        /** 每语没写 model 时用的那份（ft-meta.json 顶层 model/head；和 intimacy_ft.DEFAULT_MODEL 一致） */
        const val DEFAULT_MODEL = ""

        private fun spec(file: String, head: JSONObject): ModelSpec {
            val wa = head.getJSONArray("w")
            return ModelSpec(file, FloatArray(wa.length()) { wa.getDouble(it).toFloat() }, head.getDouble("b").toFloat())
        }

        fun parseMeta(json: String): Meta {
            val o = JSONObject(json)
            val models = LinkedHashMap<String, ModelSpec>()
            models[DEFAULT_MODEL] = spec(o.getString("model"), o.getJSONObject("head"))
            o.optJSONObject("models")?.let { ms ->
                for (k in ms.keys()) {
                    val m = ms.getJSONObject(k)
                    models[k] = spec(m.getString("file"), m.getJSONObject("head"))
                }
            }
            val ls = o.getJSONObject("langs")
            val langs = HashMap<String, LangCal>()
            for (k in ls.keys()) {
                val l = ls.getJSONObject(k)
                val model = l.optString("model", DEFAULT_MODEL)
                require(model in models) { "ft-meta.json：$k 用的模型 $model 没有登记" }
                langs[k] = LangCal(l.getDouble("q2"), l.getDouble("q4"), l.getDouble("off"), model,
                    if (l.has("veto")) l.getDouble("veto") else null, l.optBoolean("norm", false))
            }
            return Meta(models, langs)
        }

        @Volatile private var shared: ContextScorer? = null

        /** 加载好后由模型管理那边装上；没装时入口只用字面打分 */
        val current: ContextScorer? get() = shared

        fun install(s: ContextScorer?) { shared = s }
    }
}
