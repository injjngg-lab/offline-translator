package com.offlinetranslator.app.core

import com.offlinetranslator.app.mt.SpeechSegmenter
import com.offlinetranslator.app.lang.Langs

/**
 * 同一个人连着说的一轮话（屏幕上一个气泡）：前面“已定稿”的部分 + 后面“未定稿”的部分（纯逻辑，单元测试覆盖）。
 *
 * D-015（用户 12-19：“说话时间长的时候能通过先翻译显示一部分译文和原文很好，但很容易失去前文的内容导致显示的识别和翻译不准确”）：
 * 原来一句话被停顿切成几段时，每段录音**单独**识别，只在文字上接起来；并起来超过 160 字就另起气泡、前文不再带。现在：
 * - 未定稿那几段的录音留着，新的一段来了**连同前面几段一起重新识别**（识别模型听得到前文，句中被停顿切开的词、半句能连起来）；
 * - 未定稿的录音拼起来超过 [MAX_OPEN_SECONDS] 秒，就把它“定稿”：原文、译文不再变，后面只重识别、重译新来的部分，
 *   定稿部分的原文结尾作为“上文”带给翻译（[contextLine]），译文也不会因为越并越长而越来越慢；
 * - 屏幕上始终是：定稿原文 + 未定稿原文 / 定稿译文 + 未定稿译文，同一个气泡。
 * - 翻译按段增量（实测 6 种做法里最好，“M4”）：整轮重识别的文字按停顿切回一段一段（[splitOpen]，字级对齐上一次的分段），
 *   每段带前 2 段原文当上文单独翻；某段原文和上文都没变就沿用上次的译文（[cached]），所以每次通常只翻新来的那一段，
 *   前面被重识别改了字的那段才重翻。比整轮重译快、屏幕上已有的译文也很少变。
 * 实测（tests/speech_e2e/longform_bench.py，App 同款切段，真人长段对话 + 长播报）见 docs/acceptance/delivery-log.md D-015。
 *
 * D-001D 按意思切段（[ends] 不为 null）：每段切得完整、识别时自己带着两侧的声音，不再连前面几段整轮重认，来一段定稿一段；
 * 前一段停在半句上时（[SentenceJoin] 看切口两边的文字），把那半句留到这一段开头一起翻。中文也这样做。
 */
class TurnWindow(val from: Lang, val to: Lang, private val maxOpenSamples: Int = openSecondsFor(from) * SAMPLE_RATE,
                 private val ends: SentenceJoin? = null) {
    companion object {
        /** 未定稿部分最多多少秒录音（再长就把前面定稿）。实测 10/20/30 秒：英语真人对话 10 秒起就有同样的收益；各语言实际用几秒见 [openSecondsFor] */
        const val MAX_OPEN_SECONDS = 20
        const val SAMPLE_RATE = 16000
        /** 一个气泡最多并进几段话、多少秒录音（见 [full]） */
        const val BUBBLE_SEGMENTS = 4
        const val BUBBLE_SECONDS = 30
        const val DEFAULT_MAX_OPEN_SAMPLES = MAX_OPEN_SECONDS * SAMPLE_RATE
        /** D-016 提速：中文、越南语窗口 10 秒——D-015 实测 10 秒和 20 秒识别错字一样（中 6.51/6.47、越 8.87/8.51），
         *  最后一步识别耗时少约 20%（中文真人对话合计 5347→4231 ms）；D-016 大规模长段里整轮重识别对中文也只好 0.3 点。日语 20 秒更好（13.3 对 14.3）、
         *  D-017L 英语也 10 秒：长段 300 条（真人 240 + 合成 60）VoxNexus 错字 24.55/24.47、6.79/6.77，Parakeet 23.63/23.24、4.80/5.87，
         *  都在 0.5 点内；最后一步识别 −17%（272→226 ms）、整轮识别合计 −22%。
         *  D-001JP 日语也 10 秒：“日语 20 秒更好”是旧识别模型时量的；换 HAAS v1.5 后重量（真人对话 36 条 + 长播报等共 41 条、28 分钟）：
         *  字错 10.80 对 10.69（差 +0.11，95% 区间 −0.35～+0.57），最后一步识别 395→216 ms（−45%）、整轮识别合计 −36%，
         *  屏幕上已出的原文被改掉的比例 34.8%→6.3%。其他语言没量 → 照旧 20 秒 */
        const val SHORT_OPEN_SECONDS = 10

        fun openSecondsFor(from: Lang): Int = Langs.of(from).openSeconds
        /** 一起重新识别时，段与段之间垫多少静音（采样）：0.2 秒 */
        const val GAP_SAMPLES = SAMPLE_RATE / 5

        /**
         * 排着队的两段话并成一段一起处理（D-018L，ConversationController.coalesce）：中间垫 [GAP_SAMPLES] 安静；
         * 并起来超过这种语言的整轮窗口就不并（返回 null），免得一段太长、首字变慢。
         */
        fun joinQueued(a: FloatArray, b: FloatArray, from: Lang): FloatArray? {
            val n = a.size + GAP_SAMPLES + b.size
            if (n > openSecondsFor(from) * SAMPLE_RATE) return null
            val out = FloatArray(n)
            a.copyInto(out)
            b.copyInto(out, a.size + GAP_SAMPLES)
            return out
        }
        /** 定稿部分带给翻译的“上文”最多多少个字（英文等按 3 个字母算 1），只留结尾 */
        const val CONTEXT_UNITS = 60

        /** 每段翻译带前面几段原文当上文 */
        const val CONTEXT_PIECES = 2

        private fun tight(lang: Lang) = Langs.of(lang).noSpaces
        /** 按字写、词之间没有空格的语言（切口文字去重不适用） */
        fun isTight(lang: Lang) = tight(lang)

        /**
         * 把整轮重识别的文字 [full] 按上一次的分段 [prev] 切开（字级最长公共子序列对齐）：返回 prev.size + 1 段，
         * 前 prev.size 段对应原来那几段（字可能被改正了），最后一段是新来的。对不上的地方按最近的对齐点切；
         * 用空格分词的语言切点挪到词边界。和 tests/speech_e2e/longform_bench.py 的 split_like 同一思路。
         */
        fun splitLike(full: String, prev: List<String>, lang: Lang): List<String> {
            if (prev.isEmpty()) return listOf(full.trim())
            val a = prev.joinToString("")
            val n = a.length
            val m = full.length
            // dp[i][j] = a[i:] 和 full[j:] 的最长公共子序列长度（一维滚动不好回溯，这里长度最多几百字，直接二维）
            val dp = Array(n + 1) { IntArray(m + 1) }
            for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
                dp[i][j] = if (a[i] == full[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
            val amap = IntArray(n) { -1 }   // a 的第 i 个字对上 full 的第几个字
            var i = 0
            var j = 0
            while (i < n && j < m) {
                when {
                    a[i] == full[j] && dp[i][j] == dp[i + 1][j + 1] + 1 -> { amap[i] = j; i++; j++ }
                    dp[i + 1][j] >= dp[i][j + 1] -> i++
                    else -> j++
                }
            }
            val cuts = ArrayList<Int>()
            var end = 0
            for (p in prev) {
                end += p.length
                // 这一段最后一个对上的字之后切
                var k = end - 1
                while (k >= 0 && amap[k] < 0) k--
                var c = if (k >= 0) amap[k] + 1 else 0
                if (!tight(lang)) {
                    while (c in 1 until m && !full[c - 1].isWhitespace() && !full[c].isWhitespace()) c++
                }
                cuts.add(maxOf(c, cuts.lastOrNull() ?: 0))
            }
            val out = ArrayList<String>()
            var from = 0
            for (c in cuts + m) {
                out.add(full.substring(from, c).trim().trim('，', ',', '、').trim())
                from = c
            }
            return out
        }

        /** 留到下一段再定稿的半句最多多少个词（再长就照常定稿，免得一片越拖越长） */
        const val TAIL_MAX_WORDS = 25
        /** 句子在这里结束、后面还有话（缩写、单个大写字母后面的点不算） */
        private val SENT_END = Regex("(?<![A-Z])(?<!\\b(?:Mr|Mrs|Ms|Dr|St|vs|etc))[.!?][\"”’)]*\\s+(?=\\S)")

        /**
         * 一片原文拆成“说完整的句子”和后面“没说完的半句”（D-033L 第 3 步）：在最后一个后面还有话的句号处拆。
         * 片尾的句号不算数——一口气说太久被硬切的段，识别模型也会在段尾补句号，真机上一半是假的。
         * 没有这样的句号时前一半为空。只用于按空格分词的语言。
         */
        fun splitTail(piece: String): Pair<String, String> {
            val t = piece.trim()
            val m = SENT_END.findAll(t).lastOrNull() ?: return "" to t
            return t.substring(0, m.range.last + 1).trim() to t.substring(m.range.last + 1).trim()
        }

        /**
         * 中文那半句最多多少个字。D-037L 曾改成 20 字、没句号时只留最后一个小句；中文识别几乎只打逗号，只留小句会把
         * 一句话拆到两段翻。12-28 长段测评（中文 120 段有参考，云端运行 52264220501 / 52264196786）：小句 + 停顿规则
         * COMET 80.1，改回整片留（60 字）、保留“接过的不再接”和停顿规则 80.6。接得太频繁靠那两条管
         */
        const val TAIL_MAX_CHARS = 60
        private val TIGHT_END = Regex("[。！？?!](?=.)")

        /** [splitTail] 的中文版：在最后一个后面还有话的句号处拆；段里没有句号时整片都当半句（逗号处不拆，见 [TAIL_MAX_CHARS]） */
        fun splitTailTight(piece: String): Pair<String, String> {
            val t = piece.trim()
            val m = TIGHT_END.findAll(t).lastOrNull() ?: return "" to t
            return t.substring(0, m.range.last + 1) to t.substring(m.range.last + 1).trim()
        }

        private val OUT_END = Regex("[。！？?!]+[”’」』）\")]*(?=.)")

        /** 译文 [out] 照原文 [src] 的样子拆成“前面几句 + 最后一句”：两边句数一样才拆，对不上返回 null（泰语、老挝语译文不写句号，都对不上） */
        fun splitAlike(src: String, out: String, from: Lang, to: Lang): Pair<String, String>? {
            val t = out.trim()
            val ends = (if (tight(to)) OUT_END else SENT_END).findAll(t).toList()
            val n = (if (tight(from)) TIGHT_END else SENT_END).findAll(src.trim()).count()
            if (n == 0 || ends.size != n) return null
            val at = ends.last().range.last + 1
            return t.substring(0, at).trim() to t.substring(at).trim()
        }

        private fun words(s: String) = s.trim().split(Regex("\\s+")).count { it.isNotEmpty() }

        private val DIGITS = Regex("\\d+")
        /** 按字对齐的语言里不能拆开的否定词（各语言模块的 atomicNegation）：拆成单字对齐时，“できません”→“できます”只剩“せん”被改，认不出否定词丢了（日泰老都会）。
         *  否定词本身在各语言模块的 negation 里 */
        private val tightTokenCache = java.util.concurrent.ConcurrentHashMap<Lang, Regex>()
        private fun tightToken(lang: Lang): Regex? = Langs.of(lang).atomicNegation?.let { w -> tightTokenCache.getOrPut(lang) { Regex("(?:$w)|\\S") } }
        private fun negation(lang: Lang): Regex? = Langs.of(lang).negation

        private fun tokens(s: String, lang: Lang): List<String> =
            if (tight(lang)) tightToken(lang)?.findAll(s)?.map { it.value }?.toList() ?: s.filterNot { it.isWhitespace() }.map { it.toString() }
            else s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

        private fun tokenKey(t: String) = t.lowercase().filter { it.isLetterOrDigit() || it == '\'' }

        /**
         * 整轮重识别的文字 [full] 过一遍把关（D-031L）：和已经显示过的几段 [prev] 按词对齐（中日泰老按字），中间被改掉的地方有三种情况换回旧的——
         * 数字变了、否定词少了、连着三个词以上（按字的语言四个字以上）整截没了；其余照用新的，最后一个对上的词之后（新说的话）不动。
         * 没有要换回的原样返回 [full]。
         * 真机 12-23 第二次测试：重识别改对 16 处、改错 14 处，改错的正好最要命——“isn't a neutral judge”变成“is a neutral judge”（意思反了）、
         * “over 80 countries”变成“over 50”、“it's a tool”整句丢掉。
         */
        fun keepStable(full: String, prev: List<String>, lang: Lang): String {
            val sep = if (tight(lang)) "" else " "
            val a = tokens(prev.joinToString(sep), lang)
            val b = tokens(full, lang)
            val n = a.size
            val m = b.size
            if (n == 0 || m == 0) return full
            val ka = a.map { tokenKey(it) }
            val kb = b.map { tokenKey(it) }
            val dp = Array(n + 1) { IntArray(m + 1) }
            for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
                dp[i][j] = if (ka[i].isNotEmpty() && ka[i] == kb[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
            val neg = negation(lang)
            val drop = if (tight(lang)) 4 else 3
            val out = ArrayList<String>()
            var pi = 0
            var pj = 0
            var kept = false
            var matched = false
            var i = 0
            var j = 0
            while (i < n && j < m) {
                if (ka[i].isNotEmpty() && ka[i] == kb[j] && dp[i][j] == dp[i + 1][j + 1] + 1) {
                    val old = a.subList(pi, i)
                    val now = b.subList(pj, j)
                    if (old.isNotEmpty() || now.isNotEmpty()) {
                        val so = old.joinToString(sep)
                        val sn = now.joinToString(sep)
                        val digits = DIGITS.findAll(so).map { it.value }.toList()
                        // 重复的词被去掉（“went went went”→“went”）是改对，不算丢
                        val repeat = old.size <= pi && ka.subList(pi - old.size, pi) == ka.subList(pi, i)
                        val back = old.isNotEmpty() && (
                            (digits.isNotEmpty() && digits != DIGITS.findAll(sn).map { it.value }.toList()) ||
                                (neg != null && neg.findAll(sn).count() < neg.findAll(so).count()) ||
                                ((if (tight(lang)) so.length else old.size) >= drop && now.isEmpty() && !repeat)
                            )
                        if (back) { kept = true; out.addAll(old) } else out.addAll(now)
                    }
                    out.add(b[j])
                    matched = true
                    pi = i + 1
                    pj = j + 1
                    i++
                    j++
                } else if (dp[i + 1][j] >= dp[i][j + 1]) i++ else j++
            }
            if (!matched || !kept) return full
            out.addAll(b.subList(pj, m))
            return out.joinToString(sep)
        }

        /** 两段译文接起来：中日文直接接，其他语言空一格。泰语也空格（R96）：泰文不写句号，靠空格分句，粘在一起看不出断句，朗读也切不开 */
        fun joinTranslation(a: String, b: String, to: Lang): String {
            val x = a.trim()
            val y = b.trim()
            if (x.isEmpty()) return y
            if (y.isEmpty()) return x
            return if (Langs.of(to).joinWithoutSpace) x + y else "$x $y"
        }

        /** 只留结尾 [units] 个字（中日泰按字，老挝语词间也不空格、3 个字母算 1，其他按词） */
        fun tail(s: String, lang: Lang, units: Int = CONTEXT_UNITS): String {
            val t = s.trim()
            if (SpeechSegmenter.units(t, lang.code) <= units) return t
            val per = Langs.of(lang).charsPerUnit
            return if (per != null) t.takeLast(units * per)
            else t.split(Regex("\\s+")).takeLast(units).joinToString(" ")
        }
    }

    private val open = ArrayList<FloatArray>()
    /** 每段未定稿录音是不是一口气说太久被硬切的（切口多在句中，D-007E 拼接再截用） */
    private val openCut = ArrayList<Boolean>()
    /** 刚定稿的最后一段是硬切的：未定稿部分第一段接着上一句说，翻时带上上一句（[seamFor]） */
    private var cutBeforeOpen = false
    /** 和 [open] 一一对应：这一段和前一段的录音是不是紧挨着的（必切切开的，拼起来时中间不垫静音） */
    private val tightOpen = ArrayList<Boolean>()
    /** 未定稿第一段开头有多少采样是前面已经识别过的（D-033L 切口重叠，见 [trimSeam]） */
    var openHeadOverlap = 0
        private set
    /** 这一轮开始前紧挨着的那段话的原文（上一个气泡的；切口重叠去重用），没有就空 */
    var seamTail = ""
    /** 这一轮开头紧接着上一个气泡的必切点（录音带了切口重叠）：第一句翻时带上 [seamTail] 的最后一句（D-008E） */
    var tailCut = false
    /**
     * 上一段是硬切的、它最后那半句还没说完（D-033L 第 3 步）：定稿时先不定这半句，留到这里，下一段来了接在新文字前面当同一片，
     * 整句翻好后替换它原来的译文（[carryOut]，替换前先留在屏幕上）。空 = 没有留着的半句。
     * 起因：12-23 真机 102 个段尾里 77% 是半句，半句单独翻出来的译文 12 处是编的、10 处断着。
     */
    var carrySource = ""
        private set
    var carryOut = ""
        private set
    /** 定稿部分是在真句号处收尾的（留了半句的那种定稿）：后面接文字时句号照留，不当成停顿切出来的假句号 */
    private var realStop = false

    private fun joinSource(a: String, b: String) = if (realStop && a.isNotBlank()) joinTranslation(a, b, from) else SpeechHold.join(a, b, from)

    /** 未定稿部分第一片是不是“上一段留下的半句 + 这一段开头”接成的（翻译把它当完整句翻；诊断统计替换前后用） */
    fun tailJoined(i: Int): Boolean = i == 0 && carrySource.isNotEmpty()

    /** 能不能把没说完的半句留给下一段：原来只有按空格分词的语言做，按意思切的段中文也做 */
    private val holds = ends != null || !tight(from)
    private fun tailOf(piece: String) = if (tight(from)) splitTailTight(piece) else splitTail(piece)
    private fun shortTail(tail: String) = if (tight(from)) tail.length <= TAIL_MAX_CHARS else words(tail) <= if (ends != null) SentenceJoin.MAX_WORDS else TAIL_MAX_WORDS

    /**
     * 未定稿部分按 [pieces] 分片、最后一段是硬切的话，定稿时最后那片半句会不会留给下一段（和 [commit] 里的判断一样，
     * 只是不看译文齐没齐）。D-008E：会留的就不用先把它单独翻好给拼接再截用（省一次翻译）。
     */
    fun wouldHoldTail(pieces: List<String>): Boolean {
        val tail = pieces.lastOrNull()?.trim().orEmpty()
        return !tight(from) && openCut.lastOrNull() == true && tail.isNotEmpty() &&
            splitTail(tail).first.isEmpty() && words(tail) <= TAIL_MAX_WORDS
    }

    /**
     * 未定稿部分最后一片停在半句上（按意思切段、[SentenceJoin.open] 认定后面还有话）。翻这片时原文末尾换成省略号（[OpenTail]），
     * 不然识别给半句打的句号会让翻译模型自己把话补完（12-28 真机 b70b46e：“you have to.”→“你就必须这么做。”）。
     */
    fun endsOpen(): Boolean = ends != null && openCut.lastOrNull() == true

    private fun endsStop(t: String) = t.trimEnd().lastOrNull()?.let { it in "。！？?!" } == true
    /** 留着的半句原来用句号收住、结尾又收得住（去掉了句号）：接上时中间留个逗号，别让两截话直接粘在一起 */
    private var carryStop = false

    /** 未定稿部分的文字 [text] 前面接上留着的半句（没有就原样）。要在 [admit]、[trimSeam] 之后调 */
    fun withCarry(text: String): String {
        if (carrySource.isEmpty()) return text
        val t = text.trimStart()
        if (tight(from)) return carrySource + (if (carryStop) "，" else "") + t
        val first = t.takeWhile { !it.isWhitespace() }
        // 句子中间接上来的第一个词：只有常见虚词才改小写（专名不能改）
        val head = if (first.isNotEmpty() && first[0].isUpperCase() && first.drop(1).none { it.isUpperCase() } && SeamMerge.isFunctionWord(first))
            first.take(1).lowercase() + first.drop(1) else first
        return (carrySource + " " + head + t.drop(first.length)).trim()
    }

    /** 最近一次切口去重怎么对上的（诊断用）：lcs / head1 / frag / dup1 / plain；没做过为 null */
    var lastSeam: String? = null
        private set

    var committedSource = ""
        private set
    var committedTranslation = ""
        private set
    /** 未定稿部分最近一次的识别结果、译文 */
    var openSource = ""
    var openTranslation = ""
    /** 未定稿部分最近一次按段切开的原文（和 [openSource] 对应） */
    var openPieces: List<String> = emptyList()
    /** 定稿部分最后几段原文（给后面的段当上文） */
    private val committedPieces = ArrayList<String>()
    /** 每段的译文缓存：上文 + 原文 → 译文 */
    private val memo = HashMap<String, String>()

    /** 最近一段话说到什么时候（毫秒）；按意思切的段用它算和下一段隔了多久 */
    var endMs = 0L
    /** 最近并进来的那段话说完的时刻（毫秒，nanoTime 口径；0 = 还没有），看新一句隔了多久用（D-012D） */
    @Volatile var heardToMs = 0L
    /**
     * 最近一段是在真停顿处切的（按意思切段的 pause-* 那几种：人至少停了 0.45 秒才下刀），不是话说到一半硬切的。
     * 中文这种段最后那片不留给下一段接（12-27 真机 cb24401：36 句接了 10 次，大多前一句已说完、中间停了 0.4～2.7 秒，
     * “就这这么多。”接上“这边还给你”后译文只剩后半句）。停在“还/不/然后”、主语代词这类收不住的字上的照样接（“…抱着回来还｜给我家亲戚了”）。
     * 回放两个真机包：cb24401 接 10 次→2 次（剩下两次都是真半句），3f091bd 中文 51 次→31 次。英语靠识别打的标点大小写判断，量过并上 84%，不动。
     */
    var endPaused = false
    /**
     * 最近一段是按意思切段判了句末才切的（SmartCut 的 sentence：句末小模型看草稿认定说完了）。中文这种段片尾用句号收住、
     * 结尾又收得住的不留给下一段（和 [endPaused] 一样）。12-29 真机 92d7847：31 段接了 9 次，8 次前一段是这样的整句，
     * “…这期我就来吐吐槽。”接上“那我们现在…”，句号被去掉、两句硬连着重翻，原来对的译文被换掉，等接续还卡了 12 秒。
     * 起因是切段时句末模型看的是带后文的草稿，接不接时 [SentenceJoin.joins] 只看定稿文字，两边说法不一；切段那边证据更足。
     */
    var endSentence = false

    /** 这一轮（一个气泡）已经并进来几段录音、一共多少采样 */
    var segments = 0
        private set
    var heardSamples = 0L
        private set

    /**
     * 这个气泡够长了，下一段话另起一个气泡（D-031L）：真机 12-23 一口气说十几分钟时一个气泡并进了 40 段，
     * 原文译文越拉越长、最新的话要滚很远才看到。到 [BUBBLE_SEGMENTS] 段或 [BUBBLE_SECONDS] 秒就不再并。
     */
    val full: Boolean get() = (segments >= BUBBLE_SEGMENTS || heardSamples >= BUBBLE_SECONDS.toLong() * SAMPLE_RATE) &&
        !(ends != null && segments < BUBBLE_SEGMENTS * 2 && openTail(openPieces.lastOrNull().orEmpty())) &&   // 正停在半句上：说完这句再换气泡
        // 按停顿切、用空格分词的语言（越、韩、俄、西葡法德等）一口气说太久被硬切开的：半句同样要留到下一段一起翻，换了气泡就留不成（D-022D）
        !(ends == null && holds && segments < BUBBLE_SEGMENTS * 2 && openCut.lastOrNull() == true)

    /**
     * 气泡满了也先别急着换：按意思切的段先把新的一段认出来，再看是不是接着上一句说的（[closes]，D-022D）。
     * 起因：12-31 真机 66eb58f 换了 11 次气泡，6 次换在一句话中间（“…too good?｜they just have way too many options…”），
     * 识别给半句也打句号，光看上一段看不出来；换了气泡半句就没法接，后半句单独翻意思就反了。最多 [BUBBLE_SEGMENTS]×2 段，不会一直拖。
     */
    val mayStay: Boolean get() = ends != null && segments < BUBBLE_SEGMENTS * 2

    /** 满了的气泡，听到下一段 [next]（隔了 [gapMs]）以后定：不是接着上一句说的就换气泡 */
    fun closes(next: String, gapMs: Long): Boolean = full && !(mayStay && continues(next, gapMs) && !lone(lastTail()))

    /** 最后一片里最后那一句（前面说完整的句子不算） */
    private fun lastTail(): String = tailOf(openPieces.lastOrNull().orEmpty()).second

    /** “Right.”“对。”这种一个词就收住的应声：后面接什么都不用留着重翻 */
    private fun lone(tail: String) = tail.isNotEmpty() && tail.last() in ".。！？?!" && if (tight(from)) tail.count { it.isLetterOrDigit() } <= 2 else words(tail) <= 1

    /** 按意思切的段：紧接着的一段 [next] 是不是接着最后那半句说的（留不留半句、换不换气泡都看它） */
    private fun continues(next: String, gapMs: Long): Boolean {
        val e = ends ?: return false
        val last = openPieces.lastOrNull().orEmpty()
        if (tight(from) && e.finished(last) && (endPaused || endSentence && endsStop(last))) return false
        return gapMs in -200 until SentenceJoin.MAX_GAP_MS && e.joins(last, next)
    }

    /**
     * 最后一截是不是停在半句上。用空格分词的语言（英语等）识别没打句末标点就算半句：12-31 真机 66eb58f
     * “Because you really cannot understand”结尾是实词、模型不敢说没完，被当成说完了，气泡满 4 段就换，
     * 这半截单独翻成“因为你真的无法理解。”，后面两截也翻乱。和 [SentenceJoin.joins] 英语“前面没句号就是同一句”一致。
     */
    private fun openTail(last: String): Boolean {
        val e = ends ?: return false
        val t = last.trimEnd()
        if (t.isEmpty()) return false
        if (!tight(from) && t.last() !in ".?!…\"'”’)") return true
        return e.open(t)
    }

    /** 未定稿的录音有几段（提前识别用它核对“前面几段”有没有变） */
    val openCount: Int get() = open.size

    /** 未定稿的录音（不含段间静音）一共多少采样 */
    val openSamples: Int get() = open.sumOf { it.size }

    /** 再来一段 [n] 个采样的录音时，要不要先把未定稿部分定稿 */
    fun wouldCommit(n: Int): Boolean =
        open.isNotEmpty() && (ends != null || openSamples + GAP_SAMPLES * open.size + n > maxOpenSamples)

    /**
     * 新的一段录音并进这一轮。需要时先把未定稿部分定稿（返回 true）。之后由调用方用 [windowAudio] 重新识别、写 [openSource]。
     * 按意思切的段传 [next]（这段识别出来的文字）和 [gapMs]（和上一段之间停了多久）：据此决定上一段最后那半句要不要留下来一起翻。
     */
    fun admit(samples: FloatArray, overlap: Int = 0, cut: Boolean = false, next: String = "", gapMs: Long = 0): Boolean {
        if (ends != null && openCut.isNotEmpty()) openCut[openCut.size - 1] = continues(next, gapMs)
        val ov = overlap.coerceIn(0, samples.size)
        val c = wouldCommit(samples.size - ov)
        if (c) commit()
        segments++
        heardSamples += samples.size - ov
        if (open.isEmpty()) {
            // 单独识别：带着开头那截重叠（识别模型听得到切口前的话），文字上再去重
            open.add(samples); tightOpen.add(false); openHeadOverlap = ov
        } else {
            // 和前面几段一起识别：重叠那截前面已经有了，去掉；紧挨着的不垫静音
            open.add(if (ov > 0) samples.copyOfRange(ov, samples.size) else samples); tightOpen.add(ov > 0)
        }
        openCut.add(cut)
        return c
    }

    /**
     * 未定稿部分的识别结果 [text] 开头如果带着切口前的重复（[openHeadOverlap]），按前面已经显示的原文把重复的词去掉。
     * 前面的原文不改（已经定稿或在上一个气泡里）。要在 [admit] 之后调。
     */
    fun trimSeam(text: String): String {
        if (openHeadOverlap <= 0 || tight(from)) return text
        val prev = (if (carrySource.isEmpty()) committedSource else "$committedSource $carrySource".trim()).ifBlank { seamTail }
        if (prev.isBlank()) return text
        val (rest, how) = SeamMerge.trimHead(prev, text, openHeadOverlap.toFloat() / SAMPLE_RATE)
        lastSeam = how
        return rest
    }

    /**
     * 按意思切的段：切片时还不知道下一段接着说，最后一片可能是“说完的一句 + 半句”连在一起翻的（识别给半句也打了句号）。
     * 现在知道要留半句了，把这片拆开，只留半句；译文按句子对着拆，句数对不上就不拆（整片够短时整片留着重翻，见 [commit]）。D-022D
     */
    private fun splitHeld() {
        if (ends == null || openCut.lastOrNull() != true || openPieces.size != openOuts.size || openPieces.isEmpty()) return
        val (head, tail) = tailOf(openPieces.last())
        if (head.isEmpty() || tail.isEmpty() || !shortTail(tail) || lone(tail)) return
        val (outHead, outTail) = splitAlike(openPieces.last(), openOuts.last(), from, to) ?: return
        openPieces = openPieces.dropLast(1) + head + tail
        openOuts = openOuts.dropLast(1) + outHead + outTail
    }

    /** 把未定稿部分定稿：原文、译文接到定稿部分后面，录音丢掉 */
    fun commit() {
        splitHeld()
        // 最后一段是硬切的、最后一片是没说完的半句（[splitOpen] 已经把它单独拆成一片）：这半句先不定稿，留给下一段
        val tail = openPieces.lastOrNull()?.trim().orEmpty()
        // 留着的半句接上来以后整片还是没说完，不再往下接（12-27 真机一连接了三段，越接越长、译文换了又换）
        val chained = carrySource.isNotEmpty() && tail.startsWith(carrySource)
        val hold = holds && openCut.lastOrNull() == true && tail.isNotEmpty() && openPieces.size == openOuts.size &&
            (tailOf(tail).first.isEmpty() || ends != null && !lone(lastTail())) && shortTail(tail) && !chained
        val keepPieces = if (hold) openPieces.dropLast(1) else openPieces
        val keepOuts = if (hold) openOuts.dropLast(1) else openOuts
        committedPieces.addAll(keepPieces.filter { it.isNotBlank() }.ifEmpty { if (hold) emptyList() else listOfNotNull(openSource.takeIf { it.isNotBlank() }) })
        while (committedPieces.size > CONTEXT_PIECES) committedPieces.removeAt(0)
        memo.clear()
        if (hold) {
            committedParas.addAll(keepPieces.zip(keepOuts) { a, b -> Para(a, b) })
            val src = keepPieces.filter { it.isNotBlank() }.joinToString(if (tight(from)) "" else " ")
            if (src.isNotEmpty()) { committedSource = joinSource(committedSource, src); realStop = true }
            committedTranslation = keepOuts.fold(committedTranslation) { acc, t -> joinTranslation(acc, t, to) }
            carrySource = if (ends != null) tail.trimEnd('.', ' ', '?', '!', '…', ',', '。', '！', '？', '，', '、') else tail.trimEnd('.', ' ')
            carryStop = tight(from) && ends != null && endsStop(tail) && ends.finished(tail)
            carryOut = openOuts.last()
        } else {
            committedParas.addAll(openParas(openPieces, openOuts))
            committedSource = joinSource(committedSource, openSource)
            realStop = false
            committedTranslation = joinTranslation(committedTranslation, openTranslation, to)
            carrySource = ""
            carryOut = ""
            carryStop = false
        }
        openPieces = emptyList()
        openOuts = emptyList()
        cutBeforeOpen = openCut.lastOrNull() ?: false
        open.clear()
        openCut.clear()
        tightOpen.clear()
        openHeadOverlap = 0
        openSource = ""
        openTranslation = ""
    }

    /**
     * 未定稿部分新的整轮识别结果 [text] 按段切开：上一次切好的几段（新的一段刚并进来时）对齐过去，最后一段是新来的。
     * 第一段、或刚定稿过时就是一整段。不改动本对象（调用方确认用上后写 [openPieces]）。
     * [pendingSegments]：还没 [admit] 进来、但正式那路会先并进来的录音段数（停顿时提前打分按并进来以后的样子切，D-020）。
     */
    fun splitOpen(text: String, pendingSegments: Int = 0): List<String> {
        val base = if (openPieces.isEmpty() || open.size + pendingSegments <= 1) listOf(text.trim())
        else splitLike(text, openPieces, from).filter { it.isNotEmpty() }.ifEmpty { listOf(text.trim()) }
        // 最新一段是硬切的（D-033L 第 3 步）：最后一片里说完整的句子和后面没说完的半句拆开，半句单独一片（定稿时留给下一段，见 [commit]）
        if (!holds || pendingSegments != 0 || openCut.lastOrNull() != true) return base
        val (head, tail) = tailOf(base.last())
        return if (head.isNotEmpty() && tail.isNotEmpty() && shortTail(tail)) base.dropLast(1) + head + tail else base
    }

    /** 整轮重识别结果过一遍把关（见 [keepStable]）：已经显示过的几段里变差的换回旧的 */
    fun steady(text: String): String {
        // 第一片前面接着上一段留下的半句时，那半句不在这次重识别的录音里：比对前先去掉
        val prev = if (carrySource.isNotEmpty() && openPieces.isNotEmpty())
            listOf(openPieces[0].removePrefix(carrySource).trimStart().removePrefix("，")) + openPieces.drop(1) else openPieces
        return keepStable(text, prev, from)
    }

    /** 第 [i] 段要带的上文：前面最多 [CONTEXT_PIECES] 段原文（含定稿部分最后几段），各留结尾 */
    fun contextFor(pieces: List<String>, i: Int): List<String> {
        val before = committedPieces + pieces.subList(0, i)
        return before.filter { it.isNotBlank() }.takeLast(CONTEXT_PIECES).map { tail(it, from) }
    }

    /**
     * 第 [i] 段是不是接着硬切的上一段说的（D-007E 拼接再截）：是就返回上一段原文（翻译时取它最后一句接上），否则 null。
     * 只管未定稿部分第一段（英语等整轮窗口 10 秒、硬切 12 秒，硬切后的段总是先把前面定稿）。
     */
    fun seamFor(pieces: List<String>, i: Int): String? = when {
        i != 0 || pieces.isEmpty() || ends != null -> null
        // 上一段的半句已经接在这一片前面了（D-033L 第 3 步），不用再拼
        carrySource.isNotEmpty() -> null
        cutBeforeOpen -> committedPieces.lastOrNull()?.takeIf { it.isNotBlank() }
        // 这一轮紧接着上一个气泡的必切点（D-033L 切口重叠），上一个气泡最后一句就是被切开的前半截
        tailCut && committedPieces.isEmpty() -> seamTail.takeIf { it.isNotBlank() }
        else -> null
    }

    private fun key(piece: String, ctx: List<String>) = ctx.joinToString("\u0001") + "\u0002" + piece

    /** 这段原文 + 上文翻过就返回上次的译文 */
    fun cached(piece: String, ctx: List<String>): String? = memo[key(piece, ctx)]

    fun remember(piece: String, ctx: List<String>, translation: String) {
        if (memo.size > 64) memo.clear()
        memo[key(piece, ctx)] = translation
    }

    /** 未定稿的几段录音拼成一段（段间垫 0.2 秒静音），整体重新识别用 */
    fun windowAudio(): FloatArray = concat(open, tightOpen)

    /**
     * 提前识别用：如果现在再来 [samples] 这一段，要一起识别的录音是哪些（不改动本对象）。
     * 会触发定稿时只有这一段本身。
     */
    fun peekWindow(samples: FloatArray, overlap: Int = 0): FloatArray {
        val ov = overlap.coerceIn(0, samples.size)
        if (open.isEmpty() || wouldCommit(samples.size - ov)) return samples
        return concat(open + listOf(if (ov > 0) samples.copyOfRange(ov, samples.size) else samples), tightOpen + (ov > 0))
    }

    /** 未定稿部分各段的译文（和 [openPieces] 一一对应；联网整段翻的没有，留空） */
    var openOuts: List<String> = emptyList()
    private val committedParas = ArrayList<Para>()

    private fun openParas(pieces: List<String>, outs: List<String>): List<Para> = when {
        pieces.isNotEmpty() && pieces.size == outs.size -> pieces.zip(outs) { a, b -> Para(a, b) }
        openSource.isBlank() -> emptyList()
        else -> listOf(Para(openSource, openTranslation))
    }

    /** 整轮话一小段一小段的原文和译文（R69）：定稿的 + 未定稿的（翻译中途传正在翻的 [pieces]、[outs]） */
    fun paras(pieces: List<String> = openPieces, outs: List<String> = openOuts): List<Para> = committedParas + openParas(pieces, outs)

    /** 整句原文：定稿 + 未定稿 */
    fun source(open: String = openSource): String = joinSource(committedSource, open)

    /** 整句译文：定稿 + 未定稿（[open] 是未定稿部分当前的译文，翻译中途是半截） */
    fun translation(open: String = openTranslation): String = joinTranslation(committedTranslation, open, to)

    /** 带给翻译的上文：定稿原文的结尾；还没有定稿部分时为 null */
    fun contextLine(): String? = committedSource.takeIf { it.isNotBlank() }?.let { tail(it, from) }

    private fun concat(parts: List<FloatArray>, tightTo: List<Boolean>): FloatArray {
        if (parts.size == 1) return parts[0]
        val out = FloatArray(parts.sumOf { it.size } + GAP_SAMPLES * (1 until parts.size).count { !tightTo[it] })
        var o = 0
        parts.forEachIndexed { i, p ->
            if (i > 0 && !tightTo[i]) o += GAP_SAMPLES
            p.copyInto(out, o)
            o += p.size
        }
        return out
    }
}
