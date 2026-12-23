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
    )

    /** [key]：先用普通子串查一下（泰/老挝去掉空白后查），没有就不跑正则——词表 5000 多条时每句查词从几十毫秒降到 1 毫秒以内（R29） */
    private class Form(val len: Int, val entry: Entry, val re: Regex, val key: String)

    private val byLang: Map<String, List<Form>> = HashMap<String, MutableList<Form>>().also { m ->
        for (e in entries) for (f in e.forms) m.getOrPut(e.src) { ArrayList() } += Form(f.codePointCount(0, f.length), e, formRegex(f, e.src), if (e.src in GAPPY) f.filterNot { it.isWhitespace() } else f)
    }.mapValues { (_, v) -> v.sortedByDescending { it.len } }   // 长说法先占位（稳定排序）

    private val asrRules: Map<String, List<Pair<Entry, Regex>>> =
        entries.groupBy { it.src }.mapValues { (lang, es) -> es.flatMap { e -> e.asr.map { e to formRegex(it.lowercase(), lang) } } }

    val size get() = entries.size

    data class Hit(val start: Int, val end: Int, val entry: Entry)

    /** 这句里的新词（按出现位置）；[intimate] 为假时成人向词条不算 */
    fun hits(text: String, lang: Lang, intimate: Boolean = false): List<Hit> {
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
            if (e.context != null && !e.context.containsMatchIn(text)) continue
            if (e.exclude != null && e.exclude.containsMatchIn(text)) continue
            for (m in f.re.findAll(low)) {
                val a = m.range.first
                val b = m.range.last + 1
                if (taken.any { a < it.end && it.start < b }) continue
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
    fun fixCopied(out: String, src: String, from: Lang, to: Lang, intimate: Boolean = false): String {
        var res = out
        for (h in hits(src, from, intimate)) {
            val t = h.entry.tr[to.code] ?: continue
            val surf = src.substring(h.start, h.end).trim()
            if (surf.isEmpty() || surf.equals(t, ignoreCase = true)) continue
            val latin = surf.all { it.code < 0x250 }
            if (latin == (to.code in LATIN_TARGETS)) continue
            val re = Regex(Regex.escape(surf) + "\\s*(?:[（(][^）)]{0,24}[）)])?", RegexOption.IGNORE_CASE)
            res = re.replace(res) { t }
        }
        return res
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

    /** 中文新词（同音纠错的目标词）：纯汉字 2–4 字；nofix、带 context 的不算 */
    fun zhForms(intimate: Boolean = false): List<String> = entries.filter { it.src == "zh" && !it.nofix && it.context == null && (intimate || !it.adult) }
        .flatMap { it.forms }.filter { it.length in 2..4 && it.all { c -> c in '一'..'鿿' } }

    @Volatile private var zhFix: ChineseHomophoneFixer? = null
    @Volatile private var zhFixIntimate: ChineseHomophoneFixer? = null

    /** 识别结果里听错的新词改回来：先换写好的错写，中文再按读音（连声调）纠（[zh] 不给就用 App 加载的同音纠错词典） */
    fun fixAsr(text: String, lang: Lang, zh: ChineseHomophoneFixer? = null, intimate: Boolean = false): String {
        var t = text
        for ((e, re) in asrRules[lang.code].orEmpty()) {
            if (e.adult && !intimate) continue
            val low = t.lowercase()
            if (low.length != t.length || !re.containsMatchIn(low)) continue
            if (e.context != null && !e.context.containsMatchIn(t)) continue
            if (e.exclude != null && e.exclude.containsMatchIn(t)) continue
            val sb = StringBuilder()
            var last = 0
            for (m in re.findAll(low)) {
                sb.append(t, last, m.range.first).append(e.forms[0])
                last = m.range.last + 1
            }
            t = sb.append(t, last, t.length).toString()
        }
        if (lang == Lang.ZH) {
            val f = zh ?: if (intimate) zhFixIntimate ?: ChineseHomophoneFixer.current?.toneVariant(zhForms(true))?.also { zhFixIntimate = it }
                else zhFix ?: ChineseHomophoneFixer.current?.toneVariant(zhForms())?.also { zhFix = it }
            if (f != null) t = f.correct(t, cold = false).first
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
        private val SPACED = setOf("en", "vi", "ms", "hi", "ar")
        private val GAPPY = setOf("th", "lo")
        private val LATIN_TARGETS = setOf("en", "vi")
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

        // (?U)：\\b、\\w 按 Unicode 算，和 Python re 一致（越南语带声调字母在 Java 默认算非单词字符，审校加的 \\b 条件会判反）
        private fun ci(p: String) = Regex("(?iuU)$p")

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
                out += if (forms.size == e.forms.size) e else Entry(e.id, e.src, forms, e.tr, e.plain, e.asr, e.context, e.exclude, e.nofix, e.adult)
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
                    else -> Entry(e.id, e.src, fs, e.tr, e.plain, e.asr, e.context, e.exclude, e.nofix, e.adult)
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
        }

        /** 术语表（成人词表 + 场景术语）在前，新词补在后面（最多 [LIMIT] 条，同一说法不重复）。与 new_words.merge 一致 */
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

        /** 不认术语表的模型用：新词换成普通说法 */
        /** 这段原文里有没有要按术语翻的新词（亲密模式关时成人向不算）：有就不交给不认术语表的快模型（与 new_words.has_hit 一致） */
        fun hasHit(text: String, from: Lang, to: Lang): Boolean =
            current?.let { runCatching { it.lookup(text, from, to, AdultContext.forced).isNotEmpty() }.getOrNull() } ?: false

        fun plainFor(text: String, lang: Lang): String = current?.plain(text, lang, AdultContext.forced) ?: text
        fun mixFor(text: String, from: Lang, to: Lang): String = current?.mix(text, from, to, AdultContext.forced) ?: text

        /** 译文后处理：模型把原文里的新词原样抄进译文（快模型不认术语表、混元也会音译，例：Tuanvo→“Tuanvo（图安沃）房间”），换成词条译法 */
        fun fixCopiedText(out: String, src: String, from: Lang, to: Lang): String =
            current?.let { runCatching { it.fixCopied(out, src, from, to, AdultContext.forced) }.getOrNull() } ?: out

        /** 识别结果纠新词；词表没加载原样返回 */
        fun fixAsrText(text: String, lang: Lang): String =
            current?.let { runCatching { it.fixAsr(text, lang, intimate = AdultContext.forced) }.getOrNull() } ?: text
    }
}
