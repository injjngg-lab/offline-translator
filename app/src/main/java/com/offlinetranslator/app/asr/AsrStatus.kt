package com.offlinetranslator.app.asr

import com.offlinetranslator.app.i18n.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 最近一次识别实际用的是哪个模型。高质量档的专用模型（如英语 Parakeet）没装好或加载、识别出错时会悄悄退回 SenseVoice，
 * 用户看不出来；这里留一份状态给“模型管理”页和诊断信息看。
 */
object AsrStatus {
    data class State(
        /** 最近一次识别的语言（中文名）和实际用的模型标题；还没识别过时为 null */
        val lang: String? = null,
        val model: String? = null,
        /** 本该用专用模型却退回了 SenseVoice 的原因；没退回时为 null */
        val fallback: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    fun set(lang: String, model: String, fallback: String? = null) {
        _state.value = State(lang, model, fallback)
        com.offlinetranslator.app.diag.LastUsed.save(com.offlinetranslator.app.diag.LastUsed.ASR, describe())
    }

    fun describe(): String {
        val s = _state.value
        val m = s.model ?: return tr("还没识别过")
        return "${s.lang}：$m" + (s.fallback?.let { tr("（专用模型未启用：{0}）", it) } ?: "")
    }
}
