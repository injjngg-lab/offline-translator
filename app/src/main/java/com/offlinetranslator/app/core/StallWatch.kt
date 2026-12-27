package com.offlinetranslator.app.core

/**
 * 译文多久没动（G4，12-27）：3f091bd 中文真机译文最长 14.8 秒不动，诊断里看不出当时在等什么。
 * 对话页每隔半秒喂一次屏幕上的原文、译文和“现在在忙什么”：原文变了以后译文超过 [LIMIT_MS] 没跟上，就记一条 mt_stall（开始时在等什么），
 * 译文动了再记一条 mt_stall_end（一共多久、这段时间里各在等什么的次数）。只记诊断，不改任何行为。
 */
class StallWatch(private val record: (String, Map<String, Any?>) -> Unit) {
    companion object {
        const val LIMIT_MS = 5000L
        /** 在等什么（[sample] 的 why）：按先后判断，见 ConversationController.stallReason */
        const val QUEUE = "排队"
        const val RECOGNIZE = "识别"
        const val TRANSLATE = "翻译"
        const val CARRY = "半句接续"
        const val CUT = "等切段"
    }

    private var lastSrc = ""
    private var lastDst = ""
    private var dstAt = -1L
    private var srcMovedAfterDst = false
    /** 译文上次动了以后，原文第一次变的时刻：从这时起算“译文没跟上” */
    private var srcAt = 0L
    private var startedAt = 0L
    private val counts = LinkedHashMap<String, Int>()

    /** [now] 毫秒；[src]/[dst] 屏幕上所有气泡的原文/译文；[why] 现在在等什么 */
    fun sample(now: Long, src: String, dst: String, why: String) {
        if (dst != lastDst) {
            if (startedAt > 0) {
                record("mt_stall_end", mapOf("ms" to now - srcAt, "why" to counts.entries.joinToString(" ") { "${it.key}${it.value}" }))
            }
            lastDst = dst; dstAt = now; srcMovedAfterDst = false; startedAt = 0L; counts.clear()
            lastSrc = src
            return
        }
        if (dstAt < 0) dstAt = now
        if (src != lastSrc) { if (!srcMovedAfterDst) srcAt = now; srcMovedAfterDst = true; lastSrc = src }
        if (!srcMovedAfterDst || now - srcAt < LIMIT_MS) return
        counts[why] = (counts[why] ?: 0) + 1
        if (startedAt == 0L) {
            startedAt = now
            record("mt_stall", mapOf("ms" to now - srcAt, "why" to why, "srcChars" to src.length, "dstChars" to dst.length))
        }
    }

    /** 不在对话里（停止收音、清空）：当前这次不再算 */
    fun reset() { lastSrc = ""; lastDst = ""; dstAt = -1L; srcMovedAfterDst = false; startedAt = 0L; counts.clear() }
}
