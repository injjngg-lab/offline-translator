package com.offlinetranslator.app.diag

/**
 * 长按一句话标“这句有问题”（R115，用户 12-27“加上”）：以前只能事后在留言里写“第几句不对”，分析时对不上是哪一句。
 * 这里只往诊断记录里写一行 `flag`（哪一句、哪类问题、当时屏幕上的原文和译文），上传诊断数据时一起带上；不联网、不改这句话。
 */
object DiagFlag {
    /** 问题类型：识别错了 / 翻译错了 / 漏了话 / 太慢了 */
    val TYPES = listOf("asr", "mt", "missed", "slow")

    fun row(msg: Long, type: String, from: String, to: String, source: String, translation: String): Map<String, Any?> =
        linkedMapOf("msg" to msg, "type" to type, "from" to from, "to" to to, "src" to source.take(600), "dst" to translation.take(600))

    fun mark(msg: Long, type: String, from: String, to: String, source: String, translation: String) {
        if (type !in TYPES) return
        runCatching { DiagJournal.record("flag", row(msg, type, from, to, source, translation)) }
    }
}
