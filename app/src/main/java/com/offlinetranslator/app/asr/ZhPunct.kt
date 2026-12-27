package com.offlinetranslator.app.asr

import com.offlinetranslator.app.ocr.OrtModel
import java.io.File
import kotlin.math.exp

/**
 * 小米 Zipformer（[com.offlinetranslator.app.model.ModelCatalog.ASR_ZH_XM]）的中文结果不带标点、英文全大写，这里补标点、整理英文写法（D-035L）。
 * 模型是 ct-transformer 中英标点模型（int8，约 75 MB），和识别模型放在同一个包里。不用 sherpa 自带的 OfflinePunctuation：
 * 输入里已有逗号时它会丢掉后半句，而且没把握的逗号常切在词中间（“外国护，照”），译文跟着错。
 * 和 tests/speech_e2e/zh_punct.py 一致（AsrPostMirrorTest.zhPunct / zhCase 核对）。
 */
class ZhPunct private constructor(private val model: OrtModel, private val vocab: Map<String, Int>) : AutoCloseable {
    private val unk = vocab["<unk>"] ?: 0

    /** 一段识别结果 → 带标点；模型出错时原样返回 */
    fun punctuate(text: String): String = segment(text) { probs(it) }

    private fun probs(tokens: List<String>): List<FloatArray>? {
        val ids = IntArray(tokens.size) { vocab[tokens[it].lowercase()] ?: unk }
        val (y, shape) = model.runTokens(ids) ?: return null
        val k = shape[2].toInt()
        if (k != CLASSES || y.size < tokens.size * k) return null
        return List(tokens.size) { i ->
            val row = FloatArray(k) { y[i * k + it] }
            val max = row.max()
            val e = FloatArray(k) { exp(row[it] - max) }
            val sum = e.sum()
            FloatArray(k) { e[it] / sum }
        }
    }

    override fun close() = model.close()

    companion object {
        private const val CLASSES = 6
        private const val COMMA = 2
        private const val STOP = 3
        private const val ASK = 4
        private const val PAUSE = 5
        /** 句中逗号、句号、问号的最低把握 */
        private const val MID = 0.70f
        /** 句尾问号从宽 */
        private const val Q = 0.35f

        private val TOKEN = Regex("[a-zA-Z0-9'.\\-]+|[^\\sa-zA-Z0-9]")
        private val MARKS = Regex("[，。？！、；：,?!]|\\.(?=\\s|$)")
        private val CLAUSE = Regex("[，。？]")
        /** 走不走、好不好、有没有 */
        private val A_NOT_A = Regex("([\\u4e00-\\u9fff])[不没]\\1")
        private val NOT_ASKING = Regex("不知道|不管|无论|看看|不论")
        private val INNER_SPACE = Regex("(?<=[\\u4e00-\\u9fff，。？、]) +| +(?=[\\u4e00-\\u9fff，。？、])")

        /** 模型或字表打不开时返回 null（只是没有标点，识别照常） */
        fun load(model: File, vocab: File): ZhPunct? {
            val words = HashMap<String, Int>()
            vocab.useLines { lines -> lines.forEach { words[it.substringBeforeLast(' ')] = it.substringAfterLast(' ').toInt() } }
            val m = OrtModel(model.path, 1)
            return if (m.ok) ZhPunct(m, words) else null
        }

        /** [probs]：每个词元后面跟哪种标点的概率（6 类：未知、不加、逗号、句号、问号、顿号） */
        fun segment(text: String, probs: (List<String>) -> List<FloatArray>?): String {
            val clean = MARKS.replace(text, " ")
            val spans = TOKEN.findAll(clean).toList()
            if (spans.isEmpty()) return text
            val p = probs(spans.map { it.value }) ?: return text
            val out = StringBuilder()
            var last = 0
            spans.forEachIndexed { i, m ->
                val end = m.range.last + 1
                out.append(clean, last, end)
                last = end
                val q = p[i]
                val best = (COMMA..PAUSE).maxBy { q[it] }
                if (i == spans.lastIndex) {
                    val tail = out.split(CLAUSE).last()
                    val ask = q[ASK] >= Q || (A_NOT_A.containsMatchIn(tail) && !NOT_ASKING.containsMatchIn(tail))
                    out.append(if (ask) "？" else "。")
                } else if (best != PAUSE && q[COMMA] + q[STOP] + q[ASK] + q[PAUSE] >= MID) {
                    out.append(when (best) { COMMA -> "，"; STOP -> "。"; else -> "？" })
                } else if (best == PAUSE && q[PAUSE] >= MID) {
                    out.append("、")
                }
            }
            return INNER_SPACE.replace(out, "").trim()
        }

        private val CAPS = Regex("[A-Z]")
        private val SPELLED = Regex("(?<![A-Za-z'])[A-Z](?: [A-Z](?![A-Za-z']))+")
        /** AA 制 */
        private val SPLIT_BILL = Regex("A A(?= ?制)")
        private val WORD = Regex("[A-Za-z][A-Za-z']*")
        /** 三个字母以内的常见词改小写，其余按缩写保留大写（SM、VIP、KTV、PSD） */
        private val SHORT = ("a am an and any app are as at be big bus but buy by can car cat cup cut day did do dog eat egg for fun get go got guy " +
            "had has he her hi him his hot how if in is it its job key kid let low man map may me men my new no nor not now of off oh " +
            "old on one or our out own pay pen per put red run sad say see set she sir sit six so sun tea ten the tip to too top try " +
            "two up us use via was way we web who why win yes yet you").split(" ").toSet()
        private val FIXED = mapOf("WIFI" to "WiFi", "IPHONE" to "iPhone", "IPAD" to "iPad", "OK" to "OK", "I" to "I", "NBA" to "NBA")

        /** 英文全大写、缩写按字母拆开（“U S T C”“DRAW BACK”）→ USTC、draw back；中文不动 */
        fun fixCase(raw: String): String {
            if (!CAPS.containsMatchIn(raw)) return raw
            val text = SPLIT_BILL.replace(raw, "AA")
            val spelled = SPELLED.findAll(text).map { it.value.replace(" ", "") }.toSet()
            val joined = SPELLED.replace(text) { m -> m.value.let { if (it == "I I" || it == "A A") it else it.replace(" ", "") } }
            return WORD.replace(joined) { m ->
                val w = m.value
                when {
                    w in FIXED -> FIXED.getValue(w)
                    w.startsWith("I'") -> "I" + w.drop(1).lowercase()
                    w.length <= 3 && w.lowercase() !in SHORT -> w
                    w in spelled -> w
                    else -> w.lowercase()
                }
            }
        }
    }
}
