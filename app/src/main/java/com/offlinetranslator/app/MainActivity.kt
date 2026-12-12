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
import com.offlinetranslator.app.ui.ModelsScreen
import com.offlinetranslator.app.ui.SettingsScreen

enum class Screen { CONVERSATION, MODELS, SETTINGS }

class MainActivity : ComponentActivity() {
    private val requestMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        // 内容铺满全屏（targetSdk 35+ 系统强制如此），各页面自己避开状态栏、导航栏
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // 对话期间保持亮屏，避免被系统休眠打断
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestMic.launch(Manifest.permission.RECORD_AUDIO)
        }
        val app = application as TranslatorApp
        val startScreen = if (app.controller.missingPacks().isEmpty()) Screen.CONVERSATION else Screen.MODELS
        if (startScreen == Screen.CONVERSATION) app.controller.warmUp()
        val crashReport = CrashLog.pendingReport(this)

        setContent {
            AppTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    var screen by remember { mutableStateOf(startScreen) }
                    var report by remember { mutableStateOf(crashReport) }
                    report?.let { CrashDialog(it) { report = null } }
                    val pageInsets = Modifier.fillMaxSize().safeDrawingPadding()
                    BackHandler(enabled = screen != Screen.CONVERSATION) { screen = Screen.CONVERSATION }
                    when (screen) {
                        Screen.CONVERSATION -> ConversationScreen(
                            app.controller,
                            onOpenModels = { app.controller.stopListening(); screen = Screen.MODELS },
                            onOpenSettings = { app.controller.stopListening(); screen = Screen.SETTINGS },
                        )
                        Screen.MODELS -> Box(pageInsets) {
                            ModelsScreen(app.controller, onBack = {
                                app.controller.warmUp(); screen = Screen.CONVERSATION
                            })
                        }
                        Screen.SETTINGS -> Box(pageInsets) {
                            SettingsScreen(app.controller, onBack = { screen = Screen.CONVERSATION })
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // 切到后台时停止收音，回来再点按钮继续
        (application as TranslatorApp).controller.stopListening()
    }
}
