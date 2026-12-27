package com.offlinetranslator.app.refine

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 精确记录的整段分人和 Python 对照（tests/refine/offline_cluster.py）逐条一致。
 * refine_cluster_expected.json 由 `python3 tests/refine/gen_cluster_expected.py` 生成：各语言真人对话（模拟一台手机放中间）的
 * CAM++ 声纹，含整段分人改过在线结果的、和故意去掉声纹的句子。
 */
class RefineClusterTest {
    private val root by lazy { JSONObject(javaClass.classLoader!!.getResource("refine_cluster_expected.json")!!.readText()) }

    @Test
    fun constantsMatchPython() {
        assertEquals(root.getInt("max_speakers"), RefineCluster.MAX_SPEAKERS)
        assertEquals(root.getDouble("min_share"), RefineCluster.MIN_SHARE, 1e-9)
        assertEquals(root.getInt("refine_passes"), RefineCluster.REFINE_PASSES)
        assertEquals(root.getDouble("min_reliable"), RefineCluster.MIN_RELIABLE, 1e-9)
        assertEquals(root.getDouble("weight_cap"), RefineCluster.WEIGHT_CAP, 1e-9)
    }

    @Test
    fun labelsMatchPython() {
        val cases = root.getJSONArray("cases")
        for (c in 0 until cases.length()) {
            val case = cases.getJSONObject(c)
            val embs = case.getJSONArray("embs")
            val durs = case.getJSONArray("durs")
            val want = case.getJSONArray("labels")
            val e = (0 until embs.length()).map { i ->
                if (embs.isNull(i)) null else embs.getJSONArray(i).let { a: JSONArray -> FloatArray(a.length()) { a.getDouble(it).toFloat() } }
            }
            val d = (0 until durs.length()).map { durs.getDouble(it) }
            val got = RefineCluster.cluster(e, d)
            assertEquals(case.getString("dialog"), (0 until want.length()).map { want.getInt(it) }, got)
        }
    }

    @Test
    fun edgeCases() {
        assertEquals(emptyList<Int>(), RefineCluster.cluster(emptyList(), emptyList()))
        // 一句声纹都没有：都算同一个人
        assertEquals(listOf(0, 0), RefineCluster.cluster(listOf(null, null), listOf(2.0, 3.0)))
        // 没声纹的跟时间上最近的段（一样近取前面）
        val a = FloatArray(4) { if (it == 0) 1f else 0f }
        val b = FloatArray(4) { if (it == 1) 1f else 0f }
        assertEquals(listOf(0, 0, 1, 1), RefineCluster.cluster(listOf(a, null, b, null), listOf(3.0, 1.0, 3.0, 1.0)))
    }
}
