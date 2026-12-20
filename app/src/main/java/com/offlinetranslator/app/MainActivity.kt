package com.offlinetranslator.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import com.offlinetranslator.app.diag.CrashLog
import com.offlinetranslator.app.ui.AppTheme
import com.offlinetranslator.app.ui.CrashDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.offlinetranslator.app.ui.ConversationScreen
import com.offlinetranslator.app.ui.HistoryScreen
import com.offlinetranslator.app.ui.LicensesScreen
import com.offlinetranslator.app.ui.ModelsScreen
import com.offlinetranslator.app.ui.OnboardingScreen
import com.offlinetranslator.app.ui.SettingsScreen

enum class Screen { ONBOARDING, CONVERSATION, MODELS, SETTINGS, HISTORY, LICENSES }

class MainActivity : ComponentActivity() {
    private val requestNotif = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private val requestMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { maybeAskNotifications() }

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

    override fun onCreate(savedInstanceState: Bundle?) {
        // 内容铺满全屏（targetSdk 35+ 系统强制如此），各页面自己避开状态栏、导航栏
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // 对话期间保持亮屏，避免被系统休眠打断
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val app = application as TranslatorApp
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
            app.controller.missingPacks().isEmpty() -> Screen.CONVERSATION
            else -> Screen.MODELS
        }
        if (startScreen == Screen.CONVERSATION) app.controller.warmUp()
        val crashReport = CrashLog.pendingReport(this)

        setContent {
            AppTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    var screen by remember { mutableStateOf(startScreen) }
                    var report by remember { mutableStateOf(crashReport) }
                    report?.let { CrashDialog(it) { report = null } }
                    val pageInsets = Modifier.fillMaxSize().safeDrawingPadding()
                    // 引导页自己处理返回（回上一页 / 第一页时退出 App）
                    BackHandler(enabled = screen != Screen.CONVERSATION && screen != Screen.ONBOARDING) {
                        screen = if (screen == Screen.LICENSES) Screen.SETTINGS else Screen.CONVERSATION
                    }
                    when (screen) {
                        Screen.ONBOARDING -> OnboardingScreen(app.controller, onFinish = {
                            if (app.controller.missingPacks().isEmpty()) {
                                app.controller.warmUp(); screen = Screen.CONVERSATION
                            } else {
                                screen = Screen.MODELS
                            }
                        })
                        Screen.CONVERSATION -> ConversationScreen(
                            app.controller,
                            onOpenModels = { app.controller.stopListening(); screen = Screen.MODELS },
                            onOpenSettings = { app.controller.stopListening(); screen = Screen.SETTINGS },
                            onOpenHistory = { app.controller.stopListening(); screen = Screen.HISTORY },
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
                            )
                        }
                        Screen.HISTORY -> Box(pageInsets) {
                            HistoryScreen(
                                store = app.controller.historyStore,
                                onBack = { screen = Screen.CONVERSATION },
                                onReplay = { u -> app.controller.replayText(u.dstText, u.dstLang, u.side) },
                            )
                        }
                        Screen.LICENSES -> Box(pageInsets) {
                            LicensesScreen(onBack = { screen = Screen.SETTINGS })
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as TranslatorApp).controller.uiVisible = true
    }

    override fun onStop() {
        super.onStop()
        val app = application as TranslatorApp
        app.controller.uiVisible = false
        // R48：设置里“切到其他应用时继续听”打开、且对话前台服务在跑，就接着听和翻译（通知栏能停）；
        // 否则照旧：切到后台时停止收音，回来再点按钮继续
        if (!(app.settings.backgroundListen && com.offlinetranslator.app.bg.ListenService.running)) {
            app.controller.stopListening()
        }
    }
}
