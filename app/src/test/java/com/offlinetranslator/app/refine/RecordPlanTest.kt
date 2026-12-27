package com.offlinetranslator.app.refine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordPlanTest {
    private fun c(wall: Long, off: Long, dur: Long) = RecordPlan.parse(RecordPlan.name(wall, off, dur))!!

    @Test
    fun nameRoundTrip() {
        val x = c(1_700_000_000_000, 300_000, 120_500)
        assertEquals(1_700_000_300_000, x.start)
        assertEquals(1_700_000_420_500, x.end)
        assertNull(RecordPlan.parse("conv-1-2.m4a"))
        assertNull(RecordPlan.parse("conv-1-2-3.m4a.part"))
        assertNull(RecordPlan.parse("raw-1-2.m4a"))
        assertNull(RecordPlan.parse("conv-a-2-3.m4a"))
    }

    @Test
    fun sessionPicksOverlappingChunksInOrder() {
        val t = 10_000_000L
        val s = RecordPlan.Span("s", t, t + 600_000)
        val before = c(t - 1_000_000, 0, 300_000)                 // 结束于开始前 700 秒：不算
        val lead = c(t - 200_000, 0, 150_000)                     // 结束于开始前 50 秒：在前留的 2 分钟里，算
        val mid2 = c(t, 300_000, 300_000)
        val mid1 = c(t, 0, 300_000)
        val after = c(t + 700_000, 0, 60_000)                      // 最后一句后 100 秒才开始：不算
        val got = RecordPlan.forSession(listOf(after, mid2, before, mid1, lead), s)
        assertEquals(listOf(lead, mid1, mid2), got)
        assertEquals(750_000L, RecordPlan.durationMs(listOf(after, mid2, before, mid1, lead), s))
    }

    @Test
    fun pruneKeepsNewestSessionsAndRecentOrphans() {
        val h = 3_600_000L
        val base = 1_700_000_000_000L
        val now = base + 100 * h
        val spans = (0 until 12).map { i -> RecordPlan.Span("s$i", base + i * 2 * h, base + i * 2 * h + 600_000) }
        val chunks = spans.map { c(it.startedAt, 0, 300_000) }
        val orphanOld = c(now - 5 * h, 0, 60_000)
        val orphanNew = c(now - 10 * 60_000, 0, 60_000)
        val del = RecordPlan.toDelete(chunks + orphanOld + orphanNew, spans, now)
        // 12 段里只留最近 10 段（s2..s11），s0、s1 删；旧的没主录音删，刚录的留
        assertEquals(setOf(chunks[0], chunks[1], orphanOld), del.toSet())
    }

    @Test
    fun pruneCapsTotalDuration() {
        val h = 3_600_000L
        val base = 1_700_000_000_000L
        val spans = (0 until 3).map { i -> RecordPlan.Span("s$i", base + i * 10 * h, base + i * 10 * h + 5 * h) }
        // 每段对话录了 5 小时（20 个 15 分钟的文件），总共最多留 8 小时
        val chunks = spans.flatMap { s -> (0 until 20).map { k -> c(s.startedAt, k * 900_000L, 900_000) } }
        val del = RecordPlan.toDelete(chunks, spans, base + 40 * h)
        val kept = chunks - del.toSet()
        assertEquals(8 * h, kept.sumOf { it.durMs })
        assertTrue(kept.all { it.micWall >= spans[1].startedAt })    // 留的是最新的
    }

    @Test
    fun pcmNameRoundTripAndMixesWithM4a() {
        val base = 1_700_000_000_000L
        val p = RecordPlan.parsePcm(RecordPlan.pcmName(base, 300_000), 120_000)!!
        assertEquals(base, p.micWall); assertEquals(300_000L, p.offsetMs); assertEquals(120_000L, p.durMs)
        // m4a 名字不会被当成 pcm，反过来也一样
        assertEquals(null, RecordPlan.parsePcm(RecordPlan.name(base, 0, 1000), 1000))
        assertEquals(null, RecordPlan.parse(RecordPlan.pcmName(base, 0)))
        assertEquals(null, RecordPlan.parsePcm(RecordPlan.pcmName(base, 0), 0))
        // 同一次开麦，压好的和没压的按时间排在一起
        val m = c(base, 0, 300_000)
        val s = RecordPlan.Span("s", base + 10_000, base + 400_000)
        assertEquals(listOf(m.name, p.name), RecordPlan.forSession(listOf(p, m), s).map { it.name })
    }
}
