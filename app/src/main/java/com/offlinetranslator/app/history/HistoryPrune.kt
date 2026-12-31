package com.offlinetranslator.app.history

/** 对话记录自动清理（12-31 设置“对话记录保留多久”）的挑选规则，纯函数，见 HistoryPruneTest */
object HistoryPrune {
    const val DAY_MS = 24L * 60 * 60 * 1000

    /** 保留 [days] 天时的截止时刻；0 = 一直保留，返回 null */
    fun cutoff(days: Int, now: Long): Long? = if (days <= 0) null else now - days * DAY_MS

    /** 要删的对话：最后一句早于截止时刻、没有收藏句、不是正在续写的那次 */
    fun expired(sessions: Collection<Session>, cutoffMs: Long, currentId: String?): List<Session> =
        sessions.filter { s -> s.id != currentId && s.lastActiveAt < cutoffMs && s.utterances.none { it.favorite } }
}
