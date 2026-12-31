package com.offlinetranslator.app.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import kotlin.math.ceil

/**
 * 放不下就自动缩小的短文字（按钮、菜单项、小胶囊、语言名）。
 *
 * 12-31 用户：换成英文等界面后“排版都跟中文界面不一致”——外语字长，放不下时整行换行、按钮掉到下一行、被切成“Two-phon…”。
 * 规则：每种界面语言的布局结构和中文一样，只换文字；字长了先按 5% 一档缩小（最小 [minScale]），
 * 缩到底还放不下就多折一行，再放不下才用省略号。
 *
 * 写法：在排版那一步按“这次给的宽度”直接量出合适的字号再画，不存状态、不重组。
 * 以前用状态记字号/宽度，菜单（按最宽一项定宽）和自动换行的按钮行会用不同宽度量同一个字好几次，
 * 字号在大小之间来回改、页面永远不空闲（12-31 逐页截图测试因此卡住，真机上也会一直重画费电）。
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
    /**
     * 缩到 [minScale] 还放不下时折成几行（再从原字号缩起），默认多给一行：用户 12-31 要求长文字“缩小或换行，不能截断”。
     * 只有再折也放不下才用省略号。
     */
    wrapLines: Int = maxLines + 1,
) {
    val local = LocalTextStyle.current
    val base = if (fontSize.isSpecified) fontSize else local.fontSize
    val style = local.merge(
        TextStyle(
            color = color.takeOrElse { local.color.takeOrElse { LocalContentColor.current } },
            fontSize = base,
            fontWeight = fontWeight,
            textAlign = textAlign ?: TextAlign.Unspecified,
            lineHeight = lineHeight,
        ),
    )
    val measurer = rememberTextMeasurer()
    // 只在画的时候读，排版时写它只会重画，不会重组
    val holder = remember { mutableStateOf<TextLayoutResult?>(null) }
    val policy = remember(text, style, maxLines, minScale, wrapLines, measurer) { FitPolicy(text, style, maxLines, minScale, wrapLines, measurer, holder) }
    Layout(
        modifier = modifier
            .semantics { this.text = AnnotatedString(text) }
            .drawBehind { holder.value?.let { drawText(it) } },
        measurePolicy = policy,
    )
}

private class FitPolicy(
    val text: String,
    val style: TextStyle,
    val maxLines: Int,
    val minScale: Float,
    val wrapLines: Int,
    val measurer: TextMeasurer,
    val holder: androidx.compose.runtime.MutableState<TextLayoutResult?>,
) : MeasurePolicy {

    private fun styleAt(scale: Float): TextStyle =
        if (scale >= 0.999f || !style.fontSize.isSpecified) style
        else style.copy(
            fontSize = style.fontSize * scale,
            lineHeight = if (style.lineHeight.isSpecified) style.lineHeight * scale else style.lineHeight,
        )

    private fun lay(c: Constraints, scale: Float, lines: Int = maxLines) = measurer.measure(
        AnnotatedString(text), styleAt(scale), overflow = TextOverflow.Ellipsis, softWrap = true,
        maxLines = lines, constraints = c,
    )

    /** 从原字号起每次缩 5%，放得下就停；缩到底还放不下就用那一档（省略号）。 */
    private fun fit(c: Constraints): TextLayoutResult {
        val r = fitLines(c, maxLines)
        if (!r.hasVisualOverflow || wrapLines <= maxLines) return r
        val w = fitLines(c, wrapLines)
        if (!breaksWord(w)) return w
        // 折行也只能把词拆开（一个长词“Einfügen”）：不折，单行再缩小一些
        var scale = minScale
        var one = lay(c, scale)
        while (one.hasVisualOverflow && scale > minScale * 0.75f + 0.001f) {
            scale = (scale - 0.05f).coerceAtLeast(minScale * 0.75f)
            one = lay(c, scale)
        }
        return if (one.hasVisualOverflow) w else one
    }

    private fun fitLines(c: Constraints, lines: Int): TextLayoutResult {
        var scale = 1f
        var r = lay(c, scale, lines)
        while ((r.hasVisualOverflow || breaksWord(r)) && scale > minScale + 0.001f) {
            scale = (scale - 0.05f).coerceAtLeast(minScale)
            r = lay(c, scale, lines)
        }
        return r
    }

    /**
     * 折行处把一个词从中间拆开了（“Удерживайт/е”“Einfü/gen”）：当成放不下，继续缩小。
     * 只看用空格分词的文字（拉丁、西里尔、希腊、阿拉伯、天城文、孟加拉文）；中日泰老文本来就逐字折行。
     */
    private fun breaksWord(r: TextLayoutResult): Boolean {
        if (r.lineCount < 2) return false
        for (line in 0 until r.lineCount - 1) {
            val end = r.getLineEnd(line, visibleEnd = false)
            if (end <= 0 || end >= text.length) continue
            if (spaced(text[end - 1]) && spaced(text[end])) return true
        }
        return false
    }

    private fun spaced(ch: Char): Boolean {
        if (!Character.isLetter(ch)) return false
        return when (Character.UnicodeScript.of(ch.code)) {
            Character.UnicodeScript.LATIN, Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.GREEK,
            Character.UnicodeScript.ARABIC, Character.UnicodeScript.DEVANAGARI, Character.UnicodeScript.BENGALI -> true
            else -> false
        }
    }

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val r = fit(constraints)
        holder.value = r
        return layout(r.size.width, r.size.height) {}
    }

    // 菜单按最宽一项定宽时会问“最宽要多宽”：给原字号一行的宽度，和普通文字一样
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        lay(Constraints(), 1f).size.width

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        ceil(lay(Constraints(), minScale).size.width.toFloat()).toInt()

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        fit(Constraints(maxWidth = width)).size.height

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        fit(Constraints(maxWidth = width)).size.height
}

/**
 * 一组文字按原字号各自多宽（像素）。同一行几个按钮按这个比例分宽度，放不下时一起按同样比例缩小，
 * 字号一致（12-31：以前“Type to translate”缩得比旁边“Phrases”小一号，参差不齐）。
 */
@Composable
fun rememberTextWidths(texts: List<String>, fontSize: TextUnit, fontWeight: FontWeight? = null): List<Float> {
    val m = rememberTextMeasurer()
    val base = LocalTextStyle.current
    return remember(texts, fontSize, fontWeight, base, m) {
        texts.map { m.measure(AnnotatedString(it), base.copy(fontSize = fontSize, fontWeight = fontWeight), maxLines = 1).size.width.toFloat() }
    }
}

/**
 * 一排胶囊共用一个字号（用户 12-31“同一行字号不一致”）：估出每段字放进 [availPx] 宽时 FitText 会缩到多少
 * （一行放得下就一行；放不下就最多折两行，只在空格、连字符处断，中日泰老这类不用空格的字随处可断），
 * 取最小的给整排用。配合 FitText minScale≈1：用这个字号放不下就折行，不再各自缩小。返回倍数（minScale～1）。
 */
@Composable
fun rememberSharedScale(texts: List<String>, fontSize: TextUnit, fontWeight: FontWeight?, availPx: Float, minScale: Float): Float {
    val m = rememberTextMeasurer()
    val base = LocalTextStyle.current
    return remember(texts, fontSize, fontWeight, base, m, availPx, minScale) {
        if (availPx <= 0f) return@remember 1f
        val style = base.copy(fontSize = fontSize, fontWeight = fontWeight)
        fun w(t: String) = m.measure(AnnotatedString(t), style, maxLines = 1).size.width.toFloat()
        fun freeBreak(word: String) = word.any { ch ->
            Character.UnicodeScript.of(ch.code) in FREE_BREAK_SCRIPTS
        }
        texts.minOfOrNull { t ->
            val total = w(t)
            if (total <= availPx) 1f else {
                val pieces = Regex("[^\\s-]+-?").findAll(t).map { it.value }.toList()
                val longest = pieces.filter { !freeBreak(it) }.maxOfOrNull { w(it) } ?: 0f
                val wrap = minOf(1f, if (longest > 0f) availPx / longest else 1f, 2f * availPx * 0.9f / total)
                maxOf(availPx / total, wrap)
            }
        }?.coerceIn(minScale, 1f) ?: 1f
    }
}

private val FREE_BREAK_SCRIPTS = setOf(
    Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
    Character.UnicodeScript.THAI, Character.UnicodeScript.LAO, Character.UnicodeScript.KHMER, Character.UnicodeScript.MYANMAR,
)
