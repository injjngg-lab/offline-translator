package com.offlinetranslator.app

import com.offlinetranslator.app.i18n.tr
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.core.TextLang
import com.offlinetranslator.app.launch.LaunchAction
import com.offlinetranslator.app.ui.AppColors
import com.offlinetranslator.app.ui.AppTheme
import com.offlinetranslator.app.ui.AppType
import kotlinx.coroutines.CancellationException

/**
 * F2 在别的 App 里翻译（12-20）：
 * - 长按选中文字 → 菜单里的“离线翻译”（ACTION_PROCESS_TEXT，安卓 6 起系统自带）；
 * - 或在别的 App 里“分享”文字给本 App（ACTION_SEND text/plain）。
 * 弹出一个小窗显示译文，不用切进 App；离线翻、不上传（开了联网增强且有网时联网优先，和对话一样）。
 * 方向按文字自动判断：是“我说”的语言就翻成对方语言，是外文就翻成我的语言；可以点一下换目标语言。
 * 能改的输入框里选的字，还能一键“替换成译文”。不进对话、不改变对话的亲密语境。
 */
class TextTranslateActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raw = when (intent?.action) {
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
            Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
            else -> null
        }?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) { finish(); return }
        val text = raw.take(MAX_CHARS)
        val canReplace = intent.action == Intent.ACTION_PROCESS_TEXT &&
            !intent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        val app = application as TranslatorApp
        val controller = app.controller
        val (from0, to0) = TextLang.directionFor(text, controller.settings.myLang, controller.settings.partnerLang)

        setContent {
            AppTheme {
                var from by remember { mutableStateOf(from0) }
                var to by remember { mutableStateOf(to0) }
                var out by remember { mutableStateOf("") }
                var error by remember { mutableStateOf<String?>(null) }
                var done by remember { mutableStateOf(false) }
                LaunchedEffect(from, to) {
                    out = ""; error = null; done = false
                    if (!controller.canTranslateOffline() && !controller.settings.onlineEnabled) {
                        error = tr("还没下载离线翻译模型，请先打开 App 到“模型管理”下载")
                        return@LaunchedEffect
                    }
                    try {
                        val r = controller.translateDetached(text, from, to) { p -> out = p }
                        out = r
                        if (r.isBlank()) error = tr("没有得到译文，请再试一次")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        error = tr("翻译失败：") + (e.message?.takeIf { com.offlinetranslator.app.i18n.L10n.looksFriendly(it) } ?: tr("请再试一次"))
                    }
                    done = true
                }
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Column(
                        Modifier.fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                            .padding(12.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(AppColors.SurfaceHigh)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                            .padding(16.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LangPick(from) { from = it; if (it == to) to = if (it == Lang.ZH) Lang.EN else Lang.ZH }
                            IconButton(onClick = { val a = from; from = to; to = a }) {
                                Icon(Icons.Filled.SwapHoriz, tr("交换方向"), tint = AppColors.TextDim)
                            }
                            LangPick(to) { to = it; if (it == from) from = if (it == Lang.ZH) Lang.EN else Lang.ZH }
                            Spacer(Modifier.weight(1f))
                            Text(tr("离线翻译"), fontSize = AppType.caption, color = AppColors.TextDim)
                        }
                        Column(
                            Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                        ) {
                            SelectionContainer {
                                Text(text, fontSize = AppType.body, color = AppColors.TextDim, lineHeight = 20.sp)
                            }
                            Spacer(Modifier.size(10.dp))
                            SelectionContainer {
                                Text(
                                    error ?: out.ifEmpty { tr("正在翻译…") }.let { o -> if (done) com.offlinetranslator.app.core.PriceNote.apply(text, o, from.code, to.code) else o },
                                    fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium,
                                    color = if (error != null) AppColors.Danger else if (out.isEmpty()) AppColors.TextDim else AppColors.Text,
                                )
                            }
                            if (raw.length > MAX_CHARS) {
                                Text(tr("文字太长，只翻译了前 {0} 个字", MAX_CHARS), fontSize = AppType.caption, color = AppColors.TextDim)
                            }
                        }
                        Row(Modifier.fillMaxWidth().navigationBarsPadding(), horizontalArrangement = Arrangement.End) {
                            val ready = done && error == null && out.isNotBlank()
                            TextButton(enabled = ready, onClick = {
                                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText(tr("译文"), out))
                                finish()
                            }) {
                                Icon(Icons.Filled.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(tr("复制"))
                            }
                            TextButton(enabled = ready, onClick = { controller.replayText(out, to, Side.PARTNER) }) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(tr("朗读"))
                            }
                            // 方向正好是当前对话的两种语言：可以放进对话接着聊
                            val pairSide = when {
                                from == controller.settings.myLang && to == controller.settings.partnerLang -> Side.ME
                                from == controller.settings.partnerLang && to == controller.settings.myLang -> Side.PARTNER
                                else -> null
                            }
                            if (pairSide != null) {
                                TextButton(enabled = ready, onClick = {
                                    controller.addPhrase(pairSide, text, out, speakNow = false)
                                    startActivity(LaunchAction.intent(this@TextTranslateActivity, LaunchAction.OPEN))
                                    finish()
                                }) { Text(tr("放进对话")) }
                            }
                            if (canReplace) {
                                TextButton(enabled = ready, onClick = {
                                    setResult(RESULT_OK, Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, out))
                                    finish()
                                }) { Text(tr("替换"), fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // 小窗被盖住或切走：停掉朗读，不在背后一直念
        if (!isChangingConfigurations) (application as TranslatorApp).controller.stopSpeaking()
    }

    companion object {
        /** 一次最多翻多少字（选中整篇文章时不让用户等太久） */
        const val MAX_CHARS = 2000
    }
}

@Composable
private fun LangPick(lang: Lang, onPick: (Lang) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Text(
            lang.label, fontSize = AppType.body, fontWeight = FontWeight.SemiBold, color = AppColors.Me,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(AppColors.Me.copy(alpha = 0.12f))
                .clickable(onClickLabel = tr("换语言")) { open = true }
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Lang.entries.forEach { l ->
                DropdownMenuItem(text = { Text(l.label) }, onClick = { open = false; onPick(l) })
            }
        }
    }
}
