package com.offlinetranslator.app.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified

/**
 * 放不下就自动缩小的短文字（按钮、菜单项、小胶囊、语言名）。
 *
 * 12-31 用户：换成英文等界面后“排版都跟中文界面不一致”——外语字长，放不下时整行换行、按钮掉到下一行、被切成“Two-phon…”。
 * 规则：每种界面语言的布局结构和中文一样，只换文字；字长了先按 5% 一档缩小（最小 [minScale]），
 * 缩到底还放不下才用省略号。还没量好之前不画，避免第一帧先画大字再变小的闪动。
 * 能给的最大宽度变了（转屏、分屏）重新从原字号量起。注意按“外面给的最大宽度”判断，不能按自己量出来的宽度：
 * 字缩小后自己会变窄，按自己的宽度重来会在大小之间来回跳、页面永远不停（12-31 逐页截图测试因此卡住）。
 * 无限宽的那次（量内容宽度时）不算，否则在“无限宽/实际宽”之间来回改，同样停不下来。
 */
@Composable
fun FitText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    maxLines: Int = 1,
    minScale: Float = 0.72f,
    lineHeight: TextUnit = TextUnit.Unspecified,
) {
    val base = if (fontSize.isSpecified) fontSize else LocalTextStyle.current.fontSize
    var width by remember { mutableIntStateOf(-1) }
    var scale by remember(text, base, width, maxLines) { mutableFloatStateOf(1f) }
    var ready by remember(text, base, width, maxLines) { mutableStateOf(false) }
    Text(
        text,
        modifier.layout { m, c ->
            // 量“最小/最大内容宽度”（菜单、对话框按钮那种按最宽一项定宽的）时给的是无限宽，不能算数，否则来回改。
            if (c.hasBoundedWidth && c.maxWidth != width) width = c.maxWidth
            val p = m.measure(c)
            layout(p.width, p.height) { p.place(0, 0) }
        }.drawWithContent { if (ready) drawContent() },
        color = color,
        fontSize = base * scale,
        fontWeight = fontWeight,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        lineHeight = if (lineHeight.isSpecified) lineHeight * scale else lineHeight,
        onTextLayout = { r ->
            if (r.hasVisualOverflow && scale > minScale + 0.001f) scale = (scale - 0.05f).coerceAtLeast(minScale)
            else ready = true
        },
    )
}
