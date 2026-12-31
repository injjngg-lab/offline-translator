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
        // R96：泰文不写句号，靠空格分句
        assertEquals("ผมมาถึงแล้ว คุณอยู่ที่ไหน", TurnWindow.joinTranslation("ผมมาถึงแล้ว", "คุณอยู่ที่ไหน", Lang.TH))
        assertEquals("ຂ້ອຍມາຮອດແລ້ວ ເຈົ້າຢູ່ໃສ", TurnWindow.joinTranslation("ຂ້ອຍມາຮອດແລ້ວ", "ເຈົ້າຢູ່ໃສ", Lang.LO))
        assertEquals("老挝文没有空格也要截短", 180, TurnWindow.tail("ກ".repeat(400), Lang.LO).length)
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
        // 韩语窗口 20 秒，同样长度能并；日语 D-001JP 起也是 10 秒
        assertEquals(true, TurnWindow.joinQueued(FloatArray(6 * sr), FloatArray(4 * sr), Lang.KO) != null)
        assertEquals(null, TurnWindow.joinQueued(FloatArray(6 * sr), FloatArray(4 * sr), Lang.JA))
    }

    /** D-016/D-017L/D-001JP 提速：中文/越南语/英语/日语未定稿窗口 10 秒，其他语言 20 秒（和 longform_bench.open_seconds 同） */
    @Test
    fun openWindowPerLanguage() {
        assertEquals(10, TurnWindow.openSecondsFor(Lang.ZH))
        assertEquals(10, TurnWindow.openSecondsFor(Lang.VI))
        assertEquals(10, TurnWindow.openSecondsFor(Lang.EN))
        assertEquals(10, TurnWindow.openSecondsFor(Lang.JA))
        assertEquals(20, TurnWindow.openSecondsFor(Lang.KO))
        val z = TurnWindow(Lang.ZH, Lang.EN)
        assertFalse(z.admit(sec(6f)))
        assertTrue(z.admit(sec(5f)))      // 6+0.2+5 > 10 秒 → 前面定稿
        val e = TurnWindow(Lang.KO, Lang.ZH)
        assertFalse(e.admit(sec(6f)))
        assertFalse(e.admit(sec(5f)))
    }

    /** D-008E：硬切段最后那片半句会留给下一段时，不用先单独翻好它（wouldHoldTail 和 commit 的判断一致） */
    @Test
    fun wouldHoldTailMatchesCommit() {
        val t = TurnWindow(Lang.EN, Lang.ZH)
        t.admit(sec(9f), cut = true)
        assertTrue(t.wouldHoldTail(listOf("We went there.", "and then we")))
        assertTrue(t.wouldHoldTail(listOf("We went there.")))                  // 段尾句号不算数（硬切段识别常补假句号）
        assertFalse(t.wouldHoldTail(listOf("We went there. And then we")))     // 片里还有句号：不是单独的半句
        val p = TurnWindow(Lang.EN, Lang.ZH)
        p.admit(sec(9f))                                                         // 停顿切的
        assertFalse(p.wouldHoldTail(listOf("and then we")))
        val z = TurnWindow(Lang.ZH, Lang.EN)
        z.admit(sec(9f), cut = true)
        assertFalse(z.wouldHoldTail(listOf("然后我们")))                          // 按字写的语言不留
    }

    /** D-007E 拼接再截：硬切的一段定稿后，下一段第一段要带上它的原文；停顿切的不带 */
    @Test
    fun seamAfterForcedCut() {
        val t = TurnWindow(Lang.EN, Lang.ZH)
        t.admit(sec(9f), cut = true)
        t.openSource = "it's easy to look at that screen."
        t.openPieces = listOf("it's easy to look at that screen.")
        assertEquals(null, t.seamFor(listOf("x"), 0))   // 还没定稿
        assertTrue(t.admit(sec(9f), cut = false))       // 9+0.2+9 > 10 秒 → 前一段定稿
        assertEquals("it's easy to look at that screen.", t.seamFor(listOf("And see this ticket."), 0))
        assertEquals(null, t.seamFor(listOf("a", "b"), 1))
        t.openSource = "And see this ticket."
        t.openPieces = listOf("And see this ticket.")
        assertTrue(t.admit(sec(9f)))                    // 前一段是停顿切的 → 不带
        assertEquals(null, t.seamFor(listOf("Next."), 0))
        // 新气泡紧接着上一个气泡的必切点：带上一个气泡的原文
        val n = TurnWindow(Lang.EN, Lang.ZH)
        n.seamTail = "We went to the market and"
        n.admit(sec(3f))
        assertEquals(null, n.seamFor(listOf("bought apples."), 0))
        n.tailCut = true
        assertEquals("We went to the market and", n.seamFor(listOf("bought apples."), 0))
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

    @Test
    fun unfinishedTailOfAHardCutIsHeldBackAndJoinedToTheNextPiece() {
        // D-033L 第 3 步：一口气说太久被硬切的一段，最后没说完的半句不单独定稿，留给下一段接成整句重翻
        assertEquals("So that was it." to "And then Mr. Smith said the U.S. market is what people",
            TurnWindow.splitTail("So that was it. And then Mr. Smith said the U.S. market is what people"))
        assertEquals("" to "no stop here at all.", TurnWindow.splitTail("no stop here at all."))
        val sr = 16000
        val t = TurnWindow(Lang.EN, Lang.ZH)
        t.admit(FloatArray(sr * 11), 0, cut = true)
        val first = "The algorithm decides. It isn't a neutral judge of."
        t.openSource = first
        val p = t.splitOpen(first)
        assertEquals(listOf("The algorithm decides.", "It isn't a neutral judge of."), p)
        t.openPieces = p
        t.openOuts = listOf("算法说了算。", "它不是一个中立的裁判的。")
        t.openTranslation = "算法说了算。它不是一个中立的裁判的。"
        assertTrue(t.admit(FloatArray(sr * 11), sr * 2, cut = true))
        // 定稿的只有说完整的那句，句号是真的，照留
        assertEquals("The algorithm decides.", t.committedSource)
        assertEquals("算法说了算。", t.committedTranslation)
        assertEquals("It isn't a neutral judge of", t.carrySource)
        val text = t.withCarry(t.trimSeam("A neutral judge of what people want. They sell it in over"))
        assertEquals("It isn't a neutral judge of what people want. They sell it in over", text)
        // 屏幕上的原文只增不减
        assertEquals("The algorithm decides. It isn't a neutral judge of what people want. They sell it in over", t.source(text))
        val p2 = t.splitOpen(text)
        assertEquals(listOf("It isn't a neutral judge of what people want.", "They sell it in over"), p2)
        assertTrue(t.tailJoined(0))
        assertFalse(t.tailJoined(1))
        assertNull(t.seamFor(p2, 0))
        // 半句原来的译文先留在第一片上
        assertEquals("它不是一个中立的裁判的。", t.paras(p2, listOf(t.carryOut, ""))[1].translation)
        // 停顿切出来的段照旧整段定稿，不留半句
        val u = TurnWindow(Lang.EN, Lang.ZH)
        u.admit(FloatArray(sr * 9))
        u.openSource = "First point. Second"
        u.openPieces = u.splitOpen(u.openSource)
        assertEquals(1, u.openPieces.size)
        u.openOuts = listOf("第一点。第二")
        u.openTranslation = "第一点。第二"
        u.admit(FloatArray(sr * 9))
        assertEquals("", u.carrySource)
        // 中文不拆
        val z = TurnWindow(Lang.ZH, Lang.EN)
        z.admit(FloatArray(sr * 11), 0, cut = true)
        assertEquals(1, z.splitOpen("第一句。第二句还没").size)
    }

    /** R94 同类问题（12-25 各语言排查）：整轮重识别把否定词弄丢时留旧的，中英以外的语言也要认得 */
    @Test fun keepsNegationInEveryLanguage() {
        fun same(lang: Lang, old: String, new: String) = assertEquals("$lang $new", old, TurnWindow.keepStable(new, listOf(old), lang))
        same(Lang.EN, "he is not going home today", "he is going home today")
        same(Lang.ZH, "他今天不回家吃饭", "他今天回家吃饭")
        same(Lang.JA, "今日は予約できません明日来ます", "今日は予約できます明日来ます")
        same(Lang.JA, "昨日は行かなかったと思います", "昨日は行ったと思います")
        same(Lang.TH, "วันนี้ไม่ไปทำงานครับ", "วันนี้ไปทำงานครับ")
        same(Lang.TH, "คุณอย่าไปที่นั่นนะ", "คุณไปที่นั่นนะ")
        same(Lang.TH, "ตรงนี้ห้ามจอดรถนะครับ", "ตรงนี้จอดรถนะครับ")
        same(Lang.TH, "พรุ่งนี้ไปด้วยกันหรือเปล่าครับ", "พรุ่งนี้ไปด้วยกันหรือครับ")
        same(Lang.LO, "ມື້ນີ້ບໍ່ໄປເຮັດວຽກ", "ມື້ນີ້ໄປເຮັດວຽກ")
        same(Lang.LO, "ເຈົ້າຢ່າໄປຫັ້ນເດີ້", "ເຈົ້າໄປຫັ້ນເດີ້")
        same(Lang.KO, "저는 오늘 안 가요 정말", "저는 오늘 가요 정말")
        same(Lang.KO, "거기 가지 마세요 위험해요", "거기 가지 위험해요")
        same(Lang.KO, "저는 못해요 그런 일", "저는 해요 그런 일")
        same(Lang.VI, "hôm nay tôi không đi làm", "hôm nay tôi đi làm")
        same(Lang.RU, "я сегодня не пойду на работу", "я сегодня пойду на работу")
        same(Lang.RU, "Туда нельзя ходить вечером", "Туда можно ходить вечером")
        // D-001HM：印地语、马来语
        same(Lang.HI, "मैं आज ऑफिस नहीं जाऊँगा भाई", "मैं आज ऑफिस जाऊँगा भाई")
        same(Lang.HI, "वहाँ रात को मत जाना यार", "वहाँ रात को जाना यार")
        same(Lang.MS, "hari ini saya tak pergi kerja", "hari ini saya pergi kerja")
        same(Lang.MS, "awak jangan pergi sana malam ini", "awak pergi sana malam ini")
        // मतलब 里的 मत、句尾反问的 ना 不当成否定
        assertEquals("इसका मतलब क्या है भाई", TurnWindow.keepStable("इसका मतलब क्या है भाई", listOf("इसका मतलब क्या था भाई"), Lang.HI))
        // 没有丢否定词的改动照用新的；안녕、안에 不当成否定
        val fixed = "저는 안녕히 잘 지냈어요 정말"
        assertEquals("저는 아주 잘 지냈어요 정말", TurnWindow.keepStable("저는 아주 잘 지냈어요 정말", listOf(fixed), Lang.KO))
        assertEquals("วันนี้ฉันไปโรงเรียน", TurnWindow.keepStable("วันนี้ฉันไปโรงเรียน", listOf("วันนี้ฉันไปโรงเลียน"), Lang.TH))
    }

    /** 老挝语词间不空格：带给翻译的上文要按字母截，按词数截等于不截 */
    @Test fun laoContextTailIsCapped() {
        val long = "ມື້ນີ້ອາກາດດີຫຼາຍ ".repeat(40)
        assertEquals(TurnWindow.CONTEXT_UNITS * 3, TurnWindow.tail(long, Lang.LO).length)
        assertEquals("ສະບາຍດີ", TurnWindow.tail(" ສະບາຍດີ ", Lang.LO))
    }
}
