package com.offlinetranslator.app.mt

import android.content.Context
import com.offlinetranslator.app.core.Lang
import org.json.JSONObject

/**
 * 越/泰/老挝/日/韩 ↔ 中 专名词表（D-007N，R80，用户 12-23“去搜集其他语言的专有名词词表”）。
 * 做法和英语线的中英专名词表（[ProperNames]，D-006E）一样：句子里词表认得的地名、名胜、人名、品牌，先换成目标语言的标准译法，
 * 再交给不认术语表的快模型（VoxNexus 管越泰日韩↔中、MiLMMT 管中→老挝）。
 *
 * 词表 assets/lexicon/proper_names_asia.json（tests/bench/proper_names_asia/build.py 生成，约 2.4 万条：维基数据/ParaNames + CLDR 国名 + 手写）。
 * 对照实现 tests/bench/proper_names_asia.py，逐句结果必须与 app/src/test/resources/proper_names_asia_expected.json 一致（ProperNamesAsiaTest）。
 * 匹配规则（详见对照实现开头）：从左往右每个位置取最长写法；中文不看词边界但音译字夹着的不算；越南语按整词；韩语后面只许跟助词；
 * 日语片假名/汉字写法前后不能紧挨同类字；泰语、老挝语字之间允许空格。
 * 边界直接查字符，不给每个写法编正则（2 万多条编正则加载要 20 多秒、多占 100 多 MB，12-23 实测）。
 */
class ProperNamesAsia private constructor(
    val version: Int,
    private val entries: List<Map<String, Pair<String, Boolean>>>,
    /** 名气大的条目（快模型本来就认识）：占位符做法里按 [KNOWN_MODE] 处理 */
    private val known: Set<Int> = emptySet(),
) {
    private class Form(val key: String, val kind: Int, val cap: Boolean, val entry: Int)

    private val zhMap = HashMap<String, Int>()
    private var zhMax = 1
    private val index = HashMap<String, HashMap<String, MutableList<Form>>>()   // 语言 -> 前两个字 -> 写法（长的在前）

    data class Hit(val start: Int, val end: Int, val entry: Int)

    fun hits(text: String, lang: String): List<Hit> {
        val out = ArrayList<Hit>()
        if (lang == "zh") {
            var i = 0
            val n = text.length
            while (i < n) {
                var len = minOf(zhMax, n - i)
                var found = false
                while (len >= 2) {
                    val j = zhMap[text.substring(i, i + len)]
                    if (j != null && !zhInsideName(text, i, i + len)) {
                        out += Hit(i, i + len, j); i += len; found = true; break
                    }
                    len--
                }
                if (!found) i++
            }
            return out
        }
        val idx = index[lang] ?: return out
        val low = text.lowercase()
        val gappy = lang == "th" || lang == "lo"
        val pos: IntArray?
        val sq: String
        if (gappy) {
            val p = ArrayList<Int>()
            val sb = StringBuilder()
            for (k in low.indices) if (!low[k].isWhitespace()) { p += k; sb.append(low[k]) }
            pos = p.toIntArray(); sq = sb.toString()
        } else { pos = null; sq = low }
        var i = 0
        val n = sq.length
        while (i < n) {
            var got: Hit? = null
            var gotLen = 0
            for (f in idx[sq.substring(i, minOf(n, i + 2))].orEmpty()) {
                if (!sq.startsWith(f.key, i)) continue
                val a = pos?.get(i) ?: i
                val b = if (pos != null) pos[i + f.key.length - 1] + 1 else i + f.key.length
                if (pos == null && !boundOk(low, a, b, f.kind)) continue
                if (gappy && langNameBefore(text, a)) continue   // ภาษาอังกฤษ = 英语，不是“英国”
                if (lang == "ko" && koNeg(f.key, text, a, b)) continue
                if (f.cap && !capsOk(text, a, b)) continue
                got = Hit(a, b, f.entry); gotLen = f.key.length
                break
            }
            if (got != null) { out += got; i += gotLen } else i++
        }
        return out
    }

    /** 专名换成目标语言的标准译法（只做中↔越泰老日韩）；返回 (换后的文字, [(原文写法, 换进去的译法)])。与 proper_names_asia.mix 一致 */
    fun mix(text: String, src: String, tgt: String): Pair<String, List<Pair<String, String>>> {
        val other = if (src != "zh") src else tgt
        if (!ENABLED || (src != "zh" && tgt != "zh") || src == tgt || other !in LANGS) return text to emptyList()
        val sb = StringBuilder()
        val ins = ArrayList<Pair<String, String>>()
        var last = 0
        for (h in hits(text, src)) {
            val t = entries[h.entry][tgt] ?: continue
            sb.append(text, last, h.start)
            if (tgt == "vi" && src == "zh" && h.start > 0 && !text[h.start - 1].isWhitespace()) sb.append(' ')
            sb.append(t.first)
            ins += text.substring(h.start, h.end) to t.first
            last = h.end
        }
        sb.append(text, last, text.length)
        return sb.toString() to ins
    }

    /**
     * 占位符做法（与 proper_names_asia.mix_ph 一致）：专名换成 Z1、Z2…交给快模型，译完用 [fixOutput] 换成目标语言标准译法。
     * 本机实测（原版 VoxNexus，每方向 150 句不太常见的名字）：外语→中文名字翻对 27～34%→100%，中→外语 18～34%→100%，整句 chrF 也最高；
     * 直接把译法换进原文时，快模型常把汉字/泰文抄错或改拼法（头顿→原东）。
     */
    fun mixPh(text: String, src: String, tgt: String, start: Int = 0): Pair<String, List<Pair<String, String>>> {
        val other = if (src != "zh") src else tgt
        if (!ENABLED || (src != "zh" && tgt != "zh") || src == tgt || other !in LANGS) return text to emptyList()
        val sb = StringBuilder()
        val ins = ArrayList<Pair<String, String>>()
        var last = 0
        val spaced = src == "vi" || src == "ko"
        for (h in hits(text, src)) {
            val t = entries[h.entry][tgt] ?: continue
            if (h.entry in known && KNOWN_MODE == "skip") continue
            if (h.entry in known && KNOWN_MODE == "direct") {
                sb.append(text, last, h.start).append(t.first)
                last = h.end
                continue
            }
            val ph = "Z${start + ins.size + 1}"   // start = 前面新词已经用掉几个编号
            sb.append(text, last, h.start)
            if (spaced && h.start > 0 && text[h.start - 1].isLetterOrDigit()) sb.append(' ')
            sb.append(ph)
            if (spaced && h.end < text.length && text[h.end].isLetterOrDigit() && !(src == "ko" && isHangul(text[h.end]))) sb.append(' ')
            ins += ph to t.first
            last = h.end
        }
        sb.append(text, last, text.length)
        return sb.toString() to ins
    }

    companion object {
        /** 总开关（与 proper_names_asia.ENABLED 一致） */
        const val ENABLED = true
        /** VoxNexus（越泰日韩↔中）翻之前先把专名换成占位符、译完换回标准译法；占位符丢了改用直接换译法再翻（与 prompts.NAMES_ASIA_VNX 一致） */
        const val MIX_FOR_VNX = true
        /** MiLMMT（中↔老挝）翻之前先换专名（与 prompts.NAMES_ASIA_MIL 一致） */
        const val MIX_FOR_MIL = true
        val LANGS = setOf("vi", "th", "lo", "ja", "ko")

        private const val K_NONE = 0
        private const val K_VI = 1
        private const val K_KO = 2
        private const val K_KATA = 3
        private const val K_HAN = 4

        private fun isKata(c: Char) = c in '\u30a0'..'\u30ff' || c in '\u31f0'..'\u31ff' || c in '\uff66'..'\uff9f'
        private fun isHan(c: Char) = c in '\u3400'..'\u9fff' || c in '\uf900'..'\ufaff'
        private fun isHangul(c: Char) = c in '\uac00'..'\ud7a3' || c in '\u1100'..'\u11ff' || c in '\u3130'..'\u318f'

        // 韩语名字后面只许跟助词/系词（서울에서、부산까지）；与对照实现 _KO_JOSA 同一张表
        private val KO_JOSA = listOf("은", "는", "이", "가", "을", "를", "에", "에서", "에게", "의", "도", "로", "으로", "와", "과", "까지", "부터", "처럼", "보다",
            "랑", "이랑", "한테", "께", "만", "이나", "나", "야", "아", "이다", "이야", "이에요", "예요", "입니다", "에서는", "에는", "에도",
            "으로는", "로는", "까지는", "하고", "씨", "님", "에서도", "이라", "라고", "이라고", "같은", "같이", "쪽", "행", "산", "제", "시")
            .distinct().sortedByDescending { it.length }

        private fun kind(form: String, lang: String): Int {
            val f = form.lowercase()
            return when (lang) {
                "vi" -> K_VI
                "ko" -> K_KO
                "ja" -> when {
                    f.isNotEmpty() && f.all { isKata(it) || it == '・' || it == 'ー' || it.isWhitespace() } -> K_KATA
                    f.isNotEmpty() && f.all { isHan(it) } -> K_HAN
                    else -> K_NONE
                }
                else -> K_NONE
            }
        }

        private fun word(c: Char) = c.isLetterOrDigit()

        private fun boundOk(low: String, a: Int, b: Int, kind: Int): Boolean {
            val prev = if (a > 0) low[a - 1] else null
            val next = if (b < low.length) low[b] else null
            return when (kind) {
                K_VI -> !(prev != null && word(prev)) && !(next != null && word(next))
                K_KO -> {
                    if (prev != null && isHangul(prev)) false
                    else if (next == null || !isHangul(next)) true
                    else KO_JOSA.any { j -> low.startsWith(j, b) && (b + j.length >= low.length || !isHangul(low[b + j.length])) }
                }
                K_KATA -> !(prev != null && (isKata(prev) || prev == 'ー')) && !(next != null && (isKata(next) || next == 'ー'))
                K_HAN -> !(prev != null && isHan(prev)) && !(next != null && isHan(next))
                else -> true
            }
        }

        // 中文没有词边界：音译名里的片段（加西亚里的“西亚”、索尼娅里的“索尼”）不算。与对照实现 _ZH_TRANS/_ZH_NEAR 一致
        private const val ZH_TRANS = "阿埃艾安奥巴贝比波布查达德迪蒂杜多厄恩法菲费弗福伽盖戈格哈汉赫亨胡霍基吉加贾卡凯坎科克库奎拉莱兰朗劳勒雷里利莉丽列林琳隆卢鲁路伦罗洛马麦曼梅门米敏莫默姆穆纳奈南内尼妮娜诺欧帕佩彭皮普奇齐乔切丘萨塞桑瑟森沙莎尚舍什斯索苏塔泰坦汤特提图托瓦万威韦维温沃乌伍西希锡夏谢辛休雅亚扬耶伊因尤约泽扎詹兹佐娅"
        private const val ZH_COMMON = "达多南西万塔巴比法安马米林路沙特门因约休谢夏汤提图托普内利列隆默恩杜查布温雅扬朗福汉胡基吉科库乌伍"
        private val zhTrans = ZH_TRANS.toHashSet()
        private val zhNear = ZH_TRANS.filter { it !in ZH_COMMON }.toHashSet()

        private fun zhInsideName(text: String, a: Int, b: Int) =
            (a > 0 && text[a] in zhTrans && text[a - 1] in zhNear) || (b < text.length && text[b - 1] in zhTrans && text[b] in zhNear)

        // 韩语：和普通说法撞车的几个写法看前后文（세 대만=只打三下；홍콩 가다/보내다=爽上天；'…'이란=叫做…的）。与对照实现 _KO_NEG 一致
        private val KO_NUM = listOf("한", "두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉", "열", "몇", "스무", "백")
        private val KO_GO = listOf("가", "갔", "간", "갈", "보내", "보냈", "보낼", "가게", "가는")
        private const val QUOTES = "'’\"”」』"

        private fun koNeg(key: String, text: String, a: Int, b: Int): Boolean = when (key) {
            "대만" -> text.substring(0, a).trimEnd().let { p -> KO_NUM.any { p.endsWith(it) } }
            "홍콩" -> text.substring(b).trimStart().let { s -> KO_GO.any { s.startsWith(it) } }
            "이란" -> a > 0 && text[a - 1] in QUOTES
            else -> false
        }

        /** 泰/老挝：前面紧挨“ภาษา/ພາສາ”（语言）就是语言名，不换成国名（与对照实现 _LANG_NAME 一致） */
        private fun langNameBefore(text: String, a: Int): Boolean =
            text.substring(0, a).trimEnd().let { it.endsWith("ภาษา") || it.endsWith("ພາສາ") }

        private fun sentenceStart(text: String, i: Int): Boolean {
            var j = i - 1
            while (j >= 0 && text[j] in " \t\"'“‘(") j--
            return j < 0 || text[j] in ".!?。！？…\n"
        }

        /** 带 ^ 的写法（越南语里本身也是常用词）：每个音节要大写，单个词时不能在句首 */
        private fun capsOk(text: String, a: Int, b: Int): Boolean {
            val words = ArrayList<String>()
            val sb = StringBuilder()
            for (c in text.substring(a, b)) {
                if (c.isLetterOrDigit() && !c.isDigit()) sb.append(c) else if (sb.isNotEmpty()) { words += sb.toString(); sb.clear() }
            }
            if (sb.isNotEmpty()) words += sb.toString()
            if (!words.all { it[0].isUpperCase() }) return false
            return !(words.size == 1 && sentenceStart(text, a))
        }

        fun parse(json: String): ProperNamesAsia {
            val o = JSONObject(json)
            val arr = o.getJSONArray("entries")
            val entries = ArrayList<Map<String, Pair<String, Boolean>>>(arr.length())
            val raw = HashMap<String, MutableList<Form>>()
            for (i in 0 until arr.length()) {
                val e = arr.getJSONObject(i)
                val m = HashMap<String, Pair<String, Boolean>>()
                for (l in e.keys()) {
                    val v = e.getJSONArray(l)
                    val fs = v.getJSONArray(1)
                    m[l] = v.getString(0) to (fs.length() > 0)
                    for (k in 0 until fs.length()) {
                        var f = fs.getString(k)
                        val cap = f.startsWith("^")
                        f = f.trimStart('^')
                        val low = f.lowercase()
                        val key = if (l == "th" || l == "lo") low.filterNot { it.isWhitespace() } else low
                        if (key.isEmpty()) continue
                        raw.getOrPut(l) { ArrayList() } += Form(key, if (l == "zh") K_NONE else kind(f, l), cap, i)
                    }
                }
                entries += m
            }
            val kn = o.optJSONArray("known")
            val known = HashSet<Int>().apply { if (kn != null) for (i in 0 until kn.length()) add(kn.getInt(i)) }
            val p = ProperNamesAsia(o.getInt("version"), entries, known)
            for ((l, list) in raw) {
                // 长的在前，同样长按词表顺序（与对照实现的稳定排序一致）
                val sorted = list.withIndex().sortedWith(compareBy({ -it.value.key.length }, { it.index })).map { it.value }
                if (l == "zh") {
                    for (f in sorted) p.zhMap.putIfAbsent(f.key, f.entry)
                    p.zhMax = maxOf(p.zhMax, sorted.firstOrNull()?.key?.length ?: 1)
                } else {
                    val d = p.index.getOrPut(l) { HashMap() }
                    for (f in sorted) d.getOrPut(f.key.take(2)) { ArrayList() } += f
                }
            }
            return p
        }

        private val NOSPACE = setOf("zh", "ja", "th", "lo")

        /** 名气大的条目在占位符做法里：ph=也换占位符，skip=不换，direct=直接换译法（与 proper_names_asia.KNOWN_MODE 一致） */
        const val KNOWN_MODE = "skip"

        private fun phRegex(ph: String, tgt: String): Regex {
            val gap = if (tgt in NOSPACE) "[ \\t]*" else ""
            return Regex(gap + Regex.escape(ph) + "(?![0-9])" + gap)
        }

        private fun asciiAlnum(c: Char) = c.code < 128 && c.isLetterOrDigit()

        /** 韩语：名字换回去后，紧跟的助词按名字最后一个字有没有收音改（오코너을 → 오코너를）。与 proper_names_asia._ko_josa 一致 */
        private fun koJosa(out: String, end: Int, name: String): String {
            val last = name.lastOrNull() ?: return out
            if (last !in '\uac00'..'\ud7a3') return out
            val o = last.code - 0xAC00
            val has = o % 28 != 0
            val rieul = o % 28 == 8
            val rest = out.substring(end)
            if (rest.startsWith("으로") || (rest.startsWith("로") && !rest.startsWith("로서"))) {
                val want = if (!has || rieul) "로" else "으로"
                val cur = if (rest.startsWith("으로")) "으로" else "로"
                return out.substring(0, end) + want + rest.substring(cur.length)
            }
            for ((a, b) in listOf("을" to "를", "은" to "는", "과" to "와", "이" to "가")) {
                for (cur in listOf(a, b)) {
                    if (rest.startsWith(cur)) {
                        val nxt = rest.getOrNull(cur.length)
                        if (a == "이" && nxt != null && isHangul(nxt)) return out   // 이다/이에요 这类不动
                        return out.substring(0, end) + (if (has) a else b) + rest.substring(cur.length)
                    }
                }
            }
            return out
        }

        /** 占位符换回标准译法；有占位符丢了返回 null（调用方改用直接换译法再翻）。与 proper_names_asia.fix_output 一致 */
        fun fixOutput(text: String, ins: List<Pair<String, String>>, tgt: String): String? {
            var out = text
            for ((ph, _) in ins) if (!Regex(Regex.escape(ph) + "(?![0-9])").containsMatchIn(out)) return null
            for ((ph, t) in ins) {
                val rx = phRegex(ph, tgt)
                while (true) {
                    val m = rx.find(out) ?: break
                    val a = m.range.first
                    val b = m.range.last + 1
                    val end: Int
                    if (tgt in NOSPACE) {
                        val lsp = if (a > 0 && asciiAlnum(out[a - 1])) " " else ""
                        val rsp = if (b < out.length && asciiAlnum(out[b])) " " else ""
                        out = out.substring(0, a) + lsp + t + rsp + out.substring(b)
                        end = a + lsp.length + t.length
                    } else {
                        out = out.substring(0, a) + t + out.substring(b)
                        end = a + t.length
                    }
                    if (tgt == "ko") out = koJosa(out, end, t)
                }
            }
            return out
        }

        private val PARTIAL_TAIL = Regex("\\s*(?<![A-Za-z0-9])Z[0-9]*$")

        /** 流式出字：已出现的占位符先换回去，末尾半截的（Z、Z1 还没出完）先不显示。与 proper_names_asia.fix_partial 一致 */
        fun fixPartial(part: String, ins: List<Pair<String, String>>): String {
            var p = part
            for ((ph, t) in ins) p = p.replace(Regex(Regex.escape(ph) + "(?![0-9])"), Regex.escapeReplacement(t))
            return p.replace(PARTIAL_TAIL, "")
        }

        @Volatile private var shared: ProperNamesAsia? = null
        val current: ProperNamesAsia? get() = shared
        internal fun install(p: ProperNamesAsia?) { shared = p }

        /** 启动时（后台线程）加载；失败就不换（快模型照旧翻原文） */
        fun load(context: Context) {
            shared = runCatching { parse(context.assets.open("lexicon/proper_names_asia.json").bufferedReader().use { it.readText() }) }
                .onFailure { android.util.Log.w("ProperNamesAsia", "专名词表加载失败", it) }.getOrNull()
        }

        /** 快模型（VoxNexus）翻之前：专名换成占位符；词表没加载或别的方向原样返回、换进去的为空 */
        fun mixPhFor(text: String, from: Lang, to: Lang, start: Int = 0): Pair<String, List<Pair<String, String>>> =
            current?.let { runCatching { it.mixPh(text, from.code, to.code, start) }.getOrNull() } ?: (text to emptyList())

        /** 快模型（VoxNexus/MiLMMT）翻之前：中↔越泰老日韩的专名换成标准译法；词表没加载或别的方向原样返回 */
        fun mixFor(text: String, from: Lang, to: Lang): String =
            current?.let { runCatching { it.mix(text, from.code, to.code).first }.getOrNull() } ?: text
    }
}
