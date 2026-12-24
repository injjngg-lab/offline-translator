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
