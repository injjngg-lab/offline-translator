package com.offlinetranslator.app.asr

import com.offlinetranslator.app.ocr.OrtModel
import org.json.JSONObject
import java.io.File
import java.text.Normalizer

/**
 * 越南语识别结果补标点、补大写（D-001VN，12-28）。越南语 Zipformer（[com.offlinetranslator.app.model.ModelCatalog.ASR_VI]）
 * 出的字没有标点、全小写，翻译小模型分不清问句和陈述句、两句话粘成一句：日常对话 300 句逐句盲评，整句意思对的
 * 从有标点时的 73% 掉到 49%；补上以后 49 句由错变对、6 句由对变错。人名地名的大写也要（chị hoa 会被译成“那朵花”）。
 * 模型是 CunCAPU（约 10 MB，权重 CC BY-SA 4.0），每段话跑一次约 1 毫秒；只加标点、改大小写，不改字、不改词序。
 * 输入输出照模型自带的说明：每个音节查表得编号（表里没有的按 blake2b 哈希分桶）、音节里的字符编号、4 个特征。
 * 和 tests/punct/cuncapu.py 一致（ViPunctTest 用 tests/punct/gen_vi_punct_expected.py 生成的期望值逐条核对）。
 */
class ViPunct private constructor(
    private val model: OrtModel,
    private val syll: Map<String, Int>,
    private val chars: Map<Int, Int>,
    private val buckets: Int,
    private val maxChars: Int,
) : AutoCloseable {

    /** 一段识别结果 → 带标点和大写；模型出错、没有可处理的词时原样返回 */
    fun restore(text: String): String {
        val toks = tokens(text.lowercase())
        if (toks.isEmpty()) return text
        val head = toks.take(MAX_TOKENS)
        val (punct, case) = predict(head) ?: return text
        return compose(head, punct, case) + toks.drop(MAX_TOKENS).joinToString("") { " $it" }
    }

    private fun predict(toks: List<String>): Pair<IntArray, IntArray>? {
        val n = toks.size
        val ids = LongArray(n)
        val cid = LongArray(n * maxChars)
        val cm = FloatArray(n * maxChars)
        val ft = FloatArray(n * 4)
        toks.forEachIndexed { i, t ->
            val low = t.lowercase()
            ids[i] = syllId(low, syll, buckets).toLong()
            var j = 0
            var k = 0
            while (k < low.length && j < maxChars) {   // 按码点走（Python 的 str 下标就是码点）
                val cp = low.codePointAt(k)
                cid[i * maxChars + j] = (chars[cp] ?: 0).toLong()
                cm[i * maxChars + j] = 1f
                k += Character.charCount(cp)
                j++
            }
            feats(t).forEachIndexed { f, v -> ft[i * 4 + f] = v }
        }
        val s = n.toLong()
        val out = model.runMulti(
            listOf(
                Triple("syll_ids", ids, longArrayOf(1, s)),
                Triple("char_ids", cid, longArrayOf(1, s, maxChars.toLong())),
                Triple("char_mask", cm, longArrayOf(1, s, maxChars.toLong())),
                Triple("feats", ft, longArrayOf(1, s, 4)),
                Triple("mask", FloatArray(n) { 1f }, longArrayOf(1, s, 1)),
            ),
            listOf("punct_logits", "case_logits"),
        ) ?: return null
        val (p, c) = out[0].first to out[1].first
        if (p.size < n * PUNCT.size || c.size < n * CASES) return null
        return IntArray(n) { argmax(p, it * PUNCT.size, PUNCT.size) } to IntArray(n) { argmax(c, it * CASES, CASES) }
    }

    override fun close() = model.close()

    companion object {
        private const val MAX_TOKENS = 512
        private const val CASES = 5
        private val PUNCT = listOf("", ",", ".", ":", "?", "!")
        private const val LEAD = "\"'([`{«‘‚“„‹《「『【〝"
        private const val TRAIL = "!\"%),.:;?]}»’”›》」』】〞"
        private val SPACE = Regex("\\s+")

        /** 模型或字表打不开时返回 null（只是没有标点，识别照常） */
        fun load(model: File, vocab: File): ViPunct? = runCatching {
            val v = JSONObject(vocab.readText())
            val s = v.getJSONObject("syll")
            val syll = HashMap<String, Int>(s.length() * 2)
            s.keys().forEach { syll[it] = s.getInt(it) }
            val c = v.getJSONObject("chars")
            val chars = HashMap<Int, Int>(c.length() * 2)
            c.keys().forEach { if (it.isNotEmpty() && it.codePointCount(0, it.length) == 1) chars[it.codePointAt(0)] = c.getInt(it) }
            val m = OrtModel(model.path, 1)
            if (m.ok) ViPunct(m, syll, chars, v.getInt("hash_buckets"), v.getInt("max_chars")) else null
        }.getOrNull()

        /** 按空白切开，去掉两头的标点；只留含字母或数字的 */
        fun tokens(text: String): List<String> =
            Normalizer.normalize(text, Normalizer.Form.NFC).trim().split(SPACE).mapNotNull { tok ->
                val core = tok.trimStart { it in LEAD }.trimEnd { it in TRAIL }
                core.takeIf { c -> c.any { it.isLetterOrDigit() } }
            }

        /** 音节编号：表里有的直接查；没有的 = 表大小 + 1 + blake2b(8 字节，小端) 对桶数取余 */
        fun syllId(low: String, syll: Map<String, Int>, buckets: Int): Int =
            syll[low] ?: (syll.size + 1 + java.lang.Long.remainderUnsigned(blake2b8(low.toByteArray(Charsets.UTF_8)), buckets.toLong()).toInt())

        /** 4 个特征：含数字、含非字母数字的符号、首字母大写其余小写、全大写且不止一个字 */
        fun feats(t: String): FloatArray {
            val capital = t.isNotEmpty() && isUpperStr(t.substring(0, t.offsetByCodePoints(0, 1))) && isLowerStr(t.substring(t.offsetByCodePoints(0, 1)))
            return floatArrayOf(
                if (t.any { it.isDigit() }) 1f else 0f,
                if (t.any { !it.isLetterOrDigit() }) 1f else 0f,
                if (capital) 1f else 0f,
                if (isUpperStr(t) && t.codePointCount(0, t.length) > 1) 1f else 0f,
            )
        }

        /** Python 的 str.isupper / islower：至少有一个分大小写的字母，而且没有相反的 */
        private fun isUpperStr(s: String) = s.any { it.isUpperCase() } && s.none { it.isLowerCase() }
        private fun isLowerStr(s: String) = s.any { it.isLowerCase() } && s.none { it.isUpperCase() }

        /** 按每个词后面的标点类别、大小写类别拼回一段话；句末标点后面的词首字母大写 */
        fun compose(toks: List<String>, punct: IntArray, case: IntArray): String {
            val out = ArrayList<String>(toks.size)
            var cap = true
            toks.forEachIndexed { i, t ->
                var w = t
                if (isLowerStr(t)) {
                    if (case[i] == 1 || cap) w = t.replaceFirstChar { it.uppercase() }
                    else if (case[i] == 2) w = t.uppercase()
                }
                val mark = PUNCT[punct[i]]
                out += w + mark
                cap = mark == "." || mark == "?" || mark == "!"
            }
            return out.joinToString(" ")
        }

        private fun argmax(a: FloatArray, from: Int, n: Int): Int {
            var best = 0
            for (k in 1 until n) if (a[from + k] > a[from + best]) best = k
            return best
        }

        // ---- blake2b，只要 8 字节摘要、不带密钥（RFC 7693）；安卓自带的摘要算法里没有它 ----
        private val IV = longArrayOf(
            0x6a09e667f3bcc908L, -0x4498517a7b3558c5L, 0x3c6ef372fe94f82bL, -0x5ab00ac5a0e2c90fL,
            0x510e527fade682d1L, -0x64fa9773d4c193e1L, 0x1f83d9abfb41bd6bL, 0x5be0cd19137e2179L,
        )
        private val SIGMA = arrayOf(
            intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15), intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
            intArrayOf(11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4), intArrayOf(7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8),
            intArrayOf(9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13), intArrayOf(2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9),
            intArrayOf(12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11), intArrayOf(13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10),
            intArrayOf(6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5), intArrayOf(10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0),
        )

        /** blake2b(data, digest_size=8) 的 8 个字节按小端拼成的数（当无符号数用） */
        fun blake2b8(data: ByteArray): Long {
            val h = IV.copyOf()
            h[0] = h[0] xor 0x01010008L   // 摘要 8 字节、无密钥
            val block = ByteArray(128)
            var off = 0
            // 最后一块（哪怕正好满 128 字节，或者数据为空）要带“结束”标记，所以前面只吃掉严格多出来的整块
            while (data.size - off > 128) {
                System.arraycopy(data, off, block, 0, 128)
                off += 128
                compress(h, block, off.toLong(), false)
            }
            java.util.Arrays.fill(block, 0)
            System.arraycopy(data, off, block, 0, data.size - off)
            compress(h, block, data.size.toLong(), true)
            return h[0]
        }

        private fun compress(h: LongArray, block: ByteArray, t: Long, last: Boolean) {
            val m = LongArray(16) { i ->
                var x = 0L
                for (b in 7 downTo 0) x = (x shl 8) or (block[i * 8 + b].toLong() and 0xff)
                x
            }
            val v = LongArray(16) { if (it < 8) h[it] else IV[it - 8] }
            v[12] = v[12] xor t
            if (last) v[14] = v[14].inv()
            fun g(a: Int, b: Int, c: Int, d: Int, x: Long, y: Long) {
                v[a] = v[a] + v[b] + x; v[d] = java.lang.Long.rotateRight(v[d] xor v[a], 32)
                v[c] = v[c] + v[d]; v[b] = java.lang.Long.rotateRight(v[b] xor v[c], 24)
                v[a] = v[a] + v[b] + y; v[d] = java.lang.Long.rotateRight(v[d] xor v[a], 16)
                v[c] = v[c] + v[d]; v[b] = java.lang.Long.rotateRight(v[b] xor v[c], 63)
            }
            for (r in 0 until 12) {
                val s = SIGMA[r % 10]
                g(0, 4, 8, 12, m[s[0]], m[s[1]]); g(1, 5, 9, 13, m[s[2]], m[s[3]])
                g(2, 6, 10, 14, m[s[4]], m[s[5]]); g(3, 7, 11, 15, m[s[6]], m[s[7]])
                g(0, 5, 10, 15, m[s[8]], m[s[9]]); g(1, 6, 11, 12, m[s[10]], m[s[11]])
                g(2, 7, 8, 13, m[s[12]], m[s[13]]); g(3, 4, 9, 14, m[s[14]], m[s[15]])
            }
            for (i in 0 until 8) h[i] = h[i] xor v[i] xor v[i + 8]
        }
    }
}
