package com.offlinetranslator.app.refine

import com.offlinetranslator.app.core.SpeakerTracker
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 对话后精修的“整段分人”（R110，D-001R；Python 对照 tests/refine/offline_cluster.py，G-mirror，
 * 期望文件 app/src/test/resources/refine_cluster_expected.json）。
 *
 * 旁听模式的 [SpeakerTracker] 只能看已经说过的句子；精修时整段录音都在手里：
 * 1. 先按在线分人的规则从头到尾走一遍（同一套阈值，最多 [MAX_SPEAKERS] 人）当起点；
 * 2. 再看完全部回头改（最多 [REFINE_PASSES] 轮）：每个人的中心 = 他名下够长（≥ 1 秒）的段的归一化声纹 × min(时长, 4 秒) 之和；
 *    说话时长占比不到 [MIN_SHARE] 的“人”多半是同一个人声音变了被分出去的，去掉；每段重新归给最像的中心；没有变化就停；
 * 3. 没有声纹的段跟时间上最近的段同一个人（一样近取前面那段）。人编号按第一次出现的先后从 0 编。
 * 真人对话 1945 句（tests/refine/eval_cluster.py）分错：在线 8.6% → 6.3%；模拟一台手机放中间 11.7% → 8.7%。
 */
object RefineCluster {
    const val MAX_SPEAKERS = 3
    const val MIN_SHARE = 0.10
    const val REFINE_PASSES = 2
    const val MIN_RELIABLE = 1.0
    const val WEIGHT_CAP = 4.0

    private fun norm(v: FloatArray): DoubleArray {
        var s = 0.0
        for (x in v) s += x.toDouble() * x
        val n = sqrt(s)
        return DoubleArray(v.size) { if (n > 0) v[it] / n else v[it].toDouble() }
    }

    private fun norm(v: DoubleArray): DoubleArray {
        var s = 0.0
        for (x in v) s += x * x
        val n = sqrt(s)
        return DoubleArray(v.size) { if (n > 0) v[it] / n else v[it] }
    }

    private fun dot(a: DoubleArray, b: DoubleArray): Double {
        var s = 0.0
        for (k in a.indices) s += a[k] * b[k]
        return s
    }

    fun cluster(embs: List<FloatArray?>, durs: List<Double>, maxSpeakers: Int = MAX_SPEAKERS): List<Int> {
        val n = durs.size
        if (n == 0) return emptyList()
        val have = (0 until n).filter { embs[it] != null }
        if (have.isEmpty()) return List(n) { 0 }
        val tracker = SpeakerTracker(maxSpeakers)
        var lab = HashMap<Int, Int>()
        for (i in have) {
            val d = tracker.classify(embs[i]!!, durs[i])
            tracker.commit(i.toLong(), d.label, embs[i]!!, durs[i])
            lab[i] = d.label
        }
        val e = have.associateWith { norm(embs[it]!!) }
        repeat(REFINE_PASSES) {
            val total = have.sumOf { durs[it] }
            val cents = java.util.TreeMap<Int, DoubleArray>()
            for (k in lab.values.toSortedSet()) {
                val mine = have.filter { lab[it] == k }
                if (total > 0 && mine.sumOf { durs[it] } / total < MIN_SHARE) continue
                val use = mine.filter { durs[it] >= MIN_RELIABLE }.ifEmpty { mine }
                val c = DoubleArray(e[use[0]]!!.size)
                for (i in use) {
                    val w = min(durs[i], WEIGHT_CAP)
                    val v = e[i]!!
                    for (d in c.indices) c[d] += v[d] * w
                }
                cents[k] = norm(c)
            }
            if (cents.isEmpty()) return@repeat
            val fresh = HashMap<Int, Int>()
            for (i in have) {
                var best = cents.firstKey(); var bs = dot(e[i]!!, cents[best]!!)
                for ((k, c) in cents) {
                    if (k == cents.firstKey()) continue
                    val s = dot(e[i]!!, c)
                    if (s > bs) { best = k; bs = s }
                }
                fresh[i] = best
            }
            if (fresh == lab) return@repeat
            lab = fresh
        }
        for (i in 0 until n) {
            if (i in lab) continue
            val near = lab.keys.minWithOrNull(compareBy<Int>({ kotlin.math.abs(it - i) }, { it }))!!
            lab[i] = lab[near]!!
        }
        val order = HashMap<Int, Int>()
        return (0 until n).map { order.getOrPut(lab[it]!!) { order.size } }
    }
}
