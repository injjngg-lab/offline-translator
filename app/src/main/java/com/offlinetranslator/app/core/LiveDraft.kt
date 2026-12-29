package com.offlinetranslator.app.core

/**
 * 边说边出草稿（R68，用户 12-22：“一大段，哪怕没停顿切出来是否也能边听边翻译，停顿处再给出准确这段”
 * “在保证准确，自然，流畅的情况下尽量做到同声传译”）的纯逻辑：一段还没切出来的话，隔一会儿重识别一次，
 * [feed] 进来；两次一致的开头（[LiveCaption.GrayAgreement]）才显示、才拿去翻。
 *
 * 译文怎么不乱跳：整句每次重翻，小模型连开头都会改（改写率 107～220%，tests/speech_e2e/draft_bench.py）。
 * 这里把稳定原文按标点切成小半句（[clauses]）：说完的小半句只翻一次就固定，只有最后没说完的尾巴会重翻，
 * 界面上尾巴更淡。停顿处由正式流程换成整轮重识别、带前文翻的准确版。
 */
class LiveDraft(
    val from: Lang, val to: Lang,
    /** 小半句至少多少字/词才固定；太短的单独翻容易翻错 */
    private val clauseUnits: Int = minUnits(from),
    /** 在哪些标点断，默认按语言（[breaksFor]） */
    private val breaks: String = breaksFor(from),
    /** 紧跟模式（实时字幕设置可选）：没说完的尾巴不等两次识别一致就翻，译文落后更少，淡色部分跳得多 */
    private val eager: Boolean = false,
    /** 只出定下来的（R72）：没说完的尾巴不翻也不显示，译文只有说完的小半句，出来了就不再改 */
    private val steady: Boolean = false,
    /**
     * I2（D-038L）：只出定下来的时，两次一致的原文整段交出去、译文按小模型注意力只定原文撑得住的那截（[putAligned]），
     * 不等标点断出小半句。调用方翻不了（成人语境等）时 [dropAlign] 改回按小半句。
     */
    align: Boolean = false,
) {
    var aligning = align && steady
        private set
    /** I2：已定下（已上屏）的草稿译文、上次交出去时原文有多少字/词 */
    private var alignTr = ""
    private var alignAsked = 0

    private val agree = LiveCaption.GrayAgreement(from.code)
    private val fixedSource = ArrayList<String>()
    private val fixedTranslation = ArrayList<String>()
    private var tailTranslation = ""
    /** [tailTranslation] 是哪截原文翻的（调用方交了才有） */
    private var tailSource = ""
    /** 尾巴上一次的译文、这次要不要只显示两次一致的开头（见 [putTail]） */
    private var tailBefore = ""
    private var tailLong = false
    private var tailUnits = 0
    /** 已经交给调用方、还没翻回来的小半句有多少字/词 */
    private var takenUnits = 0
    /** 只出定下来的：已经交出去翻的话（一个个字/词，不带标点），和上一次识别的全文 */
    private val handed = ArrayList<String>()
    private var before = ""

    /** 两次一致、可以显示的原文 */
    var source = ""
        private set

    /** 最近一次识别的全文（没等两次一致）：对话页原文直接显示它，说到哪显示到哪；末尾几个字下一次可能会变 */
    var latest = ""
        private set
    private var held = 0

    /** 屏幕上现在显示的原文（一个个字/词）：除了最后几个，后面的识别回头改它时不跟着改，停顿处由准确版统一换（D-001D 跳动） */
    private var shownToks: List<String> = emptyList()

    /**
     * 屏幕上的原文 = 已显示的（去掉最后 [softTail] 个）+ 这次识别在它后面的部分（D-001D，12-26 模拟器逐下记录：英语原文跳动大头是
     * 识别每半秒重认一次、前面几个词在两种认法之间来回换，如 chief then called / chieftain called，第一版只钉“两次一致”的开头，
     * 来回换的那几个词从来不一致，钉不住，复测没减少）。最新的几个词照旧马上显示、还能变（R77），更早显示出去的不再回头改。
     * 这次识别第一块就和屏幕上的对不上：当成换了窗口，从这次识别重新开始；明显比屏幕上的短也照这次的（缩不缩由 feed 的 HOLD 管）。
     */
    private fun pin(now: String): String {
        val cur = LiveCaption.tokens(now, from.code)
        val keep = (shownToks.size - softTail).coerceAtLeast(0)
        fun take(): String { shownToks = cur; return now }
        if (keep == 0 || cur.isEmpty()) return take()
        // 只是开头那个字换了认法（啊熊出没 → 哦熊出没，中文 278 段里 80 次）：后面大半还一样就照旧钉住，不整段重来（D-013D）
        if (LiveCaption.key(cur[0]) != LiveCaption.key(shownToks[0]) && !alike(shownToks, cur)) return take()
        if (cur.size < keep) return take()   // 明显变短：照这次的，缩不缩交给下面 feed 里的 HOLD（短一拍先不缩）
        // 已显示部分（去掉软尾巴）在这次识别里接到哪：先找它最后两块，找不到找最后一块，几处都有取离预期位置最近的；都没有按块数对齐
        val head = shownToks.subList(0, keep)
        fun find(n: Int): Int? {
            if (keep < n) return null
            val tail = head.takeLast(n).map { LiveCaption.key(it) }
            return (0..cur.size - n).filter { k -> tail.indices.all { LiveCaption.key(cur[k + it]) == tail[it] } }
                .map { it + n }.minByOrNull { kotlin.math.abs(it - keep) }
        }
        val at = find(2) ?: find(1) ?: minOf(keep, cur.size)
        shownToks = head + cur.subList(at, cur.size)
        return shownToks.joinToString("").trim()
    }

    /** 按顺序对得上的字占屏幕上的一半以上 */
    private fun alike(a: List<String>, b: List<String>): Boolean {
        val x = a.map { LiveCaption.key(it) }
        val y = b.map { LiveCaption.key(it) }
        val row = IntArray(y.size + 1)
        for (k in x) {
            var diag = 0
            for (j in y.indices) {
                val up = row[j + 1]
                row[j + 1] = if (k == y[j]) diag + 1 else maxOf(up, row[j])
                diag = up
            }
        }
        return row[y.size] * 2 >= x.size
    }

    /** 这一拍还藏着末尾几个字的识别全文；没藏就空 */
    private var hidden = ""

    /** 这段切出去了、不会再有下一拍：藏着的末尾几个字也显示出来，免得和下一段之间缺一两个字，等准确版才补上 */
    fun reveal() {
        if (hidden.isEmpty()) return
        val all = pin(hidden)
        if (units(all) >= units(latest)) latest = all
        hidden = ""
    }

    /** 去掉末尾 [n] 个字/词（[com.offlinetranslator.app.asr.FreshTail]） */
    private fun hideFresh(text: String, n: Int): String {
        if (n <= 0) return text
        val toks = LiveCaption.tokens(text, from.code)
        var left = n
        var end = toks.size
        while (end > 0 && left > 0) if (LiveCaption.key(toks[--end]).isNotEmpty()) left--
        return toks.subList(0, end).joinToString("").trim()
    }

    /** 最后多少块还能跟着识别变：按字算的语言一块一个字，留多几块 */
    private val softTail = if (from.code in LiveCaption.CHAR_LANGS) 4 else 2
    private val alignStep = if (from.code in LiveCaption.CHAR_LANGS) 2 else 1

    /** 下一步要翻的：[fixed] = 新说完的小半句（翻完用 [putFixed]），[tail] = 没说完的尾巴（用 [putTail]）；没有就空 */
    class Todo(val fixed: List<String>, val tail: String, val aligned: String = "")

    /**
     * 喂一次重识别结果；返回要翻什么。原文没变长、也没有新小半句时尾巴为空（不白翻）。
     * [settled]：拿去翻的只看这截（发热方案 A：吵时英语草稿 Nano 核过的那截，后面小模型的尾巴只显示不翻）；默认整段。
     * [fresh]：末尾几个字/词刚说出口，先不显示（只管显示的原文 [latest]，不管翻译）。
     */
    fun feed(text: String, settled: String = text, fresh: Int = 0): Todo {
        source = agree.feed(settled).first
        // 只涨不缩（D-030L，真机录屏 172 秒里已显示的字缩回去 25 次）：这次识别比屏幕上的短（常是末尾几个词这一拍没认出来），
        // 先留着上一次的，最多留 [HOLD] 拍（约 1 秒）；还是短就认它（说话人确实改口了，或上一次多认了）
        hidden = if (fresh > 0) text.trim() else ""
        val now = hideFresh(text.trim(), fresh).let { if (it.isEmpty()) latest else pin(it) }
        if (units(now) < units(latest) && held < HOLD) {
            held++
        } else {
            latest = now
            held = 0
        }
        if (aligning) {
            // I2：原文每多 [ALIGN_STEP] 个字/词才再问一次（没长就不白翻，省电）
            before = settled
            val n = units(source)
            if (n < ALIGN_MIN || n - alignAsked < alignStep) return Todo(emptyList(), "")
            alignAsked = n
            return Todo(emptyList(), "", source)
        }
        if (steady) {
            // 只看已经交出去的话之后的部分，连着两次识别一致的开头才算定下来（D-028L）。原来要整段从头一致：
            // 长段里识别每次都会回头改前面一两个词，“一致的开头”就卡住不长，真机上中文最长 17 秒不动
            val cur = LiveCaption.tokens(restAfter(settled, handed), from.code)
            val n = LiveCaption.agree(LiveCaption.tokens(restAfter(before, handed), from.code), cur).second
            before = settled
            val piece = steadyPiece(cur.subList(0, n).joinToString("").trim())
            if (piece.isEmpty()) return Todo(emptyList(), "")
            takenUnits += units(piece)
            handed.addAll(bare(piece))
            return Todo(listOf(piece), "")
        }
        val (done, tail) = clauses(source, from, clauseUnits, breaks)
        // 识别回头改了已经固定的部分（日语真人对话里原文有两成多会被改）：固定的不动，停顿处会换准确版。
        // 新的小半句按“说到第几个字”来认，不按第几句：前面的断句变了也不会把同一句再翻一遍或漏掉一句
        val covered = fixedSource.sumOf { units(it) } + takenUnits
        var pos = 0
        val fresh = done.filter { c ->
            val n = units(c)
            val mid = pos + n / 2
            pos += n
            mid >= covered
        }
        // 交出去翻的小半句先记上（翻完 putFixed 时销账）：调用方另起一路慢慢翻时，下一次识别不会把同一句再交一遍
        takenUnits += fresh.sumOf { units(it) }
        if (eager) {
            // 紧跟：尾巴不等两次一致，直接拿这一次识别里已固定部分之后的话去翻（更早出，但淡色部分更会变）
            val raw = rawTail(settled, fixedSource.sumOf { units(it) } + takenUnits)
            val n = units(raw)
            val go = n >= maxOf(1, clauseUnits / 2) && n != tailUnits
            if (fresh.isNotEmpty() || go) tailUnits = if (go) n else 0
            return Todo(fresh, if (go) raw else "")
        }
        val units = units(tail)
        val grown = fresh.isNotEmpty() || units - tailUnits >= clauseUnits / 2
        val go = grown && units >= clauseUnits / 2
        if (fresh.isNotEmpty() || go) tailUnits = if (go) units else 0
        return Todo(fresh, if (go) tail else "")
    }

    /**
     * 只出定下来的（R72）时下一截要翻的：[rest] = 两次识别一致的原文里、还没交出去的部分，到最后一个够长的标点为止
     * （原文已经是两次一致的，末尾的标点不是识别给没说完的话硬加的，不用再等后面有字）；
     * 一直没有标点又很长（[FORCE] 倍小半句）就整截交出去，免得译文十几秒不动。日语、韩语只在句末断，不硬切（动词在句尾）。
     * 第一次云端实测（不硬切、等标点后有字）：英语开口 7.5 秒才出译文，所以加这两条。
     */
    private fun steadyPiece(rest: String): String {
        if (rest.isEmpty()) return ""
        val toks = LiveCaption.tokens(rest, from.code)
        var n = 0
        var cut = -1
        for ((i, t) in toks.withIndex()) {
            if (LiveCaption.key(t).isNotEmpty()) n++
            val end = t.trim().lastOrNull() ?: continue
            if (end in breaks && n >= clauseUnits) cut = i
        }
        if (cut >= 0) return toks.subList(0, cut + 1).joinToString("").trim()
        return if (breaks != SENTENCE_BREAKS && n >= clauseUnits * FORCE) rest else ""
    }

    /** 这一次识别结果里，前 [skip] 个字/词之后的部分（开头的标点去掉） */
    private fun rawTail(text: String, skip: Int): String {
        val toks = LiveCaption.tokens(text, from.code)
        var n = 0
        var i = 0
        while (i < toks.size && (n < skip || LiveCaption.key(toks[i]).isEmpty())) {
            if (LiveCaption.key(toks[i]).isNotEmpty()) n++
            i++
        }
        return toks.subList(i, toks.size).joinToString("").trim()
    }

    /**
     * 这一次识别结果里，[done]（已经固定/交出去的话，一个个字/词）之后的部分。识别每次重来，前面可能多一个词少一个词，
     * 按“第几个词”硬数会数错位（真机上小段的分界来回跳、重复半句、丢半句）：先在数到的位置前后 [SLACK] 个词里找 [done] 的最后
     * [ANCHOR] 个词，找到就从它后面开始，找不到才按个数数。
     */
    private fun restAfter(text: String, done: List<String>): String {
        val toks = LiveCaption.tokens(text, from.code)
        val at = ArrayList<Int>()
        val keys = ArrayList<String>()
        for ((i, t) in toks.withIndex()) {
            val k = LiveCaption.key(t)
            if (k.isNotEmpty()) { at.add(i); keys.add(k) }
        }
        var start = minOf(done.size, keys.size)
        val a = minOf(ANCHOR, done.size)
        if (a > 0) {
            search@ for (d in 0..SLACK) {
                for (p in if (d == 0) listOf(done.size) else listOf(done.size - d, done.size + d)) {
                    if (p < a || p > keys.size) continue
                    if ((0 until a).all { keys[p - a + it] == done[done.size - a + it] }) { start = p; break@search }
                }
            }
        }
        val i = if (start < at.size) at[start] else toks.size
        return toks.subList(i, toks.size).joinToString("").trim()
    }

    /** I2：已定下的草稿译文（交给小模型当固定开头） */
    fun alignedSoFar(): String = alignTr

    /** I2：小模型这次定下的一截接在已上屏的后面 */
    fun putAligned(more: String) {
        if (!aligning || more.isBlank()) return
        alignTr = TurnWindow.joinTranslation(alignTr, more.trim(), to)
    }

    /** I2：这一段改回按小半句翻（已定下的作废，从头按小半句交） */
    fun dropAlign() {
        aligning = false
        alignTr = ""
        alignAsked = 0
    }

    fun putFixed(clause: String, translation: String) {
        takenUnits = (takenUnits - units(clause)).coerceAtLeast(0)
        fixedSource.add(clause)
        fixedTranslation.add(translation.trim())
        tailTranslation = ""
        tailSource = ""
        tailBefore = ""
    }

    /**
     * 尾巴的译文。尾巴短时直接显示（淡色）；尾巴长了（识别不出标点的语言，如越南语，一直断不出小半句）整截每次重翻会大段乱跳
     * （越南语实测改写率 107%），这时只显示和上一次译文一致的开头（改写率 10%）。
     */
    fun putTail(translation: String, source: String = "") {
        tailBefore = tailTranslation
        tailTranslation = translation.trim()
        tailSource = source.trim()
        tailLong = tailUnits > clauseUnits * LONG_TAIL
    }

    private fun shownTail(): String {
        if (!tailLong) return tailTranslation
        val a = LiveCaption.tokens(tailBefore, to.code)
        val b = LiveCaption.tokens(tailTranslation, to.code)
        return b.subList(0, LiveCaption.agree(a, b).second).joinToString("").trim()
    }

    /**
     * 收尾：定稿原文 [text] 切成同样的小半句，开头和已固定的一样（不计标点）就沿用那句译文，其余译文为 null、由调用方翻。
     * 这样定稿时只补没翻的和识别改了的，前面固定的不再跳一次。
     */
    fun finish(text: String, withTail: Boolean = false): List<Pair<String, String?>> {
        val (done, tail) = clauses(text, from, clauseUnits, breaks)
        val all = if (tail.isEmpty()) done else done + tail
        var same = true
        val out = all.mapIndexed { i, c ->
            same = same && i < fixedSource.size && sameText(fixedSource[i], c)
            c to if (same) fixedTranslation[i].ifEmpty { null } else null
        }
        // [withTail]：沿用的小半句后面剩下的，和草稿最后翻过的那截尾巴原文一样（不计标点）：尾巴译文也沿用（D-001D，
        // 模拟器中文一句一段时没有固定的小半句，跳动全是整句尾巴译文被准确版换掉措辞，如 hours are from 9 a.m. → hours: 9 a.m.）
        val kept = out.takeWhile { it.second != null }.size
        if (!withTail || kept == out.size || tailSource.isEmpty() || tailTranslation.isEmpty()) return out
        val rest = out.drop(kept).map { it.first }
        if (rest.flatMap { bare(it) } != bare(tailSource) || innerPunct(rest.joinToString(" ")) != innerPunct(tailSource) ||
            asks(rest.joinToString(" ")) != asks(tailSource)) return out
        return out.take(kept) + (rest.joinToString(if (from.code in LiveCaption.CHAR_LANGS) "" else " ") to tailTranslation)
    }

    private fun bare(t: String) = LiveCaption.tokens(t, from.code).map { LiveCaption.key(it) }.filter { it.isNotEmpty() }

    /**
     * 字一样、句中的标点也一样才沿用草稿译文。句末的标点一般不算，但一边是问号、一边不是要算（D-001VN）：
     * 越南语草稿不带标点、定稿补了标点，“…không”草稿译成陈述句，定稿是“…không?”，沿用就把问句丢了。
     */
    private fun sameText(a: String, b: String) = bare(a) == bare(b) && innerPunct(a) == innerPunct(b) && asks(a) == asks(b)

    /**
     * I1（12-27）：接着已上屏的草稿译文往下翻。返回（已固定的原文，已固定的译文）：调用方把它当固定开头交给小模型，
     * 新的小半句/尾巴只续写后面，已上屏的不变；没有固定的、或太长（只带最近 [FOLLOW_UNITS] 字/词以内的几句）返回 null。
     * 原文末尾已经带好和新一截之间的分隔（按字算的语言不加空格）。
     */
    fun follow(): Pair<String, String>? {
        if (!FOLLOW || fixedSource.isEmpty()) return null
        var n = 0
        var k = fixedSource.size
        while (k > 0 && n + units(fixedSource[k - 1]) <= FOLLOW_UNITS) { n += units(fixedSource[k - 1]); k-- }
        if (k == fixedSource.size || fixedTranslation.subList(k, fixedSource.size).any { it.isBlank() }) return null
        val sep = if (from.code in LiveCaption.CHAR_LANGS) "" else " "
        val src = fixedSource.subList(k, fixedSource.size).joinToString(sep) { it.trim() } + sep
        val tr = fixedTranslation.subList(k, fixedSource.size).fold("") { a, t -> TurnWindow.joinTranslation(a, t, to) }
        return src to tr
    }

    /** 目前的译文：（全文，末尾多少个字符是还会变的尾巴） */
    fun translation(): Pair<String, Int> {
        if (aligning) return alignTr to 0
        val head = fixedTranslation.fold("") { a, t -> TurnWindow.joinTranslation(a, t, to) }
        val tail = if (steady) "" else shownTail()
        val all = TurnWindow.joinTranslation(head, tail, to)
        return all to minOf(all.length, tail.length)
    }

    /**
     * 一小段一小段对应着的原文和译文（R69/R74：长段说话过程中也要原文挨着自己的译文，不是一整块原文加一整块译文）：
     * 每个说完的小半句配它固定下来的译文，[shown]（屏幕上显示的原文）里剩下还没翻的接在最后。
     */
    fun paras(shown: String): List<Para> {
        if (aligning) return if (shown.isBlank() && alignTr.isEmpty()) emptyList() else listOf(Para(shown, alignTr))
        val out = ArrayList<Para>()
        for (i in fixedSource.indices) out.add(Para(fixedSource[i], fixedTranslation[i]))
        val rest = restAfter(shown, fixedSource.flatMap { bare(it) })
        val tail = if (steady) "" else shownTail()
        if (rest.isNotEmpty() || tail.isNotEmpty()) out.add(Para(rest, tail))
        return out
    }

    private fun units(t: String) = LiveCaption.tokens(t, from.code).count { LiveCaption.key(it).isNotEmpty() }

    companion object {
        private val PUNCT = Regex("[,，、;；:：.。!！?？]")
        private val END = Regex("[\\s,，、;；:：.。!！?？…\"'”’」』）)]+$")
        private val DECIMAL = Regex("(?<=\\d)[.,](?=\\d)")
        /**
         * 句中的标点（全角半角算同一个，句末的、数字里的小数点/千分位不算）。12-28 真机 b70b46e：草稿听成
         * “because he isn't, a young dancer”（多一个逗号）翻成“他不是，只是个年轻的舞者”，准确版去掉了逗号，
         * 可字一样就沿用了草稿译文，否定被翻反。逗号会改意思（D-012E 同类），标点不同就重翻。
         */
        /** 这段话是不是以问号收尾（后面跟着引号、括号也算） */
        fun asks(t: String): Boolean = t.trim().trimEnd('"', '”', '’', '\'', ')', '）', '」', '』').let { it.endsWith("?") || it.endsWith("？") }

        fun innerPunct(t: String): String = PUNCT.findAll(DECIMAL.replace(END.replace(t.trim(), ""), "")).joinToString("") {
            when (it.value) { "，", "、" -> ","; "；" -> ";"; "：" -> ":"; "。" -> "."; "！" -> "!"; "？" -> "?"; else -> it.value }
        }

        /** 小半句至少多少字（按字算的语言）/词 */
        fun minUnits(lang: Lang): Int = if (lang.code in LiveCaption.CHAR_LANGS) 8 else 4

        /** I1：新一截草稿接着已上屏的草稿译文续翻（[follow]），离线回放见交付记录 D-038L */
        @Volatile var FOLLOW = true
        /** I1：续翻时最多带多少字/词的已固定原文（中文按字、英文按词，约两三个小半句） */
        const val FOLLOW_UNITS = 40

        /** I2：原文至少多少字/词才开始问（太短小模型常停在第一个词前，白算） */
        const val ALIGN_MIN = 2

        /** I2：只出一截的英文等译文最后一个词可能是半个（没有标点收尾就去掉）；中文等按字的不用 */
        fun alignSafe(out: String, to: Lang): String {
            val t = out.trim()
            if (t.isEmpty() || to.code in LiveCaption.CHAR_LANGS) return t
            if (t.last() in ".,?!;:") return t
            val i = t.lastIndexOf(' ')
            return if (i < 0) "" else t.substring(0, i).trimEnd()
        }

        /** 最近一次识别比已显示的短时，已显示的最多留几拍 */
        const val HOLD = 2

        /** 对位用：认已固定部分的最后几个词，在数到的位置前后几个词里找 */
        const val ANCHOR = 3
        const val SLACK = 6

        /** 尾巴超过小半句下限的几倍算长 */
        const val LONG_TAIL = 2

        /** 只出定下来的：没有标点的一截到小半句下限的几倍就整截交出去翻 */
        const val FORCE = 2   // 3 时英语译文最长 7.6～8.5 秒不动（12 个词没标点才交），改 2（8 个词 / 16 个字）

        /** 只在句末断 */
        const val SENTENCE_BREAKS = "。？！?!؟"   // ؟ 是阿拉伯文问号

        /**
         * 日语、韩语动词在句尾，逗号处的半句单独翻会把主语宾语弄反：日语真人媒体流 294 句，按逗号断有 85 句定稿译文和整句翻的不一样，
         * 只在句末断是 11 句，首次出译文一样早（tests/media_cap/reports/caption-mt-2026-12-22.md）。其他语言逗号也断。
         */
        fun breaksFor(lang: Lang): String = if (lang == Lang.JA || lang == Lang.KO) SENTENCE_BREAKS else BREAKS

        const val BREAKS = "，。？！；、,.?!;:؟،؛"   // 后三个是阿拉伯文问号、逗号、分号

        /**
         * 稳定原文切成（说完的小半句…，没说完的尾巴），同 draft_bench.clauses：遇到标点、这截够长、
         * 而且标点后面还有字才断——最后一个标点常常是识别模型给没说完的话硬加的。
         */
        fun clauses(text: String, lang: Lang, min: Int = minUnits(lang), breaks: String = breaksFor(lang)): Pair<List<String>, String> {
            val toks = LiveCaption.tokens(text, lang.code)
            val solid = toks.map { LiveCaption.key(it).isNotEmpty() }
            val lastSolid = solid.lastIndexOf(true)
            val out = ArrayList<String>()
            val cur = StringBuilder()
            var n = 0
            for ((i, t) in toks.withIndex()) {
                cur.append(t)
                if (solid[i]) n++
                val end = t.trim().lastOrNull() ?: continue
                if (end in breaks && n >= min && i < lastSolid) {
                    out.add(cur.toString().trim())
                    cur.setLength(0)
                    n = 0
                }
            }
            return out to cur.toString().trim()
        }
    }
}
