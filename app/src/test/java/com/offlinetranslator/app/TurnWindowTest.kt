package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.TurnWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** D-015：长段说话的“定稿 + 未定稿”一轮话（TurnWindow） */
class TurnWindowTest {
    private fun sec(s: Float) = FloatArray((s * TurnWindow.SAMPLE_RATE).toInt()) { 0.1f }

    @Test
    fun windowGrowsUntilLimitThenCommits() {
        val t = TurnWindow(Lang.EN, Lang.ZH, TurnWindow.MAX_OPEN_SECONDS * TurnWindow.SAMPLE_RATE)   // 按 20 秒窗口写的例子
        assertFalse(t.admit(sec(6f)))
        t.openSource = "So the thing is"
        t.openTranslation = "问题是"
        // 第二段：两段一起重新识别（中间垫 0.2 秒静音）
        val w = t.peekWindow(sec(5f))
        assertEquals((11.2f * TurnWindow.SAMPLE_RATE).toInt(), w.size)
        assertFalse(t.admit(sec(5f)))
        assertEquals(2, t.openCount)
        assertEquals(w.size, t.windowAudio().size)
        t.openSource = "So the thing is, we never booked the hotel"
        t.openTranslation = "问题是，我们根本没订酒店"
        assertNull(t.contextLine())
        // 第三段 10 秒：拼起来超过 20 秒 → 前两段定稿，只重识别这一段
        val third = sec(10f)
        assertSame(third, t.peekWindow(third))
        assertTrue(t.admit(third))
        assertEquals(1, t.openCount)
        assertEquals("So the thing is, we never booked the hotel", t.committedSource)
        assertEquals("问题是，我们根本没订酒店", t.committedTranslation)
        assertEquals("So the thing is, we never booked the hotel", t.contextLine())
        t.openSource = "and the flight was cancelled."
        assertEquals("So the thing is, we never booked the hotel, and the flight was cancelled.", t.source())
        assertEquals("问题是，我们根本没订酒店航班也取消了。", t.translation("航班也取消了。"))
    }

    @Test
    fun singleLongSegmentStandsAlone() {
        val t = TurnWindow(Lang.ZH, Lang.EN)
        val long = sec(25f)   // 说话检测最长 25 秒硬切
        assertSame(long, t.peekWindow(long))
        assertFalse(t.admit(long))
        t.openSource = "我们先去酒店"
        t.openTranslation = "Let's go to the hotel first"
        assertTrue(t.admit(sec(2f)))
        assertEquals("Let's go to the hotel first", t.committedTranslation)
        assertEquals("Let's go to the hotel first and then eat", t.translation("and then eat"))
    }

    @Test
    fun contextKeepsOnlyTheTail() {
        val t = TurnWindow(Lang.ZH, Lang.EN)
        t.admit(sec(1f))
        t.openSource = "一".repeat(100)
        t.commit()
        assertEquals(TurnWindow.CONTEXT_UNITS, t.contextLine()!!.length)
        val e = TurnWindow(Lang.EN, Lang.ZH)
        e.admit(sec(1f))
        e.openSource = (1..100).joinToString(" ") { "w$it" }
        e.commit()
        assertTrue(e.contextLine()!!.startsWith("w"))
        assertTrue(e.contextLine()!!.endsWith("w100"))
    }

    @Test
    fun joinTranslationBySpacing() {
        assertEquals("你好世界", TurnWindow.joinTranslation("你好", "世界", Lang.ZH))
        assertEquals("Hello world", TurnWindow.joinTranslation("Hello", "world", Lang.EN))
        assertEquals("Hello", TurnWindow.joinTranslation("Hello", " ", Lang.EN))
        assertEquals("สวัสดีครับ", TurnWindow.joinTranslation("สวัสดี", "ครับ", Lang.TH))
    }

    @Test
    fun splitLikeFollowsPreviousPiecesAndFixesWords() {
        // 中文：重识别改了一个字（工园→公园），切点仍落在原来的停顿处
        assertEquals(
            listOf("我们今天去公园", "然后吃饭", "再回家"),
            TurnWindow.splitLike("我们今天去公园，然后吃饭，再回家", listOf("我们今天去工园", "然后吃饭"), Lang.ZH),
        )
        // 英语：被停顿切开的词连起来了，切点挪到词边界
        assertEquals(
            listOf("so the thing is we", "never booked", "the hotel and then"),
            TurnWindow.splitLike("so the thing is we never booked the hotel and then", listOf("so the thing is we", "never book"), Lang.EN),
        )
        assertEquals(listOf("hello there"), TurnWindow.splitLike(" hello there ", emptyList(), Lang.EN))
    }

    @Test
    fun piecesReuseCachedTranslationAndCarryContext() {
        val t = TurnWindow(Lang.ZH, Lang.EN)
        t.admit(sec(3f))
        assertEquals(listOf("我们今天去公园"), t.splitOpen("我们今天去公园"))
        t.openPieces = listOf("我们今天去工园")
        t.admit(sec(3f))
        val p = t.splitOpen("我们今天去公园然后吃饭")
        assertEquals(listOf("我们今天去公园", "然后吃饭"), p)
        assertEquals(emptyList<String>(), t.contextFor(p, 0))
        assertEquals(listOf("我们今天去公园"), t.contextFor(p, 1))
        t.remember("然后吃饭", listOf("我们今天去公园"), "and then eat")
        assertEquals("and then eat", t.cached("然后吃饭", listOf("我们今天去公园")))
        assertNull(t.cached("然后吃饭", emptyList()))
        // 定稿后，定稿部分最后两段给后面的段当上文
        t.openPieces = p
        t.openSource = "我们今天去公园然后吃饭"
        t.commit()
        assertEquals(listOf("我们今天去公园", "然后吃饭"), t.contextFor(listOf("再回家"), 0))
    }

    /** D-020：停顿时提前打分按“这一段并进来以后”的样子切（还没 admit），切法和正式那路 admit 之后一样 */
    @Test
    fun splitOpenBeforeAdmitMatchesAfter() {
        val t = TurnWindow(Lang.ZH, Lang.EN)
        t.admit(sec(3f))
        t.openPieces = listOf("我们今天去公园")
        val early = t.splitOpen("我们今天去公园然后吃饭", pendingSegments = 1)
        // 不算将要并进来的那段：只有一段录音时整段不切，和正式那路对不上（D-019 以前提前打分命中不了的原因之一）
        assertEquals(listOf("我们今天去公园然后吃饭"), t.splitOpen("我们今天去公园然后吃饭"))
        t.admit(sec(3f))
        assertEquals(t.splitOpen("我们今天去公园然后吃饭"), early)
        assertEquals(listOf("我们今天去公园", "然后吃饭"), early)
    }

    @Test
    fun joinQueuedSegments() {
        // D-018L：排着队的两段并成一段，中间垫一小段安静；超过整轮窗口就不并
        val sr = TurnWindow.SAMPLE_RATE
        val a = FloatArray(3 * sr) { 0.5f }
        val b = FloatArray(2 * sr) { -0.5f }
        val j = TurnWindow.joinQueued(a, b, Lang.ZH)!!
        assertEquals(a.size + TurnWindow.GAP_SAMPLES + b.size, j.size)
        assertEquals(0.5f, j[a.size - 1], 0f)
        assertEquals(0f, j[a.size], 0f)
        assertEquals(-0.5f, j[a.size + TurnWindow.GAP_SAMPLES], 0f)
        assertEquals(null, TurnWindow.joinQueued(FloatArray(6 * sr), FloatArray(4 * sr), Lang.ZH))
        // 日语窗口 20 秒，同样长度能并
        assertEquals(true, TurnWindow.joinQueued(FloatArray(6 * sr), FloatArray(4 * sr), Lang.JA) != null)
    }

    /** D-016/D-017L 提速：中文/越南语/英语未定稿窗口 10 秒，其他语言 20 秒（和 longform_bench.open_seconds 同） */
    @Test
    fun openWindowPerLanguage() {
        assertEquals(10, TurnWindow.openSecondsFor(Lang.ZH))
        assertEquals(10, TurnWindow.openSecondsFor(Lang.VI))
        assertEquals(10, TurnWindow.openSecondsFor(Lang.EN))
        assertEquals(20, TurnWindow.openSecondsFor(Lang.JA))
        val z = TurnWindow(Lang.ZH, Lang.EN)
        assertFalse(z.admit(sec(6f)))
        assertTrue(z.admit(sec(5f)))      // 6+0.2+5 > 10 秒 → 前面定稿
        val e = TurnWindow(Lang.JA, Lang.ZH)
        assertFalse(e.admit(sec(6f)))
        assertFalse(e.admit(sec(5f)))
    }

    @Test
    fun reRecognitionKeepsOldWordsWhenTheyGotWorse() {
        // D-031L，真机 12-23 的三种改错：否定词没了（意思反了）、数字变了、整截丢掉；改对的照常换，新说的话不动
        val en = Lang.EN
        assertEquals(
            "the algorithm isn't a neutral judge it's a tool wielded by the government and so",
            TurnWindow.keepStable("the algorithm is a neutral judge wielded by the government and so", listOf("the algorithm isn't a neutral judge it's a tool wielded by the guild"), en),
        )
        assertEquals(
            "streamers from over 80 different countries joined last year",
            TurnWindow.keepStable("streamers from over 50 different countries joined last year", listOf("streamers from over 80", "different countries"), en),
        )
        assertEquals(
            "he teaches calligraphy to children in a small town and then",
            TurnWindow.keepStable("he teaches in a small town and then", listOf("he teaches calligraphy to children in a small town"), en),
        )
        assertEquals("I can't go there tomorrow", TurnWindow.keepStable("I can go there tomorrow", listOf("I can't go there"), en))
        // 改对的：原样用新的
        val better = "another case in the research involving a 22-year-old dancer goes by the pseudonym"
        assertSame(better, TurnWindow.keepStable(better, listOf("in the Serbian Republic of the country called Answer"), en))
        val deduped = "so we went went home and slept"
        assertSame(deduped, TurnWindow.keepStable(deduped, listOf("so we went went went went home"), en))
        val zh = "我们今天去公园，然后吃饭"
        assertSame(zh, TurnWindow.keepStable(zh, listOf("我们今天去工园"), Lang.ZH))
        assertEquals("我不想去公园，然后吃饭", TurnWindow.keepStable("我想去公园，然后吃饭", listOf("我不想去公园"), Lang.ZH))
    }

    @Test
    fun bubbleIsFullAfterFourSegmentsOrThirtySeconds() {
        // D-031L：一个气泡最多并 4 段或 30 秒，之后另起气泡
        val t = TurnWindow(Lang.EN, Lang.ZH)
        repeat(3) { t.admit(FloatArray(16000 * 2)); assertFalse(t.full) }
        t.admit(FloatArray(16000 * 2))
        assertTrue(t.full)
        val long = TurnWindow(Lang.EN, Lang.ZH)
        long.admit(FloatArray(16000 * 12)); long.admit(FloatArray(16000 * 12))
        assertFalse(long.full)
        long.admit(FloatArray(16000 * 7))
        assertTrue(long.full)
    }

    @Test
    fun seamOverlapIsCutFromAudioWhenMergedAndFromTextWhenAlone() {
        // D-033L：必切后的下一段开头多带切口前 2 秒录音
        val sr = 16000
        fun ramp(from: Int, n: Int) = FloatArray(n) { (from + it).toFloat() }
        // 能并进未定稿部分一起识别：重叠那截前面已经有了，去掉，紧挨着接上（不垫静音）
        val t = TurnWindow(Lang.EN, Lang.ZH)
        t.admit(ramp(0, sr * 3))
        val second = ramp(sr * 1, sr * 4)                      // 开头 2 秒是上一段的最后 2 秒
        val peek = t.peekWindow(second, sr * 2)
        assertEquals(sr * 5, peek.size)
        assertEquals((sr * 3).toFloat(), peek[sr * 3], 0f)
        t.admit(second, sr * 2)
        assertEquals(sr * 5, t.windowAudio().size)
        assertEquals(sr * 5L, t.heardSamples)
        assertEquals(0, t.openHeadOverlap)
        assertEquals("anything", t.trimSeam("anything"))
        // 并不进去（前面的要先定稿）：这一段带着重叠单独识别，文字上按已定稿的原文去重，定稿的原文不动
        val u = TurnWindow(Lang.EN, Lang.ZH)
        u.admit(FloatArray(sr * 9))
        u.openSource = "the algorithm isn't a neutral judge of."
        val next = FloatArray(sr * 9)
        assertSame(next, u.peekWindow(next, sr * 2))
        assertTrue(u.admit(next, sr * 2))
        assertEquals(sr * 2, u.openHeadOverlap)
        assertEquals("what people want to watch", u.trimSeam("A neutral judge of what people want to watch"))
        assertEquals("lcs", u.lastSeam)
        assertEquals("the algorithm isn't a neutral judge of.", u.committedSource)
        // 另起气泡：用上一个气泡的原文去重
        val v = TurnWindow(Lang.EN, Lang.ZH)
        v.seamTail = "they sell it in over eighty countries"
        v.admit(FloatArray(sr * 9), sr * 2)
        assertEquals("and the money goes back", v.trimSeam("over eighty countries and the money goes back"))
        // 对不上：原样，不硬删
        assertEquals("Money comes from the platform", v.trimSeam("Money comes from the platform"))
        assertEquals("plain", v.lastSeam)
    }
}
