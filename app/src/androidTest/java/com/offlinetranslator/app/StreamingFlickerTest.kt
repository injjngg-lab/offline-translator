package com.offlinetranslator.app

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 防止“译文逐字出来时每个字闪一下”复发（用户 2026-12-13、12-14 两次真机反馈）。
 * 逐帧推进界面时钟，每帧截下正在出字的气泡：
 * - 白色文字的像素只能变多、不能少（少了就是有字消失了一帧，即闪烁）；
 * - 气泡底部每一帧都在列表可见范围内（不能先掉出屏幕一帧再滚回来）；
 * - 新气泡出现的那一帧就在可见范围内。
 */
@RunWith(AndroidJUnit4::class)
class StreamingFlickerTest {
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

    /** 深色主题下译文是接近白色的大字，统计亮像素即可（原文是灰色，不计入） */
    private fun whiteInk(b: Bitmap): Int {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        var n = 0
        for (c in px) {
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val bl = c and 0xFF
            if (r > 200 && g > 200 && bl > 200) n++
        }
        return n
    }

    private fun bitmapOf(tag: String): Bitmap =
        rule.onNodeWithTag(tag, useUnmergedTree = true).captureToImage().asAndroidBitmap()
            .copy(Bitmap.Config.ARGB_8888, false)

    private fun assertInsideList(tag: String, what: String) {
        val b = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val l = rule.onNodeWithTag(TAG_LIST).fetchSemanticsNode().boundsInRoot
        assertTrue("$what：气泡底部 ${b.bottom} 掉出了列表底部 ${l.bottom}", b.bottom <= l.bottom + 1f)
        assertTrue("$what：气泡整个在列表上方（看不到）", b.bottom > l.top)
    }

    @Test
    fun streamingTranslationNeverBlinksAndStaysOnScreen() {
        val id = 100L
        val full = "好的，我们明天早上九点在酒店门口见面，然后一起去机场，记得带上护照和行李，路上可能会堵车。"
        val streaming = Message(
            id, Side.PARTNER, Lang.EN, Lang.ZH,
            source = "OK, see you tomorrow at nine at the hotel entrance",
            translation = "", status = MsgStatus.TRANSLATING,
        )
        var messages by mutableStateOf(filler)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            AppTheme(dark = true) {
                // 和真实页面一样铺上底色：不铺就会把手机窗口的底色量进来，浅色窗口下气泡旁边的空白也被当成“白字”
                Box(Modifier.size(360.dp, 420.dp).background(AppColors.Background)) {
                    ConversationList(
                        messages = messages, viewer = Side.ME, lang = Lang.ZH, forUser = true,
                        reduceMotion = false, listenKey = null, verticalPadding = 12.dp,
                        onReplay = {}, onShowCard = {}, modifier = Modifier.size(360.dp, 420.dp),
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)

        // 新气泡出现的第一帧就要看得到
        messages = filler + streaming
        rule.mainClock.advanceTimeByFrame()
        assertInsideList(bubbleTag(id), "新气泡第一帧")
        rule.mainClock.advanceTimeBy(1_000)

        var prev = -1
        var shown = 0
        while (shown < full.length) {
            shown = minOf(full.length, shown + 3)
            messages = filler + streaming.copy(translation = full.substring(0, shown))
            repeat(4) { frame ->
                rule.mainClock.advanceTimeByFrame()
                val ink = whiteInk(bitmapOf(bubbleTag(id)))
                if (prev >= 0) {
                    assertTrue(
                        "显示到第 $shown 字的第 ${frame + 1} 帧：白色文字像素从 $prev 少到 $ink（有字消失了一帧，就是闪烁）",
                        ink >= prev - maxOf(30, prev / 200),
                    )
                }
                prev = ink
                assertInsideList(bubbleTag(id), "显示到第 $shown 字的第 ${frame + 1} 帧")
            }
        }
        assertTrue("测试本身没量到文字", prev > 500)
    }

    /** 亮部的总亮度（灰字是半透明的白字，亮度约一半；变正式时应一路变亮，不能有一帧变暗或消失） */
    private fun brightSum(b: Bitmap): Long {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        var n = 0L
        for (c in px) {
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val bl = c and 0xFF
            // 只算字（白、灰，三个颜色分量差不多）：R77 起还在说的最新一段有一圈说话人颜色的描边，说完后褪掉，
            // 描边不是字，算进来会被当成“变暗”（云端运行 51264839062：描边褪到门槛以下那一帧亮度少四成）
            if (minOf(r, g, bl) > 90 && maxOf(r, g, bl) - minOf(r, g, bl) < 48) n += r + g + bl
        }
        return n
    }

    /**
     * D-010 停顿时先显示灰字（用户 12-17：“尽量不要闪，实在没办法过渡要自然，舒适”）：
     * 灰字出现 → 用户接着说、原文变长但译文先不缩短 → 确认说完原地变正式、译文接着出。
     * 每一帧：气泡都在（不先消失再出现）、在列表可见范围内、亮度不往下掉（变正式是慢慢加深，不是闪一下）。
     */
    @Test
    fun draftBubbleTurnsFormalInPlaceWithoutBlink() {
        val id = 200L
        val tr1 = "好的，我们明天早上九点"
        val tr2 = "好的，我们明天早上九点在酒店门口见面，然后一起去机场。"
        val draft = Message(
            id, Side.PARTNER, Lang.EN, Lang.ZH,
            source = "OK, see you tomorrow at nine", translation = tr1,
            status = MsgStatus.TRANSLATING, draft = true,
        )
        var messages by mutableStateOf(filler)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            AppTheme(dark = true) {
                Box(Modifier.size(360.dp, 420.dp).background(AppColors.Background)) {
                    ConversationList(
                        messages = messages, viewer = Side.ME, lang = Lang.ZH, forUser = true,
                        reduceMotion = false, listenKey = null, verticalPadding = 12.dp,
                        onReplay = {}, onShowCard = {}, modifier = Modifier.size(360.dp, 420.dp),
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        messages = filler + draft
        rule.mainClock.advanceTimeByFrame()
        assertInsideList(bubbleTag(id), "灰字第一帧")
        rule.mainClock.advanceTimeBy(1_000)

        fun frames(what: String, n: Int, monotonic: Boolean, slack: Int = 100) {
            var prev = -1L
            repeat(n) { f ->
                rule.mainClock.advanceTimeByFrame()
                assertInsideList(bubbleTag(id), "$what 第 ${f + 1} 帧")
                val v = brightSum(bitmapOf(bubbleTag(id)))
                assertTrue("$what 第 ${f + 1} 帧：气泡几乎看不见（亮度 $v）", v > 0)
                if (monotonic && prev >= 0) {
                    assertTrue("$what 第 ${f + 1} 帧：亮度从 $prev 掉到 $v（闪了一下）", v >= prev - maxOf(200L, prev / slack))
                }
                prev = v
            }
        }

        // 用户接着说：原文变长，译文先保持（控制器只在新译文不比旧的短时才换）
        messages = filler + draft.copy(source = "OK, see you tomorrow at nine at the hotel entrance")
        frames("接着说、灰字原文变长", 12, monotonic = true)

        // 确认说完：同一个气泡变正式，译文接着出
        val dim = brightSum(bitmapOf(bubbleTag(id)))
        var shown = tr1.length
        messages = filler + draft.copy(source = "OK, see you tomorrow at nine at the hotel entrance", draft = false)
        frames("灰字变正式", 24, monotonic = true)
        while (shown < tr2.length) {
            shown = minOf(tr2.length, shown + 3)
            messages = filler + draft.copy(
                source = "OK, see you tomorrow at nine at the hotel entrance", translation = tr2.substring(0, shown), draft = false,
            )
            frames("正式译文出到第 $shown 字", 3, monotonic = true)
        }
        val bright = brightSum(bitmapOf(bubbleTag(id)))
        // R77（用户 12-23）：还在说的最新一段已经是正常颜色，不再半透明；变正式后译文出全，字更多、只会更亮
        assertTrue("变正式、译文出全后没有变亮（之前 $dim → 之后 $bright）", bright > dim * 1.15)
    }
}
