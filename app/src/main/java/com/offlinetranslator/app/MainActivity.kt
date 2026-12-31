package com.offlinetranslator.app

import com.offlinetranslator.app.i18n.tr

import android.Manifest
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import com.offlinetranslator.app.diag.CrashLog
import com.offlinetranslator.app.launch.ContinueNotice
import com.offlinetranslator.app.launch.LaunchAction
import com.offlinetranslator.app.ui.AppTheme
import com.offlinetranslator.app.ui.CaptureProbeScreen
import com.offlinetranslator.app.ui.CrashDialog
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.offlinetranslator.app.ui.ConversationScreen
import com.offlinetranslator.app.ui.FileTranslateScreen
import com.offlinetranslator.app.ui.HistoryScreen
import com.offlinetranslator.app.ui.HistoryLockGate
import com.offlinetranslator.app.ui.LicensesScreen
import com.offlinetranslator.app.ui.ModelsScreen
import com.offlinetranslator.app.ui.OnboardingScreen
import com.offlinetranslator.app.ui.PhotoScreen
import com.offlinetranslator.app.ui.SettingsScreen

enum class Screen { ONBOARDING, CONVERSATION, MODELS, SETTINGS, HISTORY, LICENSES, PHOTO, FILE, CAPTURE_PROBE }

/** 页面层级：数字大的是“往里走”的页，用来决定切页动画方向 */
private fun Screen.depth() = when (this) {
    Screen.ONBOARDING -> 0
    Screen.CONVERSATION -> 1
    Screen.LICENSES, Screen.CAPTURE_PROBE -> 3
    else -> 2
}

/**
 * 切页动画（R66 流畅度）：往里走时新页从右侧 1/10 处滑入并淡入、旧页往左轻移淡出；返回时反过来。
 * 只滑一小段 + 淡入淡出，220 ms 内完成，不拖沓；减少动画时直接切。
 */
internal fun pageTransition(from: Screen, to: Screen, reduceMotion: Boolean): ContentTransform {
    if (reduceMotion) return EnterTransition.None togetherWith ExitTransition.None
    val forward = to.depth() >= from.depth()
    val dir = if (forward) 1 else -1
    val ease = FastOutSlowInEasing
    val enter = fadeIn(tween(PAGE_MS, delayMillis = 40, easing = LinearOutSlowInEasing)) +
        slideInHorizontally(tween(PAGE_MS, easing = ease)) { w -> dir * w / 10 }
    val exit = fadeOut(tween(PAGE_MS / 2, easing = FastOutLinearInEasing)) +
        slideOutHorizontally(tween(PAGE_MS, easing = ease)) { w -> -dir * w / 14 }
    // 新页盖在旧页上面（返回时旧页在上），淡出的页不挡新页的点按
    return (enter togetherWith exit).apply { targetContentZIndex = if (forward) 1f else 0f }
}

private const val PAGE_MS = 220

class MainActivity : ComponentActivity() {
    private val requestNotif = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private val requestMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { maybeAskNotifications() }
    /** 开字幕时才发现没有麦克风权限（录别的软件的声音也要这个权限）：要到了就接着开字幕 */
    private val requestMicForCaption = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) openCaption()
        else android.widget.Toast.makeText(this, tr("实时字幕要“麦克风”权限才能录到其他软件的声音，请在系统设置里打开"), android.widget.Toast.LENGTH_LONG).show()
    }
    private var micAskedAt = 0L
    /** M6：安卓 9 以下没有系统验证框，用确认锁屏页解锁记录页 */
    private val confirmLegacy = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == RESULT_OK) com.offlinetranslator.app.core.IntimatePrivacy.unlocked.value = true
    }
    private fun legacyUnlock() {
        val km = getSystemService(KEYGUARD_SERVICE) as? android.app.KeyguardManager
        @Suppress("DEPRECATION")
        val i = km?.createConfirmDeviceCredentialIntent(tr("验证后查看对话记录"), tr("用指纹、面容或锁屏密码"))
        if (i != null) runCatching { confirmLegacy.launch(i) } else com.offlinetranslator.app.core.IntimatePrivacy.unlocked.value = true
    }
    /** 点说话时缺麦克风权限：当场申请；系统不再弹框（之前选过“不再询问”）时会立刻返回，这时直接带去系统设置里本应用那一页 */
    private val requestMicForTalk = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok && android.os.SystemClock.elapsedRealtime() - micAskedAt < 600 && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            runCatching {
                startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null)))
            }
        }
    }
    private val needMic: () -> Boolean = {
        runOnUiThread {
            micAskedAt = android.os.SystemClock.elapsedRealtime()
            runCatching { requestMicForTalk.launch(Manifest.permission.RECORD_AUDIO) }
        }
        true
    }

    /**
     * 切到其他应用时通知栏显示最新译文和“停止”（R48）：安卓 13 起要通知权限。只问一次，拒绝了也照常后台翻译
     * （前台服务照样跑，只是通知栏看不到）。
     */
    private fun maybeAskNotifications() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val prefs = getSharedPreferences("permission-asks", MODE_PRIVATE)
        if (prefs.getBoolean("notifAsked", false)) return
        prefs.edit().putBoolean("notifAsked", true).apply()
        requestNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    companion object {
        /** 启动时直接打开某一页：photo = 拍照翻译 */
        const val EXTRA_OPEN = "open"
    }

    /** F4：小组件/快捷开关/快捷方式/通知栏带进来、还没处理的动作 */
    private var pendingLaunch by mutableStateOf<LaunchAction?>(null)
    /** F6：从别的 App 分享进来的录音/视频（null = 没有） */
    private var sharedMedia by mutableStateOf<android.net.Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // 内容铺满全屏（targetSdk 35+ 系统强制如此），各页面自己避开状态栏、导航栏
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // M6：亲密模式开着时不让截屏/录屏，最近任务缩略图也空白；开关一改马上跟着变
        lifecycleScope.launch { com.offlinetranslator.app.core.IntimatePrivacy.on.collect { com.offlinetranslator.app.core.IntimatePrivacy.secure(window, it) } }
        val app = application as TranslatorApp
        app.controller.onNeedMic = needMic
        com.offlinetranslator.app.update.AppUpdater.isBusy = { app.controller.state.value.let { it.activeSide != null || it.autoListening || it.holding || it.speaking || it.busy } }
        val onboarded = app.controller.settings.onboarded
        // 首次启动由引导页说明用途后再请求麦克风；之后每次启动缺权限才补请求
        if (onboarded && savedInstanceState == null &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            requestMic.launch(Manifest.permission.RECORD_AUDIO)
        } else if (onboarded && savedInstanceState == null) {
            maybeAskNotifications()
        }
        val startScreen = when {
            !onboarded -> Screen.ONBOARDING
            // 直接打开拍照翻译（桌面快捷方式/自动化测试截图用）
            intent?.getStringExtra(EXTRA_OPEN) == "photo" -> Screen.PHOTO
            app.controller.missingPacks().isEmpty() -> Screen.CONVERSATION
            else -> Screen.MODELS
        }
        // App 一打开就把识别、翻译模型加载并预热好（D-005H，用户 12-22“尤其是 app 一打开就准备，预热好”）：
        // 直接打开拍照翻译时也热，回到对话页第一句不用等
        // R66（D-004S）：预热（加载识别/翻译模型，几个核全忙）放到第一帧画出来之后再开始，
        // 不和打开 App 的第一帧抢处理器；只晚两帧（约 30 毫秒），“一打开就预热”不变
        val warmAfterFirstFrame = startScreen == Screen.CONVERSATION || (startScreen == Screen.PHOTO && app.controller.missingPacks().isEmpty())
        if (savedInstanceState == null) {
            pendingLaunch = LaunchAction.of(intent)
            sharedMedia = mediaOf(intent)
            joinPair(intent)
        }

        setContent {
            AppTheme {
                if (warmAfterFirstFrame) LaunchedEffect(Unit) {
                    withFrameNanos { }   // 第一帧
                    withFrameNanos { }   // 第二帧开始时第一帧已经画完上屏
                    app.controller.warmUp()
                }
                // 只在正在听、正在念、有句子在处理时保持亮屏（全方位再审查 12-27：以前 App 一打开就一直常亮，
                // 停在设置、记录页也不息屏，费电）。这几样都停了，屏幕按系统设置的时间自己灭。
                LaunchedEffect(Unit) {
                    app.controller.state
                        .map { it.activeSide != null || it.autoListening || it.holding || it.speaking || it.busy }
                        .distinctUntilChanged()
                        .collect { on ->
                            if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        }
                }
                Surface(color = MaterialTheme.colorScheme.background) {
                    // rememberSaveable：去系统相机拍照、切出去时进程被回收，回来还在原来那一页（审查 B1）
                    var screen by rememberSaveable { mutableStateOf(startScreen) }
                    // 打开设置时直接进哪个子页（空 = 设置首页）
                    var settingsPage by rememberSaveable { mutableStateOf("") }
                    var report by remember { mutableStateOf<String?>(null) }
                    // 闪退记录要读文件、查系统退出记录，放到后台读，不挡打开 App（审查遗留）
                    LaunchedEffect(Unit) {
                        report = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { CrashLog.pendingReport(this@MainActivity) }
                    }
                    // 带着动作进来时在别的页（设置、记录…）：回到对话页再做；引导页、缺模型时不跳
                    // 分享进来的录音/视频：去文件翻译页（引导页、缺模型时先不跳）
                    var fileUri by remember { mutableStateOf<android.net.Uri?>(null) }
                    val media = sharedMedia
                    if (media != null && screen != Screen.ONBOARDING && screen != Screen.MODELS) {
                        app.controller.stopListening(); fileUri = media; sharedMedia = null; screen = Screen.FILE
                    }
                    val launchNow = pendingLaunch
                    if (launchNow != null && screen != Screen.CONVERSATION && screen != Screen.ONBOARDING &&
                        screen != Screen.MODELS
                    ) {
                        app.controller.stopListening(); screen = Screen.CONVERSATION
                    }
                    report?.let { CrashDialog(it) { report = null } }
                    // R63：有新版时弹“现在更新”（引导页不弹，别打断第一次使用）
                    val talking by remember {
                        app.controller.state.map { it.activeSide != null || it.autoListening || it.holding || it.speaking || it.busy }.distinctUntilChanged()
                    }.collectAsState(false)
                    if (screen != Screen.ONBOARDING) com.offlinetranslator.app.ui.UpdateDialog(app.models, busy = talking)
                    val pageInsets = Modifier.fillMaxSize().safeDrawingPadding()
                    // 引导页自己处理返回（回上一页 / 第一页时退出 App）
                    BackHandler(enabled = screen != Screen.CONVERSATION && screen != Screen.ONBOARDING) {
                        screen = if (screen == Screen.LICENSES || screen == Screen.CAPTURE_PROBE) Screen.SETTINGS else Screen.CONVERSATION
                    }
                    // 切页过渡（R66）：往里走新页从右侧轻滑淡入、返回时反过来；系统“移除动画”时直接切
                    val reduceMotion = com.offlinetranslator.app.ui.rememberReduceMotion()
                    AnimatedContent(
                        targetState = screen,
                        transitionSpec = { pageTransition(initialState, targetState, reduceMotion) },
                        label = "page",
                    ) { page ->
                    when (page) {
                        Screen.ONBOARDING -> OnboardingScreen(app.controller, onFinish = {
                            // R114：选完常用语言就在后台自动下载（Wi‑Fi 下）：当前这对马上全开，其余常用语言排队；
                            // 用移动数据时不自动下，模型页照旧让用户点（点之前会问一句）
                            app.downloads.autoStart(app.controller.pairAllPacks())
                            app.downloads.enqueue(app.controller.commonAllPacks())
                            if (app.controller.missingPacks().isEmpty()) {
                                app.controller.warmUp(); screen = Screen.CONVERSATION
                            } else {
                                screen = Screen.MODELS
                            }
                        })
                        Screen.CONVERSATION -> ConversationScreen(
                            app.controller,
                            onOpenModels = { app.controller.stopListening(); screen = Screen.MODELS },
                            onOpenSettings = { app.controller.stopListening(); settingsPage = ""; screen = Screen.SETTINGS },
                            onOpenOnline = { app.controller.stopListening(); settingsPage = "online"; screen = Screen.SETTINGS },
                            onOpenLanguages = { app.controller.stopListening(); settingsPage = "languages"; screen = Screen.SETTINGS },
                            onOpenHistory = { app.controller.stopListening(); screen = Screen.HISTORY },
                            onOpenPhoto = { app.controller.stopListening(); screen = Screen.PHOTO },
                            launch = pendingLaunch,
                            onLaunchConsumed = { pendingLaunch = null },
                            onOpenFile = { app.controller.stopListening(); fileUri = null; screen = Screen.FILE },
                            onOpenCaption = { app.controller.stopListening(); openCaption() },
                            onOpenScreen = { openScreenTranslate() },
                            onPairReady = { a, b ->
                                // 自动下载不走移动数据（等连上 Wi‑Fi 再进对话页时下；拍照页、旁听页里也能手动点下载）
                                app.downloads.autoStart(
                                    app.controller.defaultExtras() +
                                        com.offlinetranslator.app.model.ModelCatalog.photoPacksFor(listOf(a, b)),
                                )
                                // R114：别的常用语言的模型在后台排队补下（Wi‑Fi 才下，最多同时两个，不和这对抢）
                                app.downloads.enqueue(app.controller.commonAllPacks())
                            },
                        )
                        Screen.MODELS -> Box(pageInsets) {
                            ModelsScreen(app.controller, onBack = {
                                app.controller.warmUp(); screen = Screen.CONVERSATION
                            })
                        }
                        Screen.SETTINGS -> Box(pageInsets) {
                            SettingsScreen(
                                app.controller,
                                onBack = { screen = Screen.CONVERSATION },
                                onOpenLicenses = { screen = Screen.LICENSES },
                                onOpenCaptureProbe = { screen = Screen.CAPTURE_PROBE },
                                initialPage = settingsPage,
                            )
                        }
                        Screen.HISTORY -> Box(pageInsets) {
                            // M6：记录页上锁（指纹/锁屏密码）
                            HistoryLockGate(app.controller.settings.historyLock, onBack = { screen = Screen.CONVERSATION }, legacyConfirm = ::legacyUnlock) {
                                HistoryScreen(
                                    store = app.controller.historyStore,
                                    onBack = { screen = Screen.CONVERSATION },
                                    onReplay = { u -> app.controller.replayText(u.dstText, u.dstLang, u.side) },
                                    controller = app.controller,
                                )
                            }
                        }
                        Screen.PHOTO -> Box(pageInsets) {
                            PhotoScreen(app.controller, app.models, app.downloads, onBack = { screen = Screen.CONVERSATION })
                        }
                        Screen.FILE -> Box(pageInsets) {
                            FileTranslateScreen(app.controller, initialUri = fileUri, onBack = { screen = Screen.CONVERSATION })
                        }
                        Screen.CAPTURE_PROBE -> Box(pageInsets) {
                            CaptureProbeScreen(onBack = { screen = Screen.SETTINGS })
                        }
                        Screen.LICENSES -> Box(pageInsets) {
                            LicensesScreen(onBack = { screen = Screen.SETTINGS })
                        }
                    }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 刚在系统设置里允许了“安装未知应用”：回来接着装新版
        val app = application as TranslatorApp
        com.offlinetranslator.app.update.AppUpdater.onResume(this, if (app.controller.settings.onboarded) app.models else null)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        LaunchAction.of(intent)?.let { pendingLaunch = it }
        mediaOf(intent)?.let { sharedMedia = it }
        joinPair(intent)
    }

    /**
     * 双机对话（R105）：对方页面上点了“用 App 说话”。只记下来，对话页弹框问过用户才连；
     * 引导还没走完（语言、模型都没定）时不理。
     */
    private fun joinPair(intent: android.content.Intent?) {
        val (h, k) = com.offlinetranslator.app.pair.PairHub.parseJoin(intent?.data) ?: return
        val app = application as TranslatorApp
        if (!app.controller.settings.onboarded) return
        com.offlinetranslator.app.pair.PairHub.requestJoin(h, k)
    }

    /** 分享进来的是录音或视频文件就返回它 */
    private fun mediaOf(intent: android.content.Intent?): android.net.Uri? {
        if (intent?.action != android.content.Intent.ACTION_SEND) return null
        val type = intent.type.orEmpty()
        if (!type.startsWith("audio/") && !type.startsWith("video/")) return null
        @Suppress("DEPRECATION")
        return intent.getParcelableExtra(android.content.Intent.EXTRA_STREAM) as? android.net.Uri
    }

    /** R55 V1：一键开视频实时字幕（悬浮窗） */
    /** 屏幕翻译（R121）：开着就关；没开时无障碍开关已打开就直接开始，没打开就进引导页（打开后自动开始） */
    private fun openScreenTranslate() {
        val st = com.offlinetranslator.app.screen.ScreenTranslate
        if (st.state.value.active) {
            st.stop()
            android.widget.Toast.makeText(this, tr("屏幕翻译已关闭"), android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        when (st.start(this)) {
            com.offlinetranslator.app.screen.ScreenTranslate.StartResult.STARTED ->
                android.widget.Toast.makeText(this, tr("屏幕翻译已打开，去别的 App 看看吧"), android.widget.Toast.LENGTH_LONG).show()
            com.offlinetranslator.app.screen.ScreenTranslate.StartResult.NEED_SERVICE ->
                com.offlinetranslator.app.screen.ScreenGuideActivity.start(this)
        }
    }

    private fun openCaption() {
        val app = application as TranslatorApp
        val toast = { t: String -> android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_LONG).show() }
        if (app.controller.vadModelPath() == null) { toast(tr("请先到“模型管理”下载语音识别模型")); return }
        // 录别的软件的声音（AudioPlaybackCapture）系统也要麦克风权限；没有就先要，不然只会报“系统不让内录”（审查 12-24）
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestMicForCaption.launch(Manifest.permission.RECORD_AUDIO); return
        }
        when (com.offlinetranslator.app.media.CaptionLauncher.start(this)) {
            com.offlinetranslator.app.media.CaptionLauncher.Result.NEED_OVERLAY ->
                toast(tr("请打开“显示在其他应用上层”，返回后字幕会自动开始"))
            com.offlinetranslator.app.media.CaptionLauncher.Result.ALREADY_ON -> toast(tr("字幕已经开着：点字幕右上角 × 关掉"))
            com.offlinetranslator.app.media.CaptionLauncher.Result.UNSUPPORTED -> toast(tr("这台手机系统版本太低（需要安卓 10 以上），不能录其他软件的声音"))
            com.offlinetranslator.app.media.CaptionLauncher.Result.STARTED ->
                toast(tr("在系统框里点“开始”，然后去播放视频，字幕会浮在上面"))
        }
    }

    /**
     * 深色模式切换、改字体大小、分屏/小窗、折叠屏开合不再重建页面（清单 configChanges；审查 B2：
     * 重建会停收音、取消文件翻译、丢没保存的设置）。Compose 自己跟着新配置重画，这里只把状态栏图标深浅跟上
     */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // 界面语言（R57）：系统设置里给本应用换语言时不重建页面，这里跟着换
        com.offlinetranslator.app.i18n.UiLocale.onConfigurationChanged(this, (application as TranslatorApp).settings)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
    }

    override fun onStart() {
        super.onStart()
        com.offlinetranslator.app.media.CaptionLauncher.resumePending(this)
        ContinueNotice.cancel(this)
        (application as TranslatorApp).controller.uiVisible = true
        com.offlinetranslator.app.audio.HeadsetButton.onUiVisible(true)
    }

    /** 耳机按键（E8）：页面在前台时按键先到这里 */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        com.offlinetranslator.app.audio.HeadsetButton.onKeyEvent(event) || super.dispatchKeyEvent(event)

    override fun onDestroy() {
        val c = (application as TranslatorApp).controller
        if (c.onNeedMic === needMic) c.onNeedMic = null
        super.onDestroy()
    }

    override fun onStop() {
        super.onStop()
        // M6：退到后台（或锁屏）后记录页重新上锁
        com.offlinetranslator.app.core.IntimatePrivacy.unlocked.value = false
        val app = application as TranslatorApp
        val controller = app.controller
        controller.uiVisible = false
        com.offlinetranslator.app.audio.HeadsetButton.onUiVisible(false)
        // R48：设置里“切到其他应用时继续听”打开、且对话前台服务在跑，就接着听和翻译（通知栏能看译文、能停）；
        // 否则照旧：切到后台时停止收音，回来再点按钮继续
        if (app.settings.backgroundListen && com.offlinetranslator.app.bg.ListenService.running) return
        controller.stopListening()
        // F4：对话进行中切走（不是关掉 App），通知栏留一个“继续对话”，一点回来接着说（后台还在听时不显示，免得写“已暂停”误导）
        if (!isFinishing && !isChangingConfigurations && controller.settings.continueNotice &&
            controller.state.value.messages.isNotEmpty()
        ) {
            ContinueNotice.show(this, controller.settings.myLang, controller.settings.partnerLang)
        }
    }
}
