package com.offlinetranslator.app

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offlinetranslator.app.ui.AppColors
import com.offlinetranslator.app.ui.AppTheme
import com.offlinetranslator.app.ui.ConversationScreen
import com.offlinetranslator.app.ui.LocalMicLevel
import com.offlinetranslator.app.ui.MicButton
import com.offlinetranslator.app.ui.MicState
import com.offlinetranslator.app.ui.RecomposeProbe
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 使用流畅度回归（R66，用户 12-22“我希望软件用起来功能体验丝滑无比”）：
 * - 正在听时麦克风音量每 32 毫秒变一次。以前音量放在整页状态里，对话页整页每秒重组约 30 次；
 *   现在音量单独一路、只在按钮光圈的绘制阶段读——音量变 60 次，整页根部最多重组 2 次。
 * - 光圈仍要跟着音量变（大声时光圈明显比安静时大）。
 */
@RunWith(AndroidJUnit4::class)
class SmoothnessTest {
    @get:Rule
    val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()

    @Test
    fun micLevelDoesNotRecomposeWholeConversationPage() {
        val c = app.controller
        rule.setContent { AppTheme { ConversationScreen(c, onOpenModels = {}, onOpenSettings = {}) } }
        rule.waitForIdle()
        // 进页后的初始重组（读设置、提示气泡等）先稳定下来
        rule.mainClock.advanceTimeBy(1000)
        rule.waitForIdle()
        val before = RecomposeProbe.conversationRoot
        for (i in 0 until 60) {
            rule.runOnIdle { c.setLevelForTest(if (i % 2 == 0) 0.25f else 0.02f) }
            rule.mainClock.advanceTimeBy(32)
        }
        rule.waitForIdle()
        val n = RecomposeProbe.conversationRoot - before
        android.util.Log.i("OnDeviceTest", "SMOOTH 音量变 60 次，对话页整页重组 $n 次")
        rule.runOnIdle { c.setLevelForTest(0f) }
        assertTrue("音量变化让对话页整页重组了 $n 次（应 ≤ 2）：高频状态别放在整页读", n <= 2)
    }

    /** 统计按钮周围光圈的“有色”像素（背景是纯色，光圈是半透明主题色） */
    private fun glowPixels(b: Bitmap, bg: Int): Int {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        var n = 0
        for (p in px) {
            val dr = ((p shr 16) and 0xFF) - ((bg shr 16) and 0xFF)
            val dg = ((p shr 8) and 0xFF) - ((bg shr 8) and 0xFF)
            val db = (p and 0xFF) - (bg and 0xFF)
            if (dr * dr + dg * dg + db * db > 12 * 12) n++
        }
        return n
    }

    @Test
    fun micGlowStillFollowsLevel() {
        val level = MutableStateFlow(0f)
        var bg = 0
        rule.setContent {
            AppTheme {
                bg = android.graphics.Color.argb(255,
                    (AppColors.Background.red * 255).toInt(), (AppColors.Background.green * 255).toInt(),
                    (AppColors.Background.blue * 255).toInt())
                CompositionLocalProvider(LocalMicLevel provides level) {
                    Box(Modifier.testTag("mic")) {
                        MicButton(
                            state = MicState.LISTENING, hearing = true, accent = AppColors.Me,
                            reduceMotion = false, description = "mic", onClick = {},
                        )
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(500)
        val quiet = glowPixels(rule.onNodeWithTag("mic").captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false), bg)
        rule.runOnIdle { level.value = 0.3f }
        rule.mainClock.advanceTimeBy(500)
        val loud = glowPixels(rule.onNodeWithTag("mic").captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false), bg)
        android.util.Log.i("OnDeviceTest", "SMOOTH 光圈像素 安静 $quiet / 大声 $loud")
        assertTrue("光圈没有跟着音量变大（安静 $quiet，大声 $loud）", loud > quiet * 1.15)
    }
}
