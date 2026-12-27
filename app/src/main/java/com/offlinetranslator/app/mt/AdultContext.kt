package com.offlinetranslator.app.mt

import com.offlinetranslator.app.core.Lang
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext

/**
 * 成人语境：一句话本身有明确的成人说法，或紧接在这样的话后面、看上去仍是同一场亲密对话，才按成人场景翻译。
 * 这时翻译会：
 * - 启用词表里只在成人语境才可靠的说法（爸爸→daddy、套→condom、好深、张嘴……，见 TermGlossary）；
 * 提示词本身和普通对话一样（D-011 起不再加“像母语者在床上那样说”的语气引导：实测它让高质量档夸大、加戏——
 * 普通句加 fucking/卧槽、句末加“啊”、凭空加 babe——地道的说法其实来自术语表；用户 12-17：“成人内容要忠实：不拒译、不夸大、不加戏”）。
 *
 * 普通对话绝不能被带偏（真机上出过：成人对话后念机场广播，被翻成“20岁及以上的情侣们”）。所以“跟着前文算”有严格条件：
 * - 这句有只在成人语境才算数的说法（@ / ~）：最近 [WINDOW_TURNS] 句、[WINDOW_MS] 内出现过明确成人说法才算；
 *   长句（超过 [LONG_UNITS] 个字）要有两处这样的说法才算，免得一大段普通话里碰巧一个多义词就被带进去；
 * - 这句什么成人说法都没有：只有短句、紧跟在成人的话后面（[HOT_MS] 内、连续不超过 [HOT_TURNS] 句）才算；
 * - 这句什么成人说法都没有而且是长句：说明话题已经换了，不算，并且立刻退出成人语境；
 * - 一大段话（超过 [PASSAGE_UNITS] 个字，手动结束录音时常见）自己没有明确成人说法：不跟着前文算。
 *   真机 12-14：一整段约会闲聊里有 come over、flirting 两个多义说法，被带进成人语境，“Good, sit.”翻成“乖孩子”；
 * - 换了语言对、清空对话也退出（[reset]）。
 * 设置里可改成“始终按亲密对话翻译”。
 *
 * **亲密模式**（R52，用户 12-21：“软件默认普通场景不进入成人向，打开亲密模式才优先成人向”）：[mode] 关（App 默认）时
 * 上面这些跨句规则、热度、看上下文的打分都不用：只有这句话本身是词表认定的明确成人话（且不是“冷启动一句普通话里冒出一个成人词”）
 * 才按成人处理——这样对方明说的成人话照样忠实翻（R37），普通对话一句都不会被带进去，多义词一律按普通意思。
 * 同日用户同意并成一个开关：亲密模式开 = 原来的“始终按亲密对话翻译”（[always]），从第一句起就按成人语境，不等自动判断；
 * 下面的自动进入规则（热度、看上下文的打分）App 里暂时用不到，留着对照实现和测试（以后要“自动判断”档时直接用）。
 *
 * 词表认不出的（没有直白词的暗示句、只含撞车词的床上短句）靠“热度”（D-005）：
 * 每句话由 [IntimacyScorer] 打一个校准分 c，e = [HEAT_CAP_POS]（词表认定是成人话）或 c − [HEAT_OFF]（夹在 ±上限之间）；
 * 热度 h = [HEAT_LAMBDA]·h + e（夹在 0 和 [HEAT_CAP_POS] 之间，聊得再久也不会越积越高，话题一换马上能退出），h 超过 [HEAT_THETA] 这句就按成人语境翻。
 * 词表没认定的话，单独一句最多加 [HEAT_CAP_LINE]（进不去，至少要连着两句有意思的话），除非分数高到 [HEAT_SINGLE]；
 * 明显的普通话是负分，会把热度拉下来。和上面的词表规则是“或”的关系。
 * 反过来也用它把关：对话还没热起来时，词表认定的成人话如果整句分数低于 [HEAT_DOUBT]（明显是普通话，多半是识别听错了一个字、
 * 人名撞车、转述新闻），不凭它进入（真机/整链路测试出过：嘈杂环境把“cà phê”听成脏字，后面一段普通对话被带偏）。
 * 和词表规则一样守两条：长句分数低于 [HEAT_EXIT]（明显是普通话）热度清零；一大段话（超过 [PASSAGE_UNITS]）不因为热度进入。
 * 这种语言没有打分模型（韩语、印地语、马来语）或模型没加载时，这句话不动热度、只按词表规则。
 * D-009：接了“看上下文的打分”（[ContextScorer]，连前两句一起看，认得出单看字面像普通话的床上短句）的语言，
 * c 取两个分里大的那个，扣分用这语言自己的 off（ft-meta.json）；那个模型没下载时和以前完全一样。
 * D-010：设了 veto 的语言（越南语，用越南语专用模型），看上下文的分低于 veto 时 c 只取它（“听错字”“长句话题换了”用的分不变）。
 * 参数由 tests/bench/intimacy/tune_rule.py 在“纯普通对话误判 0、连续字幕流每 10 万句触发不超过 5 句”的前提下调出，
 * 对照实现 tests/bench/dialogue_entry.py 的 Ctx，AdultContextEntryTest 逐句核对。
 */
object AdultContext {
    /** 最近多少句里出现过明确成人说法，才让只在成人语境算数的说法生效 */
    const val WINDOW_TURNS = 6
    /** 多久没再出现成人说法就退出 */
    const val WINDOW_MS = 20 * 60 * 1000L
    /** 没有任何成人说法的短句：离上一句成人的话不超过这么久才跟着算 */
    const val HOT_MS = 2 * 60 * 1000L
    /** 没有任何成人说法的短句：最多连续这么多句跟着算 */
    const val HOT_TURNS = 3
    /** 超过这么多字（英/越/韩按 3 个字母算 1）算长句，和分句翻译“整句不拆”的门槛一致 */
    const val LONG_UNITS = SpeechSegmenter.WHOLE_MAX
    /** 超过这么多字算一大段话：只看自己有没有明确成人说法 */
    const val PASSAGE_UNITS = 80

    /** 热度每过一句乘多少 */
    const val HEAT_LAMBDA = 0.9
    /** 校准分减去这么多才算进热度（普通句子大多在这条线以下，贡献是负的） */
    const val HEAT_OFF = 0.25
    /** 热度超过这么多就按成人语境翻 */
    const val HEAT_THETA = 1.0
    /** 一句话最多把热度拉低 / 抬高这么多；热度本身也封顶在 HEAT_CAP_POS */
    const val HEAT_CAP_NEG = 0.5
    const val HEAT_CAP_POS = 1.5
    /** 词表认定是成人话、但整句校准分低到这个数以下，而且前面没在聊这些：多半是听错字或在讲别的事，不算 */
    const val HEAT_DOUBT = -1.0
    /** 词表没认定的一句话最多把热度抬高这么多（低于门槛：单独一句进不去，至少要连着两句）…… */
    const val HEAT_CAP_LINE = 0.95
    /** D-009：看上下文的分到这么高，才拿它（而不是字面分）判“长句话题换了” */
    const val HEAT_EXIT_FT = 0.8
    /** ……除非这句的校准分高到这个数（普通句子里大约十万句才有一句），才可以单独一句就进 */
    const val HEAT_SINGLE = 1.5
    /** 长句的校准分低于这么多（不在普通句子最像的那 1% 里）：话题换了，热度清零 */
    const val HEAT_EXIT = 0.0

    @Volatile var always: Boolean = false
    /**
     * 亲密模式：true = 开，自动进入成人语境（下面全部规则）；false = 关，只认这句自己的明确成人说法。
     * App 启动时按设置写入（设置默认关）；这里默认开，是为了单元测试和对照实现（dialogue_entry.Ctx 默认 mode=True）量的都是开着时的规则。
     */
    @Volatile var mode: Boolean = true

    /**
     * 拍照翻译、文件翻译、别的 App 里选中文字翻译（菜单、合同、文档、网页）不是两个人的对话：不管亲密模式开没开，
     * 都按“关”的规则（只认这句自己的明确成人说法），免得开着亲密模式拍一张菜单，“套餐”“鸡”被往成人方向翻。
     * 用协程上下文带着（[document]），只影响这次翻译，同时进行的对话照旧按设置走。
     */
    private val documentTl = ThreadLocal<Boolean>()
    private val inDocument get() = documentTl.get() == true
    /** 现在这句是否“始终按成人语境”：亲密模式开、且不在拍照/文件/选中文字翻译里 */
    val forced: Boolean get() = always && !inDocument
    /** 现在是否用自动进入的规则（热度、窗口、打分）：mode 开、且不在文档翻译里 */
    private val auto: Boolean get() = mode && !inDocument

    /** 在“文档翻译”范围里跑 [block]（协程版，跨线程也带着） */
    suspend fun <T> document(block: suspend () -> T): T = withContext(documentTl.asContextElement(true)) { block() }

    /** 同上，不在协程里时用（单元测试等） */
    fun <T> documentBlocking(block: () -> T): T {
        val old = documentTl.get()
        documentTl.set(true)
        try { return block() } finally { if (old == null) documentTl.remove() else documentTl.set(old) }
    }

    private val recent = ArrayDeque<Pair<Long, Boolean>>()
    private var lastKey: String? = null
    private var lastResult = false
    /** 上一句按成人语境处理、且自己带成人说法的话是什么时候 */
    private var hotAt = Long.MIN_VALUE
    /** 那之后连续来了几句没有任何成人说法的话 */
    private var neutralStreak = 0
    private var heat = 0.0
    private var lastAt = Long.MIN_VALUE
    /** 前面几句原文（看上下文的打分 [ContextScorer] 用），按先后 */
    private val history = ArrayDeque<String>()

    /**
     * D-001K：亲密模式开着时，这句之前 [HOT_MS]（2 分钟）内有没有自带明确成人说法的话。有 = 正在亲密对话里，
     * 日常常用撞车词（宝贝、爸爸、套、baby、入れて，词表 intimate_gate）照给成人译法；没有 = 先按日常意思（这句自己另有成人说法除外）。
     * 用户 12-23：“手机翻译软件优先于日常的对话”。[observe] 每来一句新话时更新，同一句重复调用不变。
     */
    @Volatile var warm: Boolean = false
        private set
    private val explicitRecent = ArrayDeque<Pair<Long, Boolean>>()

    private fun windowActive(now: Long) = recent.any { (t, adult) -> adult && now - t <= WINDOW_MS }

    /** 记录这句话并返回翻译它时是否处在成人语境。同一句重复调用（重试、流式）只记一次。 */
    @Synchronized
    fun observe(text: String, from: Lang, now: Long = System.currentTimeMillis()): Boolean {
        val key = from.code + "\u0000" + text
        // 文档翻译不用“上一句”的结论（那可能是对话里按亲密模式得出的）
        if (key == lastKey && !inDocument) return forced || lastResult
        lastKey = key
        if (forced) {
            // 亲密模式开（始终按成人语境）：结论已定，不跑打分小模型（每句省 15–30 ms 的打分）；
            // 只查一下词表记这句有没有明确成人说法，给后面几句的 [warm] 用（按首字索引，零点几毫秒）
            // 只按时间算（不按句数）：边说边出的草稿每次也会来一遍，按句数会把真正的前几句挤掉
            while (explicitRecent.isNotEmpty() && (now - explicitRecent.first().first > HOT_MS || explicitRecent.size > 64)) explicitRecent.removeFirst()
            warm = explicitRecent.any { it.second }
            explicitRecent.addLast(now to (TermGlossary.current?.isAdult(text, from) ?: false))
            lastResult = true
            return true
        }
        val glossary = TermGlossary.current
        if (!auto) {
            // 亲密模式关（或文档翻译）：不记前文、不算热度（对照实现 Ctx._observe 同）
            clearState()
            val own = (glossary?.isAdult(text, from) ?: false) && !doubtful(text, from)
            lastResult = own
            return own
        }
        val active = windowActive(now)
        // 热度：隔了很久（超过 WINDOW_MS）从头算，前面的话也和这句没关系了
        if (lastAt != Long.MIN_VALUE && now - lastAt > WINDOW_MS) {
            heat = 0.0
            history.clear()
        }
        lastAt = now
        // 字面分和看上下文的分（这语言接了的话）取较大的；接了的语言热度扣分用它自己的。
        // D-010 veto（越南语）：看上下文的分低于 veto（这句在这上文里明显不像亲密话）时只用它——字幕里“松绑”“老兄”这类字面撞车词靠它压住
        val cn = IntimacyScorer.current?.score(text, from.code)
        val scorer = ContextScorer.current
        // D-013 提速：这句词表已认定是成人话、又有字面分时，看上下文的分不影响结果（热度直接到顶、“听错字”只看字面分、
        // 话题换了只在不是成人话时才判），省掉一次打分小模型（手机每句 15–30 ms，和翻译抢大核）。对照实现 Ctx._observe 同
        // D-018：这句是不是词表认定的成人话只查一次（下面 own 也用它）
        val litAdult = glossary?.isAdult(text, from) ?: false
        val ownLit = cn != null && !(cn < HEAT_DOUBT && heat <= 0.0 && !active) && litAdult
        val cf = if (ownLit) null else scorer?.score(text, from.code, history.toList())
        val veto = if (cf != null) scorer?.veto(from.code) else null
        val c = if (cf == null) cn else if (cn == null) cf else if (veto != null && cf < veto) cf else maxOf(cn, cf)
        // “听错字”只看字面分；“长句话题换了”平时看字面分，看上下文的分有把握（≥ HEAT_EXIT_FT）时看它：
        // 一律用它，前面的亲密话把普通长句的分也带高，退不出来；一律只看字面分，泰语的长床上话又老被清零（对照实现 Ctx.scores 同）
        val cLit = cn ?: cf
        val cExit = if (cn != null && cf != null) (if (cf >= HEAT_EXIT_FT) cf else cn) else cLit
        val off = if (cf != null) scorer?.off(from.code) ?: HEAT_OFF else HEAT_OFF  // ownLit 时用不到（成人话热度直接到顶）
        history.addLast(text)
        while (history.size > ContextScorer.CTX_TURNS) history.removeFirst()
        // 冷启动时一句明显的普通话里冒出一个成人词（听错字、人名、转述新闻）：不凭它进入
        val doubt = cLit != null && cLit < HEAT_DOUBT && heat <= 0.0 && !active
        val own = !doubt && litAdult
        val units = SpeechSegmenter.units(text, from.code)
        val long = units > LONG_UNITS
        val hits = if (own || !active) 0 else glossary?.contextHits(text, from) ?: 0
        val result = when {
            own -> true
            !active -> false
            units > PASSAGE_UNITS && hits > 0 -> false
            hits >= (if (long) 2 else 1) -> true
            hits > 0 -> false
            long -> {
                // 一长段话里一个成人说法都没有：话题换了，退出成人语境
                recent.clear()
                hotAt = Long.MIN_VALUE
                false
            }
            else -> neutralStreak < HOT_TURNS && hotAt != Long.MIN_VALUE && now - hotAt <= HOT_MS
        }
        if (own || (result && hits > 0)) {
            hotAt = now
            neutralStreak = 0
        } else {
            neutralStreak++
        }
        recent.addLast(now to own)
        while (recent.size > WINDOW_TURNS) recent.removeFirst()
        var warm = false
        if (c != null) {
            val e = if (own) HEAT_CAP_POS
            else (c - off).coerceIn(-HEAT_CAP_NEG, if (c >= HEAT_SINGLE) HEAT_CAP_POS else HEAT_CAP_LINE)
            heat = (HEAT_LAMBDA * heat + e).coerceIn(0.0, HEAT_CAP_POS)
            // 长句、明显是普通话：话题换了
            if (!own && long && (cExit ?: c) < HEAT_EXIT) heat = 0.0
            // 一大段话只看自己有没有明确成人说法
            warm = heat > HEAT_THETA && (own || units <= PASSAGE_UNITS)
        }
        lastResult = result || warm
        // D-001K：自动判断时进成人语境本身就靠前面/这句的明确成人话，撞车词照给（亲密模式开着时见上面 forced 分支）
        this.warm = lastResult
        return lastResult
    }

    /**
     * D-018 提速：停顿时提前识别出了字、但提前翻译没启动（联网翻译、有压着的话等）时，按现在的上文先把看上下文的分算好，
     * 存进 [ContextScorer] 的缓存；正式那句文字和上文都一样时 [observe] 直接拿到结果，不再让翻译等打分。
     * 不改任何状态（热度、窗口、上文都不动），算的分和 [observe] 里那次完全一样；词表已认定是成人话的句子 observe 多半不打分，这里也不打。
     */
    fun prescore(text: String, from: Lang, now: Long = System.currentTimeMillis()) = prescoreAll(listOf(text), from, now)

    /**
     * D-020：一串话按先后提前打分（并句时整轮未定稿的几段，正式翻译时 [observe] 会按这个顺序逐段登记）：
     * 第 2 段起的上文要带上前面几段（observe 每段都会把自己加进上文），打的分才和正式那次的缓存键一样。
     * 和紧挨着的上一句（或刚登记过的那句）一模一样的段 observe 直接返回、不打分，这里也跳过。
     * 同样不改任何状态；判“词表已认定、不用打分”时用的是现在的热度（正式时前几段可能已把热度抬高，最多白算一次，结果照旧一样）。
     */
    fun prescoreAll(texts: List<String>, from: Lang, now: Long = System.currentTimeMillis()) {
        val scorer = ContextScorer.current ?: return
        if (!auto || forced || texts.isEmpty() || !scorer.enabled(from.code)) return
        var h = 0.0
        var active = false
        var prev: String? = null
        val ctx = ArrayDeque<String>()
        synchronized(this) {
            val stale = lastAt != Long.MIN_VALUE && now - lastAt > WINDOW_MS
            h = if (stale) 0.0 else heat
            active = !stale && windowActive(now)
            prev = lastKey
            if (!stale) ctx.addAll(history)
        }
        for (text in texts) {
            if (text.isBlank()) continue
            val key = from.code + "\u0000" + text
            if (key == prev) continue
            prev = key
            val litAdult = TermGlossary.current?.isAdult(text, from) ?: false
            val cn = if (litAdult) IntimacyScorer.current?.score(text, from.code) else null
            // 和 observe 里 ownLit 同一个判断：那时不打分，这里也不打
            if (cn == null || (cn < HEAT_DOUBT && h <= 0.0 && !active)) scorer.score(text, from.code, ctx.toList())
            ctx.addLast(text)
            while (ctx.size > ContextScorer.CTX_TURNS) ctx.removeFirst()
        }
    }

    /**
     * 不登记，只看：现在是否还在一场成人对话里（识别结果纠错用，这时还没到翻译那一步）。
     * 亲密模式关时和 [observe] 的结论一致：只认这句自己的明确成人说法，冷启动听错字（整句明显是普通话）不算——
     * 免得一句普通话里听错一个字，同音纠错就按成人方向改别的字。
     */
    @Synchronized
    fun peek(text: String, from: Lang, now: Long = System.currentTimeMillis()): Boolean {
        if (forced) return true
        val lit = TermGlossary.current?.isAdult(text, from) ?: false
        if (!auto) return lit && !doubtful(text, from)
        return lit || windowActive(now)
    }

    /** 词表认定是成人话、但整句字面分低于 [HEAT_DOUBT]：明显是普通话，多半听错字或人名撞车（亲密模式关时不凭它算成人话） */
    private fun doubtful(text: String, from: Lang): Boolean =
        IntimacyScorer.current?.score(text, from.code)?.let { it < HEAT_DOUBT } ?: false

    /** 当前状态的一份拷贝（停顿时提前翻译用：提前翻的那句最后没用上时，用 [restore] 退回去，免得同一句话算两次热度） */
    class Snapshot internal constructor(
        internal val recent: List<Pair<Long, Boolean>>, internal val lastKey: String?, internal val lastResult: Boolean,
        internal val hotAt: Long, internal val neutralStreak: Int, internal val heat: Double, internal val lastAt: Long,
        internal val history: List<String>,
    )

    @Synchronized
    fun snapshot(): Snapshot = Snapshot(recent.toList(), lastKey, lastResult, hotAt, neutralStreak, heat, lastAt, history.toList())

    @Synchronized
    fun restore(s: Snapshot) {
        recent.clear()
        recent.addAll(s.recent)
        lastKey = s.lastKey
        lastResult = s.lastResult
        hotAt = s.hotAt
        neutralStreak = s.neutralStreak
        heat = s.heat
        lastAt = s.lastAt
        history.clear()
        history.addAll(s.history)
    }

    @Synchronized
    fun reset() {
        lastKey = null
        lastResult = false
        clearState()
    }

    /** 跨句的状态（窗口、热度、上文）清零，“上一句是什么”留着 */
    private fun clearState() {
        recent.clear()
        explicitRecent.clear()
        warm = false
        hotAt = Long.MIN_VALUE
        neutralStreak = 0
        heat = 0.0
        lastAt = Long.MIN_VALUE
        history.clear()
    }
}
