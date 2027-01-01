package com.offlinetranslator.app

import com.offlinetranslator.app.core.SpeakerTracker
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 旁听“区分说话人”的在线分人和 Python 对照（tests/speaker/speaker_tracker.py）逐条一致。
 * speaker_tracker_expected.json 由 `python3 tests/speaker/speaker_tracker.py gen-expected <声纹缓存>` 生成：
 * 中文/英语（同屋 3 人）/印地语真人对话各 2 段的 CAM++ 声纹和 Python 分出的人。
 */
class SpeakerTrackerTest {
    private val root by lazy { JSONObject(javaClass.classLoader!!.getResource("speaker_tracker_expected.json")!!.readText()) }

    private fun emb(a: JSONArray) = FloatArray(a.length()) { a.getDouble(it).toFloat() }

    @Test
    fun constantsMatchPython() {
        assertEquals(root.getDouble("threshold"), SpeakerTracker.THRESHOLD, 1e-9)
        assertEquals(root.getDouble("min_new_seconds"), SpeakerTracker.MIN_NEW_SECONDS, 1e-9)
        assertEquals(root.getDouble("weight_cap_seconds"), SpeakerTracker.WEIGHT_CAP_SECONDS, 1e-9)
        assertEquals(root.getInt("max_speakers"), SpeakerTracker.DEFAULT_MAX_SPEAKERS)
        assertEquals(root.getDouble("keep_merge"), SpeakerTracker.KEEP_MERGE, 1e-9)
    }

    /** 并句判断（D-044L）：分成另一个人、但和上一段那个人相似度够高时照样并，和 Python keep_merge 逐段一致 */
    @Test
    fun mergeDecisionsMatchPython() {
        val cases = root.getJSONArray("cases")
        var differ = 0
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            val embs = case.getJSONArray("embs")
            val durs = case.getJSONArray("durs")
            val want = case.getJSONArray("merge")
            val t = SpeakerTracker()
            var prev: Int? = null
            for (i in 0 until embs.length()) {
                val e = emb(embs.getJSONArray(i))
                val d = t.classify(e, durs.getDouble(i))
                val keep = prev == null || prev == d.label || (t.similarity(e, prev) ?: 0.0) >= SpeakerTracker.KEEP_MERGE
                assertEquals("${case.getString("dlg")} 第 $i 段", want.getBoolean(i), keep)
                if (prev != null && prev != d.label && keep) differ++
                prev = t.commit(i.toLong(), d.label, e, durs.getDouble(i))
            }
        }
        org.junit.Assert.assertTrue("例子里应当有“分成另一个人但照样并”的段", differ > 0)
    }

    @Test
    fun labelsMatchPython() {
        val cases = root.getJSONArray("cases")
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            val embs = case.getJSONArray("embs")
            val durs = case.getJSONArray("durs")
            val want = case.getJSONArray("labels")
            val t = SpeakerTracker()
            val got = (0 until embs.length()).map { i ->
                val e = emb(embs.getJSONArray(i))
                val d = t.classify(e, durs.getDouble(i))
                t.commit(i.toLong(), d.label, e, durs.getDouble(i))
            }
            assertEquals(case.getString("dlg"), (0 until want.length()).map { want.getInt(it) }, got)
        }
    }

    @Test
    fun relabelMovesContribution() {
        val case = root.getJSONArray("cases").getJSONObject(root.getInt("relabel_case"))
        val embs = case.getJSONArray("embs")
        val durs = case.getJSONArray("durs")
        val t = SpeakerTracker()
        for (i in 0 until embs.length()) {
            val e = emb(embs.getJSONArray(i))
            t.commit(i.toLong(), t.classify(e, durs.getDouble(i)).label, e, durs.getDouble(i))
        }
        t.relabel(0, 1)
        val want = root.getJSONArray("relabel_after")
        val got = (0 until embs.length()).map { t.classify(emb(embs.getJSONArray(it)), durs.getDouble(it)).label }
        assertEquals((0 until want.length()).map { want.getInt(it) }, got)
    }

    @Test
    fun shortSegmentNeverOpensNewSpeaker() {
        val t = SpeakerTracker()
        t.commit(1, t.classify(floatArrayOf(1f, 0f), 2.0).label, floatArrayOf(1f, 0f), 2.0)
        // 完全不像但只有 0.8 秒：归给已有的人
        assertEquals(0, t.classify(floatArrayOf(0f, 1f), 0.8).label)
        // 够长：新开
        assertEquals(1, t.classify(floatArrayOf(0f, 1f), 1.5).label)
    }

    @Test
    fun capsSpeakerCount() {
        val t = SpeakerTracker(maxSpeakers = 2)
        val a = floatArrayOf(1f, 0f, 0f); val b = floatArrayOf(0f, 1f, 0f); val c = floatArrayOf(0f, 0f, 1f)
        t.commit(1, t.classify(a, 2.0).label, a, 2.0)
        t.commit(2, t.classify(b, 2.0).label, b, 2.0)
        assertEquals(2, t.count())
        // 第三个人来了，但上限 2：归给最像的
        assertEquals(true, t.classify(c, 2.0).label in 0..1)
    }
}
