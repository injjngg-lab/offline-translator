package com.offlinetranslator.app.media

import com.offlinetranslator.app.i18n.tr
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.offlinetranslator.app.R
import com.offlinetranslator.app.core.CaptureProbe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 内录前台服务（R55 实时字幕，V0：先用来做“检测其他软件能不能被录”；V1 字幕复用同一个服务）。
 *
 * 规则（安卓文档“媒体投影”，2026-12-21 查）：
 * - 每次开始都要用户在系统框里同意（[ProjectionRequestActivity] 弹），同意的凭证只能用一次；
 * - targetSdk 34 起要先以 mediaProjection 类型进入前台，再拿 MediaProjection，否则抛 SecurityException；
 * - 安卓 15 QPR1 起状态栏有系统的录制胶囊，点一下就停；锁屏时系统自动停止——停了 [MediaProjection.Callback.onStop] 会来，我们跟着结束。
 *
 * 服务每 100 毫秒算一次抓到的音量和“系统说有没有声音在放”，喂给 [CaptureProbe.Judge]，结果放在 [state] 给检测页看。
 */
class CaptureService : Service() {
    private var projection: MediaProjection? = null
    private var capture: PlaybackCapture? = null
    private val main = Handler(Looper.getMainLooper())
    private var frame = ShortArray(CaptureProbe.FRAME_MS * 16)
    private var frameFill = 0
    /** 字幕模式（V1）：引擎 + 悬浮窗；检测模式下都是 null */
    @Volatile private var engine: CaptionEngine? = null
    private var overlay: CaptionOverlay? = null
    private var uiScope: CoroutineScope? = null
    /** 字幕开着时用户换“视频里说的语言” */
    private var langListener: android.content.SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var captionMode = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopAll(tr("用户停止")); return START_NOT_STICKY }
        val code = intent?.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>(EXTRA_DATA)
        if (projection != null) return START_NOT_STICKY // 已在抓
        captionMode = intent?.getBooleanExtra(EXTRA_CAPTION, false) == true
        if (captionMode) runCatching { getSystemService(NotificationManager::class.java)?.cancel(STOPPED_ID) }
        if (code != Activity.RESULT_OK || data == null || !PlaybackCapture.supported) {
            fail(tr("没有得到录制许可")); return START_NOT_STICKY
        }
        ensureChannel(this)
        val fg = runCatching {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, build(tr("准备中…")),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0,
            )
        }.onFailure { Log.w(TAG, "内录前台服务启动失败", it) }.isSuccess
        if (!fg) { fail(tr("前台服务启动失败")); return START_NOT_STICKY }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val p = runCatching { mpm.getMediaProjection(code, data) }.onFailure { Log.w(TAG, "拿不到 MediaProjection", it) }.getOrNull()
        if (p == null) { fail(tr("系统没有给录制权限")); return START_NOT_STICKY }
        projection = p
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { main.post { stopAll(tr("系统停止了录制（锁屏或点了状态栏的停止）")) } }
        }, main)
        val excludeSelf = intent.getBooleanExtra(EXTRA_EXCLUDE_SELF, false)
        val c = PlaybackCapture(p, excludeSelf, { pcm, n -> onPcm(pcm, n) }) {
            main.post { if (capture != null) fail(tr("读不到手机里的声音了，字幕已停，请重新打开")) }
        }
        if (!c.start()) { fail(tr("系统不让内录（格式不支持或被拒绝）")); return START_NOT_STICKY }
        if (captionMode && !startCaption()) { c.stop(); return START_NOT_STICKY }
        capture = c
        _state.value = _state.value.copy(active = true, captioning = captionMode, error = null, sourceRate = c.sourceRate)
        Log.i(TAG, "内录服务已启动")
        return START_NOT_STICKY
    }

    /** 字幕模式：建引擎、显示悬浮窗；缺模型或悬浮窗权限就报错退出 */
    private fun startCaption(): Boolean {
        val app = application as? com.offlinetranslator.app.TranslatorApp
        val controller = app?.controller
        val vad = controller?.vadModelPath()
        if (controller == null || vad == null) { fail(tr("请先到“模型管理”下载说话检测和识别模型")); return false }
        // 翻译模型没下（也没开联网增强）：字幕只能出原文，先说清楚
        if (!controller.canTranslateOffline() && !controller.settings.onlineEnabled) {
            main.post { android.widget.Toast.makeText(this, tr("翻译模型还没下载，字幕只能显示原文：请到“模型管理”下载"), android.widget.Toast.LENGTH_LONG).show() }
        }
        // 先把识别、翻译模型加载并预热好：第一句不用再等加载（不然开头几句排队，译文迟迟不出）
        controller.warmUp()
        val ov = CaptionOverlay(this) { stopAll(tr("用户关掉了字幕")) }
        if (!ov.show()) { fail(tr("没有“显示在其他应用上层”的权限")); return false }
        // 视频里说的语言：默认自动（对方语言和我的语言之间每句判断），也可以指定（CaptionLang）
        val fixed = CaptionLang.fixed(this)
        val e = CaptionEngine(
            controller, vad, spoken = fixed ?: controller.settings.partnerLang, target = CaptionLang.target(this),
            autoLang = fixed == null,
        )
        e.translateOn = CaptionOverlay.modeOf(this) != CaptionOverlay.MODE_SRC
        e.eager = CaptionOverlay.eagerOf(this)
        langListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == CaptionOverlay.KEY_MODE) {
                e.translateOn = CaptionOverlay.modeOf(this) != CaptionOverlay.MODE_SRC
                ov.refreshMode()
            }
            if (key == CaptionOverlay.KEY_ROWS) ov.refreshMode()
            if (key == CaptionOverlay.KEY_COLOR || key == CaptionOverlay.KEY_BG || key == CaptionOverlay.KEY_SIZE) ov.refreshLook()
            if (key == CaptionOverlay.KEY_PACE) e.eager = CaptionOverlay.eagerOf(this)
            if (key == CaptionOverlay.KEY_SRC_LANG || key == CaptionOverlay.KEY_DST_LANG) {
                followLangs(e, ov, controller)
            }
        }.also { getSharedPreferences(CaptionOverlay.PREFS, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(it) }
        // 对话页换了两种语言：没单独指定过的就跟着换
        controller.onPairChanged = { main.post { if (engine === e) followLangs(e, ov, controller) } }
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        sc.launch { e.view.collect { ov.render(it); _captionView.value = it } }
        engine = e; overlay = ov; uiScope = sc
        runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, build(tr("实时字幕中：{0} → {1}", CaptionLang.label(this), CaptionLang.target(this).label))) }
        Log.i(TAG, "字幕模式已启动 ${controller.settings.partnerLang} → ${controller.settings.myLang}")
        return true
    }

    /** 按现在的选择（没单独选过就跟对话的两种语言）更新听什么、翻成什么、悬浮窗标签 */
    private fun followLangs(e: CaptionEngine, ov: CaptionOverlay, c: com.offlinetranslator.app.core.ConversationController) {
        e.setSource(CaptionLang.fixed(this), c.settings.partnerLang)
        e.setTarget(CaptionLang.target(this))
        ov.refreshLang()
    }

    private fun stopCaption() {
        if (engine != null) (application as? com.offlinetranslator.app.TranslatorApp)?.controller?.onPairChanged = null
        langListener?.let { getSharedPreferences(CaptionOverlay.PREFS, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(it) }
        langListener = null
        uiScope?.cancel(); uiScope = null
        overlay?.hide(); overlay = null
        engine?.close(); engine = null
    }

    /** 录音线程回调：攒满一帧（100 毫秒）算一次音量 */
    private fun onPcm(pcm: ShortArray, n: Int) {
        Ring.write(pcm, n)
        engine?.feed(pcm, n)
        var i = 0
        while (i < n) {
            val take = minOf(n - i, frame.size - frameFill)
            System.arraycopy(pcm, i, frame, frameFill, take)
            frameFill += take; i += take
            if (frameFill == frame.size) {
                frameFill = 0
                val db = CaptureProbe.levelDb(frame)
                main.post { onFrame(db) }
            }
        }
    }

    private var lastNoticeVerdict: CaptureProbe.Verdict? = null
    private val blockWatch = CaptureProbe.BlockWatch()

    private fun onFrame(db: Double) {
        val playing = playingNow()
        val s = _state.value
        val j = judge
        if (j != null) j.feed(db, playing)
        val v = j?.verdict()
        _state.value = s.copy(levelDb = db, playing = playing, verdict = v ?: CaptureProbe.Verdict.UNTESTED,
            heardMs = j?.heardMs ?: 0, playingMs = j?.playingMs ?: 0, firstHeardAtMs = j?.firstHeardAtMs ?: -1)
        // 字幕模式：系统说在播放、录到的一直是静音 → 字幕上提示“这个软件不让录”；一录到声音就收回
        if (captionMode && blockWatch.feed(db, playing)) {
            engine?.setNotice(if (blockWatch.blocked) tr("这个软件禁止录它的声音，字幕听不到。可以开外放，用本应用对话页的麦克风来听") else "")
        }
        if (!captionMode && v != lastNoticeVerdict) {
            lastNoticeVerdict = v
            val app = s.app
            val text = if (app == null) tr("内录中：返回本应用选择要检测的软件") else tr("正在检测：{0} · {1}", tr(app), v?.label?.let { tr(it) } ?: "")
            runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, build(text)) }
        }
    }

    private fun playingNow(): Boolean = runCatching {
        val am = getSystemService(AudioManager::class.java)
        am.isMusicActive || am.activePlaybackConfigurations.isNotEmpty()
    }.getOrDefault(false)

    private fun build(text: String): Notification {
        val stop = PendingIntent.getService(
            this, 2, Intent(this, CaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_listen)
            .setContentTitle(if (captionMode) tr("实时字幕") else tr("正在录制其他软件的声音"))
            .setContentText(text)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, tr("停止"), stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun fail(msg: String) {
        Log.w(TAG, msg)
        _state.value = _state.value.copy(active = false, error = msg)
        stopAll(msg)
    }

    /** 系统停掉、读不到声音：重新打开就能好，除了弹提示还留一条“点这里重新打开”的通知 */
    private fun restartable() = setOf(tr("系统停止了录制（锁屏或点了状态栏的停止）"), tr("读不到手机里的声音了，字幕已停，请重新打开"))

    /**
     * 字幕不是用户自己关的（系统停了、出错、缺权限/模型）：弹提示说清原因；能重开的再留一条通知，点一下回到系统同意框。
     * 以前只写日志，字幕悄悄消失，用户不知道为什么、也不知道要回来重开（审查 12-24）。
     */
    private fun tellCaptionStopped(why: String) {
        if (why == tr("用户停止") || why == tr("用户关掉了字幕")) return
        val ctx = applicationContext
        main.post { android.widget.Toast.makeText(ctx, tr("字幕已停：{0}", why), android.widget.Toast.LENGTH_LONG).show() }
        if (why !in restartable()) return
        runCatching {
            ensureChannel(ctx)
            val open = PendingIntent.getActivity(
                ctx, 3,
                Intent(ctx, ProjectionRequestActivity::class.java).putExtra(EXTRA_CAPTION, true).putExtra(EXTRA_EXCLUDE_SELF, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_listen)
                .setContentTitle(tr("实时字幕已停"))
                .setContentText(tr("{0}。点这里重新打开", why))
                .setStyle(NotificationCompat.BigTextStyle().bigText(tr("{0}。点这里重新打开", why)))
                .setContentIntent(open).setAutoCancel(true)
                .build()
            getSystemService(NotificationManager::class.java)?.notify(STOPPED_ID, n)
        }.onFailure { Log.w(TAG, "字幕停止通知发不出", it) }
    }

    /** 系统那边停掉/不给录的原因（要显示给用户）；按界面语言的译文比，不认中文开头 */
    private fun systemReasons() = setOf(
        tr("系统停止了录制（锁屏或点了状态栏的停止）"), tr("系统没有给录制权限"), tr("系统不让内录（格式不支持或被拒绝）"),
        tr("读不到手机里的声音了，字幕已停，请重新打开"),
    )

    private fun stopAll(why: String?) {
        if (why != null) Log.i(TAG, "内录结束：$why")
        // 只对正在跑或正在启动的字幕说（服务已经停过一次再收到停止就不重复提示）
        if (captionMode && why != null && (capture != null || projection != null || overlay != null || _state.value.error == why)) tellCaptionStopped(why)
        capture?.stop(); capture = null
        stopCaption()
        runCatching { projection?.stop() }; projection = null
        finishProbe()
        _state.value = _state.value.copy(active = false, captioning = false, app = null, error = why?.takeIf { it in systemReasons() } ?: _state.value.error)
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        capture?.stop(); capture = null
        stopCaption()
        runCatching { projection?.stop() }; projection = null
        _state.value = _state.value.copy(active = false, captioning = false)
        super.onDestroy()
    }

    /** 检测页看的状态 */
    data class State(
        val active: Boolean = false,
        /** 字幕模式在跑（V1） */
        val captioning: Boolean = false,
        val app: String? = null,
        val levelDb: Double = -120.0,
        val playing: Boolean = false,
        val verdict: CaptureProbe.Verdict = CaptureProbe.Verdict.UNTESTED,
        val heardMs: Int = 0,
        val playingMs: Int = 0,
        val firstHeardAtMs: Int = -1,
        val sourceRate: Int = 0,
        val error: String? = null,
    )

    /** 最近 20 秒抓到的声音：只在内存里、固定大小、不落盘（用户 12-21 担心长时间堆缓存）；整机测试核对“抓到的就是放的”，V1 字幕整轮重识别从这里取 */
    object Ring {
        private val buf = ShortArray(16000 * 20)
        private var pos = 0L
        @Synchronized fun write(pcm: ShortArray, n: Int) {
            for (i in 0 until n) buf[((pos + i) % buf.size).toInt()] = pcm[i]
            pos += n
        }
        /** 最近 ms 毫秒（不足就有多少给多少） */
        @Synchronized fun recent(ms: Int): ShortArray {
            val n = minOf((ms * 16).toLong(), pos, buf.size.toLong()).toInt()
            return ShortArray(n) { buf[((pos - n + it) % buf.size).toInt()] }
        }
        @Synchronized fun total(): Long = pos
    }

    companion object {
        private const val TAG = "CaptureService"
        private const val CHANNEL = "playback-capture"
        private const val NOTIFICATION_ID = 47
        /** 字幕被系统停掉后“点这里重新打开”的那条通知 */
        private const val STOPPED_ID = 48
        const val ACTION_STOP = "com.offlinetranslator.app.STOP_CAPTURE"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val EXTRA_EXCLUDE_SELF = "excludeSelf"
        const val EXTRA_CAPTION = "caption"

        private val _state = MutableStateFlow(State())
        val state: StateFlow<State> = _state

        private val _captionView = MutableStateFlow(CaptionEngine.View())
        /** 字幕当前显示的内容（整机测试核对用） */
        val captionView: StateFlow<CaptionEngine.View> = _captionView

        private var judge: CaptureProbe.Judge? = null
        private const val PREFS = "capture-probe"

        /** 开始检测某个软件（重置累计）；结果在 [finishProbe] 时存下 */
        fun beginProbe(ctx: Context, app: String) {
            finishProbe()
            appCtx = ctx.applicationContext
            judge = CaptureProbe.Judge()
            _state.value = _state.value.copy(app = app, verdict = CaptureProbe.Verdict.WAITING, heardMs = 0, playingMs = 0, firstHeardAtMs = -1)
        }

        private var appCtx: Context? = null

        /** 结束当前软件的检测并存结果（没在检测就什么都不做） */
        fun finishProbe() {
            val j = judge ?: return
            val app = _state.value.app ?: return
            judge = null
            val ctx = appCtx ?: return
            val r = CaptureProbe.Result(app, j.finalVerdict(), j.peakDb, System.currentTimeMillis())
            val all = results(ctx).filter { it.app != app } + r
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("results", CaptureProbe.encode(all)).apply()
            _state.value = _state.value.copy(app = null, verdict = r.verdict)
            Log.i(TAG, "检测结果：$app → ${r.verdict} 峰值 ${"%.1f".format(java.util.Locale.ROOT, j.peakDb)} dB 首次听到 ${j.firstHeardAtMs} ms")
        }

        fun results(ctx: Context): List<CaptureProbe.Result> =
            CaptureProbe.decode(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("results", null))

        fun clearResults(ctx: Context) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("results").apply()
        }

        fun stop(ctx: Context) {
            if (!_state.value.active) return
            runCatching { ctx.startService(Intent(ctx, CaptureService::class.java).setAction(ACTION_STOP)) }
        }

        private fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, tr("录制其他软件的声音"), NotificationManager.IMPORTANCE_LOW).apply {
                        description = tr("实时字幕、检测其他软件能不能被录时显示，可在这里停止")
                        setShowBadge(false)
                    },
                )
            }
        }
    }
}
