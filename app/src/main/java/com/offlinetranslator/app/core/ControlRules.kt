package com.offlinetranslator.app.core

/**
 * 按钮和开关之间谁管谁（R93，12-24 全面核查）：几个入口共用同一条规则，免得一处改了另一处没跟上。
 * 都是纯函数，见 ControlRulesTest。
 */
object ControlRules {
    /**
     * 要不要自动念译文。对话页看“朗读”开关（[speakEnabled]，默认关），旁听页只看旁听自己的“朗读开/不朗读”（[listenSpeak]）：
     * 以前旁听还要求总开关也开着，总开关默认关，于是旁听页点成“朗读开”也不出声。耳机同传有自己的念法，不走这里。
     */
    fun speakAllowed(speakEnabled: Boolean, listenMode: Boolean, listenSpeak: Boolean, earOn: Boolean): Boolean =
        !earOn && (if (listenMode) listenSpeak else speakEnabled)

    /**
     * 这一轮要不要攒到用户再点一下才处理（设置“手动结束录音”）。只管短按说话按钮：
     * 按住说话松手就是结束；旁听和连续对话（[auto]）是边听边出，攒着就一直不出字。
     */
    fun holdUntilTap(manualStop: Boolean, pushToTalk: Boolean, listenMode: Boolean, auto: Boolean): Boolean =
        manualStop && !pushToTalk && !listenMode && !auto

    /** “自动切换说话方”现在用不用得上：要念完译文才切，朗读关着或手动结束时都不会触发 */
    fun autoSwitchWorks(speakEnabled: Boolean, manualStop: Boolean): Boolean = speakEnabled && !manualStop

    enum class QuickStart { LISTEN_IN, CONTINUOUS, MY_SIDE }

    /** 一键开始（小组件、快捷开关、通知栏）：停在旁听就接着旁听；否则语言组合支持就连续对话，不支持就听我这一方 */
    fun quickStart(listenMode: Boolean, canAutoDetect: Boolean): QuickStart = when {
        listenMode -> QuickStart.LISTEN_IN
        canAutoDetect -> QuickStart.CONTINUOUS
        else -> QuickStart.MY_SIDE
    }

    /**
     * 气泡里大字用原文还是译文。[view] = 设置“对话里显示什么”（1 突出原文、2 突出译文、3 只译文、4 只原文、其他 自动）。
     * 面对面时对方那半屏（[partnerPane]）：同一句话，我看是译文的，对他就是原文（用户 12-25“对双方来说译文和原文是相反的吧”），
     * 所以两种都显示时一律突出他看得懂的语言：他自己说的（[mine]）突出原文，我说的突出译文。
     */
    fun sourceMain(view: Int, mine: Boolean, partnerPane: Boolean): Boolean = when (view) {
        3 -> false
        4 -> true
        1, 2 -> if (partnerPane) mine else view == 1
        else -> mine
    }

    /** 设置页离开时只写真正改过的项：没改的不写，默认值不会被固化成“用户选的”，以后换默认值老用户也跟得上 */
    class Saver {
        var changed = false
            private set

        fun <T> put(new: T, stored: T, write: (T) -> Unit) {
            if (new == stored) return
            write(new)
            changed = true
        }
    }
}
