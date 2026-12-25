package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.AdultContext
import com.offlinetranslator.app.mt.ContextScorer
import com.offlinetranslator.app.mt.IntimacyScorer
import com.offlinetranslator.app.mt.TermGlossary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * 亲密模式开关（R52★，用户 12-21：“软件默认普通场景不进入成人向，打开亲密模式才优先成人向”；
 * “非亲密模式下，日常对话，广播等，普通句子不要进入成人向”；同日同意并成一个开关：开 = 从第一句起成人意思优先）。
 * 这里核对开关本身的逻辑，以及和其他功能的配合：同音纠错用的 peek、术语表、打分小模型、提前打分、清空对话、
 * 拍照/文件/选中文字翻译（不管开关都按“关”）。逐句和对照实现一致在 AdultContextEntryTest.intimateModeOffMatchesPythonReference。
 */
class IntimateModeTest {
    init { ZhDict.install() }

    private val ctx = AdultContext
    private val glossary by lazy { TermGlossary.parse(File("src/main/assets/lexicon/adult_lexicon.json").readText()) }
    private val literal by lazy {
        val dir = File("src/main/assets/intimacy")
        IntimacyScorer.parse(File(dir, "meta.json").readText()) { name -> File(dir, name).takeIf { it.exists() }?.readBytes() }
    }
    /** 数打分小模型被叫了几次（分数给个普通话的低分） */
    private val scorerCalls = AtomicInteger()

    private fun on() { ctx.mode = true; ctx.always = true; ctx.reset() }          // = Settings.applyIntimate(开)
    private fun off() { ctx.mode = false; ctx.always = false; ctx.reset() }       // = Settings.applyIntimate(关)，App 默认
    private fun auto() { ctx.mode = true; ctx.always = false; ctx.reset() }       // 自动判断规则（App 里暂不用，对照用）

    private fun terms(text: String, from: Lang, to: Lang) =
        glossary.lookup(text, from, to, ctx.observe(text, from)).map { it.second }

    @Before
    fun setUp() {
        TermGlossary.install(glossary)
        IntimacyScorer.install(literal)
        val meta = ContextScorer.parseMeta(File("src/main/assets/${ContextScorer.META_ASSET}").readText())
        val raws = meta.usedModels.associateWith { ContextScorer.RawScorer { _, _ -> scorerCalls.incrementAndGet(); -10f } }
        ContextScorer.install(ContextScorer(raws, meta.langs))
        scorerCalls.set(0)
    }

    @After
    fun tearDown() {
        ctx.mode = true
        ctx.always = false
        ctx.reset()
        ContextScorer.install(null)
        IntimacyScorer.install(null)
        TermGlossary.install(null)
    }

    /** 关：日常、约会、广播一句都不进；对方明说的成人话照样按成人话翻（R37）；明说之后紧跟的短句不跟着算 */
    @Test
    fun offOnlyOwnExplicitWords() {
        off()
        var now = 0L
        for (s in listOf("Good morning, how was your flight?", "Can you turn on the radio, please?", "Harder.", "Suck it.")) {
            now += 5_000
            assertFalse(s, ctx.observe(s, Lang.EN, now))
            assertFalse(s, ctx.peek(s, Lang.EN, now))
        }
        now += 5_000
        assertTrue(ctx.observe("Fuck me harder, don't stop.", Lang.EN, now))
        // 自动判断时紧跟着的短句会跟着进（见 auto 那条）；关着时不跟
        now += 5_000
        assertFalse(ctx.observe("Harder.", Lang.EN, now))
        assertFalse(ctx.peek("ok", Lang.EN, now))
        now += 5_000
        val announcement = "Attention, please. Flight 462 to Chicago, now boarding at gate 12. All passengers proceed immediately."
        assertFalse(ctx.observe(announcement, Lang.EN, now))
        // 多义词按普通意思：没有成人语境专用的译法
        assertEquals(emptyList<String>(), terms("Harder.", Lang.EN, Lang.ZH))
        assertEquals(emptyList<String>(), terms("爸爸，再深一点", Lang.ZH, Lang.EN))
        assertEquals(emptyList<String>(), terms("两人套餐加一份鸡", Lang.ZH, Lang.EN))
        // 关着时不跑看上下文的打分小模型
        assertEquals(0, scorerCalls.get())
    }

    /** 同一段话，自动判断规则下短句会跟着前文进入——用来证明上面“关”确实把跨句规则关掉了 */
    @Test
    fun autoRulesWouldFollowPreviousLine() {
        auto()
        assertTrue(ctx.observe("Fuck me harder, don't stop.", Lang.EN, 0L))
        assertTrue(ctx.observe("Harder.", Lang.EN, 5_000L))
        assertTrue(ctx.peek("ok", Lang.EN, 6_000L))
    }

    /** 关：冷启动一句明显的普通话里听错一个成人字（嘈杂环境 cà phê 听成脏字）不算——翻译和同音纠错（peek）结论一致 */
    @Test
    fun offIgnoresMisheardSwearWord() {
        off()
        val misheard = "Rượu thứ bảy đi cặc"
        assertTrue("词表认得这个字", glossary.isAdult(misheard, Lang.VI))
        assertFalse(ctx.peek(misheard, Lang.VI, 0L))
        assertFalse(ctx.observe(misheard, Lang.VI, 0L))
    }

    /** 开：第一句起就按成人语境，普通句也一样；不查打分小模型；提前打分也不跑 */
    @Test
    fun onFromFirstSentence() {
        on()
        assertTrue(ctx.forced)
        assertTrue(ctx.peek("Good morning", Lang.EN, 0L))
        assertTrue(ctx.observe("Good morning", Lang.EN, 0L))
        assertTrue(ctx.observe("Good morning", Lang.EN, 0L))   // 同一句重复调用（重试、流式）结论不变
        assertTrue(ctx.observe("你明天几点上班", Lang.ZH, 1_000L))
        // D-001K（用户 12-23：“手机翻译软件优先于日常的对话”）：日常常用撞车词，前面没说过明确成人话时先按日常意思
        assertEquals(emptyList<String>(), terms("Harder.", Lang.EN, Lang.ZH))
        assertTrue("这句自己另有成人说法（再深一点）照给", terms("爸爸，再深一点", Lang.ZH, Lang.EN).contains("daddy"))
        assertTrue(ctx.observe("Fuck me, don't stop.", Lang.EN))   // 和 terms() 一样用真实时钟（warm 只看前 2 分钟）
        assertEquals(listOf("用力"), terms("Harder.", Lang.EN, Lang.ZH))
        ctx.prescoreAll(listOf("Kiss me", "Slowly"), Lang.EN, 2_000L)
        assertEquals(0, scorerCalls.get())
    }

    /** 开着时拍照、文件、选中文字翻译（菜单、合同、文档）按“关”：“套餐”不能被翻成“戴套”；对方明说的成人词照样认 */
    @Test
    fun documentsIgnoreIntimateMode() {
        on()
        val menu = "招牌鲍鱼一份"   // D-009W 起“套餐”里的“套”按词边界本来就不算了，换个整词撞车的菜名
        ctx.observe("操我，别停", Lang.ZH)   // 前面刚说过明确成人话（AdultContext.warm，真实时钟，和 terms() 一致），撞车词照给
        assertTrue("开着时对话里会按成人语境（这就是要隔开的原因）", terms(menu, Lang.ZH, Lang.EN).isNotEmpty())
        ctx.reset()
        ctx.documentBlocking {
            assertFalse(ctx.forced)
            assertEquals(emptyList<String>(), terms(menu, Lang.ZH, Lang.EN))
            assertFalse(ctx.peek(menu, Lang.ZH, 0L))
            assertTrue(ctx.observe("Fuck me harder, don't stop.", Lang.EN, 1_000L))
        }
        // 出了文档翻译，对话照旧按亲密模式
        assertTrue(ctx.forced)
        assertTrue(ctx.observe("Good night", Lang.EN, 2_000L))
        // 刚在对话里按开得出结论的同一句，到文档翻译里不沿用那个结论
        ctx.documentBlocking { assertFalse(ctx.observe("Good night", Lang.EN, 3_000L)) }
        assertEquals(0, scorerCalls.get())
    }

    /** 协程版：中途换线程也还在文档翻译范围里，范围外（同时进行的对话）不受影响 */
    @Test
    fun documentScopeFollowsCoroutine() = runBlocking {
        on()
        val inside = ctx.document {
            withContext(Dispatchers.Default) { ctx.forced to ctx.observe("Set menu for two with chicken", Lang.EN, 0L) }
        }
        assertEquals(false to false, inside)
        val outside = withContext(Dispatchers.Default) { ctx.forced }
        assertTrue(outside)
    }

    /** 开→关、关→开都清掉之前的状态，不会带着上一种模式的结论 */
    @Test
    fun toggleClearsState() {
        auto()
        assertTrue(ctx.observe("Fuck me harder, don't stop.", Lang.EN, 0L))
        off()
        assertFalse(ctx.observe("Harder.", Lang.EN, 5_000L))
        assertFalse(ctx.peek("ok", Lang.EN, 5_000L))
        on()
        assertTrue(ctx.observe("Harder.", Lang.EN, 6_000L))
        off()
        assertFalse(ctx.observe("Harder.", Lang.EN, 7_000L))
        // 清空对话（reset）不改开关
        on()
        ctx.reset()
        assertTrue(ctx.forced)
        assertTrue(ctx.observe("Hello", Lang.EN, 8_000L))
    }

    /** 提前翻译退回（snapshot/restore）不会把开关退回去：开关不在快照里 */
    @Test
    fun rollbackKeepsSwitch() {
        off()
        val snap = ctx.snapshot()
        on()
        ctx.restore(snap)
        assertTrue(ctx.forced)
        assertTrue(ctx.observe("Hello", Lang.EN, 0L))
    }
}
