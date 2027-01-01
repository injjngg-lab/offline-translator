package com.offlinetranslator.app.core

/**
 * 吵的时候提示“拿近一点说”（D-001Q，同类产品差距调研 C10“近讲引导”）。
 *
 * 为什么：别家翻译机/耳机准确率高，主要靠嘴离麦克风近（第六节）。本项目整链路按信噪比分档量过：
 * 普通话 20 dB 时错 14.6%、10 dB 时 26.7%、5 dB 时 41.8%（d011l-zh-noisy2），英语同样趋势；
 * 距离减半，人声大约高 6 dB，比任何换模型都立竿见影。
 *
 * 规则（纯逻辑，ConversationController 每识别完一段调一次 [onSegment]）：
 *  - 这段录音估出的信噪比（[com.offlinetranslator.app.asr.AudioSnr]，比真实混音信噪比高 3–5 dB）低于 [LOW_SNR_DB] 算“吵”；
 *    13 dB 约等于真实 8–9 dB：整链路里真实 20 dB 的句子没有一条估到 13 以下，真实 0/5 dB 的八成以上会提示。
 *  - 最近 [WINDOW] 段里有 [MIN_LOW] 段吵才提示，偶尔一声杂音不打扰；
 *  - 两次提示至少隔 [COOLDOWN_MS]，这次开 App 最多提示 [MAX_PER_SESSION] 次（用户不懂技术，不能老弹）。
 *  - 用户 12-29（第十批真机，安静房间也老弹）：一次使用过程中只提示一次；门槛 13→10 dB，只在真吵时提示；
 *    提示上有“不再提示”（设置→对话与录音里可再打开）。这个门槛只管弹不弹提示，各语言吵时换抗噪模型另有门槛（ModelCatalog），不受影响。
 * 朗读期间收进来的段不算（回声会让估计偏低），由调用方跳过。
 */
class NearTalkHint(
    private val window: Int = WINDOW,
    private val minLow: Int = MIN_LOW,
    private val cooldownMs: Long = COOLDOWN_MS,
    private val maxPerSession: Int = MAX_PER_SESSION,
) {
    private val recent = ArrayDeque<Boolean>()
    private var shown = 0
    private var lastShownAt = Long.MIN_VALUE

    /** 一段识别完：[snrDb] 估不出来（太短）传 null，不计入。返回要提示的话，不提示返回 null。 */
    @Synchronized
    fun onSegment(snrDb: Double?, nowMs: Long): String? {
        if (snrDb == null) return null
        recent.addLast(snrDb < LOW_SNR_DB)
        while (recent.size > window) recent.removeFirst()
        if (recent.count { it } < minLow) return null
        if (shown >= maxPerSession) return null
        if (lastShownAt != Long.MIN_VALUE && nowMs - lastShownAt < cooldownMs) return null
        shown++
        lastShownAt = nowMs
        recent.clear()
        return TEXT
    }

    companion object {
        const val LOW_SNR_DB = 10.0
        const val WINDOW = 3
        const val MIN_LOW = 2
        const val COOLDOWN_MS = 10 * 60 * 1000L
        const val MAX_PER_SESSION = 1
        const val TEXT = "周围有点吵：把手机拿近一点（约 20 厘米），对着手机下方说话，会听得更准"
    }
}
