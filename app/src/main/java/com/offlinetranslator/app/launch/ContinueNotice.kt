package com.offlinetranslator.app.launch

import com.offlinetranslator.app.i18n.tr
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.offlinetranslator.app.R
import com.offlinetranslator.app.core.Lang

/**
 * F4 通知栏“继续对话”：对话进行中切到别的 App（看地图、回消息）时，通知栏留一条静音通知，
 * 点一下回到对话并马上开始听；也能直接点“打字翻译”。回到 App 时自动收起。
 * 不常驻麦克风（安卓 14 起后台不能开麦，前台服务另由 K3 处理），所以通知本身不录音。
 * 没给通知权限、或在设置里关了就不显示。
 */
object ContinueNotice {
    private const val CHANNEL = "continue-conversation"
    private const val ID = 7

    fun show(context: Context, myLang: Lang, partnerLang: Lang) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, tr("继续对话"), NotificationManager.IMPORTANCE_LOW).apply {
                    description = tr("对话中切到别的应用时，提供回到对话的入口")
                    setShowBadge(false)
                },
            )
        }
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_translate)
            .setContentTitle(tr("对话已暂停 · 点此继续"))
            .setContentText(tr("{0} ⇄ {1}，回到对话马上开始听", myLang.label, partnerLang.label))
            .setContentIntent(LaunchAction.pending(context, LaunchAction.LISTEN))
            .addAction(0, tr("继续对话"), LaunchAction.pending(context, LaunchAction.LISTEN))
            .addAction(0, tr("打字翻译"), LaunchAction.pending(context, LaunchAction.TYPE))
            .addAction(0, tr("常用句"), LaunchAction.pending(context, LaunchAction.PHRASES))
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID, n) }
    }

    fun cancel(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(ID) }
    }
}
