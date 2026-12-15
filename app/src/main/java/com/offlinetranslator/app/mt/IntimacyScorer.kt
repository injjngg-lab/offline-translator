package com.offlinetranslator.app.mt

import android.content.Context
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale
import java.util.zip.CRC32
import kotlin.math.sqrt

/**
 * “亲密程度”打分小模型：给一句话打一个分，分越高越像调情/床上话。
 * 词表（[TermGlossary]）只认得出带明确说法的句子；没有直白词的暗示句、只含撞车词的短句靠这个分数，
 * 由 [AdultContext] 跨句累加成“热度”来决定是否进入成人语境。
 *
 * 每种语言一张权重表（assets/intimacy/<语言>.bin，2^18 个 int8）+ meta.json（缩放、偏置、校准分数线）。
 * 必须和 tests/bench/intimacy_score.py 逐句同分（AdultContextEntryTest 用 dialogue_entry_expected.json 核对）：
 * 1. 规整：NFC；小写；只留字母、数字、附加符号，其余换成空格；压掉多余空格。英语、越南语按词；其余语言去掉空格按字符。
 * 2. 特征（每个只算一次）：按词的语言 = 词 "w:词"、相邻两词 "b:词 词"、词内字符 3–5 元 "c:…"（词两头加 < >）；
 *    按字符的语言 = 字符 1–4 元 "1:字" "2:字字"…。特征编号 = crc32(utf8) 的低 18 位。
 * 3. 原始分 = scale × Σ 权重 / sqrt(特征数) + bias；校准分 = (原始分 − q2) / (q4 − q2)。
 *    校准分 0 ≈ 普通句子里百句才有一句这么像，1 ≈ 万句才有一句；各语言同一把尺。
 */
class IntimacyScorer private constructor(private val models: Map<String, Model>) {
    private class Model(val w: ByteArray, val scale: Double, val bias: Double, val q2: Double, val q4: Double)

    fun available(lang: String) = lang in models

    /** 校准分；这种语言没有模型时返回 null。 */
    fun score(text: String, lang: String): Double? {
        val m = models[lang] ?: return null
        val f = feats(text, lang)
        val raw = if (f.isEmpty()) m.bias else {
            var sum = 0
            for (i in f) sum += m.w[i].toInt()
            m.scale * sum.toDouble() / sqrt(f.size.toDouble()) + m.bias
        }
        return (raw - m.q2) / (m.q4 - m.q2)
    }

    companion object {
        const val BITS = 18
        private const val MASK = (1 shl BITS) - 1
        private val WORD_LANGS = setOf("en", "vi")

        private fun keep(cp: Int): Boolean = when (Character.getType(cp).toByte()) {
            Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER, Character.MODIFIER_LETTER,
            Character.OTHER_LETTER, Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK,
            Character.DECIMAL_DIGIT_NUMBER -> true
            else -> false
        }

        /** 规整后的“词”（每个词是一串码点）。按字符的语言只返回一个“词”（去掉空格后的整句）。 */
        internal fun words(text: String, lang: String): List<IntArray> {
            val t = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase(Locale.ROOT)
            val out = ArrayList<IntArray>()
            val cur = ArrayList<Int>()
            val byWord = lang in WORD_LANGS
            var i = 0
            while (i < t.length) {
                val cp = t.codePointAt(i)
                i += Character.charCount(cp)
                if (keep(cp)) cur.add(cp)
                else if (byWord && cur.isNotEmpty()) { out.add(cur.toIntArray()); cur.clear() }
            }
            if (cur.isNotEmpty()) out.add(cur.toIntArray())
            return out
        }

        private fun hash(prefix: String, cps: IntArray, from: Int, to: Int, crc: CRC32): Int {
            val sb = StringBuilder(prefix)
            for (k in from until to) sb.appendCodePoint(cps[k])
            crc.reset()
            crc.update(sb.toString().toByteArray(Charsets.UTF_8))
            return (crc.value and MASK.toLong()).toInt()
        }

        /** 这句话的特征编号（去重、升序）。 */
        fun feats(text: String, lang: String): IntArray {
            val ws = words(text, lang)
            val out = HashSet<Int>()
            val crc = CRC32()
            if (lang in WORD_LANGS) {
                for ((i, w) in ws.withIndex()) {
                    out.add(hash("w:", w, 0, w.size, crc))
                    if (i + 1 < ws.size) {
                        val n = ws[i + 1]
                        val both = IntArray(w.size + 1 + n.size)
                        w.copyInto(both)
                        both[w.size] = ' '.code
                        n.copyInto(both, w.size + 1)
                        out.add(hash("b:", both, 0, both.size, crc))
                    }
                    val p = IntArray(w.size + 2)
                    p[0] = '<'.code
                    w.copyInto(p, 1)
                    p[p.size - 1] = '>'.code
                    for (n in 3..5) for (j in 0..p.size - n) out.add(hash("c:", p, j, j + n, crc))
                }
            } else if (ws.isNotEmpty()) {
                val t = ws[0]
                for (n in 1..4) for (j in 0..t.size - n) out.add(hash("$n:", t, j, j + n, crc))
            }
            return out.toIntArray().also { it.sort() }
        }

        /** [open] 按文件名给出权重表的字节（没有就返回 null）。 */
        fun parse(metaJson: String, open: (String) -> ByteArray?): IntimacyScorer {
            val langs = JSONObject(metaJson).getJSONObject("langs")
            val models = HashMap<String, Model>()
            for (lang in langs.keys()) {
                val m = langs.getJSONObject(lang)
                val w = open("$lang.bin") ?: continue
                if (w.size != 1 shl BITS) continue
                models[lang] = Model(w, m.getDouble("scale"), m.getDouble("bias"), m.getDouble("q2"), m.getDouble("q4"))
            }
            return IntimacyScorer(models)
        }

        @Volatile private var shared: IntimacyScorer? = null

        /** App 启动后在后台调用一次；没加载或加载失败时 [current] 为 null，入口判断退回只用词表。 */
        fun load(context: Context) {
            if (shared != null) return
            shared = runCatching {
                val meta = context.assets.open("intimacy/meta.json").bufferedReader().use { it.readText() }
                parse(meta) { name -> runCatching { context.assets.open("intimacy/$name").use { it.readBytes() } }.getOrNull() }
            }.onFailure { android.util.Log.w("IntimacyScorer", "亲密程度打分模型加载失败", it) }.getOrNull()
        }

        val current: IntimacyScorer? get() = shared

        /** 单元测试用 */
        internal fun install(s: IntimacyScorer?) { shared = s }
    }
}
