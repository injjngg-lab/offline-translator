package com.offlinetranslator.app.history

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class HistoryExportTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    private val session = Session(
        id = "s1",
        startedAt = at(2026, 12, 12, 14, 30),
        langA = Lang.ZH,
        langB = Lang.EN,
        utterances = listOf(
            Utterance("u1", at(2026, 12, 12, 14, 30), Side.ME, Lang.ZH, Lang.EN, "你好", "Hello", favorite = true),
            Utterance("u2", at(2026, 12, 12, 14, 31), Side.PARTNER, Lang.EN, Lang.ZH, "Nice to *meet* you", "很高兴认识你"),
        ),
    )

    @Test fun plainText() {
        val expected = """
            中文 ⇄ 英语 对话
            2026-12-12 14:30 · 共 2 句

            [14:30] 我（中文）
            你好
            → Hello

            [14:31] 对方（英语）
            Nice to *meet* you
            → 很高兴认识你

            — 来自离线翻译
        """.trimIndent()
        assertEquals(expected, HistoryExport.toPlainText(session, zone))
    }

    @Test fun markdown() {
        val expected = """
            # 中文 ⇄ 英语 对话

            2026-12-12 14:30 · 共 2 句

            **14:30 · 我 ★**（中文 → 英语）

            你好

            > Hello

            **14:31 · 对方**（英语 → 中文）

            Nice to \*meet\* you

            > 很高兴认识你

        """.trimIndent()
        assertEquals(expected, HistoryExport.toMarkdown(session, zone))
    }

    @Test fun customTitleUsed() {
        val s = session.copy(title = "机场 #1")
        assertEquals("机场 #1", HistoryExport.toPlainText(s, zone).lineSequence().first())
        assertEquals("# 机场 \\#1", HistoryExport.toMarkdown(s, zone).lineSequence().first())
    }

    @Test fun multilineTranslationQuotedPerLine() {
        val s = session.copy(utterances = listOf(session.utterances[0].copy(dstText = "a\nb")))
        org.junit.Assert.assertTrue(HistoryExport.toMarkdown(s, zone).contains("> a\n> b\n"))
    }

    @Test fun dayLabels() {
        val now = at(2026, 12, 12, 9, 0)
        assertEquals("今天", HistoryFormat.dayLabel(at(2026, 12, 12, 0, 1), now, zone))
        assertEquals("昨天", HistoryFormat.dayLabel(at(2026, 12, 11, 23, 59), now, zone))
        assertEquals("12月10日 周四", HistoryFormat.dayLabel(at(2026, 12, 10, 8, 0), now, zone))
        assertEquals("2025年12月10日", HistoryFormat.dayLabel(at(2025, 12, 10, 8, 0), now, zone))
    }

    @Test fun groupByDayKeepsOrder() {
        val now = at(2026, 12, 12, 20, 0)
        val times = listOf(at(2026, 12, 12, 19, 0), at(2026, 12, 12, 8, 0), at(2026, 12, 11, 8, 0), at(2026, 12, 1, 8, 0))
        val groups = HistoryFormat.groupByDay(times, now, zone) { it }
        assertEquals(listOf("今天", "昨天", "12月1日 周二"), groups.map { it.first })
        assertEquals(listOf(2, 1, 1), groups.map { it.second.size })
    }

    @Test fun timeRange() {
        assertEquals("14:30", HistoryFormat.timeRange(at(2026, 12, 12, 14, 30), at(2026, 12, 12, 14, 30), zone))
        assertEquals("14:30–15:05", HistoryFormat.timeRange(at(2026, 12, 12, 14, 30), at(2026, 12, 12, 15, 5), zone))
    }

    private val meeting = Session(
        id = "s2", startedAt = at(2026, 12, 12, 9, 0), langA = Lang.ZH, langB = Lang.EN,
        utterances = listOf(
            Utterance("a", at(2026, 12, 12, 9, 0), Side.PARTNER, Lang.EN, Lang.ZH, "Good morning.", "早上好。"),
            Utterance("b", at(2026, 12, 12, 9, 1), Side.PARTNER, Lang.EN, Lang.ZH, "Price is 5, \"net\".", "价格是 5，“净价”。"),
            Utterance("c", at(2026, 12, 12, 9, 2), Side.ME, Lang.ZH, Lang.EN, "好的", "OK"),
        ),
    )

    @Test fun minutesGroupsBySpeaker() {
        val m = HistoryExport.toMinutes(meeting, withSource = false, zone = zone)
        assertTrue(m.contains("09:00–09:01 对方（英语）\n早上好。价格是 5，“净价”。\n"))
        assertTrue(m.contains("09:02 我（中文）\nOK\n"))
        assertEquals(2, HistoryExport.speakerRuns(meeting.utterances).size)
    }

    @Test fun csvQuotesAndBom() {
        val c = HistoryExport.toCsv(meeting, zone)
        assertTrue(c.startsWith("\uFEFF时间,说话人"))
        assertTrue(c.contains("\"Price is 5, \"\"net\"\".\""))
        assertEquals(4, c.trimEnd().split("\r\n").size)
    }

    @Test fun srtTimes() {
        val srt = HistoryExport.toSrt(meeting)
        assertTrue(srt.startsWith("1\n00:00:00,000 --> 00:00:07,000\n早上好。\nGood morning.\n"))
        assertTrue(srt.contains("3\n00:02:00,000 --> 00:02:07,000\nOK\n好的\n"))
        assertEquals("01:02:03,004", HistoryExport.srtTime(3_723_004))
    }
}
