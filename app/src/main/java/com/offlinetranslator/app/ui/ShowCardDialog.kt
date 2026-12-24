package com.offlinetranslator.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.offlinetranslator.app.core.Message
import com.offlinetranslator.app.core.Side
import kotlinx.coroutines.delay

/**
 * 结果全屏卡：大字显示译文给对方看。
 * 面对面模式下，如果读者是对方（我说的话的译文），整张卡自动旋转 180° 朝向对方。
 * 按钮和提示都用读者的语言。点文字或“重播”朗读一遍。
 */
@Composable
fun ShowCardDialog(
    message: Message,
    flip: Boolean,
    onReplay: () -> Unit,
    onDismiss: () -> Unit,
) {
    val reader = if (message.side == Side.ME) Side.PARTNER else Side.ME
    val readerLang = message.toLang
    val accent = if (reader == Side.PARTNER) AppColors.Partner else AppColors.Me
    val rotateToPartner = flip && reader == Side.PARTNER
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1600); copied = false } }

    val text = message.translation
    val bigSize = when {
        text.length <= 24 -> 44.sp
        text.length <= 60 -> 36.sp
        text.length <= 140 -> 30.sp
        else -> AppType.translation
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        // 弹窗默认不盖住状态栏、导航栏，浅色时上下各露一条灰（12-25 逐页检查）：铺满整屏，状态栏图标深浅跟着页面
        val view = androidx.compose.ui.platform.LocalView.current
        val dark = LocalPalette.current.dark
        androidx.compose.runtime.SideEffect {
            (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w ->
                w.setLayout(android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.MATCH_PARENT)
                w.setDimAmount(0f)
                androidx.core.view.WindowCompat.getInsetsController(w, view).run {
                    isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark
                }
            }
        }
        Box(
            Modifier.fillMaxSize().background(AppColors.Background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .then(if (rotateToPartner) Modifier.rotate(180f) else Modifier),
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp)) {
                // 顶部：读者语言标签
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
                    Spacer(Modifier.width(8.dp))
                    Text(readerLang.nativeName, fontSize = AppType.body, color = AppColors.TextDim, fontWeight = FontWeight.Medium)
                }
                // 中间：大字译文，可滚动；点按重播
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Spacer(Modifier.height(24.dp))
                    Text(
                        text,
                        fontSize = bigSize,
                        lineHeight = bigSize * 1.3f,
                        fontWeight = FontWeight.Bold,
                        color = AppColors.Text,
                        modifier = Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClickLabel = readerLang.replayLabel, onClick = onReplay)
                            .padding(vertical = 8.dp),
                    )
                    if (message.source.isNotBlank()) {
                        Spacer(Modifier.height(16.dp))
                        Text(
                            message.source, fontSize = AppType.source, lineHeight = 22.sp,
                            color = AppColors.TextDim,
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
                Text(
                    readerLang.tapToReplayHint, fontSize = AppType.caption, color = AppColors.TextDim,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CardAction(
                        icon = if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy,
                        label = if (copied) readerLang.copiedLabel else readerLang.copyLabel,
                        filled = false, accent = accent, modifier = Modifier.weight(1f),
                    ) {
                        clipboard.setText(AnnotatedString(text)); copied = true
                    }
                    CardAction(
                        icon = Icons.AutoMirrored.Filled.VolumeUp, label = readerLang.replayLabel,
                        filled = true, accent = accent, modifier = Modifier.weight(1.3f), onClick = onReplay,
                    )
                    CardAction(
                        icon = Icons.Filled.Close, label = readerLang.closeLabel,
                        filled = false, accent = accent, modifier = Modifier.weight(1f), onClick = onDismiss,
                    )
                }
            }
            // 复制成功的轻提示
            AnimatedVisibility(
                visible = copied,
                enter = fadeIn(tween(AppMotion.ENTER_MS)), exit = fadeOut(tween(AppMotion.EXIT_MS)),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 48.dp),
            ) {
                Text(
                    readerLang.copiedLabel, color = AppColors.Background, fontSize = AppType.body,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(AppColors.Text)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun CardAction(
    icon: ImageVector,
    label: String,
    filled: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = if (filled) accent else AppColors.SurfaceHigh
    val fg = if (filled) Color.White else AppColors.Text
    // 系统字体放得很大时图标和字上下排：并排放不下，会只剩“…”
    val stacked = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.4f
    val box = modifier.heightIn(min = 56.dp).clip(RoundedCornerShape(if (stacked) 24.dp else 50.dp)).background(bg)
        .clickable(onClick = onClick)
        .semantics(mergeDescendants = true) { contentDescription = label; role = Role.Button }
        .padding(horizontal = 8.dp, vertical = 8.dp)
    val text: @Composable () -> Unit = {
        Text(label, color = fg, fontSize = AppType.body, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
    if (stacked) Column(box, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(20.dp), tint = fg)
        text()
    } else Row(box, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Icon(icon, null, Modifier.size(20.dp), tint = fg)
        Spacer(Modifier.width(8.dp))
        text()
    }
}
