package com.offlinetranslator.app.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * 一键开实时字幕（R55 V1，用户 12-21“尽量自动，傻瓜式”）：
 * 第一次缺“显示在其他应用上层”权限 → 带到系统设置页，回到本应用时自动接着开（[resumePending]）；
 * 有权限 → 弹系统录制同意框 → 同意后字幕直接出来。除系统框外不用再点。
 */
object CaptionLauncher {
    enum class Result { STARTED, NEED_OVERLAY, ALREADY_ON, UNSUPPORTED }

    @Volatile private var pending = false

    fun canOverlay(ctx: Context) = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx)

    fun start(ctx: Context): Result {
        if (!PlaybackCapture.supported) return Result.UNSUPPORTED
        if (CaptureService.state.value.captioning) return Result.ALREADY_ON
        if (CaptureService.state.value.active) CaptureService.stop(ctx) // 检测模式在跑：换成字幕
        if (!canOverlay(ctx)) {
            pending = true
            runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            return Result.NEED_OVERLAY
        }
        pending = false
        // 排除本应用自己的声音：开着朗读也不会把自己的译文再识别一遍
        ProjectionRequestActivity.start(ctx, excludeSelf = true, caption = true)
        return Result.STARTED
    }

    /** 从系统设置页回来（Activity onStart）：之前在等悬浮窗权限、现在有了，就接着开 */
    fun resumePending(ctx: Context): Boolean {
        if (!pending) return false
        if (!canOverlay(ctx)) { pending = false; return false }
        return start(ctx) == Result.STARTED
    }

    fun stop(ctx: Context) = CaptureService.stop(ctx)
}
