package com.offlinetranslator.app.ui

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.i18n.tr

/**
 * 界面自己的文字（给使用者看的）：用设置里选的界面语言（默认中文，R57），
 * 不随“我说”的语种变化——我说英语时，按钮提示也不应该变成英文。
 * 只有面对面模式里倒过来给对方看的那半屏，才用对方的语言（见 [Lang] 里的各条提示）。
 */
object UiText {
    val tapToSpeak: String get() = tr("点击说话")
    val listening: String get() = tr("正在听…")
    val tapToFinish: String get() = tr("录音中，再点一下结束")
    val tapToFinishShort: String get() = tr("再点一下结束")
    val tapToStartAuto: String get() = tr("点一下，开始连续对话")
    /** 按住说话（R54）：按钮待命 / 按住中 */
    val holdToSpeak: String get() = tr("按住说话")
    val releaseToFinish: String get() = tr("正在听 · 松开结束")
    val speakingInterrupt: String get() = tr("正在朗读 · 点一下打断，接着说")
    val speakingInterruptShort: String get() = tr("朗读中 · 点我打断")
    val unclearHint: String get() = tr("没听清，请再说一遍")
    val failedHint: String get() = tr("这句没翻译成功，请再说一遍")
    val flipNote: String get() = tr("上半屏倒过来显示，方便坐在对面的人阅读")

    /** 空白对话区说明；spoken 是我说的语言 */
    fun emptyHint(spoken: Lang, auto: Boolean): String =
        if (auto) tr("连续对话：不用按，直接说{0}就行\n对方的话会翻译成{0}显示在这里", spoken.label)
        else tr("按住下方按钮说{0}，松开就翻译\n对方的话会翻译成{0}显示在这里", spoken.label)
}
