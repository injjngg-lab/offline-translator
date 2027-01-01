package com.offlinetranslator.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Message
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.ui.AppColors
import com.offlinetranslator.app.ui.AppTheme
import com.offlinetranslator.app.ui.ConversationList
import com.offlinetranslator.app.ui.TAG_LIST
import com.offlinetranslator.app.ui.bubbleTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 用户 12-28 真机：对方还在说时往上翻看前面的话，消息经常被顶上去。
 * 往上翻了以后（最新那条还露着一截），最新那条继续变长、又来新气泡，前面正看着的那条在屏幕上的位置不能动。
 */
@RunWith(AndroidJUnit4::class)
class ScrollHoldTest {
    @get:Rule
    val rule = createComposeRule()

    private val filler = (1..8).map {
        Message(
            it.toLong(), if (it % 2 == 0) Side.ME else Side.PARTNER, Lang.ZH, Lang.EN,
            source = "第${it}句：这是一段用来占满屏幕的示例对话内容",
            translation = "Sentence $it: sample dialogue that fills the screen",
            status = MsgStatus.DONE,
        )
    }

    private fun top(id: Long) = rule.onNodeWithTag(bubbleTag(id), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top

    @Test
    fun readingPositionHoldsWhileNewestGrows() {
        val id = 100L
        val words = "Second, there are now more and more reports that are true or false, often driven by private interests. "
        var text = words.repeat(3)
        val live = Message(id, Side.PARTNER, Lang.EN, Lang.ZH, source = text, translation = "第二，现在真真假假的报道越来越多。".repeat(3),
            status = MsgStatus.TRANSLATING)
        var messages by mutableStateOf(filler + live)
        rule.setContent {
            AppTheme(dark = true) {
                Box(Modifier.size(360.dp, 520.dp).background(AppColors.Background)) {
                    ConversationList(
                        messages = messages, viewer = Side.ME, lang = Lang.ZH, forUser = true,
                        reduceMotion = true, listenKey = null, verticalPadding = 12.dp,
                        onReplay = {}, onShowCard = {}, modifier = Modifier.size(360.dp, 520.dp),
                    )
                }
            }
        }
        rule.waitForIdle()
        // 往上翻一点：最新那条还露着下半截，上一条（第 8 句）露出来
        rule.onNodeWithTag(TAG_LIST).performTouchInput { swipeDown(startY = centerY - 120f, endY = centerY + 60f, durationMillis = 400) }
        rule.waitForIdle()
        val before = top(8)
        val listTop = rule.onNodeWithTag(TAG_LIST).fetchSemanticsNode().boundsInRoot.top
        assertTrue("测试没翻到第 8 句：$before", before > listTop)
        // 最新那条一截一截变长
        repeat(6) {
            text += words
            messages = filler + live.copy(source = text, translation = live.translation + "第二，现在真真假假的报道越来越多。".repeat(it + 1))
            rule.waitForIdle()
        }
        assertEquals("最新那条变长时，正在看的第 8 句被顶走了", before, top(8), 3f)
        // 又来一条新气泡
        messages = filler + live.copy(source = text, status = MsgStatus.DONE) +
            Message(101L, Side.PARTNER, Lang.EN, Lang.ZH, source = "I advise everyone to learn some basics.", translation = "我劝大家学点基本常识。", status = MsgStatus.DONE)
        rule.waitForIdle()
        assertEquals("来了新气泡时，正在看的第 8 句被顶走了", before, top(8), 3f)
    }
}
