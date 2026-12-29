package com.offlinetranslator.app.lang.zh

import com.offlinetranslator.app.lang.LangUi

/** ZH 给对方看的按钮、提示文字（原在 core/Lang.kt，12-29 搬进本语言模块） */
internal val ZH_UI = LangUi(
    tapToSpeak = "点击说话",
    listening = "正在听…",
    tapToFinish = "录音中，再点一下结束",
    tapToFinishShort = "再点一下结束",
    tapToStartAuto = "点一下，开始自动翻译",
    speakingLabel = "正在朗读…",
    speakingInterrupt = "正在朗读 · 点一下打断，接着说",
    speakingInterruptShort = "朗读中 · 点我打断",
    emptyHintManual = "按住下方按钮说中文，松开就翻译\n对方的话会翻译成中文显示在这里",
    holdToSpeak = "按住说话",
    releaseToFinish = "正在听 · 松开结束",
    emptyHintAuto = "开始后直接说中文就行\n对方的话会翻译成中文显示在这里",
    flipNote = "上半屏倒过来显示，方便坐在对面的人阅读",
    unclearHint = "没听清，请再说一遍",
    failedHint = "这句没翻译成功，请再说一遍",
    replayLabel = "重播",
    copyLabel = "复制",
    copiedLabel = "已复制",
    closeLabel = "关闭",
    tapToReplayHint = "点文字可重播",
)
