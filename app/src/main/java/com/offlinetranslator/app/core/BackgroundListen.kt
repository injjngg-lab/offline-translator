package com.offlinetranslator.app.core
import com.offlinetranslator.app.i18n.tr


/**
 * 切到别的软件、锁屏时继续听和翻译（R48，D-001B）的纯逻辑部分，和安卓无关，单元测试直接测。
 *
 * - [active]：现在有没有“对话进行中”（在听、在念、或还有句子在识别/翻译）。
 * - [Keeper]：什么时候结束前台服务。停止收音后不马上结束：最后半句还在识别翻译、译文还要念，
 *   “自动切换说话方”念完到开始听另一方之间也有空档；安静满 [STOP_AFTER_MS] 才结束。
 *   服务一旦结束，App 在后台时不能再开（安卓 14 起麦克风前台服务只能在界面可见时启动），所以宁可多留几秒。
 * - [noticeText]：通知栏显示的文字（最新一句“原文 → 译文”，太长截断）。
 */
object BackgroundListen {
    /** 不在听、不在念、没有句子在处理，满这么久才结束服务 */
    const val STOP_AFTER_MS = 6000L

    /** 通知栏一行原文/译文最多多少字（再长截断加省略号；展开后显示全部的上限另见 [MAX_EXPANDED]） */
    const val MAX_LINE = 60
    const val MAX_EXPANDED = 400

    fun listening(s: UiState): Boolean = s.activeSide != null || s.autoListening

    /** 还有句子排队或正在识别/翻译（只看队列标志：个别气泡状态卡住也不会让服务一直不结束） */
    fun processing(s: UiState): Boolean = s.busy

    fun active(s: UiState): Boolean = listening(s) || s.speaking || processing(s)

    /** 记录最后一次“对话进行中”的时刻，判断该不该结束服务 */
    class Keeper(private val stopAfterMs: Long = STOP_AFTER_MS) {
        private var lastActive = Long.MIN_VALUE

        /** 每次状态变化或定时检查时调用；返回 true 表示该结束服务了 */
        fun shouldStop(s: UiState, nowMs: Long): Boolean {
            if (active(s) || lastActive == Long.MIN_VALUE) {
                lastActive = nowMs
                return false
            }
            return nowMs - lastActive >= stopAfterMs
        }
    }

    fun clip(text: String, max: Int): String {
        val t = text.replace('\n', ' ').trim()
        return if (t.length <= max) t else t.take(max - 1).trimEnd() + "…"
    }

    data class Notice(val title: String, val line: String, val expanded: String)

    /**
     * @param me / partner 两边语言；@param micBlocked 麦克风被别的软件占用（通话、语音消息等）。
     */
    fun noticeText(s: UiState, me: Lang, partner: Lang, micBlocked: Boolean): Notice {
        val who = when {
            s.autoListening -> tr("自动识别")
            s.activeSide == Side.ME -> tr("正在听我说（{0}）", me.label)
            s.activeSide == Side.PARTNER -> tr("正在听对方（{0}）", partner.label)
            s.speaking -> tr("正在朗读")
            else -> tr("已停止收音")
        }
        val title = if (micBlocked) tr("麦克风被其他应用占用，暂时听不到") else tr("对话进行中 · {0}", who)
        val last = s.messages.lastOrNull { it.status != MsgStatus.UNCLEAR && it.status != MsgStatus.FAILED && it.source.isNotBlank() }
        if (last == null) {
            val hint = if (micBlocked) tr("对方应用放开麦克风后自动继续") else tr("{0} ⇄ {1}，切到其他应用也会继续翻译", me.label, partner.label)
            return Notice(title, hint, hint)
        }
        val dst = last.translation.ifBlank { if (last.status == MsgStatus.DONE) "" else tr("翻译中…") }
        val line = if (dst.isEmpty()) clip(last.source, MAX_LINE) else clip(dst, MAX_LINE)
        val expanded = clip(last.source, MAX_EXPANDED) + (if (dst.isEmpty()) "" else "\n→ " + clip(dst, MAX_EXPANDED))
        return Notice(title, line, expanded)
    }
}
