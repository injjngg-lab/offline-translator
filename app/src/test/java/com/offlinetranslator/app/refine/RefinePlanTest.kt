package com.offlinetranslator.app.refine

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.history.Session
import com.offlinetranslator.app.history.Utterance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RefinePlanTest {
    @Test
    fun gainOnlyBoostsQuiet() {
        val quiet = FloatArray(16000) { (kotlin.math.sin(it * 0.1) * 0.005).toFloat() }
        assertEquals(RefinePlan.MAX_GAIN, RefinePlan.gainFor(quiet), 1e-3f)
        val loud = FloatArray(16000) { (kotlin.math.sin(it * 0.1) * 0.5).toFloat() }
        assertEquals(1f, RefinePlan.gainFor(loud), 1e-6f)
        val silent = FloatArray(16000)
        assertEquals(1f, RefinePlan.gainFor(silent), 1e-6f)
        val x = floatArrayOf(0.1f, -0.5f)
        RefinePlan.applyGain(x, 4f)
        assertEquals(0.4f, x[0], 1e-6f); assertEquals(-1f, x[1], 1e-6f)
    }

    @Test
    fun carryOnlyWhenCutAtFileEnd() {
        assertEquals(290.0, RefinePlan.carryFrom(290.0, 299.9, 300.0, hasNext = true)!!, 1e-9)
        assertNull(RefinePlan.carryFrom(290.0, 299.9, 300.0, hasNext = false))
        assertNull(RefinePlan.carryFrom(290.0, 298.0, 300.0, hasNext = true))
        assertNull(RefinePlan.carryFrom(null, null, 300.0, hasNext = true))
    }

    private fun u(ts: Long, side: Side, src: Lang, dst: Lang) = Utterance("$ts", ts, side, src, dst, "a", "b")

    @Test
    fun myLangAndHint() {
        val s = Session("x", 0, Lang.EN, Lang.ZH, utterances = listOf(u(10_000, Side.PARTNER, Lang.EN, Lang.ZH), u(20_000, Side.ME, Lang.ZH, Lang.EN)))
        assertEquals(Lang.ZH, RefinePlan.myLang(s, Lang.JA))
        assertEquals(Lang.ZH, RefinePlan.myLang(s.copy(utterances = s.utterances.take(1)), Lang.JA))
        assertEquals(Lang.EN, RefinePlan.myLang(s.copy(utterances = emptyList()), Lang.JA))
        assertEquals(Lang.ZH, RefinePlan.myLang(s.copy(utterances = emptyList()), Lang.ZH))
        // 说话在 12–15 秒：之后最近的记录是 20 秒那句（我说的中文）
        assertEquals(Lang.ZH, RefinePlan.langHint(s, 12_000, 15_000))
        assertEquals(Lang.EN, RefinePlan.langHint(s, 5_000, 8_000))
    }

    @Test
    fun speakersFallBackToLanguage() {
        val langs = listOf(Lang.ZH, Lang.EN, Lang.ZH, Lang.EN)
        val durs = listOf(2.0, 2.0, 2.0, 2.0)
        assertEquals(listOf(0, 1, 0, 1), RefinePlan.speakers(null, langs, durs))
        // 声音只分出一个人但两种语言都不少：按语言分
        assertEquals(listOf(0, 1, 0, 1), RefinePlan.speakers(listOf(0, 0, 0, 0), langs, durs))
        // 另一种语言只占一点点（多半是判错）：照声音
        assertEquals(listOf(0, 0, 0), RefinePlan.speakers(listOf(0, 0, 0), listOf(Lang.ZH, Lang.ZH, Lang.EN), listOf(10.0, 10.0, 0.5)))
        // 声音分出了两个人：照声音
        assertEquals(listOf(0, 1, 1, 0), RefinePlan.speakers(listOf(0, 1, 1, 0), langs, durs))
    }

    @Test
    fun naming() {
        val r = RefinePlan.name(listOf(0, 1, 0), listOf(Lang.EN, Lang.ZH, Lang.EN), listOf(1.0, 1.0, 1.0), Lang.ZH)
        assertEquals(RefinedSpeaker.Role.OTHER, r.first { it.id == 0 }.role)
        assertEquals(RefinedSpeaker.Role.ME, r.first { it.id == 1 }.role)
        val three = RefinePlan.name(listOf(0, 1, 2), listOf(Lang.ZH, Lang.EN, Lang.EN), listOf(1.0, 1.0, 1.0), Lang.ZH)
        assertEquals(listOf(RefinedSpeaker.Role.ME, RefinedSpeaker.Role.NUMBERED, RefinedSpeaker.Role.NUMBERED), three.map { it.role })
        assertEquals(listOf(0, 1, 2), three.map { it.number })
        // 旁听：没人说我的语言
        val listen = RefinePlan.name(listOf(0, 1), listOf(Lang.EN, Lang.EN), listOf(1.0, 1.0), Lang.ZH)
        assertEquals(listOf(1, 2), listen.map { it.number })
        assertEquals(RefinedSpeaker.Role.OTHER, RefinePlan.name(listOf(0), listOf(Lang.EN), listOf(1.0), Lang.ZH).single().role)
    }

    @Test
    fun mergeSameSpeakerShortGaps() {
        val p = listOf(
            RefinePlan.Piece(0, 2000, Lang.EN, "Hello", 0),
            RefinePlan.Piece(2800, 4000, Lang.EN, "how are you", 0),
            RefinePlan.Piece(4500, 6000, Lang.ZH, "很好", 1),
            RefinePlan.Piece(6200, 7000, Lang.ZH, "谢谢", 1),
            RefinePlan.Piece(9000, 9500, Lang.ZH, "你呢", 1),     // 停了 2 秒：另起一行
            RefinePlan.Piece(9600, 9900, Lang.ZH, " ", 1),       // 空的丢掉
        )
        val m = RefinePlan.merge(p)
        assertEquals(listOf("Hello how are you", "很好谢谢", "你呢"), m.map { it.text })
        assertEquals(4000L, m[0].end)
        assertEquals(Lang.EN, RefinePlan.target(Lang.ZH, Lang.EN, Lang.ZH))
        assertEquals("01:05", RefinePlan.clock(65_000)); assertEquals("1:00:01", RefinePlan.clock(3_601_000))
    }

    @Test
    fun exportText() {
        val r = RefinedRecord("s", 0, 60_000, 1000, Lang.ZH, Lang.EN, true,
            listOf(RefinedSpeaker(0, RefinedSpeaker.Role.ME), RefinedSpeaker(1, RefinedSpeaker.Role.OTHER, name = "Tom")),
            listOf(RefinedLine(5_000, 7_000, 0, Lang.ZH, "你好", "Hello"), RefinedLine(8_000, 9_000, 1, Lang.EN, "Hi", "", failed = true)))
        val t = RefinePlan.export("标题", "中文 ⇄ English", r, { it.name ?: if (it.role == RefinedSpeaker.Role.ME) "我" else "对方" }, "（失败）")
        assertEquals("标题\n中文 ⇄ English\n\n[00:00] 我：你好\n    Hello\n\n[00:03] Tom：Hi\n    （失败）\n", t)
    }

    @Test
    fun csvAndSrtUseLineTimes() {
        val r = RefinedRecord("s", 0, 60_000, 1000, Lang.ZH, Lang.EN, true,
            listOf(RefinedSpeaker(0, RefinedSpeaker.Role.ME), RefinedSpeaker(1, RefinedSpeaker.Role.OTHER, name = "Tom")),
            listOf(RefinedLine(5_000, 7_000, 0, Lang.ZH, "你好，朋友", "Hello, friend"), RefinedLine(8_000, 8_200, 1, Lang.EN, "Hi", "", failed = true)))
        val name = { s: RefinedSpeaker -> s.name ?: "我" }
        val csv = RefinePlan.toCsv(r, name, listOf("开始", "结束", "说话人", "语言", "原文", "译文"), "（失败）")
        assertEquals("\uFEFF开始,结束,说话人,语言,原文,译文\r\n00:00,00:02,我,${Lang.ZH.label},你好，朋友,\"Hello, friend\"\r\n00:03,00:03,Tom,${Lang.EN.label},Hi,（失败）\r\n", csv)
        val srt = RefinePlan.toSrt(r)
        assertEquals("1\n00:00:00,000 --> 00:00:02,000\nHello, friend\n你好，朋友\n\n2\n00:00:03,000 --> 00:00:03,800\nHi\n\n", srt)
    }

    @Test
    fun recordJsonRoundTrip() {
        val r = RefinedRecord("s-1", 5, 60_000, 1000, Lang.ZH, Lang.EN, false,
            listOf(RefinedSpeaker(0, RefinedSpeaker.Role.ME), RefinedSpeaker(1, RefinedSpeaker.Role.NUMBERED, 2, "小王")),
            listOf(RefinedLine(1, 2, 1, Lang.EN, "a\"b", "甲", false)))
        assertEquals(r, RefinedJson.decode(RefinedJson.encode(r)))
        assertNull(RefinedJson.decode("{bad"))
    }

    @Test
    fun storeSavePrune() {
        val dir = kotlin.io.path.createTempDirectory("refine").toFile()
        val st = RefineStore(dir)
        val r = RefinedRecord("1700-ab", 5, 1, 1, Lang.ZH, Lang.EN, false, emptyList(), emptyList())
        st.save(r); st.save(r.copy(sessionId = "1800-cd"))
        assertEquals(r, st.load("1700-ab"))
        assertEquals(1, st.prune(setOf("1800-cd")))
        assertNull(st.load("1700-ab"))
        assertTrue(st.has("1800-cd"))
        st.clear()
        assertTrue(st.ids().isEmpty())
        dir.deleteRecursively()
    }
}
