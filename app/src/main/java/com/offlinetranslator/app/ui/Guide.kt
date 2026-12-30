package com.offlinetranslator.app.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.offlinetranslator.app.i18n.tr

/**
 * 第一次用的引导（清单第二轮 E2）：
 * - 第一次进对话页：3 步浮层，讲按住说话、换语言、更多功能在哪（[FirstTour]）；
 * - 各功能第一次打开时一句提示，能关掉（[FirstUseTip]）；
 * - 设置里“使用说明”列出全部功能怎么用（[GuideItems]），也能重新看一遍 3 步引导。
 * 都记在 ui_hints 里，看过/关掉就不再出现。
 */
object Guide {
    const val PREFS = "ui_hints"
    const val TOUR = "guide_tour_done"

    fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun tourDone(context: Context) = underTest || prefs(context).getBoolean(TOUR, false)

    /** 整机测试时不弹 3 步浮层（会挡住测试点按钮）；测试包里才有 InstrumentationRegistry */
    private val underTest: Boolean by lazy { runCatching { Class.forName("androidx.test.platform.app.InstrumentationRegistry") }.isSuccess }
    fun setTourDone(context: Context, done: Boolean) = prefs(context).edit().putBoolean(TOUR, done).apply()
}

private class TourStep(val icon: ImageVector, val title: String, val body: String)

/** 第一次进对话页的 3 步浮层；点空白处不关（免得误触跳过），右上角可跳过 */
@Composable
fun FirstTour(onDone: () -> Unit) {
    val steps = listOf(
        TourStep(Icons.Filled.Mic, tr("按住说话"), tr("按住底部自己语言的按钮说话，松开就翻译。对方说时按住对方语言的按钮。")),
        TourStep(Icons.Filled.SwapHoriz, tr("换语言"), tr("点顶上的语言名可以换语言，中间的箭头把双方语言对调。")),
        TourStep(Icons.Filled.MoreVert, tr("更多功能"), tr("顶部按钮切换连续对话（不用按，自动听）、面对面、旁听；拍照翻译、视频实时字幕、翻译录音/视频在“更多”里。设置 → 使用说明随时可以再看。")),
    )
    var i by remember { mutableIntStateOf(0) }
    val step = steps[i]
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(28.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(AppColors.Surface).padding(22.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(AppColors.Me.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                    Icon(step.icon, null, tint = AppColors.Me, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text(step.title, fontSize = AppType.source, fontWeight = FontWeight.SemiBold, color = AppColors.Text, modifier = Modifier.weight(1f))
                Text(tr("{0}/{1}", i + 1, steps.size), fontSize = AppType.caption, color = AppColors.TextDim)
            }
            Spacer(Modifier.height(14.dp))
            Text(step.body, fontSize = AppType.body, color = AppColors.Text)
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (i < steps.size - 1) TextButton(onClick = onDone) { Text(tr("跳过"), color = AppColors.TextDim) }
                TextButton(onClick = { if (i < steps.size - 1) i++ else onDone() }) {
                    Text(if (i < steps.size - 1) tr("下一步") else tr("知道了"), color = AppColors.Me, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** 某个功能第一次打开时的一句提示（[key] 记在 ui_hints，关掉就不再出现） */
@Composable
fun FirstUseTip(key: String, text: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var show by remember { mutableStateOf(!Guide.prefs(context).getBoolean("tip_$key", false)) }
    if (!show) return
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(AppColors.Me.copy(alpha = 0.10f)).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Lightbulb, null, tint = AppColors.Me, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = AppType.caption, color = AppColors.Text, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        IconButton(onClick = { show = false; Guide.prefs(context).edit().putBoolean("tip_$key", true).apply() }) {
            Icon(Icons.Filled.Close, tr("关闭提示"), tint = AppColors.TextDim, modifier = Modifier.size(16.dp))
        }
    }
}

/** 设置 → 使用说明：每个功能一行“是什么、怎么用” */
fun guideItems(): List<Pair<String, String>> = listOf(
    tr("按住说话") to tr("按住底部自己语言的按钮说，松开就翻译；对方说时按住对方语言的按钮。"),
    tr("连续对话") to tr("点顶部“按住说”切成“连续对话”：不用按，谁说都自动听、自动翻译，再点一下回到按住说话。"),
    tr("换语言") to tr("点顶上的语言名换语言，中间箭头把双方对调。换好后自动用最适合这对语言的模型。"),
    tr("面对面") to tr("点顶部“自己用”切成“面对面”：上半屏倒过来给对面的人看，各看各的语言。"),
    tr("旁听") to tr("只想听懂对方说什么、自己不说话时用：只听对方的语言，屏幕上出译文字幕。"),
    tr("耳机同传") to tr("在旁听里打开，戴上耳机：对方一边说，耳机里一边念译文，每句都念。"),
    tr("朗读") to tr("默认不念。设置 → 朗读里打开后，翻译出来会念给对方听，可调语速。"),
    tr("拍照翻译") to tr("“更多”→“拍照翻译”：拍菜单、文件、路牌，离线认字并翻译。"),
    tr("视频实时字幕") to tr("“更多”→“视频实时字幕”：看视频、听语音消息时，浮在上面出译文字幕。"),
    tr("屏幕翻译") to tr("“更多”→“屏幕翻译”：在别的 App 里看菜单、文件时，外文上直接盖译文，滑动跟着走，不挡点击。"),
    tr("翻译录音/视频") to tr("“更多”→“翻译录音/视频”：选一个录音或视频文件，整段翻译出来。"),
    tr("快速档和高质量档") to tr("默认快速档，又快又省电；设置 → 速度与模型里可换高质量档（更准，但更慢、更费内存）。"),
    tr("长按一条对话") to tr("可以复制原文或译文、换个译法、改原文里的人名、重播译文、全屏给对方看。"),
)
