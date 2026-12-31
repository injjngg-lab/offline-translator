package com.offlinetranslator.app.ui

import android.os.Build
import android.provider.Settings as AndroidSettings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

/**
 * 触感克制：只在三处震动——开始聆听、翻译完成、出错。
 * 用系统标准触感类型，跟随系统“触摸振动”开关。
 */
class Haptics(private val view: View) {
    /** 设置“振动反馈”（12-31）关掉时一律不震；设置是读内存里的缓存，很快 */
    private val settings by lazy { com.offlinetranslator.app.core.Settings(view.context) }
    private fun on() = settings.haptics

    /** 开始聆听：一次轻震 */
    fun listenStart() {
        if (!on()) return
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    /** 翻译完成：一次轻震 */
    fun done() {
        if (!on()) return
        val type = if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM
        else HapticFeedbackConstants.CLOCK_TICK
        view.performHapticFeedback(type)
    }

    /** 出错 / 没听清：短促双震 */
    fun error() {
        if (!on()) return
        if (Build.VERSION.SDK_INT >= 30) {
            view.performHapticFeedback(HapticFeedbackConstants.REJECT)
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            view.postDelayed({ view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }, 110)
        }
    }
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view) }
}

/** 系统“移除动画”（动画时长缩放 = 0）开启时返回 true：动效降为淡入淡出或不动。 */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            AndroidSettings.Global.getFloat(
                context.contentResolver, AndroidSettings.Global.ANIMATOR_DURATION_SCALE, 1f,
            ) == 0f
        }.getOrDefault(false)
    }
}
