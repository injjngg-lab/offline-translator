package com.offlinetranslator.app.refine

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.offlinetranslator.app.MainActivity
import com.offlinetranslator.app.i18n.tr

/**
 * 生成精确记录期间的前台服务（R110；全方位再审查 cb24401 第 9 条：原来切到后台或锁屏后可能被系统暂停）。
 * 通知栏显示“正在生成精确记录”和进度，持有唤醒锁（最长 2 小时，整理完就放）。
 * 安卓 15 起用“媒体处理”类型（专给转写、转码这类活），更早的用“数据同步”。进不了前台（比如当天额度用完）时照常在进程里跑。
 */
class RefineService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        runCatching {
            wakeLock = getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "offline-translator:refine")
                ?.apply { setReferenceCounted(false); acquire(2 * 60 * 60 * 1000L) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 用 startForegroundService 起的必须先进前台再停，否则系统会让 App 闪退
        runCatching {
            val type = when {
                Build.VERSION.SDK_INT >= 35 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
                Build.VERSION.SDK_INT >= 29 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                else -> 0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, build(this), type)
        }
        if (!RefineJobs.running()) stopNicely()
        return START_NOT_STICKY
    }

    /** 安卓 15 起这两种类型每天有时长上限，到了系统回调这里：停前台（整理在进程里照跑） */
    override fun onTimeout(startId: Int, fgsType: Int) { stopNicely() }

    private fun stopNicely() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        runCatching { wakeLock?.release() }
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "refine"
        private const val NOTIFICATION_ID = 51
        @Volatile private var lastRefresh = 0L
        /** 整理结束后不再补发通知（进度回调可能晚一步到） */
        @Volatile private var active = false

        private fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, tr("生成精确记录"), NotificationManager.IMPORTANCE_LOW).apply {
                    description = tr("生成精确记录时显示进度")
                    setShowBadge(false)
                },
            )
        }

        private fun build(ctx: Context): android.app.Notification {
            ensureChannel(ctx)
            val p = RefineJobs.state.value
            val pct = ((p?.fraction ?: 0f) * 100).toInt().coerceIn(0, 100)
            val open = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(com.offlinetranslator.app.R.drawable.ic_stat_translate)
                .setContentTitle(tr("正在生成精确记录"))
                .setContentText(p?.phase.orEmpty())
                .setProgress(100, pct, pct == 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setContentIntent(open)
                .build()
        }

        fun start(ctx: Context) {
            active = true
            runCatching { ctx.startForegroundService(Intent(ctx, RefineService::class.java)) }
        }

        /** 更新进度（最多每 2 秒一次） */
        fun refresh(ctx: Context) {
            val now = System.currentTimeMillis()
            if (now - lastRefresh < 2000) return
            lastRefresh = now
            runCatching { ctx.getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, build(ctx)) }
        }

        fun stop(ctx: Context) {
            active = false
            runCatching { ctx.stopService(Intent(ctx, RefineService::class.java)) }
            runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID) }
        }
    }
}
