package com.offlinetranslator.app.model

import com.offlinetranslator.app.i18n.tr
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.offlinetranslator.app.MainActivity
import com.offlinetranslator.app.TranslatorApp

/**
 * 模型下载期间的前台服务：通知栏显示进度；持有 Wi‑Fi 锁和唤醒锁，
 * 防止锁屏或系统省电时网络被掐断（真机上出现过“Software caused connection abort”）。
 * 没有下载时自动停止。
 */
class DownloadService : Service() {
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        runCatching {
            val wm = applicationContext.getSystemService(WifiManager::class.java)
            @Suppress("DEPRECATION")
            val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_HIGH_PERF else WifiManager.WIFI_MODE_FULL
            wifiLock = wm?.createWifiLock(mode, "offline-translator:download")?.apply { setReferenceCounted(false); acquire() }
        }
        runCatching {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "offline-translator:download")
                ?.apply { setReferenceCounted(false); acquire(6 * 60 * 60 * 1000L) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val center = (application as TranslatorApp).downloads
        // 安卓 15+ 当天 6 小时额度用完、或恰好在后台时进不了前台会抛异常：下载照常在进程里跑，只是没有通知（审查 A5）
        timedOut = false
        runCatching {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, build(this, center),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
            )
        }.onFailure { timedOut = true }
        if (!center.anyActive()) stopSelfNicely()
        return START_NOT_STICKY
    }

    /** Android 15 起 dataSync 前台服务每天最多 6 小时，到时系统回调这里，必须停止 */
    override fun onTimeout(startId: Int, fgsType: Int) {
        timedOut = true
        stopSelfNicely()
    }

    private fun stopSelfNicely() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        runCatching { wifiLock?.release() }
        runCatching { wakeLock?.release() }
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "model-downloads"
        private const val NOTIFICATION_ID = 42
        @Volatile private var lastRefresh = 0L
        /** 前台服务被系统停了（或没起来）：不再发进度通知，否则会留下一条划不掉的“正在下载” */
        @Volatile private var timedOut = false

        private fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            run {   // 每次都建：已存在时系统只更新名字和说明，换界面语言后跟着变（R57）
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, tr("模型下载"), NotificationManager.IMPORTANCE_LOW).apply {
                        description = tr("下载离线模型时显示进度")
                        setShowBadge(false)
                    },
                )
            }
        }

        private fun build(ctx: Context, center: DownloadCenter): android.app.Notification {
            val (title, detail, pct) = center.summary()
            val open = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(detail)
                .setProgress(100, pct, pct == 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setContentIntent(open)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
        }

        /** 更新通知进度（最多每秒一次）；下载全部结束时停止服务 */
        fun refresh(ctx: Context) {
            val app = ctx.applicationContext as TranslatorApp
            val center = app.downloads
            if (!center.anyActive() && center.progress.isEmpty()) {
                ctx.stopService(Intent(ctx, DownloadService::class.java))
                if (timedOut) runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID) }
                return
            }
            if (timedOut) return
            val now = System.currentTimeMillis()
            if (now - lastRefresh < 1000) return
            lastRefresh = now
            ensureChannel(ctx)
            runCatching {
                ctx.getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, build(ctx, center))
            }
        }
    }
}
