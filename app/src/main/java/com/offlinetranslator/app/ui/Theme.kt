package com.offlinetranslator.app.ui

import com.offlinetranslator.app.i18n.tr
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 设计系统（见商业化产品方案“设计规范”）：
 * 主色深海蓝 #1F4FD8 = 我方；辅色珊瑚橙 #FF7A59 = 对方；浅色/深色各自单独调色，跟随系统。
 * 所有界面颜色从这里取，不要在页面里写死颜色。
 */
data class Palette(
    val dark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val text: Color,
    val textDim: Color,
    val me: Color,          // 我方主色（按钮、我方气泡）
    val partner: Color,     // 对方主色（对方气泡、聆听状态）
    val success: Color,
    val warning: Color,
    val danger: Color,
    val myPane: Color,
    val partnerPane: Color,
    val bar: Color,
)

val LightPalette = Palette(
    dark = false,
    background = Color(0xFFF7F8FA),
    surface = Color(0xFFFFFFFF),
    surfaceHigh = Color(0xFFEDEFF3),
    text = Color(0xFF1A1C1E),
    textDim = Color(0xFF5F6368),
    me = Color(0xFF1F4FD8),
    partner = Color(0xFFFF7A59),
    success = Color(0xFF1E9E5A),
    warning = Color(0xFFF2A100),
    danger = Color(0xFFD93025),
    myPane = Color(0xFFF2F5FD),
    partnerPane = Color(0xFFFFF5F1),
    bar = Color(0xFFFFFFFF),
)

val DarkPalette = Palette(
    dark = true,
    background = Color(0xFF0F1115),
    surface = Color(0xFF171A20),
    surfaceHigh = Color(0xFF232731),
    text = Color(0xFFE8EAED),
    textDim = Color(0xFF9AA0A6),
    me = Color(0xFF5B83F0),        // 深色下提亮，保证对比度
    partner = Color(0xFFFF8A6B),
    success = Color(0xFF3DBE7A),
    warning = Color(0xFFF5B83D),
    danger = Color(0xFFF2675C),
    myPane = Color(0xFF121722),
    partnerPane = Color(0xFF1C1513),
    bar = Color(0xFF0A0C10),
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

/** 页面里用的颜色快捷方式（必须在 Composable 里读取） */
object AppColors {
    val Background: Color @Composable get() = LocalPalette.current.background
    val Surface: Color @Composable get() = LocalPalette.current.surface
    val SurfaceHigh: Color @Composable get() = LocalPalette.current.surfaceHigh
    val Text: Color @Composable get() = LocalPalette.current.text
    val TextDim: Color @Composable get() = LocalPalette.current.textDim
    val Primary: Color @Composable get() = LocalPalette.current.me
    val Me: Color @Composable get() = LocalPalette.current.me
    val Partner: Color @Composable get() = LocalPalette.current.partner
    val Accent: Color @Composable get() = LocalPalette.current.partner
    val Success: Color @Composable get() = LocalPalette.current.success
    val Warning: Color @Composable get() = LocalPalette.current.warning
    val Danger: Color @Composable get() = LocalPalette.current.danger
    val MyPane: Color @Composable get() = LocalPalette.current.myPane
    val PartnerPane: Color @Composable get() = LocalPalette.current.partnerPane
    val Bar: Color @Composable get() = LocalPalette.current.bar
}

/** 字号规范：译文 28sp，原文 16sp，界面文字 14sp */
object AppType {
    val translation = 28.sp
    val source = 16.sp
    val body = 14.sp
    val caption = 12.sp
}

/** 动效规范：进入 250ms 减速，退出 200ms，所有动效不超过 300ms */
object AppMotion {
    const val ENTER_MS = 250
    const val EXIT_MS = 200
}

private fun schemeOf(p: Palette) = if (p.dark) darkColorScheme(
    primary = p.me, onPrimary = Color.White, secondary = p.partner, onSecondary = Color.White,
    background = p.background, onBackground = p.text, surface = p.surface, onSurface = p.text,
    surfaceVariant = p.surfaceHigh, onSurfaceVariant = p.textDim,
    surfaceContainer = p.surface, surfaceContainerHigh = p.surfaceHigh, surfaceContainerHighest = p.surfaceHigh,
    error = p.danger, outline = p.textDim.copy(alpha = 0.4f), outlineVariant = p.surfaceHigh,
) else lightColorScheme(
    primary = p.me, onPrimary = Color.White, secondary = p.partner, onSecondary = Color.White,
    background = p.background, onBackground = p.text, surface = p.surface, onSurface = p.text,
    surfaceVariant = p.surfaceHigh, onSurfaceVariant = p.textDim,
    surfaceContainer = p.surface, surfaceContainerHigh = p.surfaceHigh, surfaceContainerHighest = p.surfaceHigh,
    surfaceContainerLow = p.background, surfaceContainerLowest = p.surface,
    error = p.danger, outline = p.textDim.copy(alpha = 0.4f), outlineVariant = p.surfaceHigh,
)

/** 外观设置（12-31）：0 跟随系统 / 1 浅色 / 2 深色；启动时从设置读，设置页改了马上跟着变 */
val themeModeState = androidx.compose.runtime.mutableIntStateOf(0)

/** 按外观设置和系统深浅算这次用不用深色 */
@Composable
fun appDark(): Boolean {
    val sys = isSystemInDarkTheme()
    return when (themeModeState.intValue) {
        com.offlinetranslator.app.core.Settings.THEME_LIGHT -> false
        com.offlinetranslator.app.core.Settings.THEME_DARK -> true
        else -> sys
    }
}

@Composable
fun AppTheme(dark: Boolean = appDark(), content: @Composable () -> Unit) {
    val p = if (dark) DarkPalette else LightPalette
    // 界面语言是阿拉伯/波斯/乌尔都语时整页右到左排版（文字、图标、返回箭头都镜像），和系统应用一样
    val dir = if (com.offlinetranslator.app.i18n.L10n.rtl) androidx.compose.ui.unit.LayoutDirection.Rtl
              else androidx.compose.ui.unit.LayoutDirection.Ltr
    CompositionLocalProvider(LocalPalette provides p, androidx.compose.ui.platform.LocalLayoutDirection provides dir) {
        MaterialTheme(colorScheme = schemeOf(p), content = content)
    }
}

/** 设置页、模型页通用的顶部标题栏：返回箭头 + 标题 + 右侧操作 */
@Composable
fun ScreenHeader(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("返回")) }
        Spacer(Modifier.width(4.dp))
        // 标题和中文一样一行（12-31 外语界面排版检查：英文“Conversation & recording”以前折成两行）；放不下先缩小再省略
        FitText(title, Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, minScale = 0.7f)
        actions()
    }
}
