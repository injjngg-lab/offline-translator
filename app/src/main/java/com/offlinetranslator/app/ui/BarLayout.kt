package com.offlinetranslator.app.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 对话页顶栏放得下几个按钮（12-25 真机截图：加了旁听按钮后，383dp 宽、系统字体放大的手机上顶栏挤坏）。
 * 以前按“屏幕够不够 400dp”猜，没算语言名和系统字体放大占掉多少；现在按语言胶囊排完后实际剩下的宽度算。
 */
internal enum class BarItem { MODE, FLIP, LISTEN, PHOTO, SPEAK, INTIMATE, NOISY, CAPTION, FILE, HISTORY, SUMMARY, PAIR, SETTINGS }

/**
 * 顶栏默认放的按钮和顺序（用户 12-27“使用界面最上面一栏用户可以在设置里自定义经常使用的功能，且设置顺序”）：
 * 不设就和以前一样——说话方式、拍照翻译、旁听、自己用/面对面；其余可以在设置→显示→顶栏按钮里加上、排顺序。
 */
// R125：嘈杂环境开关默认放在对话页底下“打字翻译、常用句、朗读”那一排（用户 12-30），顶栏不默认放；想放顶栏可在设置里加
internal val DEFAULT_BAR = listOf(BarItem.MODE, BarItem.PHOTO, BarItem.LISTEN, BarItem.FLIP)

/** 存成 "MODE,PHOTO,..."；认不出的名字跳过，重复的只留第一个；没存过（null）用默认，存的是空串表示一个都不放 */
internal fun parseBar(s: String?): List<BarItem> {
    if (s == null) return DEFAULT_BAR
    return s.split(',').mapNotNull { n -> BarItem.entries.firstOrNull { it.name == n.trim() } }.distinct()
}

/**
 * 顶上点语言弹出的列表（用户 12-28“这个语言选项列出几种常用的，详细的点击管理语言查看”）：
 * 先是用户勾的常用语言（和正在用的），再补上最常用的几种（中英越泰老挝日韩，按项目重点排）里还没勾的；其余的去“管理语言”看全部。
 * 返回 (语言, 是不是常用语言)，补上的那几种可能还没下模型，界面上标一下。
 */
internal val POPULAR_LANGS = listOf(com.offlinetranslator.app.core.Lang.ZH, com.offlinetranslator.app.core.Lang.EN,
    com.offlinetranslator.app.core.Lang.VI, com.offlinetranslator.app.core.Lang.TH, com.offlinetranslator.app.core.Lang.LO,
    com.offlinetranslator.app.core.Lang.JA, com.offlinetranslator.app.core.Lang.KO)

internal fun dropdownLangs(common: Set<com.offlinetranslator.app.core.Lang>, current: com.offlinetranslator.app.core.Lang):
    List<Pair<com.offlinetranslator.app.core.Lang, Boolean>> {
    val mine = com.offlinetranslator.app.core.Lang.entries.filter { it in common || it == current }
    return mine.map { it to true } + POPULAR_LANGS.filter { it !in mine }.map { it to false }
}

internal fun barToString(items: List<BarItem>): String = items.distinct().joinToString(",") { it.name }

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

/**
 * 顶栏实际放哪些、按什么顺序（返回的集合按显示顺序排）：用户挑的按钮照用户排的顺序，放不下的从后面开始收进“更多”。
 * 各种模式下（自己用、面对面、旁听、耳机同传）按钮的个数和顺序都一样（用户 12-31：进同传后图标顺序变了还少一个）；
 * 只有正开着的模式用户没挑、或排在放不下的位置时，才让它顶替最后一个能放的位置（不然找不到怎么退出），前面的按钮位置不动。
 */
internal fun barItems(slots: Int, listenOn: Boolean, flip: Boolean, chosen: List<BarItem> = DEFAULT_BAR): Set<BarItem> {
    val order = chosen.distinct()
    val shown = order.take(slots).toMutableList()
    val active = if (listenOn) BarItem.LISTEN else if (flip) BarItem.FLIP else null
    if (active != null && active !in shown && slots > 0) {
        if (shown.size >= slots) shown.removeAt(shown.size - 1)
        shown.add(active)
    }
    return shown.toCollection(LinkedHashSet())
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
