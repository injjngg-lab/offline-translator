package com.offlinetranslator.app.mt

import com.offlinetranslator.app.i18n.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 离线翻译现在实际在用哪个模型。高质量档可能因为内存不够或加载失败退回 1.8B，
 * 以前只弹一下提示就过去了，用户以为一直在用 7B；这里留一份状态给界面和诊断信息看。
 */
object MtStatus {
    data class State(
        /** 已加载的模型文件名（不带 .gguf）；还没加载时为 null */
        val model: String? = null,
        /** 加载的是高质量档的 7B */
        val high: Boolean = false,
        /** 选了高质量档却在用 1.8B 的原因；没退回时为 null */
        val fallback: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    fun set(s: State) {
        _state.value = s
        if (s.model != null) com.offlinetranslator.app.diag.LastUsed.save(com.offlinetranslator.app.diag.LastUsed.MT, describe())
    }

    /** 给诊断信息用的一行 */
    fun describe(): String {
        val s = _state.value
        val name = s.model ?: return tr("未加载")
        return if (s.fallback != null) tr("{0}（高质量档未启用：{1}）", name, s.fallback) else name
    }
}
