package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.AdultContext
import com.offlinetranslator.app.mt.ContextScorer
import com.offlinetranslator.app.mt.IntimacyScorer
import com.offlinetranslator.app.mt.TermGlossary
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * “这句话要不要按成人语境翻”必须和对照实现逐句一致（tests/bench/dialogue_entry.py 的 Ctx + tests/bench/intimacy_score.py；
 * 进入比例、普通话题误判都是在那边量的）。dialogue_entry_expected.json 由 tests/bench/gen_dialogue_entry_expected.py 生成：
 * 打分模型的特征数和校准分、测试集每段对话逐句的结论、真机出过问题的几个场景（成人对话后念机场广播等）。
 */
class AdultContextEntryTest {
    init { ZhDict.install() }

    private val expected by lazy {
        JSONObject(javaClass.classLoader!!.getResource("dialogue_entry_expected.json")!!.readText())
    }
    private val scorer by lazy {
        val dir = File("src/main/assets/intimacy")
        IntimacyScorer.parse(File(dir, "meta.json").readText()) { name -> File(dir, name).takeIf { it.exists() }?.readBytes() }
    }

    /**
     * 看上下文的打分（D-009）：模型要 llama.cpp 跑，单元测试里用对照实现的分数缓存
     * （tests/bench/intimacy/ft_cache.json，和 App 同一份 C++ 代码算的原始分）代替，键的拼法和 tests/bench/intimacy_ft.key 一样；
     * 缓存里没有的句子当没分（NaN），对照实现那边同样。
     */
    private val contextScorer by lazy {
        val meta = ContextScorer.parseMeta(File("src/main/assets/${ContextScorer.META_ASSET}").readText())
        val f = File("../tests/bench/intimacy/ft_cache.json")
        val cache = HashMap<String, Map<String, Double>>()
        if (f.exists()) {
            val o = JSONObject(f.readText())
            for (lang in o.keys()) {
                val m = o.getJSONObject(lang)
                cache[lang] = m.keys().asSequence().associateWith { m.getDouble(it) }
            }
        }
        fun clean(x: String) = x.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ')
        // D-010：缓存按语言分，每个模型只查用它的那些语言的缓存（越南语用 javi，分数和默认那份不同）
        val raws = meta.usedModels.associateWith { model ->
            val all = meta.langs.filterValues { it.model == model }.keys
                .fold(HashMap<String, Double>()) { acc, l -> cache[l]?.let { acc.putAll(it) }; acc }
            ContextScorer.RawScorer { text, ctx ->
                val key = (listOf(clean(text)) + ctx.takeLast(ContextScorer.CTX_TURNS).map(::clean)).joinToString("\t")
                all[key]?.toFloat() ?: Float.NaN
            }
        }
        ContextScorer(raws, meta.langs)
    }

    @Before
    fun setUp() {
        TermGlossary.install(TermGlossary.parse(File("src/main/assets/lexicon/adult_lexicon.json").readText()))
        IntimacyScorer.install(scorer)
        ContextScorer.install(contextScorer)
        AdultContext.always = false
        AdultContext.reset()
    }

    @After
    fun tearDown() {
        AdultContext.reset()
        IntimacyScorer.install(null)
        ContextScorer.install(null)
        TermGlossary.install(null)
    }

    @Test
    fun vetoUsesLowContextScore() {
        // D-010 veto（越南语）：看上下文的分低于 veto 时只用它，字面分再高也不凭它进入；不设 veto 时照旧取较大的。
        // 对照实现 dialogue_entry.Ctx.scores 同；这句字面分 2.01（≥ HEAT_SINGLE，单独一句就能进），词表不认定
        val text = "Hai tiếng đi. Em qua khách sạn anh hay anh tới chỗ em?"
        val low = ContextScorer.RawScorer { _, _ -> -100f }
        fun enters(veto: Double?): Boolean {
            ContextScorer.install(ContextScorer(mapOf("javi" to low), mapOf("vi" to ContextScorer.LangCal(0.0, 1.0, 0.55, "javi", veto))))
            AdultContext.reset()
            return AdultContext.observe(text, Lang.VI, 1_000L)
        }
        assertTrue("没有 veto：字面分高，单独一句就进", enters(null))
        assertTrue("上下文分很低（< veto）：只用上下文分，不进", !enters(0.2))
    }

    @Test
    fun modelsAreBundledForFocusLanguages() {
        for (lang in listOf("zh", "en", "ja", "vi", "th", "lo")) assertTrue("缺 $lang 的打分模型", scorer.available(lang))
        // 没有模型的语言：不打分，入口只按词表规则
        assertNull(scorer.score("안녕하세요", "ko"))
    }

    @Test
    fun scoresMatchPythonReference() {
        val cases = expected.getJSONArray("scores")
        val failures = mutableListOf<String>()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val text = c.getString("text")
            val lang = c.getString("lang")
            val n = IntimacyScorer.feats(text, lang).size
            if (n != c.getInt("n")) failures += "“$text”[$lang] 特征数 期望 ${c.getInt("n")} 实际 $n"
            val got = scorer.score(text, lang)
            if (c.isNull("c")) {
                if (got != null) failures += "“$text”[$lang] 不该有分数，实际 $got"
            } else if (got == null || abs(got - c.getDouble("c")) > 1e-6) {
                failures += "“$text”[$lang] 分数 期望 ${c.getDouble("c")} 实际 $got"
            }
        }
        assertTrue("与 Python 参考实现不一致：\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun dialoguesMatchPythonReference() {
        val gap = expected.getLong("turn_gap_ms")
        val dialogues = expected.getJSONArray("dialogues")
        val failures = mutableListOf<String>()
        var total = 0
        for (i in 0 until dialogues.length()) {
            val d = dialogues.getJSONObject(i)
            val code = d.getString("lang")
            val lang = Lang.fromCode(code)
            assertNotNull(code, lang)
            val turns = d.getJSONArray("turns")
            AdultContext.reset()
            var now = 0L
            for (j in 0 until turns.length()) {
                val t = turns.getJSONArray(j)
                val text = t.getString(0)
                now += gap
                total++
                if (!t.isNull(2)) {
                    val c = scorer.score(text, code)
                    if (c == null || abs(c - t.getDouble(2)) > 1e-6) failures += "“$text”[$code] 分数 期望 ${t.getDouble(2)} 实际 $c"
                }
                val got = AdultContext.observe(text, lang!!, now)
                if (got != (t.getInt(1) == 1)) failures += "“$text”[$code 第 ${j + 1} 句] 期望 ${t.getInt(1) == 1} 实际 $got"
            }
        }
        assertTrue("对话太少：$total 句", total > 2500)
        assertTrue("与 Python 参考实现不一致（${failures.size} 处）：\n" + failures.take(40).joinToString("\n"), failures.isEmpty())
    }

    /** R52 亲密模式关（App 默认）：只认这句自己的明确成人说法，不跨句、不累积热度；逐句和对照实现 Ctx(mode=False) 一致 */
    @Test
    fun intimateModeOffMatchesPythonReference() {
        val gap = expected.getLong("turn_gap_ms")
        val dialogues = expected.getJSONArray("dialogues")
        val failures = mutableListOf<String>()
        var onOnly = 0
        AdultContext.mode = false
        try {
            for (i in 0 until dialogues.length()) {
                val d = dialogues.getJSONObject(i)
                val lang = Lang.fromCode(d.getString("lang"))!!
                val turns = d.getJSONArray("turns")
                AdultContext.reset()
                var now = 0L
                for (j in 0 until turns.length()) {
                    val t = turns.getJSONArray(j)
                    now += gap
                    val got = AdultContext.observe(t.getString(0), lang, now)
                    val exp = t.getInt(3) == 1
                    if (got != exp) failures += "“${t.getString(0)}”[${lang.code} 第 ${j + 1} 句] 期望 $exp 实际 $got"
                    if (exp && t.getInt(1) != 1) failures += "“${t.getString(0)}” 关着进了、开着反而没进"
                    if (t.getInt(1) == 1 && !exp) onOnly++
                    // 关着时不提前打分、不看前文：识别纠错用的 peek 只看这句自己
                    if (AdultContext.peek("Can you turn on the radio, please?", Lang.EN, now)) failures += "关着时 peek 跟着前文算了"
                }
            }
        } finally {
            AdultContext.mode = true
            AdultContext.reset()
        }
        assertTrue("开着才进的句子应该不少（跨句、热度进入的）：$onOnly", onOnly > 200)
        assertTrue("亲密模式关时与 Python 参考实现不一致（${failures.size} 处）：\n" + failures.take(40).joinToString("\n"), failures.isEmpty())
    }

    /** 真机出过问题的场景，打分模型开着也必须守住（结论由生成脚本写死核对过，这里再和 App 的实现对一遍） */
    @Test
    fun scenariosMatchPythonReference() {
        val scenarios = expected.getJSONArray("scenarios")
        assertTrue(scenarios.length() >= 10)
        for (i in 0 until scenarios.length()) {
            val s = scenarios.getJSONObject(i)
            val turns = s.getJSONArray("turns")
            AdultContext.reset()
            for (j in 0 until turns.length()) {
                val t = turns.getJSONArray(j)
                val got = AdultContext.observe(t.getString(0), Lang.fromCode(t.getString(1))!!, t.getLong(2))
                assertEquals("${s.getString("name")}：${t.getString(0)}", t.getInt(3) == 1, got)
            }
        }
    }

    /** 成人对话后念机场广播（真机出过）：打分模型开着，广播和之后的话都不按成人语境；一大段话不因为热度进入 */
    @Test
    fun heatDoesNotLeakIntoOrdinaryTalk() {
        var now = 0L
        assertEquals(true, AdultContext.observe("小骚逼喜不喜欢爸爸的鸡巴，屁股撅起来腰下去", Lang.ZH, now))
        now += 10_000
        assertEquals(true, AdultContext.observe("舒服吗", Lang.ZH, now))
        now += 60_000
        val announcement = "Attention, please. Flight 462 to Chicago, now boarding at gate 12. All passengers proceed immediately. " +
            "Final call for rows 20 and above. Have your boarding pass and photo ID ready for inspection. Thank you for your cooperation."
        assertEquals(false, AdultContext.observe(announcement, Lang.EN, now))
        now += 5_000
        assertEquals(false, AdultContext.observe("Thank you.", Lang.EN, now))
        now += 5_000
        assertEquals(false, AdultContext.observe("请问洗手间在哪里", Lang.ZH, now))
    }

    /**
     * D-018 停顿时提前打分：prescore 不改任何状态（逐句结论和没提前打分时一样），正式那句文字和上文一样时不再跑模型。
     */
    @Test
    fun prescoreKeepsResultsAndSkipsModel() {
        var n = 0
        val counting = ContextScorer({ _, _ -> n++; 1.5f }, mapOf("en" to ContextScorer.LangCal(0.0, 1.0, 0.4)))
        ContextScorer.install(counting)
        val lines = listOf("Hey, how was work today?", "I missed you all day.", "Come here, closer.", "Right there, don't stop.", "Where is the train station?")
        var now = 0L
        val plain = lines.map { now += 5_000; AdultContext.observe(it, Lang.EN, now) }
        val runs = n
        AdultContext.reset()
        counting.clearMemo()
        n = 0
        now = 0L
        val pre = lines.map {
            now += 5_000
            AdultContext.prescore(it, Lang.EN, now)
            val before = n
            val r = AdultContext.observe(it, Lang.EN, now)
            assertEquals("提前打过分，正式那句不该再跑模型：$it", before, n)
            r
        }
        assertEquals(plain, pre)
        assertEquals(runs, n)
    }

    /**
     * D-020 并句时提前打分：整轮未定稿的几段按先后一起提前打分（第 2 段起上文带上前面几段），
     * 正式翻译逐段 observe 时一次模型也不再跑，逐段结论和没提前打分时一样；和上一句一模一样的段跳过。
     */
    @Test
    fun prescoreAllMatchesPieceByPieceObserve() {
        var n = 0
        val counting = ContextScorer({ _, _ -> n++; 1.5f }, mapOf("en" to ContextScorer.LangCal(0.0, 1.0, 0.4)))
        ContextScorer.install(counting)
        val head = listOf("Hey, how was work today?", "I missed you all day.")
        val pieces = listOf("I missed you all day.", "Come here, closer.", "Right there, don't stop.", "Where is the train station?")
        fun run(pre: Boolean): List<Boolean> {
            AdultContext.reset()
            counting.clearMemo()
            var now = 0L
            head.forEach { now += 5_000; AdultContext.observe(it, Lang.EN, now) }
            now += 2_000
            if (pre) AdultContext.prescoreAll(pieces, Lang.EN, now)
            val before = n
            val r = pieces.map { AdultContext.observe(it, Lang.EN, now) }
            if (pre) assertEquals("整轮各段都提前打过分，正式逐段不该再跑模型", before, n)
            return r
        }
        val plain = run(false)
        n = 0
        val pre = run(true)
        assertEquals(plain, pre)
        assertEquals("和上一句一样的第 1 段 observe 不打分，提前也不该打：3 段各 1 次 + 开头 2 句", 5, n)
    }

    /**
     * 停顿时提前翻译（R29）：提前翻的那句最后没用上时要把亲密语境退回去（AdultContext.snapshot/restore），
     * 退回后逐句结论必须和“从没提前翻过”完全一样。
     */
    @Test
    fun snapshotRestoreUndoesSpeculativeSentence() {
        val lines = listOf("I can't stop thinking about last night.", "I want to taste you again.", "Do you want to come over?", "Where is the train station?")
        val plain = lines.map { AdultContext.observe(it, Lang.EN, now = 1_000L) }
        assertTrue("这组台词里应有进入成人语境的：$plain", plain.any { it } && !plain.all { it })
        AdultContext.reset()
        val withSpec = lines.map { line ->
            val s = AdultContext.snapshot()
            AdultContext.observe("I want you inside me right now", Lang.EN, now = 1_000L)  // 提前翻了半句，后来作废
            AdultContext.restore(s)
            AdultContext.observe(line, Lang.EN, now = 1_000L)
        }
        assertEquals(plain, withSpec)
        // 提前翻的正是这一句（用上了）：同一句不重复计热度
        AdultContext.reset()
        val reused = lines.map { line ->
            AdultContext.observe(line, Lang.EN, now = 1_000L)
            AdultContext.observe(line, Lang.EN, now = 1_000L)
        }
        assertEquals(plain, reused)
    }
}
