package com.offlinetranslator.app.core

import kotlin.math.min
import kotlin.math.sqrt

/**
 * 旁听模式“区分说话人”的在线分人（D-016S；Python 对照 tests/speaker/speaker_tracker.py，G-mirror）。
 *
 * 只看已经说过的句子：每段（App 切出的一句）一个声纹（CAM++ 中英，见 [com.offlinetranslator.app.asr.SpeakerTagger]），
 * 和已有的每个人的中心比余弦相似度：
 * - 相似度 ≥ [THRESHOLD]、或这段不到 [MIN_NEW_SECONDS] 秒（太短的声纹不可靠，不新开人）、或人数已到上限 → 归给最像的人；
 * - 否则新开一个人。
 * 中心 = 归给这个人的各段声纹（先归一化）× min(时长, [WEIGHT_CAP_SECONDS]) 的和。
 * 1945 句真人对话实测（上限 3 人）分错 6.3%，同屋单麦英语 22%，见 tests/speaker/reports/speaker-2026-12-20.md。
 *
 * 一段被并进上一个气泡时用气泡的 id 提交（声纹累加在同一个人身上）；用户长按改说话人时 [relabel] 把这条的贡献挪过去。
 * 编号从 0 起，界面显示“说话人 编号+1”。线程安全（各方法加锁）。
 */
class SpeakerTracker(var maxSpeakers: Int = DEFAULT_MAX_SPEAKERS) {
    companion object {
        const val THRESHOLD = 0.525
        const val MIN_NEW_SECONDS = 1.0
        const val WEIGHT_CAP_SECONDS = 4.0
        const val DEFAULT_MAX_SPEAKERS = 3
        /**
         * 并句时“像不像上一个气泡的人”的门槛（D-044L，12-31）：分出来是另一个人、但和上一个气泡那个人的相似度还有这么高，
         * 照样并进去（只管并不并，编号照旧）。同屋单麦真人对话（SBCSAE 595 处同一人接着说）原来 16.8% 被当成换人断开、
         * 前后半句各自识别翻译，用 0.4 降到 5.4%，真换人仍断开 66%（原 70.5%）；中文 RAMC 3.4%→1.3%、日语 7.5%→2.0%。
         */
        const val KEEP_MERGE = 0.4
        /** 记住最近多少条消息的贡献（改说话人用；更早的改不了，中心照样保留） */
        private const val KEEP_MESSAGES = 300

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
    }

    /** 分类结果：label 是人的编号；score 为 null 表示新开的人 */
    data class Decision(val label: Int, val score: Double?)

    private val sums = ArrayList<DoubleArray>()
    private val contrib = object : LinkedHashMap<Long, Pair<Int, DoubleArray>>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Pair<Int, DoubleArray>>?) = size > KEEP_MESSAGES
    }

    @Synchronized
    fun classify(emb: FloatArray, seconds: Double): Decision {
        val e = norm(emb)
        if (sums.isEmpty()) return Decision(0, null)
        var best = 0
        var bestScore = Double.NEGATIVE_INFINITY
        for (i in sums.indices) {
            val c = norm(sums[i])
            var s = 0.0
            for (k in e.indices) s += e[k] * c[k]
            if (s > bestScore) { bestScore = s; best = i }
        }
        return if (bestScore >= THRESHOLD || seconds < MIN_NEW_SECONDS || sums.size >= maxSpeakers) {
            Decision(best, bestScore)
        } else {
            Decision(sums.size, null)
        }
    }

    /** 这段声纹和 label 这个人的中心有多像（余弦）；还没有这个人时 null */
    @Synchronized
    fun similarity(emb: FloatArray, label: Int): Double? {
        val c = sums.getOrNull(label) ?: return null
        val e = norm(emb)
        val n = norm(c)
        var s = 0.0
        for (k in e.indices) s += e[k] * n[k]
        return s
    }

    /** 把这段声纹记到 label 这个人身上（msgId 是它最后所在的气泡）；返回 label */
    @Synchronized
    fun commit(msgId: Long, label: Int, emb: FloatArray, seconds: Double): Int {
        val e = norm(emb)
        val w = min(seconds, WEIGHT_CAP_SECONDS)
        var v = DoubleArray(e.size) { e[it] * w }
        while (sums.size <= label) sums.add(DoubleArray(v.size))
        add(sums[label], v, 1.0)
        val old = contrib[msgId]
        if (old != null && old.first == label) {
            v = DoubleArray(v.size) { old.second[it] + v[it] }
        } else if (old != null) {
            add(sums[old.first], old.second, -1.0)
        }
        contrib[msgId] = label to v
        return label
    }

    /** 用户把这条改成别的说话人：这条的声纹贡献挪到新的人（新编号可以是下一个还没有的人） */
    @Synchronized
    fun relabel(msgId: Long, label: Int) {
        val old = contrib[msgId] ?: return
        if (old.first == label) return
        add(sums[old.first], old.second, -1.0)
        while (sums.size <= label) sums.add(DoubleArray(old.second.size))
        add(sums[label], old.second, 1.0)
        contrib[msgId] = label to old.second
    }

    /** 目前分出了几个人 */
    @Synchronized
    fun count(): Int = sums.size

    @Synchronized
    fun reset() {
        sums.clear()
        contrib.clear()
    }

    private fun add(dst: DoubleArray, v: DoubleArray, sign: Double) {
        for (k in dst.indices) dst[k] += sign * v[k]
    }
}
