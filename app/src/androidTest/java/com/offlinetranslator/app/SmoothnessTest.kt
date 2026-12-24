package com.offlinetranslator.app

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Message
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.Side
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

    /**
     * 第二轮：译文逐字出来时（控制器每 50 ms 更新一次气泡），整页不跟着重组，只有气泡列表重组；
     * 逐字出完，气泡里能看到完整译文。
     */
    @Test
    fun streamingTranslationDoesNotRecomposeWholePage() {
        val c = app.controller
        val id = 9_000_001L
        val full = "好的，我们明天早上九点在酒店门口见面，然后一起去机场。"
        val base = Message(id, Side.PARTNER, Lang.EN, Lang.ZH, source = "OK, see you tomorrow at nine", status = MsgStatus.TRANSLATING)
        rule.setContent { AppTheme { ConversationScreen(c, onOpenModels = {}, onOpenSettings = {}) } }
        rule.runOnIdle { c.updateStateForTest { it.copy(messages = it.messages + base) } }
        rule.mainClock.advanceTimeBy(1000)
        rule.waitForIdle()
        val before = RecomposeProbe.conversationRoot
        for (n in 1..full.length) {
            rule.runOnIdle {
                c.updateStateForTest { st -> st.copy(messages = st.messages.map { if (it.id == id) it.copy(translation = full.take(n)) else it }) }
            }
            rule.mainClock.advanceTimeBy(50)
        }
        rule.waitForIdle()
        val n = RecomposeProbe.conversationRoot - before
        android.util.Log.i("OnDeviceTest", "SMOOTH 译文逐字 ${full.length} 次，对话页整页重组 $n 次")
        rule.onNodeWithText(full, substring = true, useUnmergedTree = true).assertExists()
        rule.runOnIdle { c.updateStateForTest { st -> st.copy(messages = st.messages.filter { it.id != id }) } }
        assertTrue("译文逐字更新让对话页整页重组了 $n 次（应 ≤ 2）：气泡只该在列表里读", n <= 2)
    }

    /** 旁听页要显示字幕（真机 0.1.0-b62bc61：整场只有空白提示页，气泡一条没显示）：说话中的灰字、正式的气泡都要看得到，逐字更新整页不重组 */
    @Test
    fun listenPageShowsCaptions() {
        val c = app.controller
        val id = 9_000_002L
        val full = "博物馆上午十点开门，周日免费。"
        val m = Message(id, Side.PARTNER, Lang.EN, Lang.ZH, source = "The museum opens at ten", status = MsgStatus.TRANSLATING)
        c.setListenMode(true)
        try {
            rule.setContent { AppTheme { ConversationScreen(c, onOpenModels = {}, onOpenSettings = {}) } }
            rule.mainClock.advanceTimeBy(1000)
            rule.waitForIdle()
            // 还没切出第一段：草稿在 preview 里
            rule.runOnIdle { c.updateStateForTest { it.copy(preview = m.copy(translation = "博物馆十点开门，", draft = true)) } }
            rule.mainClock.advanceTimeBy(1000)
            rule.waitForIdle()
            rule.onNodeWithText("博物馆十点开门", substring = true, useUnmergedTree = true).assertExists()
            val before = RecomposeProbe.conversationRoot
            for (n in 1..full.length) {
                rule.runOnIdle {
                    c.updateStateForTest { st -> st.copy(preview = null, messages = st.messages.filter { it.id != id } + m.copy(translation = full.take(n))) }
                }
                rule.mainClock.advanceTimeBy(50)
            }
            rule.mainClock.advanceTimeBy(1000)
            rule.waitForIdle()
            val n = RecomposeProbe.conversationRoot - before
            rule.onNodeWithText(full, substring = true, useUnmergedTree = true).assertExists()
            assertTrue("旁听字幕逐字更新让整页重组了 $n 次（应 ≤ 2）", n <= 2)
        } finally {
            rule.runOnIdle { c.updateStateForTest { st -> st.copy(preview = null, messages = st.messages.filter { it.id != id }) } }
            c.setListenMode(false)
            // 设置是异步写盘，测试一结束进程就被杀：同步写回，免得下一个测试开在旁听页
            app.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).edit().putBoolean("listenMode", false).commit()
        }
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
        // 底色固定纯黑：测试宿主页面没有主题底色（截图背景随 Compose 版本不同），用自己的底色才数得准
        val bg = android.graphics.Color.BLACK
        rule.setContent {
            AppTheme {
                CompositionLocalProvider(LocalMicLevel provides level) {
                    Box(Modifier.testTag("mic").background(Color.Black)) {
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
