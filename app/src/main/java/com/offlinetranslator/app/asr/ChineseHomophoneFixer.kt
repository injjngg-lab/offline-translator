package com.offlinetranslator.app.asr

import android.content.Context
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.TermGlossary
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.math.ln

/**
 * 中文识别同音纠错：SenseVoice 常把成人词听成同音的普通字（肛交→刚交、淋病→令病）。
 * 与评估线程的参考实现 zh_fix/zh_correct.py 一致（单元测试逐句比对）：
 * jieba 精确模式（不用 HMM）分词，只看由连续 1–3 个完整词拼成的 2–4 个汉字片段，从长到短试；
 * 片段本身是词表说法、是常用词（jieba 词频 ≥ [MIN_FREQ]）或含虚词时跳过；
 * 否则逐字查默认读音（不分声调，in/ing、en/eng 视为同音），拼音串等于词表某个中文说法时替换成它。
 */
class ChineseHomophoneFixer(
    private val dict: JiebaLite,
    private val pinyin: Map<Char, String>,
    zhForms: List<String>,
) {
    private val index = HashMap<List<String>, MutableList<String>>()
    private val forms = HashSet<String>()

    init {
        for (f in zhForms) {
            if (f.length in 2..4 && isCjk(f)) {
                index.getOrPut(syl(f)) { ArrayList() } += f
                forms += f
            }
        }
    }

    private fun charPy(c: Char): String = pinyin[c] ?: c.toString()
    private fun syl(s: String): List<String> = s.map { charPy(it) }

    /**
     * 同一份 jieba 词典、换成带声调的读音表和另一组目标词的纠错器：新词表（[com.offlinetranslator.app.mt.NewWords]）用，
     * 读音要连声调都一样才改（团拨→团播；不带声调时 搞得→高德、脸埋→连麦 这类误改很多）。读音表没加载返回 null。
     * 与 tests/bench/zh_correct.py 的 build_index(…, syl_tone) + correct(…, sylf=syl_tone) 一致。
     */
    fun toneVariant(forms: List<String>): ChineseHomophoneFixer? = tonePinyin?.let { ChineseHomophoneFixer(dict, it, forms) }

    /** 每个字的拼音（不带声调；查不到的字原样）：本次对话专名表认同音写法用（J6，[com.offlinetranslator.app.core.SessionNames]） */
    fun syllables(s: String): List<String> = syl(s)

    private class Fix(val start: Int, val count: Int, val from: String, val to: String)

    /**
     * 返回纠正后的文字和改动列表（与 zh_correct.py 的 correct 一致）。
     *
     * [cold] = 这句话本身没有任何明确的成人说法、对话也不在成人语境里（[com.offlinetranslator.app.mt.AdultContext.peek] 为假）。
     * 这时把普通话改成成人词风险很大（整链路测试里出过“你取票了吗→你去嫖了吗”“给大家介绍一个新伙伴→性伙伴”），
     * 只在证据足够时才改：一句里有两处不同的同音成人词，或者改成的词有 3 个字以上、且原文那几个字各自成词
     * （小木狗→小母狗；“新伙伴”里“伙伴”是词，不改）。
     *
     * [tone] = 只因对话在成人语境 / 亲密模式开着才不按 cold 规则、这句本身没有明确成人说法：一句只有一处同音成人词、
     * 又是两个字整个换掉的，声调也要一样才改（[toneOk]）。这句本身就露骨时照旧。
     */
    fun correct(text: String, cold: Boolean = false, tone: Boolean = false): Pair<String, List<Pair<String, String>>> {
        val toks = dict.cut(text)
        val ys = syl(text)
        val starts = IntArray(toks.size)
        var pos = 0
        toks.forEachIndexed { i, t -> starts[i] = pos; pos += t.length }
        val plan = ArrayList<Fix>()
        var k = 0
        while (k < toks.size) {
            var done = false
            for (m in intArrayOf(3, 2, 1)) {
                if (k + m > toks.size) continue
                val w = toks.subList(k, k + m).joinToString("")
                if (w.length !in 2..4 || !isCjk(w) || w in forms || w in PROTECT || dict.freq(w) >= MIN_FREQ || w.any { it in FUNC }) continue
                if (PROTECT_NEXT[w]?.contains(text.getOrNull(starts[k] + w.length) ?: ' ') == true) continue
                val key = ys.subList(starts[k], starts[k] + w.length)
                val cand = index[key] ?: continue
                plan += Fix(k, m, w, cand[0])
                k += m
                done = true
                break
            }
            if (!done) k++
        }
        val single = plan.map { it.to }.toSet().size < 2
        val kept: List<Fix> = if (cold && single) {
            plan.filter { f -> f.to.length >= 3 && toks.subList(f.start, f.start + f.count).all { it.length == 1 } }
        } else if (tone && single) plan.filter { toneOk(it.from, it.to) } else plan
        val by = kept.associateBy { it.start }
        val out = StringBuilder()
        val fixes = ArrayList<Pair<String, String>>()
        k = 0
        while (k < toks.size) {
            val f = by[k]
            if (f != null) {
                out.append(f.to)
                fixes += f.from to f.to
                k += f.count
            } else {
                out.append(toks[k])
                k++
            }
        }
        return out.toString() to fixes
    }

    /**
     * 成人语境（或亲密模式）下、这句本身没有明确成人说法、一句只有一处同音成人词时的把关（与 zh_correct.py 的 tone_ok 一致，D-001O 12-24）：
     * 两个字整个换掉（两字都不同）时声调也要一样才改。识别乱写出来的两字（事有→湿疣、见施→捡尸、禁令→淋病）声调几乎都对不上，
     * 真听错的（钢胶→肛交、淡淡→蛋蛋）声调一样；单字改（鼻→逼）和留了一个字的不受影响。声调表没加载时不拦。
     */
    private fun toneOk(w: String, to: String): Boolean {
        if (w.length != 2 || to.length != 2 || w.indices.any { w[it] == to[it] }) return true
        val tp = tonePinyin ?: return true
        fun tone(c: Char) = (tp[c] ?: c.toString()).takeLast(1)
        return w.indices.all { tone(w[it]) == tone(to[it]) }
    }

    /**
     * 成人语境下的补充纠错，接在 [correct] 之后用（与 zh_correct.py 的 correct_ctx 一致）：
     * 读音只是相近、或者被听成了常用词（玩低了→玩滴蜡、那射→内射、口角→口交），平时不能改，
     * 但对话已经在说这些事时几乎只可能是右边的意思。
     */
    fun correctAdult(text: String): String {
        var t = text
        for ((re, to) in CTX_RE) {
            if (to == "自慰" && SELF_DEFENCE.containsMatchIn(t)) continue
            t = re.replace(t, to)
        }
        return t
    }

    companion object {
        /** 必须与 tests/bench/zh_correct.py 的 CTX_FIXES 逐条一致 */
        val CTX_FIXES: List<Pair<String, String>> = listOf(
            "玩[低滴]了" to "玩滴蜡",
            "那射(?![击手箭门线程])" to "内射",
            "内设(?![置计有立备机])" to "内射",
            "屁抬" to "屁股抬",
            "鼻(?=扒开|掰开)" to "逼",
            "(?<=[巴屌棒被想要狂猛狠劲力欠挨])草(?=[，。？！?!]|$)" to "操",
            "(?<![小青野花水稻干药起除割甘烟芳牧杂绿枯棵根颗株片种吃拔])草(?=[我你他她死哭翻烂爽]|的[你我]?[爽舒]|得[你我]?[爽舒])" to "操",
            "(?<=[要快到我你])高超|高超(?=了)" to "高潮",
            "(?<!发生)(?<!起了)(?<!发生了)口角(?!炎)" to "口交",
            "(?<=[己在想欢常你我着边])自卫|自卫(?=给|一下|的时候|过|吗|了|[，。？！?!]|$)" to "自慰",
            // 真机第三张截图
            "喜不信" to "喜不喜欢",
            "喜不想" to "想不想",
            "喜不喜(?!欢)" to "喜不喜欢",
            "(?<=[的个只条])小不够|小不够(?=[，。？！?!]|$)" to "小母狗",
            "会常开(?![心车门灯机着会放])" to "嘴张开",
            "(?<![手腿脚头舌往向里外出])[伸申]一点" to "深一点",
            "再[伸申身]点" to "再深点",
            "[稀西]蛋蛋" to "吸蛋蛋",
            // 用户 12-22 真机截图：淫水 识别成 烟水（后面跟着流/出来才改）
            "烟水(?=都?(?:流|出来|好多|这么多|真多))" to "淫水",
        )
        private val CTX_RE = CTX_FIXES.map { Regex(it.first) to it.second }

        /**
         * 平时也做的纠错，只认上下文非常明确的几处（真机 12-14）。必须与 zh_correct.py 的 COMMON_FIXES 逐条一致。
         * 第一条（清一下→亲一下）另外要求这段话别处说到了亲/吻。
         */
        val COMMON_FIXES: List<Pair<String, String>> = listOf(
            "(?<=[先再就来想])清一下(?=[，。？！?!吧嘛呗呀啊]|$)" to "亲一下",
            "(?<=[收付交补罚赔])([一二两三四五六七八九])时(?=[，。？！?!块元]|$)" to "$1十",
            // 我想草你 → 我想操你（开场第一句、还不在成人语境时，同音纠错按 cold 规则不改两个字的词，这一句单独认）
            "(?<=[想要])草(?=你)" to "操",
        )
        private val COMMON_RE = COMMON_FIXES.map { Regex(it.first) to it.second }
        private val KISS = Regex("亲[你我他她一个嘴吻亲]|[想要]亲|吻")

        /** 平时也做的少量纠错，接在 [correct] 之后用（与 zh_correct.py 的 correct_common 一致） */
        fun correctCommon(text: String): String {
            var t = text
            COMMON_RE.forEachIndexed { i, (re, to) ->
                if (i == 0 && !KISS.containsMatchIn(t)) return@forEachIndexed
                t = re.replace(t, to)
            }
            return t
        }

        /**
         * 很常见的普通说法，只是词典里没有、读音又碰巧和成人词一样：任何时候都不改。
         * 来自整链路测试集 2400 多句普通中文里被误改的句子（12-15）。必须与 zh_correct.py 的 PROTECT 一致。
         */
        val PROTECT: Set<String> = setOf("取票", "他要", "她要", "它要", "人要", "一进", "新伙伴", "时候要", "好物", "千玺", "叫叫", "幺六",
            // D-001O（12-24 热词误听复查）：我操 本身就是对的写法（把我操爽了→把卧槽爽了）；新玩具→性玩具 只差 in/ing
            "我操", "新玩具",
            // D-009W（12-25“词表不能影响这个要求”）：4.2 万句普通中文按亲密模式过一遍被改坏的（快跑→快炮、件事→捡尸、蜜雪冰城→蜜穴冰城、安全起见→安全期见）
            "进虫", "安全起", "掉你", "快跑", "操腻", "吊人", "跑友", "车真", "二比", "搭飞机", "跳弹", "蜜雪", "见人", "拉兹", "手或", "基劳", "口鼻", "哎哎", "多太", "件事", "请扶", "报进", "赢我", "还洗", "越湿", "越近", "雨停", "神后", "事深", "营时", "还希", "要留", "因我", "门已")
        /** 后面跟着这些字就是普通说法，不改（别听他的 ≠ 别停他的）；与 zh_correct.py 的 PROTECT_NEXT 一致 */
        val PROTECT_NEXT: Map<String, String> = mapOf("别听" to "他她它你我那这人谁")
        /** 真的在说自卫（律师声称自卫、用暴力自卫）：不改成自慰；与 zh_correct.py 的 SELF_DEFENCE 一致 */
        private val SELF_DEFENCE = Regex("正当|律师|暴力|声称|法庭|法律|警|枪|刀|攻击|防身|歹徒|坏人")

        const val MIN_FREQ = 3
        private const val FUNC = "是由的了其为在和与及而被把将对从向也都就才又这那之所以于着过吗呢吧啊"
        private fun isCjk(s: String) = s.isNotEmpty() && s.all { it in '一'..'鿿' }

        @Volatile private var shared: ChineseHomophoneFixer? = null
        /** 最近一次加载失败的原因（诊断用） */
        @Volatile var loadError: Throwable? = null
            private set
        val current: ChineseHomophoneFixer? get() = shared
        /** 每个字带声调的默认读音（ma1…，轻声 5），zh_fix/char_pinyin_tone.tsv（tests/bench/new_words/gen_tone_table.py 生成） */
        @Volatile var tonePinyin: Map<Char, String>? = null

        /** 在后台线程调用（读约 1.7MB 压缩词典）；需要术语表先加载 */
        fun load(context: Context) {
            if (shared != null) return
            val glossary = TermGlossary.current ?: run { loadError = IllegalStateException("术语表未加载", TermGlossary.loadError); return }
            shared = runCatching {
                create(
                    context.assets.open("zh_fix/jieba_words.gz.dat"),
                    context.assets.open("zh_fix/char_pinyin.tsv"),
                    glossary.hotwords(Lang.ZH),
                )
            }.also {
                tonePinyin = runCatching { readPinyin(context.assets.open("zh_fix/char_pinyin_tone.tsv")) }.getOrNull()
            }.onFailure { loadError = it; android.util.Log.w("ZhFix", "同音纠错加载失败", it) }.getOrNull()
        }

        fun create(dictGz: InputStream, pinyinTsv: InputStream, zhForms: List<String>): ChineseHomophoneFixer {
            val dict = GZIPInputStream(dictGz).use { JiebaLite.read(it) }
            com.offlinetranslator.app.mt.ZhWords.dict = dict   // D-009W：各词表查中文词边界共用这份词典
            return ChineseHomophoneFixer(dict, readPinyin(pinyinTsv), zhForms)
        }

        /** “字\t拼音”一行一个 */
        fun readPinyin(tsv: InputStream): Map<Char, String> {
            val py = HashMap<Char, String>(24_000)
            tsv.bufferedReader().useLines { lines ->
                for (l in lines) {
                    val tab = l.indexOf('\t')
                    if (tab == 1) py[l[0]] = l.substring(2).trim()
                }
            }
            return py
        }
    }
}

/**
 * jieba 精确模式（HMM=False）的最小实现，结果与 jieba.lcut(text, HMM=False) 一致：
 * 词典按 UTF-16 排序存成一整块字符数组，二分查找，不建哈希表（约 5MB 内存）。
 */
class JiebaLite private constructor(
    private val chars: CharArray,
    private val offs: IntArray,   // 第 i 个词是 chars[offs[i], offs[i+1])
    private val freqs: IntArray,
    total: Long,
) {
    private val n = freqs.size
    private val logTotal = ln(total.toDouble())

    /** 词 s[a,b) 在词典里的频次；不在词典返回 0 */
    fun freq(s: String, a: Int = 0, b: Int = s.length): Int {
        val i = lowerBound(s, a, b)
        return if (i < n && cmp(i, s, a, b) == 0) freqs[i] else 0
    }

    /** s[a,b) 是词典里某个词（或某个词的前缀）——对应 jieba 前缀词典 FREQ 的“in” */
    private fun inPrefixDict(s: String, a: Int, b: Int): Boolean {
        val i = lowerBound(s, a, b)
        if (i >= n) return false
        val len = b - a
        if (offs[i + 1] - offs[i] < len) return false
        for (k in 0 until len) if (chars[offs[i] + k] != s[a + k]) return false
        return true
    }

    private fun cmp(i: Int, s: String, a: Int, b: Int): Int {
        val st = offs[i]
        val l1 = offs[i + 1] - st
        val l2 = b - a
        val m = minOf(l1, l2)
        for (k in 0 until m) {
            val d = chars[st + k] - s[a + k]
            if (d != 0) return d
        }
        return l1 - l2
    }

    private fun lowerBound(s: String, a: Int, b: Int): Int {
        var lo = 0
        var hi = n
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cmp(mid, s, a, b) < 0) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** 只含汉字的一段切成词（给 [com.offlinetranslator.app.mt.ZhWords] 查词边界用） */
    internal fun cutHan(s: String): List<String> = ArrayList<String>().also { cutDag(s, it) }

    fun cut(text: String): List<String> {
        val out = ArrayList<String>()
        var last = 0
        for (m in RE_HAN.findAll(text)) {
            nonHan(text, last, m.range.first, out)
            cutDag(m.value, out)
            last = m.range.last + 1
        }
        nonHan(text, last, text.length, out)
        return out
    }

    /** jieba 对非汉字块：按 (\r\n|\s) 切开，其余字符逐个输出 */
    private fun nonHan(text: String, a: Int, b: Int, out: MutableList<String>) {
        var i = a
        while (i < b) {
            if (text[i] == '\r' && i + 1 < b && text[i + 1] == '\n') { out += "\r\n"; i += 2 }
            else { out += text[i].toString(); i++ }
        }
    }

    private fun cutDag(s: String, out: MutableList<String>) {
        val len = s.length
        val dag = Array(len) { k ->
            val list = ArrayList<Int>(4)
            var i = k
            while (i < len && inPrefixDict(s, k, i + 1)) {
                if (freq(s, k, i + 1) > 0) list += i
                i++
            }
            if (list.isEmpty()) list += k
            list
        }
        val prob = DoubleArray(len + 1)
        val next = IntArray(len + 1)
        for (idx in len - 1 downTo 0) {
            var best = Double.NEGATIVE_INFINITY
            var bestX = idx
            for (x in dag[idx]) {
                val f = freq(s, idx, x + 1).let { if (it == 0) 1 else it }
                val p = ln(f.toDouble()) - logTotal + prob[x + 1]
                // Python max((p, x))：概率相同取 x 较大的
                if (p > best || (p == best && x > bestX)) { best = p; bestX = x }
            }
            prob[idx] = best
            next[idx] = bestX
        }
        var x = 0
        val buf = StringBuilder()
        while (x < len) {
            val y = next[x] + 1
            val w = s.substring(x, y)
            if (w.length == 1 && isEngChar(w[0])) {
                buf.append(w)
            } else {
                if (buf.isNotEmpty()) { out += buf.toString(); buf.setLength(0) }
                out += w
            }
            x = y
        }
        if (buf.isNotEmpty()) out += buf.toString()
    }

    companion object {
        private val RE_HAN = Regex("[一-鿕a-zA-Z0-9+#&._%\\-]+")
        private fun isEngChar(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'

        /** 读 build_zh_fix_assets.py 生成的已排序词典 */
        fun read(input: InputStream): JiebaLite {
            val sb = StringBuilder(1_400_000)
            val offs = ArrayList<Int>(350_000)
            val freqs = ArrayList<Int>(350_000)
            var total = 0L
            input.bufferedReader().useLines { lines ->
                for (l in lines) {
                    val tab = l.indexOf('\t')
                    if (tab <= 0) continue
                    if (l.startsWith("#total\t")) { total = l.substring(tab + 1).trim().toLong(); continue }
                    offs += sb.length
                    sb.append(l, 0, tab)
                    freqs += l.substring(tab + 1).trim().toInt()
                }
            }
            offs += sb.length
            val chars = CharArray(sb.length).also { sb.getChars(0, sb.length, it, 0) }
            return JiebaLite(chars, offs.toIntArray(), freqs.toIntArray(), total)
        }
    }
}
