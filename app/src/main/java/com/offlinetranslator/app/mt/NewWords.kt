package com.offlinetranslator.app.mt

import android.content.Context
import com.offlinetranslator.app.asr.ChineseHomophoneFixer
import com.offlinetranslator.app.core.Lang
import org.json.JSONObject
import java.io.File

/**
 * 新词表（R70，D-001W）：日常常说的新词、热词、流行说法、平台品牌名（团播、yyds、rizz、chốt đơn、推し活、갓생……）。
 * 离线翻译模型和识别模型不认识这些词（团播被翻成 Tuanbo），所以：
 * 1. [lookup]：原文里有新词时，按混元术语干预格式把“X 翻译成 Y”加进提示词（[SceneTerms.merge] 末尾补上，最多 [LIMIT] 条）；
 * 2. [plain]：不认术语表的模型（VoxNexus 快模型、老挝语 MiLMMT）先把新词换成同语言的普通说法（团播→多人一起直播）再翻；
 * 3. [fixAsr]：识别结果里听错的新词改回来（写好的错写 + 中文按读音连声调都一样的同音字，团拨→团播）。
 * 成人向词条（擦边、sneaky link、パパ活……，用户 12-22“热词搞个成人内容，场合，话题，只有打开亲密模式才用”）只在亲密模式开着、
 * 且不是拍照/文件/选中文字翻译时（[AdultContext.forced]）查、改写、纠错；关着时当它不存在。
 *
 * 词表 assets/lexicon/new_words.json（tests/bench/new_words/build.py 生成）；有网时 [NewWordsUpdater] 下载更新的版本存进
 * files/lexicon/new_words.json，启动时用两者里版本高的。对照实现 tests/bench/new_words.py，匹配结果必须与
 * app/src/test/resources/new_words_expected.json 逐句一致（NewWordsTest）。匹配规则见对照实现的说明。
 */
class NewWords private constructor(val version: Int, private val entries: List<Entry>) {
    class Entry(
        val id: String, val src: String, val forms: List<String>, val tr: Map<String, String>, val plain: String,
        val asr: List<String>, val context: Regex?, val exclude: Regex?, val nofix: Boolean,
        /** 成人向（用户 12-22“只有打开亲密模式才用”）：只在亲密模式开着时算 */
        val adult: Boolean = false,
        /** D-004W 英语专名读音纠错：读法（几种拼法）、场景词（同句或前文出现才纠，错写 asr 也要它）、只认缩写、读音距离上限 [罕见词, 不认识的词] */
        val sound: List<String> = emptyList(), val scene: Regex? = null, val acr: Boolean = false,
        val soundMax: Pair<Double, Double> = 0.22 to 0.26,
        /** 错写本身是正经词（jovian→douyin）：错写也要 [scene] 场景词才换 */
        val asrScene: Boolean = false,
        /** D-008W：译成这些语言时交给快模型用占位符（名词类，实测比直接换译法好），见 [mixPh] */
        val ph: Set<String> = emptySet(),
        /** D-008W：快模型常把这个词翻错成的说法（主播→主持人），见 [fixCopied] */
        val mis: Map<String, List<String>> = emptyMap(),
        /** D-010W：译成这些语言时，不用占位符的话先换成中文普通说法 [plain] 再交快模型（混写目标语言译法会被连起来译乱），见 [mixPh] */
        val pl: Set<String> = emptySet(),
        /** 12-27：“修饰词+中心名词”的词条后面还跟着名词时（[phNext] 匹配后文），占位符只盖修饰词 [phMod]、留下中心词，见 [mixPh] */
        val phMod: Regex? = null, val phNext: Regex? = null,
    ) {
        /** 换一组写法（去重、停用时用），其他照旧 */
        fun withForms(fs: List<String>) = Entry(id, src, fs, tr, plain, asr, context, exclude, nofix, adult, sound, scene, acr, soundMax, asrScene, ph, mis, pl, phMod, phNext)
    }

    /** [key]：先用普通子串查一下（泰/老挝去掉空白后查），没有就不跑正则——词表 5000 多条时每句查词从几十毫秒降到 1 毫秒以内（R29） */
    private class Form(val len: Int, val entry: Entry, form: String, val key: String) {
        /** 用到才编：两万多个写法绝大多数被 [key] 先筛掉，永远不用编，启动和改“我的词表”时不再白编一遍 */
        val re: Regex by lazy(LazyThreadSafetyMode.PUBLICATION) { formRegex(form, entry.src) }
    }

    private val byLang: Map<String, List<Form>> = HashMap<String, MutableList<Form>>().also { m ->
        for (e in entries) for (f in e.forms) m.getOrPut(e.src) { ArrayList() } += Form(f.codePointCount(0, f.length), e, f, if (e.src in GAPPY) f.filterNot { it.isWhitespace() } else f)
    }.mapValues { (_, v) -> v.sortedByDescending { it.len } }   // 长说法先占位（稳定排序）

    /** (词条, 错写正则, 先筛用的普通子串)：句子里连这个子串都没有就不跑正则（R29，与 new_words._asr_rules 一致） */
    private val asrRules: Map<String, List<Triple<Entry, Lazy<Regex>, String>>> =
        entries.groupBy { it.src }.mapValues { (lang, es) ->
            es.flatMap { e -> e.asr.map { v -> val l = v.lowercase(); Triple(e, lazy(LazyThreadSafetyMode.PUBLICATION) { formRegex(l, lang) }, if (lang in GAPPY) l.filterNot { it.isWhitespace() } else l) } }
        }

    val size get() = entries.size
    @Volatile internal var enKeepCache: Set<String>? = null

    /** D-004W：英语读音纠错目标（带 sound 的英语词条）和不再按读音改的写法（各词条写法、错写，小写）；与 new_words.NewWords.sound / sound_skip 一致 */
    private val soundTargets: List<Pair<Entry, EnSound.Target>> = entries.filter { it.src == "en" && it.sound.isNotEmpty() }
        .map { e -> e to EnSound.Target(e.forms[0], e.sound, e.scene ?: ci(""), e.acr, e.soundMax.first, e.soundMax.second, e.forms + e.asr) }
    private val soundSkip: Set<String> = entries.filter { it.src == "en" }.flatMapTo(HashSet()) { e -> (e.forms + e.asr).map { it.lowercase() } }

    data class Hit(val start: Int, val end: Int, val entry: Entry)

    /**
     * 这句里的新词（按出现位置）；[intimate] 为假时成人向词条不算。
     * [prev] = 这段对话刚说过的话（[Scene]）：带 context 的词条（PK、tips、host 这类本来有普通意思的词），
     * 场景词在前几句里出现过也算（12-28 真机 b70b46e：前面一直在说直播，这句只有“the Big Tippers”就译成了“大预测者”）；
     * exclude 仍只看这一句。单句测试时 [Scene] 是空的，和以前一样。
     */
    fun hits(text: String, lang: Lang, intimate: Boolean = false, prev: String = Scene.prev(lang, text)): List<Hit> {
        val forms = byLang[lang.code] ?: return emptyList()
        val low = text.lowercase()
        if (low.length != text.length) return emptyList()
        val taken = ArrayList<Hit>()
        val used = HashSet<String>()
        val squeezed = if (lang.code in GAPPY) low.filterNot { it.isWhitespace() } else low
        for (f in forms) {
            val e = f.entry
            if (e.id in used || e.adult && !intimate) continue
            if (!squeezed.contains(f.key)) continue
            if (e.context != null && !e.context.containsMatchIn(text) && !(prev.isNotEmpty() && e.context.containsMatchIn(prev))) continue
            if (e.exclude != null && e.exclude.containsMatchIn(text)) continue
            for (m in f.re.findAll(low)) {
                val a = m.range.first
                val b = m.range.last + 1
                if (taken.any { a < it.end && it.start < b }) continue
                // D-009W：只是常见长词里的一截、两个词中间凑出来的不算
                if (if (lang == Lang.ZH) ZhWords.accident(low, a, b) else LongWords.inside(low, a, b, lang.code)) continue
                taken += Hit(a, b, e)
                used += e.id
                break
            }
        }
        return taken.sortedBy { it.start }
    }

    /**
     * 用户 12-23 真机截图：英语说“团播”被认成 Tuanvo，译文成了“Tuanvo（图安沃）房间”。
     * 原文里命中的新词说法如果被原样抄进了译文（且和译文语言的文字不同：拉丁字母抄进中日韩泰老译文、或非拉丁抄进英越译文），
     * 换成词条的译法，顺手去掉紧跟着的括注音译。只是字符串替换，微秒级，标准档照样快。与 new_words.fix_copied 一致。
     */
    private val APPO = "\\s*(?:或者|或|、|，|,|即|也就是说|也就是|または|つまり|또는|즉|หรือ|คือ|hoặc|tức là|or)\\s*"   // 同类排查：日韩泰越英译文的“或/即”也算

    fun fixCopied(out: String, src: String, from: Lang, to: Lang, intimate: Boolean = false): String {
        var res = out
        for (h in hits(src, from, intimate)) {
            val t = h.entry.tr[to.code] ?: continue
            if (t !in res) h.entry.mis[to.code]?.forEach { res = res.replace(it, t) }   // D-008W：换进去的“主播”又被写成“主持人”这类固定的错
            val surf = src.substring(h.start, h.end).trim()
            if (surf.isEmpty() || surf.equals(t, ignoreCase = true)) continue
            val latin = surf.all { it.code < 0x250 }
            if (latin == (to.code in LATIN_TARGETS)) continue
            res = swapCopied(res, surf, t)
            if (t in res) continue
            // 长词条盖住了短词条（tuanbo room 盖住 tuanbo），译文只抄了短的那截：按短词条换
            for (p in pieces(surf)) {
                if (!res.contains(p, ignoreCase = true)) continue
                val pt = hits(p, from, intimate).firstOrNull { it.start == 0 && it.end == p.length }?.entry?.tr?.get(to.code) ?: continue
                if (pt.contains(p, ignoreCase = true)) continue   // 译法本来就带原词（NFT数字藏品）的不算抄错
                res = swapCopied(res, p, pt)
                break
            }
        }
        return dedupApposition(res, hits(src, from, intimate).mapNotNull { it.entry.tr[to.code] })
    }

    /**
     * 同位语里两个新词译成一样或一个包含另一个（a tuanbo Room, a group live stream → 团播直播间或团播）：留长的那个。
     * 只在原文里同时命中这两个新词时才看（12-27 中英真机包）。与 new_words._dedup_apposition 一致。
     */
    private fun dedupApposition(out: String, ts: List<String>): String {
        var res = out
        for ((i, a) in ts.withIndex()) for ((j, b) in ts.withIndex()) {
            if (i == j || b !in a) continue
            res = Regex(Regex.escape(a) + APPO + Regex.escape(b)).replace(res) { a }
            if (a != b) res = Regex(Regex.escape(b) + APPO + Regex.escape(a)).replace(res) { a }
        }
        return res
    }

    private fun swapCopied(out: String, surf: String, t: String): String =
        Regex(Regex.escape(surf) + "\\s*(?:[（(][^）)]{0,24}[）)])?", RegexOption.IGNORE_CASE).replace(out) { t }

    /** 长说法里连续的几截（不含整条），长的在前；有空格按词切；没有空格的按字切、至少两个字，拉丁字母的整词不切（与 new_words._pieces 一致） */
    private fun pieces(surf: String): List<String> {
        if (' ' !in surf && surf.all { it.code < 0x250 }) return emptyList()
        val sep = if (' ' in surf) " " else ""
        val ws = if (sep.isEmpty()) surf.map { it.toString() } else surf.split(" ")
        val low = if (sep.isEmpty()) 2 else 1
        return (ws.size - 1 downTo low).flatMap { n -> (0..ws.size - n).map { ws.subList(it, it + n).joinToString(sep) } }
    }

    /** (原文说法, 译法)，最多 [LIMIT] 条 */
    fun lookup(text: String, from: Lang, to: Lang, intimate: Boolean = false): List<Pair<String, String>> =
        hits(text, from, intimate).mapNotNull { h -> h.entry.tr[to.code]?.let { text.substring(h.start, h.end).lowercase() to it } }.take(LIMIT)

    /** 新词换成同语言的普通说法（给不认术语表的模型用）；没有新词原样返回 */
    fun plain(text: String, lang: Lang, intimate: Boolean = false): String {
        val hs = hits(text, lang, intimate)
        if (hs.isEmpty()) return text
        val sb = StringBuilder()
        var last = 0
        for (h in hs) {
            sb.append(text, last, h.start).append(h.entry.plain.ifEmpty { text.substring(h.start, h.end) })
            last = h.end
        }
        return sb.append(text, last, text.length).toString()
    }

    /** 把新词直接换成目标语言的译法（代码混写）：不认术语表的快模型多半原样抄过去（与 new_words.mix 一致） */
    fun mix(text: String, from: Lang, to: Lang, intimate: Boolean = false): String {
        val hs = hits(text, from, intimate)
        if (hs.isEmpty()) return text
        val sb = StringBuilder()
        var last = 0
        for (h in hs) {
            sb.append(text, last, h.start).append(h.entry.tr[to.code] ?: text.substring(h.start, h.end))
            last = h.end
        }
        return sb.append(text, last, text.length).toString()
    }

    /**
     * D-008W（真机 b62bc61：团播→群组直播、打赏榜→奖励榜）：快模型会把换进去的译法再改写一遍，占位符它才原样抄。
     * 词条 [Entry.ph] 标了这个目标语言的换成 Z1、Z2…，译完用 [ProperNamesAsia.fixOutput] 换回；[Entry.pl] 标了的换成中文普通说法（D-010W：
     * 吃瓜→看热闹，混写“别光野次馬了”小模型会连起来译乱，按 API 盲评逐词条定）；其余照 [mix] 直接换译法。
     * 返回 (换后的文字, [(占位符, 译法)])；原文本来就有 Z+数字的不用占位符。与 new_words.mix_ph 一致。
     */
    fun mixPh(text: String, from: Lang, to: Lang, intimate: Boolean = false): Pair<String, List<Pair<String, String>>> {
        val hs = hits(text, from, intimate)
        if (hs.isEmpty()) return text to emptyList()
        if (PH.containsMatchIn(text)) return mixPl(text, from, to, intimate) to emptyList()
        val sb = StringBuilder()
        val ins = ArrayList<Pair<String, String>>()
        var last = 0
        var prevPh = false
        fun latin(i: Int) = text.getOrNull(i)?.let { it.code < 128 && it.isLetterOrDigit() } ?: false
        for (h in hs) {
            if (h.start < last) continue   // 被前一个词条带上的中心名词（见下）
            val t = h.entry.tr[to.code]
            sb.append(text, last, h.start)
            // N1（12-27）：紧挨着上一个占位符的不再用占位符、直接写译法：“these Z1 Z2 go live”小模型没有中心词会自己补一个
            // （团播直播间→“8000 台 Z1 设备”），写成“Z1 直播间”就对了。与 new_words.py mix_ph 一致
            val adj = prevPh && text.substring(last, h.start).isBlank()
            prevPh = t != null && to.code in h.entry.ph && !adj
            var end = h.end
            if (t != null && prevPh) {
                val ph = "Z${ins.size + 1}"
                if (latin(h.start - 1)) sb.append(' ')   // 别和前后的拉丁字母、数字连成一个词
                sb.append(ph)
                // 12-27 真机：“修饰词+中心名词”后面还跟着名词（group live stream rooms），占位符只盖修饰词、留下中心词（小模型把 Z1 rooms 猜成客房/设备）
                val mod = h.entry.phMod
                val nx = if (mod != null) h.entry.phNext?.find(text.substring(h.end)) else null
                val mm = if (nx != null) mod!!.find(text.substring(h.start, h.end)) else null
                if (mm != null && nx != null) {   // 后面的中心名词原样带上，不再当新词换（rooms 本身是“直播间”词条）
                    sb.append(' ').append(text.substring(h.start + mm.range.last + 1, h.end).trim(' ', '-').replace('-', ' ')).append(nx.value)
                    end = h.end + nx.value.length
                }
                if (latin(end)) sb.append(' ')
                ins += ph to t
            } else sb.append(plOr(h, to, t ?: text.substring(h.start, h.end)))
            last = end
        }
        return sb.append(text, last, text.length).toString() to ins
    }

    private fun plOr(h: Hit, to: Lang, other: String) = if (to.code in h.entry.pl && h.entry.plain.isNotEmpty()) h.entry.plain else other

    /** 不用占位符时（原文本来有 Z+数字、占位符丢了重翻）：[Entry.pl] 标了的换普通说法，其余照 [mix] */
    fun mixPl(text: String, from: Lang, to: Lang, intimate: Boolean): String {
        val sb = StringBuilder()
        var last = 0
        for (h in hits(text, from, intimate)) {
            sb.append(text, last, h.start).append(plOr(h, to, h.entry.tr[to.code] ?: text.substring(h.start, h.end)))
            last = h.end
        }
        return sb.append(text, last, text.length).toString()
    }

    /** 中文新词（同音纠错的目标词）：纯汉字 2–4 字；nofix、带 context 的不算 */
    fun zhForms(intimate: Boolean = false): List<String> = entries.filter { it.src == "zh" && !it.nofix && it.context == null && (intimate || !it.adult) }
        .flatMap { it.forms }.filter { it.length in 2..4 && it.all { c -> c in '一'..'鿿' } }

    @Volatile private var zhFix: ChineseHomophoneFixer? = null
    @Volatile private var zhFixIntimate: ChineseHomophoneFixer? = null

    /**
     * 识别结果里听错的新词改回来：先换写好的错写，中文再按读音（连声调）纠（[zh] 不给就用 App 加载的同音纠错词典）；
     * 英语再按读音模糊匹配专名（D-004W，[EnSound]）。[prev] = 前文（场景词可以在前文里：上一句说了 live stream，这句的 Twan Bull 才改成 tuanbo）。
     */
    fun fixAsr(text: String, lang: Lang, zh: ChineseHomophoneFixer? = null, intimate: Boolean = false, prev: String = ""): String {
        var t = text
        var low = t.lowercase()
        var squeezed = if (lang.code in GAPPY) low.filterNot { it.isWhitespace() } else low
        for ((e, lazyRe, key) in asrRules[lang.code].orEmpty()) {
            if (e.adult && !intimate) continue
            if (!squeezed.contains(key)) continue
            val re = lazyRe.value
            if (low.length != t.length || !re.containsMatchIn(low)) continue
            if (e.context != null && !e.context.containsMatchIn(t)) continue
            if (e.exclude != null && e.exclude.containsMatchIn(t)) continue
            if (e.asrScene && e.scene != null && !e.scene.containsMatchIn("$prev $t")) continue
            val sb = StringBuilder()
            var last = 0
            for (m in re.findAll(low)) {
                if (LongWords.inside(low, m.range.first, m.range.last + 1, lang.code)) continue
                sb.append(t, last, m.range.first).append(e.forms[0])
                last = m.range.last + 1
            }
            t = sb.append(t, last, t.length).toString()
            low = t.lowercase()
            squeezed = if (lang.code in GAPPY) low.filterNot { it.isWhitespace() } else low
        }
        if (lang == Lang.ZH) {
            val f = zh ?: if (intimate) zhFixIntimate ?: ChineseHomophoneFixer.current?.toneVariant(zhForms(true))?.also { zhFixIntimate = it }
                else zhFix ?: ChineseHomophoneFixer.current?.toneVariant(zhForms())?.also { zhFix = it }
            if (f != null) t = f.correct(t, cold = false).first
        }
        if (lang == Lang.EN && soundTargets.isNotEmpty()) {
            t = EnSound.soundFix(t, soundTargets.filter { intimate || !it.first.adult }.map { it.second }, prev, soundSkip)
        }
        return t
    }

    companion object {
        const val LIMIT = 4
        /**
         * 不认术语表的模型（VoxNexus、MiLMMT）先把新词换成普通说法再翻（与 prompts.PLAIN_FOR_UNGLOSSED 一致）。
         * 云端评测（new-words-eval，12-22）：换了反而更差（快模型新词翻对 20.1%→10.0%、chrF 各方向 -3～-6），所以关掉；
         * 改成有新词的句子在高质量档不交给快模型/老挝专用模型，用混元带术语翻（[hasHit]，翻对 96%）；标准档换混元每句多 0.5～1.3 秒（中→老挝约 3 秒），用户 12-23 嫌影响正常对话 → 标准档照旧走快模型。
         */
        const val PLAIN_FOR_UNGLOSSED = false
        /**
         * D-002W：标准档快模型 VoxNexus 不认术语表 → 新词先直接换成目标语言译法再翻（“我昨晚看团播”→“我昨晚看group livestream”）。
         * 本机对照（词表版本 4 每词条每方向 1 句、四分之一抽样 2840 句）：新词翻对 12.4%→35.2%，chrF 28.5→36.0，中→英 20.0%→74.4%；
         * 不加模型、不加时间（只是换几个字），没有新词的句子原样不动（与 prompts.MIX_FOR_VNX 一致）。
         */
        const val MIX_FOR_VNX = true
        /** MiLMMT（中↔老挝）同样做法：云端评测第 4 轮（每方向全量例句）新词翻对 7.9%→62.0%（中→老挝 4.9%→58.5%，老挝→中 19.9%→76.6%，chrF 21.3→33.4），耗时持平（与 prompts.MIX_FOR_MIL 一致） */
        const val MIX_FOR_MIL = true
        /** 认得的词表格式；下载到的更高格式不用（老版本 App 不会读错新格式） */
        const val FORMAT = 1
        private val SPACED = setOf("en", "vi", "ms", "hi", "ar", "ru", "es", "pt", "fr", "de", "id", "tl", "tr", "it", "fa", "bn", "ur")
        private val GAPPY = setOf("th", "lo")
        private val LATIN_TARGETS = setOf("en", "vi")
        private val PH = Regex("(?<![A-Za-z0-9])Z[0-9]")
        private val LATIN = Regex("^[A-Za-z0-9 .&'+-]+$")

        private fun formRegex(f: String, lang: String): Regex {
            val latin = LATIN.matches(f)
            val body = if (lang in GAPPY && !latin) {
                val cps = f.codePoints().toArray().filter { !Character.isWhitespace(it) }
                cps.joinToString("\\s*") { Regex.escape(String(Character.toChars(it))) }
            } else Regex.escape(f)
            return Regex(when {
                lang in SPACED -> "(?<![\\p{L}\\p{N}])$body(?![\\p{L}\\p{N}])"
                lang == "ko" -> "(?<![\\p{L}])$body"
                latin -> "(?<![A-Za-z0-9])$body(?![A-Za-z0-9])"
                else -> body
            })
        }

        // (?U)：\\b、\\w 按 Unicode 算，和 Python re 一致（越南语带声调字母在 Java 默认算非单词字符，审校加的 \\b 条件会判反）。
        // 手机上（安卓的正则是 ICU）不认 (?U)、(?u) 写法，编不过会让整个新词表加载失败（12-23 模拟器查出）；
        // ICU 的 \\b、\\w 本来就按 Unicode 算，所以编不过时改用不带这两个写法的忽略大小写。
        internal fun ci(p: String): Regex =
            try { Regex("(?iuU)$p") } catch (e: java.util.regex.PatternSyntaxException) { Regex(p, RegexOption.IGNORE_CASE) }

        fun parse(json: String): NewWords {
            val root = JSONObject(json)
            require(root.optInt("format", 1) <= FORMAT) { "新词表格式太新" }
            val arr = root.getJSONArray("entries")
            val list = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                fun strs(k: String): List<String> = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
                val tr = o.getJSONObject("tr").let { t -> t.keys().asSequence().associateWith { t.getString(it) } }
                Entry(
                    o.getString("id"), o.getString("src"), strs("forms").map { it.lowercase() }, tr, o.optString("plain", ""),
                    strs("asr"), o.optString("context", "").takeIf { it.isNotEmpty() }?.let(::ci),
                    o.optString("exclude", "").takeIf { it.isNotEmpty() }?.let(::ci), o.optBoolean("nofix", false),
                    o.optBoolean("adult", false),
                    strs("sound"), o.optString("scene", "").takeIf { it.isNotEmpty() }?.let(::ci), o.optBoolean("acr", false),
                    o.optJSONArray("sound_max")?.let { it.getDouble(0) to it.getDouble(1) } ?: (0.22 to 0.26),
                    o.optBoolean("asr_scene", false),
                    strs("ph").toSet(),
                    o.optJSONObject("mis")?.let { m -> m.keys().asSequence().associateWith { k -> m.getJSONArray(k).let { a -> (0 until a.length()).map(a::getString) } } }.orEmpty(),
                    strs("pl").toSet(),
                    o.optString("ph_mod", "").takeIf { it.isNotEmpty() }?.let { ci("^(?:$it)") },
                    o.optString("ph_next", "").takeIf { it.isNotEmpty() }?.let { ci("^(?:$it)") },
                )
            }
            return NewWords(root.getInt("version"), dedupe(list))
        }

        /**
         * 去重（用户 12-23“别忘了每次更新去重”）：同一语言同一写法只留第一条（大小写、泰/老挝空白不算差别），
         * 同一编号只留第一条，写法全被前面占了的条目整条不要。下载来的词表、和我的词表合并时都过一遍；用户的在前所以用户的赢。
         * 与 new_words.dedupe 一致。
         */
        internal fun dedupe(list: List<Entry>): List<Entry> {
            val ids = HashSet<String>()
            val seen = HashSet<String>()
            val out = ArrayList<Entry>(list.size)
            for (e in list) {
                if (!ids.add(e.id)) continue
                val forms = e.forms.filter { f -> seen.add(key(e.src, f)) }
                if (forms.isEmpty()) continue
                out += if (forms.size == e.forms.size) e else e.withForms(forms)
            }
            return out
        }

        @Volatile private var shared: NewWords? = null
        /** 新词表本身（自带或下载来的）和用户自己加的词（[UserWords]）；[shared] = 两者合起来，用户的在前（同一说法用户的优先） */
        @Volatile private var base: NewWords? = null
        @Volatile private var user: List<Entry> = emptyList()
        val current: NewWords? get() = shared
        @Volatile var loadError: Throwable? = null
            private set

        /** 用户停用的自带词（[UserWords.blocked]，键 = [key]）：词表怎么更新都不再用（用户 12-23“以前删掉的词也不会再被收回来”） */
        @Volatile private var blocked: Set<String> = emptySet()

        internal fun install(n: NewWords?) { base = n; rebuild() }

        /** 用户词表变了（[UserWords.save]） */
        internal fun setUser(entries: List<Entry>, blockedKeys: Set<String> = blocked) { user = entries; blocked = blockedKeys; rebuild() }

        /** 同一语言同一写法的比较键：小写，泰/老挝去空白 */
        fun key(src: String, form: String): String =
            src + "\u0000" + form.lowercase().let { if (src in GAPPY) it.filterNot { c -> c.isWhitespace() } else it }

        /** 自带（或下载来的）词表里有没有这个写法；我的词表里提示“词表里已有” */
        fun builtin(src: String, form: String): Entry? {
            val k = key(src, form)
            return base?.entries?.firstOrNull { e -> e.src == src && e.forms.any { key(src, it) == k } }
        }

        @Synchronized
        private fun rebuild() {
            val b = base
            val bl = blocked
            if (user.isEmpty() && bl.isEmpty()) { shared = b; return }
            val kept = b?.entries.orEmpty().mapNotNull { e ->
                if (bl.isEmpty()) return@mapNotNull e
                val fs = e.forms.filter { key(e.src, it) !in bl }
                when {
                    fs.isEmpty() -> null
                    fs.size == e.forms.size -> e
                    else -> e.withForms(fs)
                }
            }
            shared = NewWords(b?.version ?: 0, dedupe(user + kept))
        }

        /** 下载来的词表存这里 */
        fun downloaded(context: Context) = File(context.filesDir, "lexicon/new_words.json")

        /** 启动时（后台线程）：自带的和下载来的，用版本高的 */
        fun load(context: Context) {
            val bundled = runCatching { parse(context.assets.open("lexicon/new_words.json").bufferedReader().use { it.readText() }) }
                .onFailure { loadError = it; android.util.Log.w("NewWords", "新词表加载失败", it) }.getOrNull()
            val got = downloaded(context).takeIf { it.isFile }?.let { f -> runCatching { parse(f.readText()) }.getOrNull() }
            base = listOfNotNull(bundled, got).maxByOrNull { it.version }
            rebuild()
            android.util.Log.i("NewWords", "新词表加载：版本 ${base?.version}，${base?.size ?: 0} 条" + (loadError?.let { "，自带的出错：$it" } ?: ""))
        }

        /** 英语新词表的写法里的词（小写）：生词保留时不当成不认识的词 */
        fun enKeep(): Set<String> {
            val n = current ?: return emptySet()
            n.enKeepCache?.let { return it }
            return n.entries.filter { it.src == "en" }.flatMapTo(HashSet()) { e -> e.forms.flatMap { f -> f.split(' ') } }.also { n.enKeepCache = it }
        }

        /**
         * 术语表（成人词表 + 场景术语）在前，新词补在后面（最多 [LIMIT] 条，同一说法不重复）。
         * D-004W：英语原文里不认识的词（[EnSound.oovMask] 认定的，最多 3 个）再补“X 翻译成 X”，让混元原样保留、不意译（新词优先，用剩下的名额；亲密模式开着不加）。
         * 与 new_words.merge 一致
         */
        fun merge(terms: List<Pair<String, String>>, text: String, from: Lang, to: Lang,
                  intimate: Boolean = AdultContext.forced): List<Pair<String, String>> {
            val extra = current?.lookup(text, from, to, intimate).orEmpty()
            if (extra.isEmpty()) return terms
            val out = terms.toMutableList()
            val seen = terms.mapTo(HashSet()) { it.first.lowercase() }
            var n = 0
            for (p in extra) {
                if (n >= LIMIT) break
                if (seen.add(p.first)) { out += p; n++ }
            }
            return out
        }

        // 英语生词“X 翻译成 X”原样保留（KEEP_OOV）D-009W 交叉评审整句意思变差 46 句、变好 1 句，一直关着，第三轮排查 G8 删掉（与 new_words.py 一致）

        /** 不认术语表的模型用：新词换成普通说法 */
        /** 这段原文里有没有要按术语翻的新词（亲密模式关时成人向不算）：有就不交给不认术语表的快模型（与 new_words.has_hit 一致） */
        fun hasHit(text: String, from: Lang, to: Lang): Boolean =
            current?.let { runCatching { it.lookup(text, from, to, AdultContext.forced).isNotEmpty() }.getOrNull() } ?: false

        fun plainFor(text: String, lang: Lang): String = current?.plain(text, lang, AdultContext.forced) ?: text
        fun mixFor(text: String, from: Lang, to: Lang): String = current?.mix(text, from, to, AdultContext.forced) ?: text

        /** D-008W：占位符用了几句、丢了要重翻几句（诊断数据里看重翻多不多） */
        @Volatile var phUsed = 0
        @Volatile var phLost = 0

        /** 占位符丢了重翻用：[Entry.pl] 标了的换普通说法，其余混写（D-010W） */
        fun mixPlFor(text: String, from: Lang, to: Lang): String = current?.mixPl(text, from, to, AdultContext.forced) ?: text

        fun mixPhFor(text: String, from: Lang, to: Lang): Pair<String, List<Pair<String, String>>> =
            current?.mixPh(text, from, to, AdultContext.forced) ?: (text to emptyList())

        /** 译文后处理：模型把原文里的新词原样抄进译文（快模型不认术语表、混元也会音译，例：Tuanvo→“Tuanvo（图安沃）房间”），换成词条译法 */
        fun fixCopiedText(out: String, src: String, from: Lang, to: Lang): String =
            current?.let { runCatching { it.fixCopied(out, src, from, to, AdultContext.forced) }.getOrNull() } ?: out

        /**
         * 识别结果纠新词；词表没加载原样返回。英语另外（D-004W）：带上最近说过的话当前文（场景词判断用），
         * 再把人名统一成这段对话第一次出现的写法（[EnSound.NameBook]）。停了 [IDLE_MS] 没说英语就当新的一段对话。
         */
        fun fixAsrText(text: String, lang: Lang): String {
            val n = current ?: return text
            val out = if (lang != Lang.EN) runCatching { n.fixAsr(text, lang, intimate = AdultContext.forced) }.getOrNull() ?: text
            else runCatching { EnSession.fix(text) { prev -> n.fixAsr(text, lang, intimate = AdultContext.forced, prev = prev) } }.getOrNull() ?: text
            Scene.note(lang, out)
            return out
        }

        /** 英语前文多长（字符） */
        const val PREV_CHARS = 400
        /** 停多久没说英语算新的一段对话（前文、人名都清掉） */
        const val IDLE_MS = 5 * 60_000L
    }

    /**
     * 每种语言这段对话刚说过的话（识别出来、纠过新词的原文，最近 [PREV_CHARS] 个字符；停了 [IDLE_MS] 清掉），给 [hits] 判断场景用。
     * 草稿和定稿会对同一段话先后出好几次：后来的包含前一次（或反过来）就替换。清除历史和诊断数据时清（[reset]）。
     */
    object Scene {
        private val recent = HashMap<String, ArrayDeque<String>>()
        private val last = HashMap<String, Long>()

        @Synchronized
        fun note(lang: Lang, text: String, now: Long = System.currentTimeMillis()) {
            val t = text.trim()
            if (t.isEmpty()) return
            val q = recent.getOrPut(lang.code) { ArrayDeque() }
            if (now - (last[lang.code] ?: 0L) > IDLE_MS) q.clear()
            last[lang.code] = now
            val tail = q.lastOrNull()
            if (tail != null && (t.startsWith(tail) || tail.startsWith(t))) q.removeLast()
            q.addLast(t)
            while (q.sumOf { it.length } > PREV_CHARS && q.size > 1) q.removeFirst()
        }

        /** 不算 [text] 自己（和它是同一段话的草稿/定稿也不算） */
        @Synchronized
        fun prev(lang: Lang, text: String, now: Long = System.currentTimeMillis()): String {
            val q = recent[lang.code] ?: return ""
            if (q.isEmpty() || now - (last[lang.code] ?: 0L) > IDLE_MS) return ""
            val t = text.trim()
            return q.filterNot { it == t || t.startsWith(it) || it.startsWith(t) || t.contains(it) }.joinToString(" ").takeLast(PREV_CHARS)
        }

        @Synchronized
        fun reset() { recent.clear(); last.clear() }
    }

    /** 英语这一段对话的前文和人名表。识别会对同一段话先出草稿再出定稿：后来的包含前一次（或反过来）就替换，不重复记 */
    internal object EnSession {
        /** (识别原文, 纠过的) */
        private val recent = ArrayDeque<Pair<String, String>>()
        private var names = EnSound.NameBook()
        private var last = 0L

        @Synchronized
        fun fix(text: String, now: Long = System.currentTimeMillis(), body: (String) -> String): String {
            if (now - last > IDLE_MS) { recent.clear(); names = EnSound.NameBook() }
            last = now
            val tail = recent.lastOrNull()?.first
            val same = tail != null && (text.startsWith(tail) || tail.startsWith(text))
            val prev = (if (same) recent.toList().dropLast(1) else recent.toList()).joinToString(" ") { it.second }.takeLast(PREV_CHARS)
            val out = names.unify(body(prev))
            if (same) recent.removeLast()
            recent.addLast(text to out)
            while (recent.sumOf { it.second.length } > PREV_CHARS && recent.size > 1) recent.removeFirst()
            return out
        }

        @Synchronized
        fun reset() { recent.clear(); names = EnSound.NameBook(); last = 0L }
    }
}
