package com.offlinetranslator.app.core

/**
 * “每句耗时”一行的文字（设置→显示每句耗时）：停顿判断 · 排队 · 识别 · 翻译（模型，首字：其中等待各项）。
 * 时刻都是 [System.nanoTime]。
 *
 * D-005H（用户 12-22 真机截图：按住说话也显示“停顿判断 0.8s”，第一句翻译 8 秒、首字 7.4 秒）：
 * - [releaseWaitNs] ≥ 0：这句是按住说话松手后交出的最后半句，显示“松手后 x 秒”（实际从松手到交出用了多久），
 *   不再印设置里的停顿秒数（松手时根本不按它等）；按停顿切的段照旧显示“停顿判断”。
 * - [waits]（等上一句让出翻译模型、等模型加载、判断语境，纳秒）：任一项 ≥ 0.1 秒时写在首字后面，
 *   一眼看出首字慢在排队/冷加载还是模型本身。
 */
internal fun timingText(
    silenceSeconds: Float,
    queued: Long, start: Long, asr: Long, mt: Long, first: Long, done: Long, model: String?,
    earlyAsr: Boolean = false, earlyMt: Boolean = false, releaseWaitNs: Long = -1L,
    waits: Triple<Long, Long, Long>? = null,
): String {
    fun s(ns: Long) = "%.1fs".format(ns.coerceAtLeast(0L) / 1e9)
    val parts = mutableListOf(
        if (releaseWaitNs >= 0L) "松手后 " + s(releaseWaitNs) else "停顿判断 %.1fs".format(silenceSeconds),
    )
    if (start - queued > 100_000_000L) parts += "排队 " + s(start - queued)
    parts += "识别 " + s(asr - start) + (if (earlyAsr) "（停顿时已提前识别）" else "")
    val waitText = waits?.let { (lock, load, judge) ->
        listOfNotNull(
            ("等上一句 " + s(lock)).takeIf { lock >= WAIT_SHOW_NS },
            ("加载模型 " + s(load)).takeIf { load >= WAIT_SHOW_NS },
            ("判断语境 " + s(judge)).takeIf { judge >= WAIT_SHOW_NS },
        ).joinToString("、")
    }.orEmpty()
    val head = if (first > 0) "，首字 " + s(first - mt) + (if (waitText.isNotEmpty()) "：其中$waitText" else "") else ""
    parts += "翻译 " + s(done - mt) + "（" + (model ?: "?") + head + "）" + (if (earlyMt) "（停顿时已提前翻译）" else "")
    return parts.joinToString(" · ")
}

/** 等待项不到这么久不显示（纳秒） */
private const val WAIT_SHOW_NS = 100_000_000L
