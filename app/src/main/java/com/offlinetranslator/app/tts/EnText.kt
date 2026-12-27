package com.offlinetranslator.app.tts

import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.text.Normalizer
import java.util.regex.Pattern
import java.util.zip.GZIPInputStream

/*
 * 英语朗读 nano-edge 的文字处理底座（D-002R）：切词、词性标注、生词猜读音，以及读它带的数据文件。
 * 照原仓库的 nano_frontend.py 一行行搬的（对照实现 tests/bench/en_g2p.py 直接调用原文件），
 * 数据文件（tokenizer.json、tagger.*、g2p.safetensors、两份读音表）随模型一起下载，不在安装包里。
 */

/** safetensors 文件：开头 8 字节是说明的长度，接着一段 JSON（每个数组的形状和位置），后面是原始数据 */
internal class SafeTensors(file: File) {
    private class Entry(val shape: IntArray, val begin: Long, val end: Long)

    private val entries = HashMap<String, Entry>()
    private val buf: ByteBuffer

    init {
        RandomAccessFile(file, "r").use { raf ->
            val head = ByteArray(8)
            raf.readFully(head)
            val n = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).long
            require(n in 2..(64L shl 20)) { "safetensors 文件头不对" }
            val json = ByteArray(n.toInt())
            raf.readFully(json)
            val o = JSONObject(String(json, Charsets.UTF_8))
            val base = 8 + n
            for (k in o.keys()) {
                if (k == "__metadata__") continue
                val e = o.getJSONObject(k)
                require(e.getString("dtype") == "F32") { "只认 float32：$k" }
                val sh = e.getJSONArray("shape")
                val off = e.getJSONArray("data_offsets")
                entries[k] = Entry(IntArray(sh.length()) { sh.getInt(it) }, base + off.getLong(0), base + off.getLong(1))
            }
            buf = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length()).order(ByteOrder.LITTLE_ENDIAN)
        }
    }

    fun names(): Set<String> = entries.keys

    fun shape(name: String): IntArray = entries.getValue(name).shape

    /** 整个数组 */
    fun floats(name: String): FloatArray {
        val e = entries.getValue(name)
        return slice(e.begin, ((e.end - e.begin) / 4).toInt())
    }

    /** 二维数组的第 [row] 行 */
    fun row(name: String, row: Int): FloatArray {
        val e = entries.getValue(name)
        val width = e.shape.last()
        return slice(e.begin + 4L * width * row, width)
    }

    private fun slice(at: Long, count: Int): FloatArray {
        val out = FloatArray(count)
        val b = buf.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        b.position(at.toInt())
        b.asFloatBuffer().get(out)
        return out
    }
}

/**
 * 按字节排好序的“键\t值”文本表，映射进内存后二分查找：英语读音表有七十多万行，放进哈希表太占内存。
 * 原文件是 gzip，第一次用时解开、排序、写成 [sorted]（下次直接用）。
 */
internal class SortedTsv(gz: File, sorted: File) {
    private val buf: ByteBuffer
    private val size: Int

    init {
        if (!sorted.exists() || sorted.lastModified() < gz.lastModified()) {
            val lines = GZIPInputStream(gz.inputStream()).use { it.readBytes() }.let { all ->
                val out = ArrayList<ByteArray>()
                var s = 0
                for (i in all.indices) if (all[i] == '\n'.code.toByte()) { if (i > s) out += all.copyOfRange(s, i); s = i + 1 }
                if (s < all.size) out += all.copyOfRange(s, all.size)
                out
            }
            lines.sortWith { a, b -> compare(a, b) }
            val tmp = File(sorted.path + ".tmp")
            tmp.outputStream().buffered(1 shl 16).use { o -> for (l in lines) { o.write(l); o.write('\n'.code) } }
            if (!tmp.renameTo(sorted)) { tmp.copyTo(sorted, overwrite = true); tmp.delete() }
        }
        RandomAccessFile(sorted, "r").use { raf ->
            size = raf.length().toInt()
            buf = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length())
        }
    }

    /** 以 [prefix]（要带上结尾的制表符）开头的那一行里，前缀后面的部分；没有返回 null */
    fun get(prefix: String): String? {
        val p = prefix.toByteArray(Charsets.UTF_8)
        var lo = 0                                    // 答案所在行的起点在 [lo, hi] 里
        var hi = size
        while (lo < hi) {
            var mid = (lo + hi) ushr 1
            while (mid > lo && buf.get(mid - 1) != NL) mid--
            if (cmpLine(mid, p) < 0) {
                var next = mid
                while (next < size && buf.get(next) != NL) next++
                lo = next + 1
            } else {
                hi = mid
            }
        }
        if (lo >= size) return null
        for (i in p.indices) if (lo + i >= size || buf.get(lo + i) != p[i]) return null
        var end = lo + p.size
        while (end < size && buf.get(end) != NL) end++
        val out = ByteArray(end - lo - p.size)
        for (i in out.indices) out[i] = buf.get(lo + p.size + i)
        return String(out, Charsets.UTF_8)
    }

    /** 从 [at] 开始的那一行和 [p] 比（按无符号字节；行比 p 短算小） */
    private fun cmpLine(at: Int, p: ByteArray): Int {
        var i = 0
        while (i < p.size) {
            val pos = at + i
            if (pos >= size) return -1
            val b = buf.get(pos)
            if (b == NL) return -1
            val d = (b.toInt() and 0xFF) - (p[i].toInt() and 0xFF)
            if (d != 0) return d
            i++
        }
        return 0
    }

    private companion object {
        const val NL = '\n'.code.toByte()

        fun compare(a: ByteArray, b: ByteArray): Int {
            val n = minOf(a.size, b.size)
            for (i in 0 until n) {
                val d = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
                if (d != 0) return d
            }
            return a.size - b.size
        }
    }
}

internal object EnHash {
    /** MurmurHash64A（spaCy 给字符串编号用） */
    fun murmur64a(data: ByteArray, seed: ULong = 1uL): ULong {
        val m = 0xc6a4a7935bd1e995uL
        val r = 47
        var h = seed xor (data.size.toULong() * m)
        val n = data.size - data.size % 8
        var i = 0
        while (i < n) {
            var k = le(data, i, 8) * m
            k = k xor (k shr r)
            h = h xor (k * m)
            h *= m
            i += 8
        }
        if (n < data.size) {
            h = h xor le(data, n, data.size - n)
            h *= m
        }
        h = h xor (h shr r)
        h *= m
        return h xor (h shr r)
    }

    private fun le(d: ByteArray, at: Int, len: Int): ULong {
        var v = 0uL
        for (j in 0 until len) v = v or ((d[at + j].toULong() and 0xFFuL) shl (8 * j))
        return v
    }

    /** thinc 的哈希：一个 64 位键出四个 32 位桶号 */
    fun thinc(key: ULong, seed: ULong): LongArray {
        val c1 = 0x87c37b91114253d5uL
        val c2 = 0x4cf5ad432745937fuL
        fun fmix(x: ULong): ULong {
            var h = x
            h = h xor (h shr 33)
            h *= 0xff51afd7ed558ccduL
            h = h xor (h shr 33)
            h *= 0xc4ceb9fe1a85ec53uL
            return h xor (h shr 33)
        }
        var h1 = key * c1
        h1 = (h1 shl 31) or (h1 shr 33)
        h1 = (h1 * c2) xor seed xor 8uL
        var h2 = seed xor 8uL
        h1 += h2
        h2 += h1
        h1 = fmix(h1)
        h2 = fmix(h2)
        h1 += h2
        h2 += h1
        val mask = 0xFFFFFFFFuL
        return longArrayOf((h1 and mask).toLong(), (h1 shr 32).toLong(), (h2 and mask).toLong(), (h2 shr 32).toLong())
    }
}

internal class EnTok(val text: String, var whitespace: String = "", val norm: String? = null)

/** spaCy 英语切词：按导出的规则（前后缀、中缀、网址、例外表）切，再把被切开的例外词拼回去 */
internal class EnTokenizer(json: File) {
    private val prefix: Pattern
    private val suffix: Pattern
    private val infix: Pattern
    private val url: Pattern?
    private val specials = HashMap<String, List<Pair<String, String?>>>()
    private val symbols = HashMap<String, ULong>()
    private val baseNorms = HashMap<String, String>()
    private val lexemeNorm = HashMap<ULong, String>()
    private val rematch = HashMap<String, MutableList<Pair<List<String>, String>>>()

    init {
        val r = JSONObject(json.readText(Charsets.UTF_8))
        prefix = Pattern.compile(javaRegex(r.getString("prefix_search")))
        suffix = Pattern.compile(javaRegex(r.getString("suffix_search")))
        infix = Pattern.compile(javaRegex(r.getString("infix_finditer")))
        url = if (r.isNull("url_match")) null else Pattern.compile(javaRegex(r.getString("url_match")))
        val ex = r.getJSONObject("exceptions")
        for (k in ex.keys()) {
            val arr = ex.getJSONArray(k)
            specials[k] = List(arr.length()) {
                val e = arr.getJSONObject(it)
                e.getString("orth") to (if (e.isNull("norm")) null else e.getString("norm"))
            }
        }
        r.getJSONObject("symbols").let { o -> for (k in o.keys()) symbols[k] = o.getLong(k).toULong() }
        r.getJSONObject("base_norms").let { o -> for (k in o.keys()) baseNorms[k] = o.getString(k) }
        r.getJSONObject("lexeme_norm").let { o -> for (k in o.keys()) lexemeNorm[k.toULong()] = o.getString(k) }
        for (key in specials.keys) {
            if (!(findPrefix(key) > 0 || findSuffix(key) > 0 || infix.matcher(key).find() || ' ' in key)) continue
            val orths = span(key, false).map { it.text }
            if (orths.size >= 2) rematch.getOrPut(orths[0]) { ArrayList() }.add(orths to key)
        }
    }

    private fun findPrefix(s: String): Int {
        val m = prefix.matcher(s)
        return if (m.find()) m.end() else 0
    }

    private fun findSuffix(s: String): Int {
        val m = suffix.matcher(s)
        return if (m.find()) s.length - m.start() else 0
    }

    private fun special(key: String): List<EnTok> = specials.getValue(key).map { EnTok(it.first, "", it.second) }

    /** 一段不含空白的文字，去掉前后缀后再按中缀切 */
    private fun span(s0: String, withSpecials: Boolean = true): MutableList<EnTok> {
        var s = s0
        val prefixes = ArrayList<String>()
        val suffixes = ArrayList<String>()
        var last = -1
        while (s.isNotEmpty() && s.length != last) {
            if (withSpecials && s in specials) break
            last = s.length
            val pre = findPrefix(s)
            val minusPre = if (pre > 0) s.substring(pre) else ""
            if (pre > 0 && withSpecials && minusPre.isNotEmpty() && minusPre in specials) {
                prefixes += s.substring(0, pre)
                s = minusPre
                break
            }
            val suf = findSuffix(s.substring(pre))
            val minusSuf = if (suf > 0) s.substring(0, s.length - suf) else ""
            if (suf > 0 && withSpecials && minusSuf.isNotEmpty() && minusSuf in specials) {
                suffixes += s.substring(s.length - suf)
                s = minusSuf
                break
            }
            if (pre > 0 && suf > 0 && pre + suf <= s.length) {
                prefixes += s.substring(0, pre)
                suffixes += s.substring(s.length - suf)
                s = s.substring(pre, s.length - suf)
            } else if (pre > 0) {
                prefixes += s.substring(0, pre)
                s = minusPre
            } else if (suf > 0) {
                suffixes += s.substring(s.length - suf)
                s = minusSuf
            }
        }
        val out = ArrayList<EnTok>()
        for (p in prefixes) out += EnTok(p)
        if (s.isNotEmpty()) {
            if (withSpecials && s in specials) {
                out += special(s)
            } else if (url != null && url.matcher(s).lookingAt()) {
                out += EnTok(s)
            } else {
                var start = 0
                val m = infix.matcher(s)
                while (m.find()) {
                    val a = m.start()
                    val b = m.end()
                    if (a == 0) continue
                    if (a != start) out += EnTok(s.substring(start, a))
                    if (a != b) out += EnTok(s.substring(a, b))
                    start = b
                }
                if (start < s.length) out += EnTok(s.substring(start))
            }
        }
        for (x in suffixes.asReversed()) out += EnTok(x)
        return out
    }

    private fun emit(out: MutableList<EnTok>, span: String) {
        out += if (span in specials) special(span) else span(span)
    }

    /** 第二遍：切开的词流里又凑成例外词的，拼回去（长的优先，再靠左的优先） */
    private fun rejoin(tokens: List<EnTok>): List<EnTok> {
        val spans = ArrayList<Triple<Int, Int, String>>()
        for ((i, t) in tokens.withIndex()) {
            for ((seq, key) in rematch[t.text] ?: continue) {
                val end = i + seq.size
                if (end > tokens.size) continue
                if (!seq.indices.all { seq[it] == tokens[i + it].text }) continue
                val sb = StringBuilder()
                for (j in i until end - 1) sb.append(tokens[j].text).append(tokens[j].whitespace)
                sb.append(tokens[end - 1].text)
                if (sb.toString() == key) spans += Triple(i, end, key)
            }
        }
        if (spans.isEmpty()) return tokens
        spans.sortWith(compareBy({ -(it.second - it.first) }, { it.first }))
        val seen = BooleanArray(tokens.size)
        val kept = ArrayList<Triple<Int, Int, String>>()
        for (sp in spans) {
            if (!seen[sp.first] && !seen[sp.second - 1]) kept += sp
            for (j in sp.first until sp.second) seen[j] = true
        }
        kept.sortWith(compareBy({ it.first }, { it.second }, { it.third }))
        val out = ArrayList<EnTok>()
        var i = 0
        var k = 0
        while (i < tokens.size) {
            if (k < kept.size && kept[k].first == i) {
                val (_, b, key) = kept[k]
                k++
                val tail = tokens[b - 1].whitespace
                out += special(key)
                out.last().whitespace = tail
                i = b
            } else {
                out += tokens[i]
                i++
            }
        }
        return out
    }

    /** 切词；每个词带“后面有没有空格”，连着两个空格时第二个空格自己成一个词 */
    fun tokenize(text: String): List<EnTok> {
        val out = ArrayList<EnTok>()
        if (text.isEmpty()) return out
        var inWs = text[0].isWhitespace()
        var start = 0
        for ((i, c) in text.withIndex()) {
            if (c.isWhitespace() != inWs) {
                if (start < i) emit(out, text.substring(start, i))
                if (c == ' ') {
                    if (out.isNotEmpty()) out.last().whitespace = " "
                    start = i + 1
                } else {
                    start = i
                }
                inWs = !inWs
            }
        }
        if (start < text.length) {
            emit(out, text.substring(start))
            if (out.isNotEmpty()) out.last().whitespace = if (text.endsWith(" ") && !inWs) " " else ""
        }
        return rejoin(out)
    }

    fun stringId(s: String): ULong = symbols[s] ?: EnHash.murmur64a(s.toByteArray(Charsets.UTF_8))

    fun norm(t: EnTok): String {
        t.norm?.let { return it }
        baseNorms[t.text]?.let { return it }
        return lexemeNorm[EnHash.murmur64a(t.text.toByteArray(Charsets.UTF_8))] ?: t.text.lowercase()
    }

    companion object {
        /**
         * Python 正则 → 安卓和电脑上的 Java 正则都认的写法：\UXXXXXXXX 改成 \x{…}；去掉 (?u)；
         * \w \d \S 换成明确的字符集（这几个在安卓上按 Unicode 算、在电脑上按 ASCII 算，不换两边结果不一样）。
         */
        internal fun javaRegex(py: String): String {
            val sb = StringBuilder(py.length)
            var i = 0
            var inClass = false
            while (i < py.length) {
                val c = py[i]
                if (c == '\\' && i + 1 < py.length) {
                    val n = py[i + 1]
                    when {
                        n == 'U' && i + 10 <= py.length -> {
                            sb.append("\\x{").append(py.substring(i + 2, i + 10).trimStart('0').ifEmpty { "0" }).append('}')
                            i += 10
                            continue
                        }
                        n == 'w' -> sb.append(if (inClass) "\\p{L}\\p{N}_" else "[\\p{L}\\p{N}_]")
                        n == 'd' -> sb.append(if (inClass) "0-9" else "[0-9]")
                        n == 'S' -> sb.append('.')                  // 送进来的文字本来就不含空白
                        else -> sb.append(c).append(n)
                    }
                    i += 2
                    continue
                }
                if (c == '[') inClass = true else if (c == ']') inClass = false
                sb.append(c)
                i++
            }
            return sb.toString().replace("(?u)", "")
        }
    }
}

/** spaCy en_core_web_sm 的词性标注（160 万参数的小网络）：哈希嵌入 → maxout → 四层带残差的窗口卷积 → 50 类 */
internal class EnTagger(metaJson: File, weights: File, private val tok: EnTokenizer) {
    private val attrs: Int
    private val seeds: LongArray
    private val rows: LongArray
    private val depth: Int
    private val pad: Int
    private val labels: List<String>
    private val t = SafeTensors(weights)
    private val embed: List<String>
    private val cache = HashMap<String, FloatArray>()

    init {
        val m = JSONObject(metaJson.readText(Charsets.UTF_8))
        val a = m.getJSONArray("attrs")
        attrs = a.length()
        embed = List(attrs) { "embed.${a.getString(it)}.E" }
        seeds = LongArray(attrs) { m.getJSONArray("seeds").getLong(it) }
        rows = LongArray(attrs) { m.getJSONArray("rows").getLong(it) }
        depth = m.getInt("depth")
        pad = m.getInt("pad")
        labels = m.getJSONArray("labels").let { l -> List(l.length()) { l.getString(it) } }
    }

    private fun w(name: String): FloatArray = cache.getOrPut(name) { t.floats(name) }

    /** maxout：权重形状 [输出, 片数, 输入]，每个输出取几片里最大的 */
    private fun maxout(x: FloatArray, name: String): FloatArray {
        val sh = t.shape("$name.W")
        val nO = sh[0]
        val nP = sh[1]
        val nI = sh[2]
        val wt = w("$name.W")
        val b = w("$name.b")
        val out = FloatArray(nO)
        var at = 0
        for (o in 0 until nO) {
            var best = Float.NEGATIVE_INFINITY
            for (p in 0 until nP) {
                var s = 0f
                for (i in 0 until nI) s += x[i] * wt[at + i]
                at += nI
                s += b[o * nP + p]
                if (s > best) best = s
            }
            out[o] = best
        }
        return out
    }

    private fun layerNorm(x: FloatArray, name: String): FloatArray {
        val g = w("$name.G")
        val b = w("$name.b")
        var mu = 0f
        for (v in x) mu += v
        mu /= x.size
        var varc = 0f
        for (v in x) varc += (v - mu) * (v - mu)
        varc = varc / x.size + 1e-8f
        val inv = 1f / kotlin.math.sqrt(varc)
        return FloatArray(x.size) { (x[it] - mu) * inv * g[it] + b[it] }
    }

    fun tags(tokens: List<EnTok>): List<String> {
        if (tokens.isEmpty()) return emptyList()
        val width = t.shape(embed[0])[1]
        val xs = ArrayList<FloatArray>()
        repeat(pad) { xs += FloatArray(width) }
        for (tk in tokens) {
            val keys = listOf<ULong>(
                tok.stringId(tok.norm(tk)), tok.stringId(cpHead(tk.text, 1)), tok.stringId(cpTail(tk.text, 3)), tok.stringId(shape(tk.text)),
                if (tk.whitespace.isNotEmpty()) 1uL else 0uL, if (tk.text.isNotEmpty() && tk.text.all { it.isWhitespace() }) 1uL else 0uL,
            )
            val e = FloatArray(attrs * width)
            for (j in 0 until attrs) {
                for (h in EnHash.thinc(keys[j], seeds[j].toULong())) {
                    val row = t.row(embed[j], (h % rows[j]).toInt())
                    for (i in 0 until width) e[j * width + i] += row[i]
                }
            }
            xs += layerNorm(maxout(e, "proj"), "proj.ln")
        }
        repeat(pad) { xs += FloatArray(width) }
        // thinc 把整叠残差层只垫一次边；垫的那几行过了第一层就不再是 0
        var x: List<FloatArray> = xs
        for (d in 0 until depth) {
            val next = ArrayList<FloatArray>(x.size)
            val win = FloatArray(3 * width)
            for (i in x.indices) {
                if (i > 0) x[i - 1].copyInto(win, 0) else win.fill(0f, 0, width)
                x[i].copyInto(win, width)
                if (i + 1 < x.size) x[i + 1].copyInto(win, 2 * width) else win.fill(0f, 2 * width, 3 * width)
                val y = layerNorm(maxout(win, "enc.$d"), "enc.$d.ln")
                next += FloatArray(width) { x[i][it] + y[it] }
            }
            x = next
        }
        val wt = w("tagger.W")
        val b = w("tagger.b")
        val out = ArrayList<String>(tokens.size)
        for (i in pad until x.size - pad) {
            var best = 0
            var bestV = Float.NEGATIVE_INFINITY
            for (l in labels.indices) {
                var s = b[l]
                for (k in 0 until width) s += x[i][k] * wt[l * width + k]
                if (s > bestV) { bestV = s; best = l }
            }
            out += labels[best]
        }
        return out
    }

    companion object {
        private fun cpHead(s: String, n: Int): String = if (s.isEmpty()) s else s.substring(0, s.offsetByCodePoints(0, minOf(n, s.codePointCount(0, s.length))))

        private fun cpTail(s: String, n: Int): String {
            val count = s.codePointCount(0, s.length)
            return if (count <= n) s else s.substring(s.offsetByCodePoints(0, count - n))
        }

        /** spaCy 的词形：大写 X、小写 x、数字 d，其他原样；同一类连着最多记四个 */
        internal fun shape(text: String): String {
            if (text.codePointCount(0, text.length) >= 100) return "LONG"
            val sb = StringBuilder()
            var run = 0
            var prev = -1
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                i += Character.charCount(cp)
                val s = if (Character.isLetter(cp)) (if (Character.isUpperCase(cp)) 'X'.code else 'x'.code) else if (Character.isDigit(cp)) 'd'.code else cp
                run = if (s == prev) run + 1 else 1
                prev = s
                if (run <= 4) sb.appendCodePoint(s)
            }
            return sb.toString()
        }
    }
}

/** 词典里都没有的词：g2p_en 的小网络（字母 → ARPAbet 音标，两层 GRU，贪心解码），再写成 Kokoro 用的音标 */
internal class EnGuesser(weights: File) {
    private val t = SafeTensors(weights)
    private val cache = HashMap<String, FloatArray>()

    private fun w(name: String): FloatArray = cache.getOrPut(name) { t.floats(name) }

    private fun gru(p: String, x: FloatArray, h: FloatArray): FloatArray {
        val wih = w("${p}_w_ih")
        val whh = w("${p}_w_hh")
        val bih = w("${p}_b_ih")
        val bhh = w("${p}_b_hh")
        val gi = FloatArray(3 * H)
        val gh = FloatArray(3 * H)
        for (r in 0 until 3 * H) {
            var a = bih[r]
            var b = bhh[r]
            val at = r * H
            for (i in 0 until H) {
                a += wih[at + i] * x[i]
                b += whh[at + i] * h[i]
            }
            gi[r] = a
            gh[r] = b
        }
        val out = FloatArray(H)
        for (i in 0 until H) {
            val r = sigmoid(gi[i] + gh[i])
            val z = sigmoid(gi[H + i] + gh[H + i])
            val n = kotlin.math.tanh(gi[2 * H + i] + r * gh[2 * H + i])
            out[i] = (1 - z) * n + z * h[i]
        }
        return out
    }

    private fun arpabet(word: String): List<String> {
        var h = FloatArray(H)
        for (c in word) h = gru("enc", t.row("enc_emb", if (c in 'a'..'z') c.code - 94 else 1), h)
        h = gru("enc", t.row("enc_emb", 2), h)
        val fcW = w("fc_w")
        val fcB = w("fc_b")
        val out = ArrayList<String>()
        var last = 2
        repeat(20) {
            h = gru("dec", t.row("dec_emb", last), h)
            var best = 0
            var bestV = Float.NEGATIVE_INFINITY
            for (k in ARPABET.indices) {
                var s = fcB[k]
                for (i in 0 until H) s += fcW[k * H + i] * h[i]
                if (s > bestV) { bestV = s; best = k }
            }
            if (best == 3) return out
            if (best > 3) out += ARPABET[best]
            last = best
        }
        return out
    }

    /** 一个纯字母的词（带重音符号的字母先去掉符号）的读音；不是纯字母返回 null */
    fun guess(word: String): String? {
        val w = foldAccents(word.lowercase())
        if (w.isEmpty() || !w.all { it in 'a'..'z' }) return null
        val a = arpabet(w)
        return if (a.isEmpty()) null else toMisaki(a, w)
    }

    companion object {
        private const val H = 256
        private fun sigmoid(x: Float): Float = 1f / (1f + kotlin.math.exp(-x))

        internal fun foldAccents(s: String): String =
            Normalizer.normalize(s, Normalizer.Form.NFKD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() &&
                Character.getType(it) != Character.COMBINING_SPACING_MARK.toInt() && Character.getType(it) != Character.ENCLOSING_MARK.toInt() }

        private val ARPABET = ("<pad> <unk> <s> </s> AA0 AA1 AA2 AE0 AE1 AE2 AH0 AH1 AH2 AO0 AO1 AO2 AW0 AW1 AW2 AY0 AY1 AY2 B CH D DH EH0 EH1 EH2 " +
            "ER0 ER1 ER2 EY0 EY1 EY2 F G HH IH0 IH1 IH2 IY0 IY1 IY2 JH K L M N NG OW0 OW1 OW2 OY0 OY1 OY2 P R S SH T TH UH0 UH1 UH2 UW UW0 UW1 UW2 " +
            "V W Y Z ZH").split(' ')
        private val VOWEL_IPA = mapOf("AA" to "ɑ", "AE" to "æ", "AO" to "ɔ", "AW" to "W", "AY" to "I", "EH" to "ɛ", "EY" to "A", "IH" to "ɪ",
            "IY" to "i", "OW" to "O", "OY" to "Y", "UH" to "ʊ")
        private val CONS_IPA = mapOf("B" to "b", "CH" to "ʧ", "D" to "d", "DH" to "ð", "F" to "f", "G" to "ɡ", "HH" to "h", "JH" to "ʤ", "K" to "k",
            "L" to "l", "M" to "m", "N" to "n", "NG" to "ŋ", "P" to "p", "R" to "ɹ", "S" to "s", "SH" to "ʃ", "T" to "t", "TH" to "θ", "V" to "v",
            "W" to "w", "Y" to "j", "Z" to "z", "ZH" to "ʒ")
        private val NO_SYLLABIC_L = setOf("L", "R", "Y", "W", "SH", "ZH", "CH", "JH")

        private fun stress(p: String?): Char? = if (p != null && p.isNotEmpty() && p.last().isDigit()) p.last() else null
        private fun vowel(p: String?): Boolean = p != null && (stress(p) != null || p == "UW")

        /** ARPAbet → Kokoro 的美式写法（闪音、喉塞、-ed/-est、成音节的 l 和 n） */
        internal fun toMisaki(ps: List<String>, word: String): String {
            fun at(i: Int): String? = if (i in ps.indices) ps[i] else null
            val out = StringBuilder()
            var i = 0
            while (i < ps.size) {
                val p = ps[i]
                val prev = at(i - 1)
                val nxt = at(i + 1)
                val after = at(i + 2)
                if (p == "T" && vowel(prev) && nxt == "AH0" && after == "N" && !vowel(at(i + 3))) {
                    out.append("ʔn")
                    i += 3
                    continue
                }
                if (vowel(p)) {
                    val s = stress(p)
                    out.append(when (s) { '1' -> "ˈ"; '2' -> "ˌ"; else -> "" })
                    val base = p.trimEnd('0', '1', '2')
                    val un = s == '0' || s == null
                    if (base == "AH") {
                        val syl = prev != null && (
                            (nxt == "L" && after == null && !vowel(prev) && prev !in NO_SYLLABIC_L) ||
                                (nxt == "N" && prev in setOf("T", "D", "S", "Z") && !vowel(after)))
                        out.append(if (un) (if (syl) "ᵊ" else "ə") else "ʌ")
                    } else if (base == "ER") {
                        out.append(if (un) "əɹ" else "ɜɹ")
                    } else if (base == "IH" && un && (
                            (nxt == "D" && after == null && prev in setOf("T", "D")) ||
                                (nxt == "S" && after == "T" && i + 3 == ps.size && word.endsWith("est")) ||
                                (nxt == "Z" && after == null && prev in setOf("S", "Z", "SH", "ZH", "CH", "JH")))
                    ) {
                        out.append("ᵻ")
                    } else {
                        out.append(VOWEL_IPA[base] ?: "u")
                    }
                } else if (p == "T" && (vowel(prev) || prev == "R") && nxt != null && stress(nxt) == '0') {
                    out.append("ɾ")
                } else {
                    out.append(CONS_IPA[p] ?: "ʒ")
                }
                i++
            }
            return out.toString()
        }
    }
}
