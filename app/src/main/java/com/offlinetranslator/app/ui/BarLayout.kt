package com.offlinetranslator.app.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 对话页顶栏放得下几个按钮（12-25 真机截图：加了旁听按钮后，383dp 宽、系统字体放大的手机上顶栏挤坏）。
 * 以前按“屏幕够不够 400dp”猜，没算语言名和系统字体放大占掉多少；现在按语言胶囊排完后实际剩下的宽度算。
 */
internal enum class BarItem { MODE, FLIP, LISTEN, PHOTO }

internal val BAR_BUTTON = 40.dp
internal val BAR_BUTTON_GAP = 4.dp
internal val BAR_GAP = 8.dp
/** 剩这么宽（再乘字体放大倍数）才在图标旁写字 */
internal val BAR_LABEL_WIDTH = 460.dp
internal const val BAR_MAX_FONT = 1.3f

internal fun barButtonsWidth(n: Int): Dp = BAR_BUTTON * n + BAR_BUTTON_GAP * (n - 1)

/** 除了一直在的“更多”，还放得下几个按钮 */
internal fun barSlots(width: Dp): Int =
    (((width + BAR_BUTTON_GAP).value / (BAR_BUTTON + BAR_BUTTON_GAP).value).toInt() - 1).coerceAtLeast(0)

/** 放不下时先收哪个：正开着的模式一定留着（不然找不到怎么退出）；“自己用/面对面”换得最少，最先收进菜单 */
internal fun barItems(slots: Int, listenOn: Boolean, flip: Boolean): Set<BarItem> {
    val order = when {
        listenOn -> listOf(BarItem.LISTEN, BarItem.PHOTO)
        flip -> listOf(BarItem.FLIP, BarItem.MODE, BarItem.LISTEN, BarItem.PHOTO)
        else -> listOf(BarItem.MODE, BarItem.PHOTO, BarItem.LISTEN, BarItem.FLIP)
    }
    return order.take(slots).toSet()
}

/**
 * 窄地方用的短语言名：越南语、泰语、老挝语的语言名都以“……语”开头（Tiếng / ภาษา / ພາສາ），
 * 省掉这个词意思不变，真正区分语言的那半截才不会被省略号吃掉。
 */
internal fun shortLangName(name: String): String {
    for (p in LANG_PREFIXES) if (name.startsWith(p) && name.length > p.length) return name.removePrefix(p).trim()
    return name
}
private val LANG_PREFIXES = listOf("Tiếng ", "ภาษา", "ພາສາ")

/** 面对面半屏里从下往上还放得下什么（分屏、窄屏大字体时逐级精简，绝不把说话按钮压扁） */
internal data class PaneFit(val bigMic: Boolean, val coach: Boolean, val chip: Boolean, val header: Boolean)

/**
 * [h] 半屏可用高度，[font] 系统字体倍数；[tools] 按钮两边有没有“打字/常用句”，[chip] 有没有朗读开关，
 * [coachLines] 提示气泡的字排几行（外语常是两行）。没写行高的字，界面库默认每行 24sp。
 */
internal fun paneFit(h: Dp, font: Float, tools: Boolean, chip: Boolean, coachLines: Int = 1): PaneFit {
    val line = 24f * font
    val header = 8f + line
    val label = line
    val chipH = if (chip) 20f + line else 0f
    val small = if (tools) maxOf(MIC_BOX_SMALL.value, 56f + line) else MIC_BOX_SMALL.value
    val v = h.value
    val big = v >= header + label + MIC_BOX.value + chipH + 24f
    return PaneFit(
        bigMic = big,
        coach = v >= header + label + MIC_BOX.value + chipH + 32f + line * coachLines,
        chip = v >= header + label + small + chipH,
        header = v >= header + label + small,
    )
}

/** 旁听页矮得放不下大按钮：开关排成一行横着滑，状态字和小一号按钮并排 */
internal fun listenShort(h: Dp, font: Float): Boolean = h.value / font < 480f

internal val MIC_BOX = 120.dp
internal val MIC_BOX_SMALL = 72.dp
