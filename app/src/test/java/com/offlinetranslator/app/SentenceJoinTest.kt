package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.SentenceJoin
import com.offlinetranslator.app.core.TurnWindow
import com.offlinetranslator.app.cut.CutRule
import com.offlinetranslator.app.cut.Heard
import com.offlinetranslator.app.cut.SentenceEnd
import com.offlinetranslator.app.cut.SmartCut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 按意思切段（D-001D）切完以后：半句并到下一段一起翻、两侧多带的声音按时刻剪字、气泡什么时候换 */
class SentenceJoinTest {
    private fun join(lang: String): SentenceJoin {
        val f = listOf("src/main/assets/cut/end-$lang.bin", "app/src/main/assets/cut/end-$lang.bin").map { File(it) }.first { it.exists() }
        return SentenceJoin(CutRule.of(lang, SentenceEnd.read(f.readBytes()))!!)
    }
    private val en by lazy { join("en") }
    private val zh by lazy { join("zh") }
    private fun sec(s: Double) = FloatArray((s * TurnWindow.SAMPLE_RATE).toInt()) { 0.1f }

    /** 来一段 [text]：和 ConversationController 一样，先 admit，再接上留着的半句、切片、记下每片译文 */
    private fun TurnWindow.say(text: String, gapMs: Long, out: (String) -> String): List<String> {
        // 和 ConversationController.openEnded 一样：这段自己像不像停在半句上，决定最后一个小句要不要单独成片
        admit(sec(3.0), cut = (if (from == Lang.ZH) zh else en).open(text), next = text, gapMs = gapMs)
        openSource = withCarry(text)
        openPieces = splitOpen(openSource)
        openOuts = openPieces.map(out)
        openTranslation = openOuts.joinToString("")
        return openPieces
    }

    /** 12-27 真机 cb24401：中文上一段在真停顿处切的、说完了的短句不再粘到下一段；停在“不/还”上的照接，话说到一半硬切的照接 */
    @Test
    fun chineseDoesNotHoldAFinishedSentenceAfterARealPause() {
        val t = TurnWindow(Lang.ZH, Lang.EN, ends = zh)
        fun say(text: String, paused: Boolean, gapMs: Long = 100) {
            t.admit(sec(2.0), cut = zh.open(text), next = text, gapMs = gapMs)
            t.endPaused = paused
            t.openSource = t.withCarry(text)
            t.openPieces = t.splitOpen(t.openSource)
            t.openOuts = t.openPieces.map { "<$it>" }
            t.openTranslation = t.openOuts.joinToString(" ")
        }
        say("就这这么多。", paused = true)
        say("好的，谢谢。", paused = true, gapMs = 1044)
        assertEquals("", t.carrySource)
        assertTrue(t.committedSource.startsWith("就这这么多"))
        // 下一段进来时，停顿前说完的“好的，谢谢。”不留（真机原句“这边还给你。”停在“给你”上，CutRule 当没说完，照接）
        // 停在收不住的字上（“的时候”）：停了也照样接
        say("我觉得这台车的动力很够用，尤其是在高速上超车的时候", paused = true)
        say("特别轻松而且很稳", paused = false)
        assertEquals("我觉得这台车的动力很够用，尤其是在高速上超车的时候", t.carrySource)
        assertEquals("我觉得这台车的动力很够用，尤其是在高速上超车的时候特别轻松而且很稳", t.openSource)
    }

    /**
     * 中文按句末切（SmartCut 的 sentence）、句号收住的整句不留给下一段（12-29 真机 92d7847：31 段接了 9 次，8 次是这种整句，
     * 句号被去掉硬连着重翻）；不是按句末切的、句号收住还是接了的，接上时中间留逗号。真机原句
     */
    @Test
    fun chineseDoesNotHoldASentenceCutAtFullStop() {
        val t = TurnWindow(Lang.ZH, Lang.EN, ends = zh)
        fun say(text: String, sentence: Boolean, gapMs: Long = 100) {
            t.admit(sec(2.0), cut = true, next = text, gapMs = gapMs)
            t.endPaused = false
            t.endSentence = sentence
            t.openSource = t.withCarry(text)
            t.openPieces = t.splitOpen(t.openSource)
            t.openOuts = t.openPieces.map { "<$it>" }
            t.openTranslation = t.openOuts.joinToString(" ")
        }
        say("在房车上连续住了九个月，这期我就来吐吐槽。", sentence = true)
        say("那我们现在给每个观众七颗星。", sentence = true)
        assertEquals("", t.carrySource)
        assertEquals("那我们现在给每个观众七颗星。", t.openSource)
        say("而且有的地方甚至不允接水。", sentence = true)
        say("那我们现在很多时候也会问AI。", sentence = true)
        assertEquals("", t.carrySource)
        // 一口气说太久硬切的（不是按句末切的）照旧可能接；接了就留逗号
        val u = TurnWindow(Lang.ZH, Lang.EN, ends = zh)
        u.admit(sec(2.0), cut = true, next = "x")
        u.openSource = "现在车里感觉是挺安静的。"; u.openPieces = listOf(u.openSource); u.openOuts = listOf("<a>"); u.openTranslation = "<a>"
        u.admit(sec(2.0), cut = true, next = "那如果我们把房车停到那么", gapMs = 100)
        assertEquals("现在车里感觉是挺安静的", u.carrySource)
        assertEquals("现在车里感觉是挺安静的，那如果我们把房车停到那么", u.withCarry("那如果我们把房车停到那么"))
    }

    /**
     * 中文没有句号时整片当半句留给下一段（上限 60 字）；接上来的整片还没说完就不再往下接（D-037L）。
     * D-037L 曾只留最后一个小句，12-28 长段测评中文 COMET 80.2→78.0（一句话被拆到两段翻），改回整片留
     */
    @Test
    fun chineseHoldsTheWholePieceWithoutFullStopAndNeverChains() {
        assertEquals("" to "这款车的空间很大，后排坐三个人", TurnWindow.splitTailTight("这款车的空间很大，后排坐三个人"))
        assertEquals("第一句。" to "第二句，还没", TurnWindow.splitTailTight("第一句。第二句，还没"))
        assertEquals("" to "一整段都没有标点", TurnWindow.splitTailTight("一整段都没有标点"))
        val t = TurnWindow(Lang.ZH, Lang.EN, ends = zh)
        fun say(text: String, cut: Boolean, gapMs: Long = 100): List<String> {
            t.admit(sec(3.0), cut = cut, next = text, gapMs = gapMs)
            t.openSource = t.withCarry(text)
            t.openPieces = t.splitOpen(t.openSource)
            t.openOuts = t.openPieces.map { "<$it>" }
            t.openTranslation = t.openOuts.joinToString(" ")
            return t.openPieces
        }
        // 有句号：说完的句子和后面的半句拆成两片
        assertEquals(listOf("动力很够用。", "尤其是在高速上超车的时候"), say("动力很够用。尤其是在高速上超车的时候", cut = true))
        // 下一段接着说：半句留下来接上，前面的定稿
        val p2 = say("特别轻松而且很稳", cut = true)
        assertEquals("动力很够用。", t.committedSource)
        assertEquals("尤其是在高速上超车的时候", t.carrySource)
        assertEquals(listOf("尤其是在高速上超车的时候特别轻松而且很稳"), p2)
        // 接上来的整片还是没说完：不再往下接，整片定稿
        say("然后油耗也不高", cut = true)
        assertEquals("", t.carrySource)
        assertTrue(t.committedSource.endsWith("尤其是在高速上超车的时候特别轻松而且很稳"))
        // 没有句号、只有逗号：不在逗号处拆，整片是一片
        val v = TurnWindow(Lang.ZH, Lang.EN, ends = zh)
        v.admit(sec(3.0), cut = true)
        assertEquals(listOf("今天下午，海面风浪较大"), v.splitOpen("今天下午，海面风浪较大"))
        // 句号后面的半句超过 60 字：不拆，也不留
        val long = "前面说的。" + "这一段话特别长".repeat(9)
        assertEquals(listOf(long), v.splitOpen(long))
    }

    @Test
    fun knowsWhetherTwoPiecesAreOneSentence() {
        assertTrue(en.joins("I was going to the", "station to meet my sister."))
        assertFalse(en.joins("I met my sister at the station.", "What time is dinner?"))
        assertFalse("句号后面用 and 起头算新的一句", en.joins("I met my sister at the station.", "And then we had dinner."))
        assertTrue(zh.joins("我昨天没去，因为", "我妈生病了。"))
        assertTrue("后面小写开头：识别自己也当一句", en.joins("This year they finally banned.", "forced child marriage."))
        assertTrue("前面没有句号", en.joins("I would like to thank all my colleagues", "Who helped us last week."))
        assertTrue("中文里逗号就能连着说的小句也一起翻", zh.joins("我昨天去医院了。", "医生说没事。"))
        assertFalse(zh.joins("你什么时候到的？", "我刚到"))
        assertFalse(en.joins("", "Hello."))
        assertFalse("同一句又说一遍", zh.joins("开饭时间早上9点至下午5点。", "开饭时间早上9点至下午5点。"))
        assertTrue(en.open("I was thinking about the"))
        assertTrue(en.open("I don't know what he"))
        assertFalse(en.open("I met my sister at the station."))
        assertFalse(en.open("That sounds good"))
        assertTrue(zh.open("然后我们就"))
        assertFalse(zh.open("我昨天去医院了。"))
    }

    @Test
    fun halfSentenceWaitsForTheRest() {
        val t = TurnWindow(Lang.EN, Lang.ZH, ends = en)
        t.say("I was going to the", 0) { "半句" }
        t.say("station to meet my sister.", 0) { "我正要去车站接我妹妹。" }
        assertEquals("I was going to the", t.carrySource)
        assertEquals("I was going to the station to meet my sister.", t.source())
        assertEquals("半句的译文被整句替换", "我正要去车站接我妹妹。", t.translation())
        assertEquals("每段单独识别，不连前面几段重认", 1, t.openCount)
    }

    @Test
    fun chineseHalfSentenceWaitsToo() {
        val t = TurnWindow(Lang.ZH, Lang.EN, ends = zh)
        t.say("我昨天没去，因为", 0) { "half" }
        // 没有句号：整片留下来，和下一段接成一句重翻
        t.say("我妈生病了。", 0) { "I didn't go yesterday because my mom was sick." }
        assertEquals("我昨天没去，因为我妈生病了。", t.source())
        assertEquals("I didn't go yesterday because my mom was sick.", t.translation())
    }

    @Test
    fun longPauseOrFinishedSentenceIsNotJoined() {
        val a = TurnWindow(Lang.EN, Lang.ZH, ends = en)
        a.say("I was going to the", SentenceJoin.MAX_GAP_MS) { "半句" }
        a.say("station to meet my sister.", SentenceJoin.MAX_GAP_MS) { "车站接我妹妹。" }
        assertEquals("隔了 2 秒以上：不并", "", a.carrySource)
        val b = TurnWindow(Lang.EN, Lang.ZH, ends = en)
        b.say("I met my sister at the station.", 0) { "我在车站见到了妹妹。" }
        b.say("What time is dinner?", 300) { "几点吃晚饭？" }
        assertEquals("", b.carrySource)
        assertEquals("我在车站见到了妹妹。几点吃晚饭？", b.translation())
    }

    @Test
    fun bubbleEndsAtASentence() {
        val t = TurnWindow(Lang.EN, Lang.ZH, ends = en)
        repeat(TurnWindow.BUBBLE_SEGMENTS - 1) { t.say("I met my sister at the station.", 300) { "好。" } }
        assertFalse(t.full)
        t.say("Then I was going to the", 300) { "半句" }
        assertFalse("正停在半句上：等说完再换气泡", t.full)
        t.say("station to meet my sister.", 0) { "好。" }
        assertTrue(t.full)
        repeat(TurnWindow.BUBBLE_SEGMENTS * 2) { t.say("and then I was going to the", 0) { "半句" } }
        assertTrue("一直是半句也有上限", t.full)
    }

    /** 12-31 真机 66eb58f：气泡满 4 段正好停在半句上、识别又给半句打了句号或问号，要听到下一段才知道没说完 */
    @Test
    fun fullBubbleHearsTheNextPieceBeforeClosing() {
        fun four(last: String) = TurnWindow(Lang.EN, Lang.ZH, ends = en).also { t ->
            repeat(TurnWindow.BUBBLE_SEGMENTS - 1) { t.say("I met my sister at the station.", 300) { "好。" } }
            t.say(last, 300) { "好。" }
        }
        val a = four("Or is there a worry that if their English is too good?")
        assertTrue(a.full)
        assertTrue(a.mayStay)
        assertFalse(a.closes("they just have way too many options to leave.", 0))
        a.say("they just have way too many options to leave.", 0) { "好。" }
        assertEquals("Or is there a worry that if their English is too good they just have way too many options to leave.", a.openSource)
        assertTrue("新的一句：换气泡", a.closes("Yeah, that tension is huge.", 0))
        val b = four("It really was a long day.")
        assertTrue(b.closes("We went home after that.", 0))
        assertTrue("隔太久：换", four("Because we are examining a system.").closes("that is designed to do this.", 3000))
        assertTrue("一个词的应声不用留", four("Right.").closes("the big one. Exactly.", 0))
        repeat(5) { a.say("and then the", 0) { "然后" } }
        assertFalse("有上限", a.mayStay)
        assertTrue(a.closes("other thing happened.", 0))
    }

    /** 其他用空格分词的语言同类问题：硬切开的半句留到下一段一起翻，气泡正好满了也先不换；停顿处切的照旧换 */
    @Test
    fun fullBubbleWaitsForAHardCutHalfInOtherLanguages() {
        for (l in listOf(Lang.VI, Lang.KO, Lang.RU)) {
            val t = TurnWindow(l, Lang.ZH)
            repeat(TurnWindow.BUBBLE_SEGMENTS) { t.admit(sec(3.0), cut = false) }
            assertTrue(t.full)
            val u = TurnWindow(l, Lang.ZH)
            repeat(TurnWindow.BUBBLE_SEGMENTS) { u.admit(sec(3.0), cut = true) }
            assertFalse(u.full)
            repeat(TurnWindow.BUBBLE_SEGMENTS) { u.admit(sec(3.0), cut = true) }
            assertTrue("有上限", u.full)
        }
    }

    /** 12-31 真机 66eb58f：一段里前一句说完了、后一句只有半句（也带句号），连在一起翻过；下一段接着说时只把后半句留下重翻 */
    @Test
    fun holdsOnlyTheLastSentenceOfAPiece() {
        val t = TurnWindow(Lang.EN, Lang.ZH, ends = en)
        t.say("That is a real classroom. Because we are examining a system.", 0) { "那是真实的教室。因为我们正在研究一个系统。" }
        t.say("that is explicitly designed to produce global communicators.", 0) { "因为我们研究的系统就是为培养全球沟通者设计的。" }
        assertEquals("Because we are examining a system", t.carrySource)
        assertEquals("因为我们正在研究一个系统。", t.carryOut)
        assertEquals("That is a real classroom.", t.committedSource)
        assertEquals("那是真实的教室。", t.committedTranslation)
        assertEquals("Because we are examining a system that is explicitly designed to produce global communicators.", t.openSource)
        // 句数对不上（译文把两句并成一句）：整片够短就整片留着重翻
        val u = TurnWindow(Lang.EN, Lang.ZH, ends = en)
        u.say("Because that's what this is. A number like 520 million.", 0) { "因为情况就是这样，有5.2亿。" }
        u.say("tells you instantly that this is not just some niche debate.", 0) { "好。" }
        assertEquals("Because that's what this is. A number like 520 million", u.carrySource)
        // 应声不留
        val v = TurnWindow(Lang.EN, Lang.ZH, ends = en)
        v.say("We all expect that. Right.", 0) { "我们都这么想。对。" }
        v.say("exactly.", 0) { "没错。" }
        assertEquals("", v.carrySource)
    }

    @Test
    fun bubbleWaitsWhenEnglishTailHasNoStop() {
        // 12-31 真机 66eb58f：气泡满 4 段时最后一截没句号、结尾是实词，原来照样换气泡，半句单独翻
        val t = TurnWindow(Lang.EN, Lang.ZH, ends = en)
        repeat(TurnWindow.BUBBLE_SEGMENTS - 1) { t.say("I met my sister at the station.", 300) { "好。" } }
        t.say("Because you really cannot understand", 300) { "因为你真的无法理解。" }
        assertFalse("没句号：话还没说完，不换气泡", t.full)
        t.say("what's happening to a student in a classroom.", 0) { "好。" }
        assertTrue(t.full)
    }

    @Test
    fun keepsOnlyWordsInsideThePiece() {
        val en = arrayOf("▁the", "▁sta", "tion", "▁is", "▁closed", ".", "▁We")
        val at = floatArrayOf(0.4f, 1.0f, 1.2f, 3.0f, 3.4f, 3.7f, 5.1f)
        assertEquals("is closed.", Heard.within(en, at, 3.0, 5.0, false))
        assertEquals("词尾落在界外也跟着词头走", "the station", Heard.within(en, at, 0.0, 1.1, false))
        val zh = arrayOf("我", "去", "了", "。", "你", "呢", "？")
        assertEquals("标点跟着前一个字", "去了。", Heard.within(zh, floatArrayOf(0.2f, 1.0f, 1.2f, 1.6f, 1.7f, 1.9f, 2.0f), 0.9, 1.5, true))
        assertEquals("", Heard.within(zh, FloatArray(0), 0.0, 9.0, true))
    }

    @Test
    fun seamWordsAreNeitherDoubledNorLost() {
        fun cut(text: String, lo: Double, prev: String, zh: Boolean = false): String {
            val t = if (zh) text.map { it.toString() } else text.split(" ").map { "▁$it" }
            return Heard.within(t.toTypedArray(), FloatArray(t.size) { it.toFloat() }, lo, 99.0, zh, prev)
        }
        assertEquals("have two tickets left", cut("on the bright side, we have two tickets left", 4.0, "On the bright side, we"))
        assertEquals("The bus is late.", cut("we walked to the station. The bus is late.", 4.0, "so we walked to the station."))
        assertEquals("自己去买票", cut("车站到了？我自己去买票", 5.0, "车站到了？我", zh = true))
        assertEquals("真说了两遍的不去", "not the small one", cut("I want the big one, not not the small one", 6.0, "I want the big one, not"))
        assertEquals("前一段已经打了句号，词归这边", "You can park here", cut("the shop is behind You can park here", 4.0, "the shop is behind you."))
        assertEquals("剩不下字就不去", "Yes.", cut("tea? Mmm. Yes.", 2.0, "Yes."))
        assertEquals("两边都没有的补上", "trains are never late", cut("here, as I said, trains are never late", 4.0, "and here, as I said,"))
        assertEquals("没有前文照旧", "we have two", cut("on the bright side, we have two", 4.0, ""))
    }

    /** 真机中文包 12-28：下一句第一个字粘在段尾、“吗”掉到下一段。时刻是真录音里量出来的（句子换成自己编的） */
    @Test
    fun pieceEndsWhereItWasHeardAlone() {
        fun end(text: String, gap: Double, hi: Double, said: String, sure: Boolean = true) =
            Heard.within(text.map { it.toString() }.toTypedArray(), FloatArray(text.length) { (it * gap).toFloat() }, -1.0, hi, true, "", said, sure)
        // “你”的时刻只比刀早 0.02 秒
        assertEquals("店要关门了", end("店要关门了你快点走", 0.2, 1.02, "店要关门了"))
        assertEquals("离刀远的不动", "店要关门了你", end("店要关门了你快点走", 0.2, 1.15, "店要关门了"))
        assertEquals("时刻晚了一格的补回来", "店要关门了", end("店要关门了你快点走", 0.2, 0.78, "店要关门了"))
        assertEquals("连着听漏了句尾的字", "你是新来的吗", end("你是新来的第二件事", 0.2, 1.0, "你是新来的吗"))
        assertEquals("和草稿对不上的不补", "你是新来的", end("你是新来的第二件事", 0.2, 1.0, "你是新来的吗", sure = false))
        assertEquals("叠字不动", "谢谢", end("谢谢你先走吧", 0.2, 0.38, "谢谢"))
        assertEquals("没单独听过照旧", "店要关门了你", end("店要关门了你快点走", 0.2, 1.02, ""))
        assertEquals("The shop is closing.", Heard.within(arrayOf("▁The", "▁shop", "▁is", "▁closing", ".", "▁You", "▁can"),
            floatArrayOf(0f, 0.3f, 0.6f, 0.9f, 1.2f, 1.28f, 1.5f), -1.0, 1.3, false, "", "The shop is closing."))
        assertEquals("单独听漏了句尾的词，不赶到下一段", "The shop is closing now.", Heard.within(arrayOf("▁The", "▁shop", "▁is", "▁closing", "▁now", ".", "▁You"),
            floatArrayOf(0f, 0.3f, 0.6f, 0.9f, 1.28f, 1.3f, 1.5f), -1.0, 1.32, false, "", "The shop is closing."))
    }

    @Test
    fun missingPauseScoreStillCuts() {
        val why = ArrayList<String>()
        val rule = CutRule.of("en", SentenceEnd.read(listOf("src/main/assets/cut/end-en.bin", "app/src/main/assets/cut/end-en.bin").map { File(it) }.first { it.exists() }.readBytes()))!!
        fun run(fromStart: Boolean): Double {
            var from = -1.0
            val s = SmartCut(rule, { }, { f, _, _, w -> from = f; why.add(w) }, { lo, hi, _ -> (lo + hi) / 2 }, { _, _, _ -> 0.0 }, fromStart)
            repeat((2.0 / SmartCut.FRAME).toInt()) { s.window(0f) }
            repeat((1.5 / SmartCut.FRAME).toInt()) { s.window(0.9f) }
            repeat((2.0 / SmartCut.FRAME).toInt()) { s.window(0f) }
            return from
        }
        assertEquals("按住说话：第一句从录音开头补起", 0.0, run(true), 1e-6)
        assertEquals("英语开口前往回带 PRE_ROLL", 2.0 - SmartCut.PRE_ROLL, run(false), 0.05)
        assertEquals(listOf("pause-late", "pause-late"), why)
    }

    /** 模拟器整机测试 12-25：同一句连说几遍被并成一长串，翻译模型只翻出一遍 */
    @Test
    fun repeatedSentenceIsNotJoined() {
        val t = TurnWindow(Lang.ZH, Lang.EN, ends = zh)
        listOf("开饭时间早上9点至下午5点。", "开放时间早上9点至下午5点。", "开放时间早上9点至下午5点。").forEach {
            assertEquals(listOf(it), t.say(it, 700) { "Open from 9 to 5." })
        }
    }
}
