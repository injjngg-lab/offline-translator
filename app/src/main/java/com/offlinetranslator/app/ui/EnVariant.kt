package com.offlinetranslator.app.ui

import androidx.compose.runtime.mutableStateOf
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Settings
import com.offlinetranslator.app.i18n.tr

/**
 * “英语（印度）”（R115，用户 12-28：“英语（印度）跟英语是两个选项类似两个语言”）：在选语言的地方和“英语”并排当成两种语言选。
 * 底下仍是 [Lang.EN]（翻译、朗读、下载的模型都一样），只是识别按印度口音选模型（[Settings.enIndianAccent]，见 SpeechRecognizer.routed）。
 * 以后别的口音也照这个办法加成单独的语言选项。
 */
object EnVariant {
    /** 现在选的英语是不是“英语（印度）” */
    val indian = mutableStateOf(false)
    /** 常用语言里有没有“英语（印度）” */
    val listed = mutableStateOf(false)
    private var settings: Settings? = null

    fun bind(s: Settings) {
        settings = s
        indian.value = s.enIndianAccent
        listed.value = s.commonEnIndian || s.enIndianAccent
    }

    fun pick(v: Boolean) {
        indian.value = v
        settings?.enIndianAccent = v
        if (v) list(true)
    }

    fun list(v: Boolean) {
        listed.value = v
        settings?.commonEnIndian = v
        if (!v && indian.value) pick(false)
    }

    /** 选语言列表里显示的名字 */
    fun label(): String = tr("英语（印度）")
    const val NATIVE = "English (India)"

    /** 这一侧语言显示的名字：英语且选了印度口音时是“英语（印度）” */
    fun labelOf(l: Lang): String = if (l == Lang.EN && indian.value) label() else l.label
}
