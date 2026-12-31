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
    fun autoSwitchWorks(speakEnabled: Boolean, manualStop: Boolean, speakWho: Int = Settings.SPEAK_BOTH): Boolean =
        speakEnabled && !manualStop && speakWho == Settings.SPEAK_BOTH

    /**
     * 设置“自动朗读念谁的话”（12-31）：这一方说的话要不要自动念。旁听只有对方在说，不受它管（看旁听自己的开关）。
     * [side] = 谁说的；只念对方说的 → 我说的不念；只念我说的 → 对方说的不念。
     */
    fun speakSide(speakWho: Int, side: Side, listenMode: Boolean): Boolean = listenMode || when (speakWho) {
        Settings.SPEAK_PARTNER -> side == Side.PARTNER
        Settings.SPEAK_MINE -> side == Side.ME
        else -> true
    }

    enum class QuickStart { LISTEN_IN, CONTINUOUS, MY_SIDE }

    /** 一键开始（小组件、快捷开关、通知栏）：停在旁听就接着旁听；否则语言组合支持就连续对话，不支持就听我这一方 */
    fun quickStart(listenMode: Boolean, canAutoDetect: Boolean): QuickStart = when {
        listenMode -> QuickStart.LISTEN_IN
        canAutoDetect -> QuickStart.CONTINUOUS
        else -> QuickStart.MY_SIDE
    }

    /**
     * 气泡里大字用原文还是译文。[view] = 设置“对话里显示什么”（1 突出原文、2 突出译文、3 只译文、4 只原文、其他 自动）。
     * 面对面（[faceToFace]，两个半屏）：同一句话，对一方是译文，对另一方就是原文（用户 12-25“对双方来说译文和原文是相反的吧”），
     * 所以两种都显示时，每半屏的大字都用看这半屏的人自己的语言：自己说的（[mine]）突出原文，别人说的突出译文。单屏照设置来。
     */
    fun sourceMain(view: Int, mine: Boolean, faceToFace: Boolean): Boolean = when (view) {
        3 -> false
        4 -> true
        1, 2 -> if (faceToFace) mine else view == 1
        else -> mine
    }

    /** 一句话是不是 [a]、[b] 这两种语言之间的（不分方向）。换过语言对后，前一对的话不能当这一对的上文（R96） */
    fun samePair(from: Lang, to: Lang, a: Lang, b: Lang): Boolean = setOf(from, to) == setOf(a, b)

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
