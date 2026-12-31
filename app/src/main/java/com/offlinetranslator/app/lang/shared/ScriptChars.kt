package com.offlinetranslator.app.lang.shared

/**
 * 几种语言共用的文字范围（正则字符类里的写法），只存一份：识别结果去掉“这种语言不会用到的文字”（SpeechRecognizer.dropForeign）时，
 * 各语言模块的 asrForeignChars 从这里拼。
 */
object ScriptChars {
    const val KANA = "\\u3041-\\u3096\\u309d\\u309e\\u30a1-\\u30fa\\u30fc-\\u30fe\\uff66-\\uff9f"
    const val HANGUL = "\\u1100-\\u11ff\\u3130-\\u318f\\uac00-\\ud7a3"
    const val HAN = "\\u3400-\\u4dbf\\u4e00-\\u9fff"
    const val THAI = "\\u0e00-\\u0e7f"
    const val LAO = "\\u0e80-\\u0eff"
}
