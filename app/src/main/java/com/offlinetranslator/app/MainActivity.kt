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
import androidx.compose.material3.darkColorScheme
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
        super.onCreate(savedInstanceState)
        // 对话期间保持亮屏，避免被系统休眠打断
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestMic.launch(Manifest.permission.RECORD_AUDIO)
        }
        val app = application as TranslatorApp
        val startScreen = if (app.controller.missingPacks().isEmpty()) Screen.CONVERSATION else Screen.MODELS
        if (startScreen == Screen.CONVERSATION) app.controller.warmUp()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface {
                    var screen by remember { mutableStateOf(startScreen) }
                    BackHandler(enabled = screen != Screen.CONVERSATION) { screen = Screen.CONVERSATION }
                    when (screen) {
                        Screen.CONVERSATION -> ConversationScreen(
                            app.controller,
                            onOpenModels = { app.controller.stopListening(); screen = Screen.MODELS },
                            onOpenSettings = { app.controller.stopListening(); screen = Screen.SETTINGS },
                        )
                        Screen.MODELS -> ModelsScreen(app.controller, onBack = {
                            app.controller.warmUp(); screen = Screen.CONVERSATION
                        })
                        Screen.SETTINGS -> SettingsScreen(app.controller, onBack = { screen = Screen.CONVERSATION })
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
