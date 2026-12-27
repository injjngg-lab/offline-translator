package com.offlinetranslator.app

import com.offlinetranslator.app.core.SeamMerge
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 切口重叠去重（D-033L）：SeamMerge.kt 和 Python 对照 tests/speech_e2e/seam_merge.py 逐例一致
 * （seam_merge_expected.json 由 gen_seam_expected.py 生成），外加几条看得懂的例子。
 */
class SeamMergeMirrorTest {
    private val root by lazy { JSONObject(javaClass.classLoader!!.getResource("seam_merge_expected.json")!!.readText()) }

    @Test
    fun joinMatchesPython() {
        val arr = root.getJSONArray("join")
        val bad = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val r = SeamMerge.join(c.getString("a"), c.getString("b"), c.getDouble("overlap").toFloat(), c.getBoolean("mid"))
            val got = r.words.joinToString(" ")
            if (got != c.getString("out") || r.how != c.getString("how")) bad += "$c\n  实际 ${r.how}: $got"
        }
        assertTrue("和 seam_merge.py 不一致（${bad.size}/${arr.length()} 处）：\n" + bad.take(10).joinToString("\n"), bad.isEmpty())
        assertTrue(arr.length() >= 300)
    }

    @Test
    fun trimHeadMatchesPython() {
        val arr = root.getJSONArray("trim")
        val bad = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val (got, how) = SeamMerge.trimHead(c.getString("a"), c.getString("b"), c.getDouble("overlap").toFloat())
            if (got != c.getString("out") || how != c.getString("how")) bad += "$c\n  实际 $how: $got"
        }
        assertTrue("和 seam_merge.py 不一致（${bad.size}/${arr.length()} 处）：\n" + bad.take(10).joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun trimHeadLeavesTheShownTextAloneAndDropsOnlyTheRepeat() {
        val (rest, how) = SeamMerge.trimHead("the algorithm isn't a neutral judge of.", "A neutral judge of what people want to watch", 2f)
        assertEquals("what people want to watch", rest)
        assertEquals("lcs", how)
        // 对不上：原样
        assertEquals("Money comes from the platform" to "plain", SeamMerge.trimHead("so that was the first thing", "Money comes from the platform", 2f))
        // 后一段整段都是重复的：不让它变成空的
        assertEquals("a neutral judge" to "plain", SeamMerge.trimHead("it is a neutral judge", "a neutral judge", 2f))
    }

    @Test
    fun ratioMatchesPython() {
        val arr = root.getJSONArray("ratio")
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            assertEquals(c.toString(), c.getDouble("ratio"), SeamMerge.ratio(c.getString("a"), c.getString("b")), 1e-6)
            assertEquals(c.toString(), c.getInt("sim"), SeamMerge.wsim(c.getString("a"), c.getString("b")))
        }
    }

    @Test
    fun overlappingWordsAreKeptOnce() {
        // 后一段多带了切口前的一截：重叠的“a neutral judge of”只留一遍，前一段补的句号去掉
        val r = SeamMerge.join("the algorithm isn't a neutral judge of.", "A neutral judge of what people want to watch", 1.5f)
        assertEquals("the algorithm isn't a neutral judge of what people want to watch", r.words.joinToString(" "))
        assertEquals("lcs", r.how)
        assertTrue(r.verified)
    }

    @Test
    fun brokenFirstWordOfTheSecondPieceIsDropped() {
        // 后一段的录音从 “countries” 中间开始，认成了半截
        val r = SeamMerge.join("they sell it in over eighty countries", "Tries and the money goes back", 1.0f)
        assertEquals("they sell it in over eighty countries and the money goes back", r.words.joinToString(" "))
    }

    @Test
    fun nothingInCommonIsJoinedAsIsAndMarkedUnverified() {
        // 对不上就原样相接，不按位置硬删词；上层据此不把两边并成一句
        val r = SeamMerge.join("so that was the first thing", "Money comes from the platform", 1.0f)
        assertEquals("so that was the first thing money comes from the platform", r.words.joinToString(" "))
        assertEquals("plain", r.how)
        assertFalse(r.verified)
    }

    @Test
    fun withoutOverlapOnlyObviousRepeatsAreRemoved() {
        val r = SeamMerge.join("we went to the market.", "Market was closed", 0f)
        assertEquals("we went to the Market was closed", r.words.joinToString(" "))
    }
}
