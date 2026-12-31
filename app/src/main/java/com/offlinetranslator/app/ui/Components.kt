package com.offlinetranslator.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * 设置页、模型页共用的小组件：分组卡片、设置行、开关行、滑块行、状态徽标。
 * 间距以 8dp 为单位，卡片 16dp 圆角；颜色全部来自 AppColors。
 */

val CardShape = RoundedCornerShape(16.dp)
private val ROW_H_PADDING = 16.dp
private const val ICON_BOX = 32
/** 带图标的行，分隔线与正文左对齐的缩进 */
val RowTextInset: Dp = ROW_H_PADDING + ICON_BOX.dp + 16.dp

/** 卡片容器：深色下靠表面色区分层次，浅色下加一道极细描边 */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    color: Color = AppColors.Surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = LocalPalette.current.dark
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CardShape,
        color = color,
        contentColor = AppColors.Text,
        border = if (dark) null else BorderStroke(1.dp, AppColors.SurfaceHigh),
    ) {
        Column(content = content)
    }
}

/** 分组：小标题 + 卡片 + 说明脚注 */
@Composable
fun SettingsGroup(
    title: String?,
    modifier: Modifier = Modifier,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) {
            Text(
                title,
                fontSize = AppType.caption,
                fontWeight = FontWeight.SemiBold,
                color = AppColors.TextDim,
                letterSpacing = 0.4.sp,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )
        }
        AppCard(content = content)
        if (footer != null) {
            Text(
                footer,
                fontSize = AppType.caption,
                lineHeight = 17.sp,
                color = AppColors.TextDim,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            )
        }
    }
}

/** 卡片内行与行之间的细分隔线 */
@Composable
fun RowDivider(inset: Dp = RowTextInset) {
    HorizontalDivider(Modifier.padding(start = inset), thickness = 1.dp, color = AppColors.SurfaceHigh)
}

/** 行首的线性图标，放在淡色圆角底块上 */
@Composable
fun IconTile(icon: ImageVector, tint: Color = AppColors.Primary) {
    Box(
        Modifier.size(ICON_BOX.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    }
}

private const val TRAILING_MAX = 0.34f

/** 屏宽除以字体倍数小于这个（dp）时，设置行右边的当前值放到标题下面 */
private const val NARROW_ROW = 260f

/** 通用设置行：左侧图标 + 标题/说明，右侧任意控件 */
@Composable
fun SettingRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = AppColors.Primary,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    // 窄屏加大字体：右边再放当前值，标题就只剩两三个字一行，改放到标题下面
    val conf = androidx.compose.ui.platform.LocalConfiguration.current
    val below = conf.screenWidthDp / conf.fontScale < NARROW_ROW
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .heightIn(min = 56.dp)
            .padding(horizontal = ROW_H_PADDING, vertical = 12.dp)
            .alpha(if (enabled) 1f else 0.45f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            IconTile(icon, iconTint)
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(title, fontSize = AppType.source, color = AppColors.Text)
            if (subtitle != null) {
                Spacer(Modifier.size(2.dp))
                Text(subtitle, fontSize = AppType.caption, lineHeight = 17.sp, color = AppColors.TextDim)
            }
            if (trailing != null && below) {
                Spacer(Modifier.size(6.dp))
                trailing()
            }
        }
        if (trailing != null && !below) {
            Spacer(Modifier.width(16.dp))
            // 右边的当前值最多占屏宽三成多，长了自己换行：以前不限宽，外语界面、大字体时把标题挤成一个字一行（12-25 逐页检查）
            val max = (conf.screenWidthDp * TRAILING_MAX).dp
            Box(Modifier.widthIn(max = max), contentAlignment = Alignment.CenterEnd) {
                androidx.compose.material3.ProvideTextStyle(
                    androidx.compose.material3.LocalTextStyle.current.copy(textAlign = androidx.compose.ui.text.style.TextAlign.End),
                ) { trailing() }
            }
        }
    }
}

/** 开关行：整行可点，读屏识别为开关 */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = AppColors.Primary,
    /** 用不上时（被别的开关管着，12-31）变灰、点不动，说明写在 [subtitle] 里 */
    enabled: Boolean = true,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .alpha(if (enabled) 1f else 0.45f)
            .heightIn(min = 56.dp)
            .padding(horizontal = ROW_H_PADDING, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            IconTile(icon, iconTint)
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = AppType.source, color = AppColors.Text)
            if (subtitle != null) {
                Spacer(Modifier.size(2.dp))
                Text(subtitle, fontSize = AppType.caption, lineHeight = 17.sp, color = AppColors.TextDim)
            }
        }
        Spacer(Modifier.width(16.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AppColors.Primary,
                checkedBorderColor = AppColors.Primary,
                uncheckedThumbColor = AppColors.TextDim,
                uncheckedTrackColor = AppColors.SurfaceHigh,
                uncheckedBorderColor = AppColors.TextDim.copy(alpha = 0.5f),
            ),
        )
    }
}

/** 滑块行：标题右侧显示当前值，滑块与正文左对齐 */
@Composable
fun SliderRow(
    title: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    steps: Int = 0,
    enabled: Boolean = true,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = ROW_H_PADDING, end = ROW_H_PADDING, top = 12.dp, bottom = 4.dp)
            .alpha(if (enabled) 1f else 0.45f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                IconTile(icon)
                Spacer(Modifier.width(16.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = AppType.source, color = AppColors.Text)
                if (subtitle != null) {
                    Spacer(Modifier.size(2.dp))
                    Text(subtitle, fontSize = AppType.caption, lineHeight = 17.sp, color = AppColors.TextDim)
                }
            }
            Spacer(Modifier.width(16.dp))
            ValuePill(valueText)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            enabled = enabled,
            modifier = Modifier.padding(start = if (icon != null) ICON_BOX.dp + 16.dp else 0.dp),
            colors = SliderDefaults.colors(
                thumbColor = AppColors.Primary,
                activeTrackColor = AppColors.Primary,
                inactiveTrackColor = AppColors.SurfaceHigh,
                activeTickColor = Color.White.copy(alpha = 0.6f),
                inactiveTickColor = AppColors.TextDim.copy(alpha = 0.4f),
            ),
        )
    }
}

/** 当前值胶囊（滑块旁） */
@Composable
fun ValuePill(text: String, color: Color = AppColors.Primary) {
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.12f), contentColor = color) {
        Text(
            text,
            fontSize = AppType.body,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

/** 状态徽标：已就绪 / 需要 / 可选 等 */
@Composable
fun StatusBadge(text: String, color: Color, icon: ImageVector? = null) {
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.14f), contentColor = color) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(text, fontSize = AppType.caption, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** 输入框统一配色 */
@Composable
fun appFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AppColors.Primary,
    unfocusedBorderColor = AppColors.TextDim.copy(alpha = 0.3f),
    focusedLabelColor = AppColors.Primary,
    unfocusedLabelColor = AppColors.TextDim,
    cursorColor = AppColors.Primary,
    focusedTextColor = AppColors.Text,
    unfocusedTextColor = AppColors.Text,
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
)

val FieldShape = RoundedCornerShape(12.dp)

/** 把 MB 数格式化成易读的大小 */
fun formatMb(mb: Long): String =
    if (mb >= 1024) "%.1f GB".format(mb / 1024f) else "$mb MB"
