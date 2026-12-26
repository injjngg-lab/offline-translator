package com.offlinetranslator.app.mt

import android.content.Context
import com.offlinetranslator.app.core.Lang
import org.json.JSONObject
import java.text.Normalizer

/**
 * 专名词表（D-006E，用户 12-23“英中互译快速档普通句子默认小模型”“可以做个专有名词词表，结合小模型”“词表规模别太小”）。
 * 快模型 VoxNexus 不认术语表，专名常翻坏（拙政园→Juezheng Garden、Summer Palace→夏宫/颯城）。句子里词表认得的专名先换掉再交给它：
 * - 中→英：直接换成英文标准译法（我们明天去the Forbidden City玩吧），它原样抄过去；
 * - 英→中：换成占位符 Z1、Z2，译完再换回中文（它抄生僻汉字常抄错：泸沽湖→卢湖、婺源→婀源；占位符丢了这句交回混元）。
 * 本机原版快模型名字测试句（tests/mt_big/gen/<方向>/normal-names）：中→英 76.8%→96.8%、英→中 59.6%→97.7%。
 *
 * 词表 assets/lexicon/proper_names.json（tests/bench/proper_names/build.py 生成，约 1.1 万条：手写名人/品牌/名胜 + GeoNames 地名 + CLDR 国家名）。
 * 对照实现 tests/bench/proper_names.py，逐句结果必须与 app/src/test/resources/proper_names_expected.json 一致（ProperNamesTest）。
 * 匹配规则：中文从左往右每个位置取最长写法；英文按词切、不看大小写和重音，写法带 ^（全是常用词：Nice、the White House）时
 * 词表里大写的词原文也要大写、单个词还不能在句首。识别结果带大小写（12-23 核实：快速档 VoxNexus 3000 句真人英语只有 0.6% 全小写）。
 */
class ProperNames private constructor(val version: Int) {
    private class EnForm(val zh: String, val en: String, val cap: Boolean, val caps: List<Boolean>)

    private val zh = HashMap<String, String>()
    private val en = HashMap<String, EnForm>()
    /** 小模型不用词表也译得对的写法（D-009W 逐个实测）：认得、但不换；[coveredCaps] 照样算认得 */
    private val knownZh = HashSet<String>()
    private val knownEn = HashSet<String>()
    private var zhMax = 1
    private var enMax = 1

    val size get() = zh.size + en.size

    data class Hit(val start: Int, val end: Int, val tr: String)

    /** 中文原文里的专名（[Hit.tr] = 英文译法） */
    fun hitsZh(text: String): List<Hit> {
        val out = ArrayList<Hit>()
        var i = 0
        val n = text.length
        while (i < n) {
            var found = false
            var len = minOf(zhMax, n - i)
            while (len >= 2) {
                val v = zh[text.substring(i, i + len)]
                if (v != null && ZhWords.ok(text, i, i + len)) {
                    out += Hit(i, i + len, v)
                    i += len
                    found = true
                    break
                }
                len--
            }
            if (!found) i++
        }
        return out
    }

    /** 英文原文里的专名（[Hit.tr] = 中文译法；起点含前面的 the） */
    fun hitsEn(text: String): List<Hit> {
        val low = fold(text)
        val toks = WORD.findAll(low).map { it.range.first to it.range.last + 1 }.toList()
        val out = ArrayList<Hit>()
        var i = 0
        while (i < toks.size) {
            var done = false
            var len = minOf(enMax, toks.size - i)
            while (len >= 1) {
                val seg = toks.subList(i, i + len)
                if ((0 until len - 1).any { j -> !GAP.matches(text.substring(seg[j].second, seg[j + 1].first)) }) { len--; continue }
                val v = en[seg.joinToString(" ") { (a, b) -> low.substring(a, b) }]
                if (v == null) { len--; continue }
                if (v.cap) {
                    var ok = true
                    for ((j, p) in seg.withIndex()) {
                        val need = if (j < v.caps.size) v.caps[j] else false
                        if (need && !text[p.first].isUpperCase()) ok = false
                    }
                    if (len == 1 && sentenceStart(text, seg[0].first)) ok = false
                    if (!ok) { len--; continue }
                }
                var a = seg[0].first
                if (i > 0) {
                    val prev = toks[i - 1]
                    val gap = text.substring(prev.second, a)
                    if (low.substring(prev.first, prev.second) == "the" && GAP.matches(gap) && gap.isBlank()) a = prev.first
                }
                out += Hit(a, seg.last().second, v.zh)
                i += len
                done = true
                break
            }
            if (!done) i++
        }
        return out
    }

    /** 换进去的东西：中→英是英文译法（[ph] 为空），英→中是占位符和中文译法 */
    data class Inserted(val ph: String, val tr: String)

    /** 小模型不用词表也译得对的名字不换：换了整句反而容易变生硬、变错。与 proper_names.skip 一致 */
    private fun skip(text: String, h: Hit, from: Lang): Boolean {
        val f = text.substring(h.start, h.end)
        return if (from == Lang.ZH) f in knownZh else enKey(f) in knownEn
    }

    /** 专名换成目标语言的标准译法（只做中↔英）；没有专名原样返回、列表为空。[start] = 前面新词（[NewWords.mixPh]）已经用掉几个编号，接着往下编。与 proper_names.mix 一致 */
    fun mix(text: String, from: Lang, to: Lang, start: Int = 0): Pair<String, List<Inserted>> {
        val pair = setOf(from, to)
        if (pair != setOf(Lang.ZH, Lang.EN)) return text to emptyList()
        if (from == Lang.EN && start == 0 && PH.containsMatchIn(text)) return text to emptyList()
        val hs = (if (from == Lang.ZH) hitsZh(text) else hitsEn(text)).filterNot { skip(text, it, from) }
        if (hs.isEmpty()) return text to emptyList()
        val sb = StringBuilder()
        val ins = ArrayList<Inserted>()
        var last = 0
        for ((k, h) in hs.withIndex()) {
            sb.append(text, last, h.start)
            if (from == Lang.ZH) {
                var t = h.tr
                if (t.lowercase().startsWith("the ") && zhSentenceStart(text, h.start)) t = "The" + t.substring(3)
                sb.append(t)
                ins += Inserted("", t)
            } else {
                val ph = "Z${start + k + 1}"
                sb.append(ph)
                ins += Inserted(ph, h.tr)
            }
            last = h.end
        }
        sb.append(text, last, text.length)
        return sb.toString() to ins
    }

    /** 英文原文里词表认出来的专名换成 x 之后的样子（给 hasEnName 看“还有没有词表外的专名”）。与 proper_names.covered_caps 一致 */
    fun coveredCaps(text: String): String {
        val sb = StringBuilder()
        var last = 0
        for (h in hitsEn(text)) {
            sb.append(text, last, h.start).append(" x ")
            last = h.end
        }
        return sb.append(text, last, text.length).toString()
    }

    companion object {
        const val FORMAT = 1
        /**
         * 和 Python re 的 \\s 一样按 Unicode 空白算。不用 (?U)：安卓的 ICU 正则不认这个内联标志（模拟器上初始化就报 PatternSyntaxException）。
         */
        private const val WS = "\\s\\u001C-\\u001F\\u0085\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000"
        private val WORD = Regex("[a-z0-9]+")
        private val GAP = Regex("[$WS'’\\-.]*")
        private val PH = Regex("(?<![A-Za-z0-9])Z[0-9]")
        private val CAPS_WORD = Regex("[A-Za-z0-9À-ɏ]+")
        private const val EN_STARTS = ".!?。！？…\n"
        private const val ZH_STARTS = "。！？!?…\n"

        /** 小写 + 去重音，逐字符一对一（位置不变）。与 proper_names._fold 一致 */
        internal fun fold(s: String): String {
            val sb = StringBuilder(s.length)
            for (ch in s) {
                val b = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
                sb.append(if (b.length == 1) b.lowercase().let { if (it.length == 1) it[0] else ch.lowercaseChar() } else ch.lowercaseChar())
            }
            return sb.toString()
        }

        /** 英文写法的查找键：去掉开头的 the，折叠后的词用空格连起来。与 proper_names.en_key 一致 */
        internal fun enKey(form: String): String {
            var ws = WORD.findAll(fold(form)).map { it.value }.toList()
            if (ws.size > 1 && ws[0] == "the") ws = ws.drop(1)
            return ws.joinToString(" ")
        }

        private fun stripThe(e: String) = if (e.lowercase().startsWith("the ") && e.length > 4) e.substring(4) else e

        private fun sentenceStart(text: String, i: Int): Boolean {
            var j = i - 1
            while (j >= 0 && text[j] in " \t\"'“‘(") j--
            return j < 0 || text[j] in EN_STARTS
        }

        private fun zhSentenceStart(text: String, i: Int): Boolean {
            var j = i - 1
            while (j >= 0 && text[j] in " \t\"“‘「（(") j--
            return j < 0 || text[j] in ZH_STARTS
        }

        internal fun ints(a: org.json.JSONArray?): Set<Int> = if (a == null) emptySet() else HashSet<Int>(a.length() * 2).apply { for (i in 0 until a.length()) add(a.getInt(i)) }

        fun parse(json: String): ProperNames {
            val root = JSONObject(json)
            require(root.optInt("format", 1) <= FORMAT) { "专名词表格式太新" }
            val p = ProperNames(root.getInt("version"))
            val arr = root.getJSONArray("entries")
            val kz = ints(root.optJSONObject("known")?.optJSONArray("zh-en"))
            val ke = ints(root.optJSONObject("known")?.optJSONArray("en-zh"))
            for (i in 0 until arr.length()) {
                val e = arr.getJSONArray(i)
                val zo = e.getString(0)
                val eo = e.getString(1)
                val zf = e.getJSONArray(2)
                for (k in 0 until zf.length()) {
                    val z = zf.getString(k)
                    if (z !in p.zh) { p.zh[z] = eo; if (i in kz) p.knownZh += z }
                    p.zhMax = maxOf(p.zhMax, z.length)
                }
                val ef = e.getJSONArray(3)
                for (k in 0 until ef.length()) {
                    var f = ef.getString(k)
                    val cap = f.startsWith("^")
                    f = f.trimStart('^')
                    val key = enKey(f)
                    if (key.isEmpty()) continue
                    val caps = CAPS_WORD.findAll(stripThe(f)).map { it.value[0].isUpperCase() }.toList()
                    if (key !in p.en) { p.en[key] = EnForm(zo, eo, cap, caps); if (i in ke) p.knownEn += key }
                    p.enMax = maxOf(p.enMax, key.count { it == ' ' } + 1)
                }
            }
            return p
        }

        /**
         * 快模型译文的修补（与 proper_names.fix_output 一致）：中→英 句中的 “The Forbidden City” 改回 “the”；
         * 英→中 占位符换回中文，占位符丢了返回 null（这句交回混元）。
         */
        fun fixOutput(out: String, inserted: List<Inserted>, from: Lang, to: Lang): String? {
            if (inserted.isEmpty()) return out
            var res = out
            if (from == Lang.ZH && to == Lang.EN) {
                for (ins in inserted) {
                    val t = ins.tr
                    if (!t.lowercase().startsWith("the ")) continue
                    val body = t.substring(4)
                    res = Regex("(?<=[^.!?$WS]) The " + Regex.escape(body)).replace(res) { " the $body" }
                    res = Regex("(?<=[^.!?][$WS])The " + Regex.escape(body)).replace(res) { "the $body" }
                }
            } else if (from == Lang.EN && to == Lang.ZH) {
                for (ins in inserted) {
                    if (!Regex(ins.ph + "(?![0-9])").containsMatchIn(res)) return null
                    res = Regex("[$WS]*" + ins.ph + "(?![0-9])[$WS]*").replace(res) { ins.tr }
                }
            }
            return res
        }

        /** 流式出字的半截译文：已出完的占位符换回中文，末尾半个占位符（Z、Z1 后面可能还有数字）先不显示 */
        fun fixPartial(part: String, inserted: List<Inserted>): String {
            var res = part
            for (ins in inserted) if (ins.ph.isNotEmpty()) res = Regex(ins.ph + "(?![0-9])").replace(res) { ins.tr }
            return res.replace(PARTIAL_PH, "")
        }

        private val PARTIAL_PH = Regex("[$WS]*(?<![A-Za-z0-9])Z[0-9]*\$")

        @Volatile var current: ProperNames? = null
            private set
        @Volatile var loadError: Throwable? = null
            private set

        internal fun install(p: ProperNames?) { current = p }

        /** 启动时（后台线程）读自带词表 */
        fun load(context: Context) {
            current = runCatching { parse(context.assets.open("lexicon/proper_names.json").bufferedReader().use { it.readText() }) }
                .onFailure { loadError = it; android.util.Log.w("ProperNames", "专名词表加载失败", it) }.getOrNull()
        }

        /** 交给快模型前换专名（词表没加载时原样） */
        fun mixFor(text: String, from: Lang, to: Lang, start: Int = 0): Pair<String, List<Inserted>> = current?.mix(text, from, to, start) ?: (text to emptyList())

        /** 英文里词表认出来的专名去掉后的样子（词表没加载时原样） */
        fun coveredFor(text: String): String = current?.coveredCaps(text) ?: text
    }
}
