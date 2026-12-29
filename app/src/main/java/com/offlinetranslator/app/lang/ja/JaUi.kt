package com.offlinetranslator.app.lang.ja

import com.offlinetranslator.app.lang.LangUi

/** JA 给对方看的按钮、提示文字（原在 core/Lang.kt，12-29 搬进本语言模块） */
internal val JA_UI = LangUi(
    tapToSpeak = "タップして話す",
    listening = "聞いています…",
    tapToFinish = "録音中…もう一度タップで終了",
    tapToFinishShort = "タップで終了",
    tapToStartAuto = "タップして自動翻訳を開始",
    speakingLabel = "読み上げ中…",
    speakingInterrupt = "読み上げ中・タップで中断して話す",
    speakingInterruptShort = "タップで中断",
    emptyHintManual = "下のボタンを押したまま日本語で話し、指を離すと翻訳します。\n相手の言葉は日本語でここに表示されます。",
    holdToSpeak = "押したまま話す",
    releaseToFinish = "聞いています・離すと終了",
    emptyHintAuto = "開始したら、そのまま日本語で話してください。\n相手の言葉は日本語でここに表示されます。",
    flipNote = "上半分は向かいの人が読めるよう逆さまに表示しています",
    unclearHint = "聞き取れませんでした。もう一度お話しください。",
    failedHint = "翻訳できませんでした。もう一度お話しください。",
    replayLabel = "もう一度再生",
    copyLabel = "コピー",
    copiedLabel = "コピーしました",
    closeLabel = "閉じる",
    tapToReplayHint = "文字をタップすると再生します",
)
