package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.OfflineTranslator
import com.offlinetranslator.app.mt.TermGlossary
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 术语表匹配必须与评测脚本 tests/bench/adult_lexicon.py 的 glossary() 完全一致（那边实测过效果）。
 * glossary_expected.json 由 tests/bench/gen_glossary_expected.py 生成：平时和成人语境两种结果，覆盖六种语言、整词/子串/ASCII/blockers/撇号各种情况。
 */
class TermGlossaryTest {
    init { ZhDict.install() }

    private val glossary by lazy {
        TermGlossary.parse(File("src/main/assets/lexicon/adult_lexicon.json").readText())
    }

    @Test
    fun matchesPythonReference() {
        val cases = JSONArray(javaClass.classLoader!!.getResource("glossary_expected.json")!!.readText())
        val failures = mutableListOf<String>()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val src = Lang.fromCode(c.getString("src"))!!
            val tgt = Lang.fromCode(c.getString("tgt"))!!
            val exp = c.getJSONArray("terms").let { a -> (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } } }
            val adult = c.optBoolean("adult", false)
            val got = glossary.lookup(c.getString("text"), src, tgt, adult, warm = false)
            if (got != exp) failures += "${c.getString("text")} [$src→$tgt adult=$adult] 期望 $exp 实际 $got"
            if (c.has("is_adult") && glossary.isAdult(c.getString("text"), src) != c.getBoolean("is_adult")) {
                failures += "${c.getString("text")} [$src] isAdult 应为 ${c.getBoolean("is_adult")}"
            }
        }
        assertTrue("与 Python 参考实现不一致：\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    /**
     * D-001K：亲密模式开着（成人语境）时，日常常用撞车词（intimate_gate）本句另有成人说法、或前面几句说过明确成人话（warm）才给成人译法；
     * 日语片假名短说法不在长词中间认（マイク≠イク）。用户 12-23：“手机翻译软件优先于日常的对话”。
     */
    @Test
    fun intimateGateAndKatakanaBoundary() {
        fun t(s: String, from: Lang, to: Lang, warm: Boolean = false) = glossary.lookup(s, from, to, adult = true, warm = warm).map { it.first }
        assertEquals(emptyList<String>(), t("我们一起去吃饭吧。", Lang.ZH, Lang.EN))
        assertTrue(t("我们一起去吃饭吧。", Lang.ZH, Lang.EN, warm = true).any { "一起去" in it })
        assertEquals(emptyList<String>(), t("中午随便吃个快餐吧。", Lang.ZH, Lang.EN))
        assertTrue("这句自己有成人说法：撞车词照给", t("爸爸，再深一点", Lang.ZH, Lang.EN).contains("爸爸"))
        assertEquals(emptyList<String>(), t("Do you think Tom will try harder next time?", Lang.EN, Lang.ZH))
        assertTrue(t("Fuck me harder, baby", Lang.EN, Lang.ZH).contains("baby"))
        // 片假名边界：长词中间不认，句首/重复/接小字照认
        assertTrue(t("マイクは笑った。", Lang.JA, Lang.ZH, warm = true).none { it == "イク" })
        assertTrue(t("トムはバイクを降りた。", Lang.JA, Lang.ZH, warm = true).none { it == "イク" })
        assertTrue(t("フィードバックをください。", Lang.JA, Lang.ZH, warm = true).none { it.startsWith("バック") })
        assertTrue(t("イクイク、もうダメ", Lang.JA, Lang.ZH, warm = true).any { it.startsWith("イク") })
        assertTrue(t("イクッ…！", Lang.JA, Lang.ZH, warm = true).any { it.startsWith("イク") })
        // 只管撞车词：明确/话题词在合成词里照认（セカンドレイプ、メガネフェチ、ゲイカップル）
        assertTrue(glossary.lookup("ネットのコメントがセカンドレイプだらけ。", Lang.JA, Lang.ZH).any { it.first == "レイプ" })
        assertTrue(glossary.lookup("私メガネフェチだから眼鏡男子に弱い。", Lang.JA, Lang.ZH).any { it.first == "フェチ" })
        // 平时（亲密模式关）照旧不给撞车词
        assertEquals(emptyList<String>(), glossary.lookup("我们一起去吃饭吧。", Lang.ZH, Lang.EN, adult = false, warm = true))
    }

    /**
     * D-002LO：亲密模式下中→老挝给老挝语专用模型（MiLMMT）的原文，成人词表命中的说法直接换成老挝语译法；
     * 必须和 tests/adult_dialogue/prompts.py 的 mil_adult_mix 逐句一致（期望值由 tests/bench/gen_mil_adult_mix_expected.py 生成）。
     * 没命中的句子、别的方向必须原样不动；亲密模式关着（adult=false）提示词和以前一样。
     */
    @Test
    fun milAdultMixMatchesPython() {
        val cases = JSONArray(javaClass.classLoader!!.getResource("mil_adult_mix_expected.json")!!.readText())
        val failures = mutableListOf<String>()
        var changed = 0
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val text = c.getString("text")
            val src = Lang.fromCode(c.getString("src"))!!
            val tgt = Lang.fromCode(c.getString("tgt"))!!
            val got = OfflineTranslator.milAdultMix(text, src, tgt, glossary.lookup(text, src, tgt, adult = true, warm = false))
            if (got != c.getString("mixed")) failures += "$text [$src→$tgt] 期望 ${c.getString("mixed")} 实际 $got"
            if (got != text) changed++
        }
        assertTrue("与 Python 参考实现不一致：\n" + failures.joinToString("\n"), failures.isEmpty())
        assertTrue("换过的句子太少（$changed），词表没读到？", changed >= 50)
        val t = "哥要射了，能射里面吗？"
        assertEquals(t, OfflineTranslator.milAdultMix(t, Lang.ZH, Lang.TH, glossary.lookup(t, Lang.ZH, Lang.TH, adult = true, warm = false)))
        assertEquals("今天天气不错。", OfflineTranslator.milAdultMix("今天天气不错。", Lang.ZH, Lang.LO, emptyList()))
    }

    @Test
    fun promptFormat() {
        val terms = glossary.lookup("我昨晚和她做爱了", Lang.ZH, Lang.EN)
        assertEquals(
            "参考下面的翻译：\n做爱 翻译成 have sex\n\n将以下文本翻译为英语，注意只需要输出翻译后的结果，不要额外解释：\n\n我昨晚和她做爱了",
            OfflineTranslator.buildPrompt("我昨晚和她做爱了", Lang.ZH, Lang.EN, adult = false, terms = terms),
        )
        // 没有命中：提示词完全不变
        assertEquals(
            "Translate the following segment into Korean, without additional explanation.\n\nWhere is the station?",
            OfflineTranslator.buildPrompt("Where is the station?", Lang.EN, Lang.KO, adult = false, terms = glossary.lookup("Where is the station?", Lang.EN, Lang.KO)),
        )
    }

    /**
     * 成人语境的提示词必须与评测脚本 tests/adult_dialogue/prompts.py 的 style_ctx 方案逐字一致（评测分数才算数）。
     * D-011 起不再加“像母语者在床上那样说”的语气引导（实测让高质量档夸大、加戏），只比普通对话多成人术语表。
     */
    @Test
    fun adultPromptMatchesEval() {
        val t1 = "屁股抬高腰下去，自己动"
        assertEquals(
            "参考下面的翻译：\n屁股抬高 翻译成 ass up\n自己动 翻译成 ride\n腰下去 翻译成 arch your back\n\n将以下文本翻译为英语，注意只需要输出翻译后的结果，不要额外解释：\n\n屁股抬高腰下去，自己动",
            OfflineTranslator.buildPrompt(t1, Lang.ZH, Lang.EN, adult = true, terms = glossary.lookup(t1, Lang.ZH, Lang.EN, adult = true)),
        )
        val t2 = "Ride me."
        assertEquals(
            "参考下面的翻译：\nride me 翻译成 내 위에 올라타\n\nTranslate the following segment into Korean, without additional explanation.\n\nRide me.",
            OfflineTranslator.buildPrompt(t2, Lang.EN, Lang.KO, adult = true, terms = glossary.lookup(t2, Lang.EN, Lang.KO, adult = true)),
        )
    }

    /** D-019：成人长句分 3 段以上翻译时第 2 段起共用一份术语（和 tests/adult_dialogue/prompts.py 的 shared_terms 逐条一致） */
    @Test
    fun sharedTermsForAdultPieces() {
        TermGlossary.install(glossary)
        try {
            val pieces = listOf("滴蜡能不能用鞭子抽", "能不能无套内射", "能不能射到逼里", "能不能不带套射？")
            assertEquals(
                listOf("用鞭子抽" to "whip", "滴蜡" to "wax play", "能不能无套内射" to "can I cum inside you without a condom",
                    "能不能射到逼里" to "can I cum in your pussy", "能不能不带套射" to "can I cum without a condom"),
                OfflineTranslator.sharedTerms(pieces, Lang.ZH, Lang.EN),
            )
            // 不到 3 段：照旧（第 1 段本来就不共用，2 段时共用没好处）
            assertEquals(null, OfflineTranslator.sharedTerms(listOf("滴蜡能不能用鞭子抽"), Lang.ZH, Lang.EN))
            assertEquals(null, OfflineTranslator.sharedTerms(pieces.take(2), Lang.ZH, Lang.EN))
            // 合起来超过 8 条（真机原句 12 段 18 条）：照旧每段自己的，不能为了快把术语挤掉
            val long = listOf("小骚逼喜不喜欢爸爸的鸡巴", "想不想爸爸用鸡巴操你的骚逼", "屁股撅起来腰下去", "坐上来自己动", "是不是爸爸的小母狗？",
                "嘴张开，爸爸在干嘛？", "是不是在操小母狗的小骚逼？", "哎，舔爸爸的乳头", "吃进去", "深一点", "龟头，舔蛋蛋", "吸蛋蛋。")
            assertEquals(null, OfflineTranslator.sharedTerms(long, Lang.ZH, Lang.EN))
        } finally {
            TermGlossary.install(null)
        }
    }

    /** 成人语境：普通句子不进入；出现明确成人说法后，后面几句（即使本身没有成人词）也按成人语境翻 */
    @Test
    fun adultContextIsSticky() {
        TermGlossary.install(glossary)
        com.offlinetranslator.app.mt.AdultContext.reset()
        com.offlinetranslator.app.mt.AdultContext.always = false
        assertEquals(false, com.offlinetranslator.app.mt.AdultContext.observe("你明天几点上班", Lang.ZH, 0L))
        assertEquals(true, com.offlinetranslator.app.mt.AdultContext.observe("小骚货，屁股撅起来", Lang.ZH, 1000L))
        assertEquals(true, com.offlinetranslator.app.mt.AdultContext.observe("张嘴", Lang.ZH, 2000L))
        assertEquals(false, com.offlinetranslator.app.mt.AdultContext.observe("你明天几点上班", Lang.ZH, 2000L + com.offlinetranslator.app.mt.AdultContext.WINDOW_MS + 1001))
        com.offlinetranslator.app.mt.AdultContext.reset()
        TermGlossary.install(null)
    }

    /**
     * 成人语境不能带偏普通对话（真机上出过：成人对话后念机场广播，被翻成“20岁及以上的情侣们”“你们俩的亲密时刻不到45分钟”）。
     * 一长段没有任何成人说法的话：不按成人语境翻，并且立刻退出；之后的短句也不再跟着算。
     */
    @Test
    fun adultContextDoesNotLeakIntoOrdinaryTalk() {
        val ctx = com.offlinetranslator.app.mt.AdultContext
        TermGlossary.install(glossary)
        ctx.reset()
        ctx.always = false
        var now = 0L
        assertEquals(true, ctx.observe("小骚逼喜不喜欢爸爸的鸡巴，屁股撅起来腰下去", Lang.ZH, now))
        // 紧跟着的短句还算同一场对话
        now += 10_000
        assertEquals(true, ctx.observe("舒服吗", Lang.ZH, now))
        // 机场广播：长、没有任何成人说法
        now += 60_000
        val announcement = "Attention, please. Flight 462 to Chicago, now boarding at gate 12. All passengers proceed immediately. " +
            "Final call for rows 20 and above. Have your boarding pass and photo ID ready for inspection. Thank you for your cooperation."
        assertEquals(false, ctx.observe(announcement, Lang.EN, now))
        // 之后的话（哪怕很短）都不再按成人语境
        now += 5_000
        assertEquals(false, ctx.observe("Thank you.", Lang.EN, now))
        now += 5_000
        assertEquals(false, ctx.observe("And if your connection slips under 45 minutes, speak to the transfer desk before you join the security queue.", Lang.EN, now))
        assertEquals(false, ctx.peek("好的，谢谢", Lang.ZH, now))

        // 没有成人说法的短句只在紧跟着成人的话时才算：隔久了、或连着好几句都没有，就不算
        ctx.reset()
        now = 0L
        assertEquals(true, ctx.observe("操我，用力", Lang.ZH, now))
        assertEquals(false, ctx.observe("你明天几点上班", Lang.ZH, now + ctx.HOT_MS + 1))
        ctx.reset()
        assertEquals(true, ctx.observe("操我，用力", Lang.ZH, 0L))
        for (i in 1..ctx.HOT_TURNS) assertEquals(true, ctx.observe("嗯$i", Lang.ZH, i * 1000L))
        assertEquals(false, ctx.observe("你明天几点上班", Lang.ZH, 9_000L))
        // 但只在成人语境才算数的说法，在最近几句之内仍然生效
        assertEquals(true, ctx.observe("腿抬高", Lang.ZH, 10_000L))

        // 真机 12-14：一大段约会闲聊里碰巧有 come over、flirting，不能跟着前文进成人语境；
        // flirting 本身也不再是“明确成人说法”
        ctx.reset()
        assertEquals(true, ctx.observe("操我，用力", Lang.ZH, 0L))
        val date = "Yeah, well, Priya, I was gonna come over, but you were with the manager and I didn't want to barge in. " +
            "Max, that was the club manager, not flirting. I was just finding somewhere we can hear each other. " +
            "Can we sit? Sure, give us a sec. Good. Sit. Okay, when you said you like being told what to do, joke or not?"
        assertEquals(false, ctx.observe(date, Lang.EN, 30_000L))
        ctx.reset()
        assertEquals(false, ctx.observe("I was flirting with you, Jonah. Badly, apparently.", Lang.EN, 0L))

        // 同一句重复问（流式、重试）结果不变，也不重复计数
        ctx.reset()
        assertEquals(true, ctx.observe("操我，用力", Lang.ZH, 0L))
        repeat(5) { assertEquals(true, ctx.observe("舒服吗", Lang.ZH, 1000L)) }
        ctx.reset()
        TermGlossary.install(null)
    }

    /**
     * 日常也会说的词不能把普通对话带进成人语境（12-15 用日常句子库查出：上床睡觉、离开房间、快餐、turn on the radio、
     * a bit harder、자기야、カフェラテ 都曾被当成成人话）。分两级（tests/bench/lexicon/everyday.json）：
     * 话题词（怀孕、避孕套、同性恋……）照常给译法但不进成人语境；撞车词平时连译法也不给。
     */
    @Test
    fun everydayWordsDoNotEnterAdultContext() {
        val ctx = com.offlinetranslator.app.mt.AdultContext
        TermGlossary.install(glossary)
        ctx.reset()
        ctx.always = false
        val everyday = listOf(
            "孩子们必须不看电视，上床睡觉。" to Lang.ZH, "他离开房间的时候向我鞠了躬。" to Lang.ZH, "中午随便吃个快餐吧。" to Lang.ZH,
            "把卡插进去，再输密码。" to Lang.ZH, "坐到新街口换1号线。" to Lang.ZH, "我怀孕了，下个月去医院建档。" to Lang.ZH,
            "附近哪里能买到避孕套？" to Lang.ZH, "卧槽，航班又取消了。" to Lang.ZH, "师傅别停，前面路口再停。" to Lang.ZH,
            "Can you turn on the radio, please?" to Lang.EN, "Two years ago it was a bit harder." to Lang.EN,
            "Please don't be so hard on me." to Lang.EN, "She's pregnant, the baby is due in March." to Lang.EN,
            "Fuck, I missed the bus." to Lang.EN, "I'd like extra virgin olive oil." to Lang.EN,
            "カフェラテを一つください。" to Lang.JA, "申込書をファックスで送ってください。" to Lang.JA,
            "자기야, 빨래 좀 돌려 줘. 수건 다 젖었어." to Lang.KO, "이러한 결과는 예상과 일치한다." to Lang.KO,
            "Pep Guardiola vô địch Premier League mùa trước." to Lang.VI, "เหี้ย! รถติดอีกแล้ว" to Lang.TH,
        )
        var now = 0L
        for ((text, lang) in everyday) {
            assertEquals(text, false, ctx.observe(text, lang, now))
            now += 1000
        }
        // 撞车词平时不给成人译法；话题词照常给译法
        assertTrue(glossary.lookup("Can you turn on the radio, please?", Lang.EN, Lang.ZH).isEmpty())
        assertTrue(glossary.lookup("中午随便吃个快餐吧。", Lang.ZH, Lang.EN).isEmpty())
        assertTrue(glossary.lookup("我们上床睡觉吧", Lang.ZH, Lang.EN).isEmpty())
        assertEquals(listOf("避孕套" to "condom"), glossary.lookup("附近哪里能买到避孕套？", Lang.ZH, Lang.EN))
        assertEquals(listOf("pregnant" to "怀孕"), glossary.lookup("She's pregnant, the baby is due in March.", Lang.EN, Lang.ZH))
        // 已经在成人语境里：话题词算一处命中，撞车词恢复成人译法
        ctx.reset()
        assertEquals(true, ctx.observe("操我，用力", Lang.ZH, 0L))
        assertEquals(true, ctx.observe("避孕套带了吗", Lang.ZH, 1000L))
        assertEquals(listOf("上床" to "sleep with"), glossary.lookup("我们上床吧", Lang.ZH, Lang.EN, adult = true))
        // 明确的床上话照样单独触发
        ctx.reset()
        assertEquals(true, ctx.observe("我想跟你上床", Lang.ZH, 0L))
        ctx.reset()
        assertEquals(true, ctx.observe("I need your cock inside me.", Lang.EN, 0L))
        ctx.reset()
        TermGlossary.install(null)
    }

    /**
     * 一句里凑齐两处证据也算成人话（12-15）：韩语、日语很多床上话本身和日常词撞车（보지、자지、入れて），词表分级后没有入口，
     * 整段亲密对话进不了成人语境。日常高频的撞车词和称呼（weak 表：자기야、젖었어、daddy、good girl、爸爸、哥哥）不算证据，
     * 所以“자기야…수건 다 젖었어”“Be a good girl for daddy”仍是普通句。人名 Dick、感叹 Fuck me 单独也不算。
     */
    @Test
    fun twoPiecesOfEvidenceEnterAdultContext() {
        val ctx = com.offlinetranslator.app.mt.AdultContext
        TermGlossary.install(glossary)
        ctx.always = false
        ctx.reset()
        assertEquals(2, glossary.evidence("오면 바로 박아 줘. 벌써 젖었어.", Lang.KO))
        assertEquals(true, ctx.observe("오면 바로 박아 줘. 벌써 젖었어.", Lang.KO, 0L))
        // 进入之后，紧跟着的短句还算同一场对话
        assertEquals(true, ctx.observe("택시 탈게. 삼십 분이면 도착해.", Lang.KO, 1000L))
        ctx.reset()
        assertEquals(true, ctx.observe("来，跪下，把嘴张开。", Lang.ZH, 0L))
        ctx.reset()
        assertEquals(true, ctx.observe("harder, don't stop", Lang.EN, 0L))
        ctx.reset()
        assertEquals(true, ctx.observe("I want your cock so bad.", Lang.EN, 0L))
        assertEquals(listOf("cock" to "鸡巴"), glossary.lookup("I want your cock so bad.", Lang.EN, Lang.ZH, adult = true))
        // 日常句：弱撞车词、称呼、人名、感叹都凑不成两处证据
        val everyday = listOf(
            "자기야, 빨래 좀 돌려 줘. 수건 다 젖었어." to Lang.KO, "비에 흠뻑 젖었는데 아무도 보지 못했어." to Lang.KO,
            "배 깔고 엎드려 자지마렴." to Lang.KO, "잘게 잘린 물고기요 프로펠라 사고 말이에요." to Lang.KO,
            "Be a good girl for daddy." to Lang.EN, "It's harder to get pregnant after 35." to Lang.EN,
            "Dick, that gives you a week to photograph her." to Lang.EN, "Fuck me, I forgot my keys." to Lang.EN,
            "He cocks the rifle and waits." to Lang.EN, "The survey asked how often married couples have sex." to Lang.EN,
            "履歴書はこの封筒に入れて人事部に提出して下さい。" to Lang.JA, "骨のおもちゃ、ずっとしゃぶってるよ。" to Lang.JA,
            "ロックフェラー家は有名だ。" to Lang.JA, "他是我哥哥，不是我爸爸。" to Lang.ZH, "到北京还得找你给我口饭吃。" to Lang.ZH,
            "โลกจะแตกแล้ว เธอพูดเรื่องอะไร" to Lang.TH, "Có đinh phía trước, Dom." to Lang.VI,
        )
        var now = 0L
        for ((text, lang) in everyday) {
            ctx.reset()
            assertEquals(text, false, ctx.observe(text, lang, now))
            now += 1000
        }
        assertTrue(glossary.lookup("Dick, that gives you a week to photograph her.", Lang.EN, Lang.ZH).isEmpty())
        ctx.reset()
        TermGlossary.install(null)
    }
}
