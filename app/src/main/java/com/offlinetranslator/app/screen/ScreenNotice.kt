package com.offlinetranslator.app.screen

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.service.quicksettings.TileService
import android.content.ComponentName
import com.offlinetranslator.app.R
import com.offlinetranslator.app.i18n.tr

/**
 * 屏幕翻译开着时通知栏里的一条（R121，用户 12-31 同意“通知栏和下拉快捷开关里也放一个开关”）：
 * 显示在翻还是暂停，带“暂停/继续”和“关闭”两个按钮；点通知本身回到 App。关掉屏幕翻译时一起撤掉。
 * 没给通知权限时发不出来，不影响屏幕翻译本身（悬浮按钮和下拉快捷开关照样能用）。
 */
object ScreenNotice {
    private const val CHANNEL = "screen_translate"
    private const val ID = 7121
    const val ACTION_PAUSE = "com.offlinetranslator.app.screen.PAUSE_TOGGLE"
    const val ACTION_STOP = "com.offlinetranslator.app.screen.STOP"

    private fun ensureChannel(ctx: Context, nm: NotificationManager) {
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, tr("屏幕翻译"), NotificationManager.IMPORTANCE_LOW).apply {
                description = tr("屏幕翻译开着时显示，可在这里暂停或关闭")
                setShowBadge(false)
            },
        )
    }

    private fun action(ctx: Context, act: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(ctx, code, Intent(act).setClass(ctx, ScreenActionReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun show(ctx: Context, paused: Boolean) {
        refreshTile(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            ensureChannel(ctx, nm)
            val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let {
                PendingIntent.getActivity(ctx, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            }
            val n = Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_translate)
                .setContentTitle(if (paused) tr("屏幕翻译已暂停") else tr("屏幕翻译中"))
                .setContentText(tr("外文上直接盖译文，滑动跟着走"))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, if (paused) tr("继续") else tr("暂停"), action(ctx, ACTION_PAUSE, 1)).build())
                .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, tr("关闭"), action(ctx, ACTION_STOP, 2)).build())
                .build()
            nm.notify(ID, n)
        }
    }

    fun cancel(ctx: Context) {
        refreshTile(ctx)
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(ID) }
    }

    /** 让下拉快捷开关重新读一次状态 */
    fun refreshTile(ctx: Context) {
        runCatching { TileService.requestListeningState(ctx, ComponentName(ctx, ScreenTile::class.java)) }
    }
}

/** 通知栏按钮：暂停/继续、关闭 */
class ScreenActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            ScreenNotice.ACTION_PAUSE -> ScreenTranslate.togglePause()
            ScreenNotice.ACTION_STOP -> ScreenTranslate.stop()
        }
    }
}
