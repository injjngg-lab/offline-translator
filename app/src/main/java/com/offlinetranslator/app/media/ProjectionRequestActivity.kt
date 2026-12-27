package com.offlinetranslator.app.media

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * 透明的小页面：弹系统“开始录制/投屏”同意框，同意后把凭证交给 [CaptureService] 开始内录，然后自己关掉。
 * 做成单独页面而不是在检测页里弹，是为了以后从快捷开关、悬浮窗、通知栏也能一键开字幕（V1）。
 */
class ProjectionRequestActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return // 转屏重建：等原来的结果
        val mpm = getSystemService(MediaProjectionManager::class.java)
        if (mpm == null || !PlaybackCapture.supported) { finish(); return }
        // 安卓 14 起直接要“整个屏幕”：默认会让用户先选单个应用，选了就只录到那一个 App 的声音
        runCatching {
            val ask = if (Build.VERSION.SDK_INT >= 34) {
                mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            } else mpm.createScreenCaptureIntent()
            startActivityForResult(ask, REQ)
        }
            .onFailure { Log.w(TAG, "弹不出录制同意框", it); finish() }
    }

    @Deprecated("Activity 结果回调")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ) {
            Log.i(TAG, "录制同意框结果 ok=${resultCode == RESULT_OK}")
            if (resultCode == RESULT_OK && data != null) {
                val svc = Intent(this, CaptureService::class.java)
                    .putExtra(CaptureService.EXTRA_CODE, resultCode)
                    .putExtra(CaptureService.EXTRA_DATA, data)
                    .putExtra(CaptureService.EXTRA_EXCLUDE_SELF, intent.getBooleanExtra(CaptureService.EXTRA_EXCLUDE_SELF, false))
                    .putExtra(CaptureService.EXTRA_CAPTION, intent.getBooleanExtra(CaptureService.EXTRA_CAPTION, false))
                runCatching { ContextCompat.startForegroundService(this, svc) }
                    .onFailure { Log.w(TAG, "启动内录服务失败", it) }
            } else {
                lastDenied = true
            }
        }
        finish()
    }

    companion object {
        private const val TAG = "ProjectionRequest"
        private const val REQ = 4701
        /** 上一次用户在同意框点了取消（检测页提示用） */
        @Volatile var lastDenied = false

        fun start(ctx: Context, excludeSelf: Boolean = false, caption: Boolean = false) {
            lastDenied = false
            ctx.startActivity(
                Intent(ctx, ProjectionRequestActivity::class.java)
                    .putExtra(CaptureService.EXTRA_EXCLUDE_SELF, excludeSelf)
                    .putExtra(CaptureService.EXTRA_CAPTION, caption)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { ctx !is Activity } ?: 0),
            )
        }
    }
}
