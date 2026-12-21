package com.offlinetranslator.app.ui

import com.offlinetranslator.app.core.Lang

/**
 * 界面自己的文字（给使用者看的）：固定用界面语言（目前整个 App 是中文），
 * 不随“我说”的语种变化——我说英语时，按钮提示也不应该变成英文。
 * 只有面对面模式里倒过来给对方看的那半屏，才用对方的语言（见 [Lang] 里的各条提示）。
 */
object UiText {
    const val tapToSpeak = "点击说话"
    const val listening = "正在听…"
    const val tapToFinish = "录音中，再点一下结束"
    const val tapToFinishShort = "再点一下结束"
    const val tapToStartAuto = "点一下，开始连续对话"
    /** 按住说话（R54）：按钮待命 / 按住中 */
    const val holdToSpeak = "按住说话"
    const val releaseToFinish = "正在听 · 松开结束"
    const val speakingInterrupt = "正在朗读 · 点一下打断，接着说"
    const val speakingInterruptShort = "朗读中 · 点我打断"
    const val unclearHint = "没听清，请再说一遍"
    const val failedHint = "这句没翻译成功，请再说一遍"
    const val flipNote = "上半屏倒过来显示，方便坐在对面的人阅读"

    /** 空白对话区说明；spoken 是我说的语言 */
    fun emptyHint(spoken: Lang, auto: Boolean): String =
        if (auto) "连续对话：不用按，直接说${spoken.label}就行\n对方的话会翻译成${spoken.label}显示在这里"
        else "按住下方按钮说${spoken.label}，松开就翻译\n对方的话会翻译成${spoken.label}显示在这里"
}
