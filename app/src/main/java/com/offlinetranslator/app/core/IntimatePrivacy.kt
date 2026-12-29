package com.offlinetranslator.app.core

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.view.Window
import android.view.WindowManager
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 亲密模式的隐私保护（M6，用户 12-27 同意排查清单第十节“可以做”）：
 * - 亲密模式开着时，默认不保存对话记录（设置里“亲密模式下也保存对话记录”可改）；诊断记录不留原话/译文、不留录音和录屏，
 *   所以“上传诊断数据”不会带出亲密模式的内容（只剩耗时、模型这些数字）。
 * - 记录页上锁：打开记录页先验证指纹/面容或锁屏密码（默认跟着亲密模式开，设置里可单独改）；手机没设锁屏时直接放行。
 * - 亲密模式开着时不让截屏、录屏，最近任务里的缩略图也是空白（FLAG_SECURE）。
 * 状态由 [Settings.applyIntimate] 在启动和改设置时写进来。
 */
object IntimatePrivacy {
    /** 亲密模式开着（对话页、文字输入页、悬浮字幕据此加/去掉防截屏） */
    val on = MutableStateFlow(false)
    /** 亲密模式下也保存对话记录（设置，默认关） */
    @Volatile var keepHistory = false

    /** 现在不往对话记录里写 */
    val skipHistory: Boolean get() = on.value && !keepHistory
    /** 现在诊断记录不留原话、译文、录音、录屏 */
    val diagOff: Boolean get() = on.value

    /** 诊断记录里装着原话/译文的字段：亲密模式下换成字数 */
    val TEXT_KEYS = setOf("heard", "src", "dst", "fastDst", "piece", "old", "new", "text", "source", "translation",
        // R115 新加的诊断记录：识别原样的字、切口留字、草稿最新一遍、送进翻译模型和出来的内容
        "toks", "head", "tail", "byTime", "kept", "prevTail", "latest", "input", "ctxSource", "ctxTarget", "out", "prompt", "promptTail")
    const val SCRUBBED = "(intimate)"

    /** 亲密模式下：原话/译文字段只留字数（查切段、出字快慢还用得上长度） */
    fun scrub(fields: Map<String, Any?>): Map<String, Any?> {
        if (!diagOff) return fields
        return fields.mapValues { (k, v) -> if (k in TEXT_KEYS && v is String) "$SCRUBBED ${v.length}" else v }
    }

    /** 给窗口加/去掉防截屏 */
    fun secure(window: Window, on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    // ---------------- 记录页上锁 ----------------

    /** 这次打开 App 已经解过锁（App 退到后台就重新锁上，见 MainActivity.onStop） */
    val unlocked = MutableStateFlow(false)
    /** “记录页上锁”现在是开的（[Settings.historyLock]，由 Settings 写进来） */
    @Volatile var lockHistory = false
    /** 记录页锁着、还没解锁：常用句里的“记录收藏”也先不显示 */
    val historyHidden: Boolean get() = lockHistory && !unlocked.value

    /** 手机设了锁屏（图案/密码/指纹任一）；没设的话没法验证，直接放行 */
    fun deviceSecure(ctx: Context): Boolean =
        (ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isDeviceSecure == true

    /**
     * 弹系统的验证框（指纹/面容，或锁屏密码）。安卓 9 以下没有这个框，返回 false，由调用方改用
     * [KeyguardManager.createConfirmDeviceCredentialIntent]。
     */
    fun prompt(activity: Activity, title: String, subtitle: String, onOk: () -> Unit, onFail: () -> Unit): Boolean {
        if (Build.VERSION.SDK_INT < 28) return false
        val b = BiometricPrompt.Builder(activity).setTitle(title).setSubtitle(subtitle)
        if (Build.VERSION.SDK_INT >= 30) {
            b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION")
            b.setDeviceCredentialAllowed(true)
        }
        return runCatching {
            b.build().authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { unlocked.value = true; onOk() }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) { onFail() }
            })
            true
        }.getOrDefault(false)
    }
}
