package com.offlinetranslator.app.history

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Side
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionRulesTest {
    private val t0 = 1_700_000_000_000L
    private val min = 60_000L

    private fun session(lastAt: Long, a: Lang = Lang.ZH, b: Lang = Lang.EN) = Session(
        id = "s", startedAt = t0, langA = a, langB = b,
        utterances = listOf(Utterance("u", lastAt, Side.ME, a, b, "x", "y")),
    )

    @Test fun noSessionStartsNew() = assertTrue(SessionRules.shouldStartNew(null, t0, Lang.ZH, Lang.EN))

    @Test fun withinGapContinues() {
        assertFalse(SessionRules.shouldStartNew(session(t0), t0 + 29 * min, Lang.ZH, Lang.EN))
        assertFalse(SessionRules.shouldStartNew(session(t0), t0 + 30 * min, Lang.ZH, Lang.EN))   // 恰好 30 分钟仍算同一段
    }

    @Test fun overGapStartsNew() =
        assertTrue(SessionRules.shouldStartNew(session(t0), t0 + 30 * min + 1, Lang.ZH, Lang.EN))

    @Test fun gapMeasuredFromLastUtterance() =
        assertFalse(SessionRules.shouldStartNew(session(t0 + 60 * min), t0 + 80 * min, Lang.ZH, Lang.EN))

    @Test fun reversedDirectionIsSamePair() =
        assertFalse(SessionRules.shouldStartNew(session(t0), t0 + min, Lang.EN, Lang.ZH))

    @Test fun pairChangeStartsNew() {
        assertTrue(SessionRules.shouldStartNew(session(t0), t0 + min, Lang.ZH, Lang.JA))
        assertTrue(SessionRules.shouldStartNew(session(t0), t0 + min, Lang.VI, Lang.EN))
    }

    /** 排查清单第十节 M3：重新打开 App 时放不放回最近一段对话 */
    @Test fun restoreRecentRules() {
        val s = session(t0).toSummary()
        assertTrue("刚说过的同一对语言要放回", SessionRules.shouldRestore(s, t0 + 5 * min, Lang.ZH, Lang.EN, clearedAt = 0))
        assertTrue("方向反过来也算同一对", SessionRules.shouldRestore(s, t0 + 5 * min, Lang.EN, Lang.ZH, clearedAt = 0))
        assertFalse("超过 30 分钟算新的一段", SessionRules.shouldRestore(s, t0 + 31 * min, Lang.ZH, Lang.EN, clearedAt = 0))
        assertFalse("换了语言不放回", SessionRules.shouldRestore(s, t0 + 5 * min, Lang.ZH, Lang.JA, clearedAt = 0))
        assertFalse("之后清空过不放回", SessionRules.shouldRestore(s, t0 + 5 * min, Lang.ZH, Lang.EN, clearedAt = t0 + 1))
        assertFalse("没有记录不放回", SessionRules.shouldRestore(null, t0, Lang.ZH, Lang.EN, clearedAt = 0))
        assertFalse("空的一段不放回", SessionRules.shouldRestore(Session("e", t0, Lang.ZH, Lang.EN).toSummary(), t0 + min, Lang.ZH, Lang.EN, clearedAt = 0))
        assertFalse("时钟往回拨不放回", SessionRules.shouldRestore(s, t0 - min, Lang.ZH, Lang.EN, clearedAt = 0))
    }

    @Test fun emptySessionUsesStartTime() {
        val empty = Session("s", t0, Lang.ZH, Lang.EN)
        assertFalse(SessionRules.shouldStartNew(empty, t0 + 10 * min, Lang.ZH, Lang.EN))
        assertTrue(SessionRules.shouldStartNew(empty, t0 + 31 * min, Lang.ZH, Lang.EN))
    }

    @Test fun customGap() =
        assertTrue(SessionRules.shouldStartNew(session(t0), t0 + 6 * min, Lang.ZH, Lang.EN, gapMs = 5 * min))
}
