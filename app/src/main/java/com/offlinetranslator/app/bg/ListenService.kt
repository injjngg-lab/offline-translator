package com.offlinetranslator.app.bg

import com.offlinetranslator.app.i18n.tr
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.offlinetranslator.app.MainActivity
import com.offlinetranslator.app.R
import com.offlinetranslator.app.TranslatorApp
import com.offlinetranslator.app.core.BackgroundListen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * “对话进行中”前台服务（R48，D-001B）：切到别的软件、锁屏时继续收音、识别、翻译、朗读。
 *
 * 为什么要它（2026-12-20 查的安卓官方文档）：
 * - 安卓 9 起，后台没有前台服务的 App 打开麦克风只能收到静音；
 * - 安卓 14 起，麦克风类型的前台服务只能在界面可见时启动（后台启动会抛 SecurityException），
 *   所以在用户点“开始听”的那一刻（[ConversationController.startListening]）启动，而不是等切走时才启动；
 * - 安卓 17 起所有 App 在后台播放声音（AudioTrack.write）都要有可见界面或前台服务，否则被系统静默吞掉——朗读也靠它。
 *
 * 服务本身不碰录音和模型，只负责：保持前台身份、部分唤醒锁（锁屏后 CPU 不睡）、
 * 通知栏显示最新一句译文和“停止”、麦克风被别的软件占用时提示。
 * 不在听、不在念、没有句子在处理满 [BackgroundListen.STOP_AFTER_MS] 自动结束。
 */
class ListenService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wakeLock: PowerManager.WakeLock? = null
    private var started = false
    @Volatile private var micBlocked = false
    private var lastPosted: BackgroundListen.Notice? = null
    private var recordingCallback: AudioManager.AudioRecordingCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        ensureChannel(this)
        runCatching {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "offline-translator:conversation")
                ?.apply { setReferenceCounted(false); acquire(4 * 60 * 60 * 1000L) }
        }
        // 安卓 10 起两个 App 同时录音时后开麦（在前台）的一方优先，另一方收到静音：通话、微信语音时我们这边会被“静音”
        if (Build.VERSION.SDK_INT >= 29) runCatching {
            val am = getSystemService(AudioManager::class.java)
            val cb = object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                    micBlocked = configs.any { it.isClientSilenced }
                }
            }
            am?.registerAudioRecordingCallback(cb, Handler(Looper.getMainLooper()))
            recordingCallback = cb
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as TranslatorApp
        if (intent?.action == ACTION_STOP) {
            app.controller.stopListening()
            app.controller.stopSpeaking()
            stopNicely()
            return START_NOT_STICKY
        }
        // 每次开始收音都把唤醒锁的 4 小时重新算起：原来只在服务创建时拿一次，锁屏连续用超过 4 小时后处理器会休眠
        runCatching { wakeLock?.acquire(4 * 60 * 60 * 1000L) }
        val ok = runCatching {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, build(BackgroundListen.noticeText(app.controller.state.value, app.settings.myLang, app.settings.partnerLang, false)),
                if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0,
            )
        }.onFailure { Log.w(TAG, "前台服务启动失败（多半是 App 已在后台或没有麦克风权限）", it) }.isSuccess
        if (!ok) { stopNicely(); return START_NOT_STICKY }
        if (!started) {
            started = true
            Log.i(TAG, "对话前台服务已启动")
            scope.launch { watch() }
        }
        // 系统杀掉后不自动重启：重启时 App 在后台，麦克风前台服务启动不了
        return START_NOT_STICKY
    }

    /** 每 [POLL_MS] 看一次对话状态：文字变了就更新通知（系统对通知更新有频率限制，不逐字刷），安静够久就结束 */
    private suspend fun watch() {
        val app = application as TranslatorApp
        val keeper = BackgroundListen.Keeper()
        while (scope.isActive) {
            val s = app.controller.state.value
            if (keeper.shouldStop(s, System.currentTimeMillis())) {
                Log.i(TAG, "对话已停止，结束前台服务")
                stopNicely(); return
            }
            val n = BackgroundListen.noticeText(s, app.settings.myLang, app.settings.partnerLang, micBlocked || s.micInterrupted)
            if (n != lastPosted) {
                lastPosted = n
                runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, build(n)) }
            }
            delay(POLL_MS)
        }
    }

    private fun build(n: BackgroundListen.Notice): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ListenService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_listen)
            .setContentTitle(n.title)
            .setContentText(n.line)
            .setStyle(NotificationCompat.BigTextStyle().bigText(n.expanded))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open)
            .addAction(0, tr("停止"), stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /** 用户从最近任务里划掉 App：当作不要了，停止收音并结束 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val app = application as TranslatorApp
        app.controller.stopListening()
        app.controller.stopSpeaking()
        stopNicely()
        super.onTaskRemoved(rootIntent)
    }

    private fun stopNicely() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        runCatching { wakeLock?.release() }
        if (Build.VERSION.SDK_INT >= 29) recordingCallback?.let { cb ->
            runCatching { getSystemService(AudioManager::class.java)?.unregisterAudioRecordingCallback(cb) }
        }
        Log.i(TAG, "对话前台服务已结束")
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ListenService"
        private const val CHANNEL = "conversation-live"
        private const val NOTIFICATION_ID = 43
        private const val ACTION_STOP = "com.offlinetranslator.app.STOP_LISTENING"
        private const val POLL_MS = 700L

        /** 服务是否在跑（测试和切到后台时判断要不要停止收音用） */
        @Volatile var running = false
            private set

        /**
         * 开始听时调用（界面可见）。已在跑就什么都不做——App 在后台时（如“自动切换说话方”换一方听）
         * 不能再启动，正好也不需要。返回服务是否在跑或已请求启动。
         */
        fun start(ctx: Context): Boolean {
            if (running) return true
            // 没有麦克风权限时安卓 14+ 不让进麦克风前台服务；用 startForegroundService 启动后又进不了前台，系统会让 App 闪退（审查 A4）。
            // 没权限就不启动；并改用 startService——只在界面可见时调用，系统允许，之后进不了前台也只是停掉服务
            if (ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) return false
            return runCatching {
                ctx.startService(Intent(ctx, ListenService::class.java))
            }.onFailure { Log.w(TAG, "请求启动前台服务失败", it) }.isSuccess
        }

        private fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            run {   // 每次都建：已存在时系统只更新名字和说明，换界面语言后跟着变（R57）
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, tr("对话进行中"), NotificationManager.IMPORTANCE_LOW).apply {
                        description = tr("切到其他应用或锁屏时继续翻译，显示最新一句译文")
                        setShowBadge(false)
                    },
                )
            }
        }
    }
}
