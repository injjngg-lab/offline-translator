package com.offlinetranslator.app

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Message
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.i18n.UiLocale
import com.offlinetranslator.app.i18n.tr
import com.offlinetranslator.app.ui.TAG_JUMP
import com.offlinetranslator.app.ui.TAG_LIST
import com.offlinetranslator.app.ui.bubbleTag
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 界面显示全面检查（用户 12-25“全面检查界面显示问题”）：在不同屏幕宽度、系统字体、深浅色、分屏高度、全部 22 种界面语言下，
 * 把每个页面都打开、截图，并自动量四类毛病：
 *  挤扁（能点的东西小于 32dp）、重叠（两个能点的东西叠在一起、两段字叠在一起）、竖排（窄到一行只剩一两个字）、截断（字被切掉，省略号另列），
 *  以及外语界面的排版结构和中文不一样（按钮被挤到下一行）。
 * 报告写到 files/ci/layout/report.txt，截图同目录；有“严重”问题就不过。不需要模型。
 */
@RunWith(AndroidJUnit4::class)
class LayoutSweepDeviceTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val dir by lazy { File(app.filesDir, "ci/layout").apply { deleteRecursively(); mkdirs() } }
    private val report = StringBuilder()
    private var severe = 0
    private var scenario: ActivityScenario<MainActivity>? = null

    private class Config(
        val name: String, val w: Int, val h: Int, val dpi: Int, val font: Float, val dark: Boolean,
        val lang: Lang = Lang.ZH, val partner: Lang = Lang.EN,
    )

    // 1080 宽、450 dpi = 384dp，字体 1.2：用户 12-25 截图那台手机的样子
    private val allConfigs = listOf(
        Config("01-user-phone", 1080, 2400, 450, 1.2f, true),
        Config("02-light-normal", 1080, 2400, 450, 1.0f, false, partner = Lang.VI),
        Config("03-narrow-big", 1080, 2160, 540, 1.5f, true, partner = Lang.LO),
        Config("04-huge-font", 1080, 2400, 450, 2.0f, false),
        Config("05-split-half", 1080, 1240, 450, 1.2f, true),
        Config("06-en", 1080, 2400, 450, 1.2f, true, Lang.EN),
        Config("07-vi", 1080, 2400, 450, 1.2f, false, Lang.VI),
        Config("08-th", 1080, 2400, 450, 1.2f, true, Lang.TH),
        Config("09-lo", 1080, 2400, 450, 1.2f, false, Lang.LO),
        Config("10-ja", 1080, 2400, 450, 1.2f, true, Lang.JA),
        Config("11-ko", 1080, 2400, 450, 1.2f, false, Lang.KO),
        // 12-31 用户：“这个界面语言不全”→ 支持的语言都能当界面语言，每种都逐页截图、和中文比排版
        Config("12-ru", 1080, 2400, 450, 1.2f, true, Lang.RU),
        Config("13-hi", 1080, 2400, 450, 1.2f, false, Lang.HI),
        Config("14-ms", 1080, 2400, 450, 1.2f, true, Lang.MS),
        Config("15-id", 1080, 2400, 450, 1.2f, false, Lang.ID),
        Config("16-ar", 1080, 2400, 450, 1.2f, true, Lang.AR, partner = Lang.AR),
        Config("17-tl", 1080, 2400, 450, 1.2f, false, Lang.TL),
        Config("18-es", 1080, 2400, 450, 1.2f, true, Lang.ES),
        Config("19-pt", 1080, 2400, 450, 1.2f, false, Lang.PT),
        Config("20-fr", 1080, 2400, 450, 1.2f, true, Lang.FR),
        Config("21-de", 1080, 2400, 450, 1.2f, false, Lang.DE),
        Config("22-tr", 1080, 2400, 450, 1.2f, true, Lang.TR),
        Config("23-it", 1080, 2400, 450, 1.2f, false, Lang.IT),
        Config("24-fa", 1080, 2400, 450, 1.2f, true, Lang.FA),
        Config("25-bn", 1080, 2400, 450, 1.2f, false, Lang.BN),
        Config("26-ur", 1080, 2400, 450, 1.2f, true, Lang.UR),
    )

    /**
     * 分几台模拟器并行跑（26 种情况一台要一个多小时）：-e configs 01,06,07 只跑这几个编号。
     * 中文基准 01 总是先跑：后面每种界面语言都要和它比排版结构。
     */
    private val configs: List<Config> by lazy {
        val want = InstrumentationRegistry.getArguments().getString("configs")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
        if (want.isNullOrEmpty()) allConfigs
        else allConfigs.filter { c -> c.name.substringBefore('-') in want || c.name.startsWith("01-") }
    }

    /** 中文基准（01）每页的排版结构：固定区域（不在滚动列表里）能点的东西，每一行几个 */
    private val zhLayout = HashMap<String, List<Int>>()

    private fun shell(cmd: String): String {
        val pfd = inst.uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
    }

    private fun apply(c: Config) {
        shell("wm size ${c.w}x${c.h}")
        shell("wm density ${c.dpi}")
        shell("settings put system font_scale ${c.font}")
        shell("cmd uimode night ${if (c.dark) "yes" else "no"}")
        inst.runOnMainSync { UiLocale.change(app, app.settings, c.lang) }
        app.settings.partnerLang = c.partner
        Thread.sleep(1500)
    }

    @After
    fun restore() {
        scenario?.close()
        shell("wm size reset"); shell("wm density reset")
        shell("settings put system font_scale 1.0"); shell("cmd uimode night no")
        inst.runOnMainSync { UiLocale.change(app, app.settings, Lang.ZH) }
        app.settings.partnerLang = Lang.EN
        app.settings.onboarded = true
        app.settings.flipPartner = false
        app.settings.autoDetect = false
        app.settings.listenMode = false
        app.controller.showDemoMessages(emptyList())
    }

    private val demo = listOf(
        Message(1, Side.ME, Lang.ZH, Lang.EN, "请问最近的地铁站在哪里？", "Excuse me, where is the nearest subway station?", MsgStatus.DONE),
        Message(2, Side.PARTNER, Lang.EN, Lang.ZH, "Go straight and turn left at the second corner.", "直走，在第二个路口左转。", MsgStatus.DONE),
        Message(3, Side.PARTNER, Lang.EN, Lang.ZH, "Yes, but no flash please.", "可以，但请不要开闪光灯。", MsgStatus.UNCLEAR),
        Message(
            4, Side.PARTNER, Lang.EN, Lang.ZH,
            "Well, the old town is really worth a visit. You can walk along the river, look at the small shops, and then have lunch in one of the family restaurants near the market. ".repeat(4),
            "老城区真的很值得去。你可以沿着河边走走，逛逛小店，然后在市场附近的家庭餐馆吃午饭。".repeat(4), MsgStatus.DONE,
        ),
    )

    // ---------- 打开、点、截图 ----------

    private fun open(flip: Boolean = false, auto: Boolean = false, listen: Boolean = false, chat: Boolean = false, page: String? = null) {
        scenario?.close()
        app.settings.flipPartner = flip
        app.settings.autoDetect = auto
        app.settings.listenMode = listen
        app.controller.showDemoMessages(if (chat) demo else emptyList())
        val i = android.content.Intent(app, MainActivity::class.java)
        if (page != null) i.putExtra(MainActivity.EXTRA_OPEN, page)
        scenario = ActivityScenario.launch(i)
        rule.waitForIdle()
        // 没有模型时先落在“模型管理”页，返回就是对话页
        if (page == null && app.settings.onboarded && app.controller.missingPacks().isNotEmpty()) {
            back()
            // 偶尔返回时页面还没接上，停在“模型管理”没动：再返回一次，别把别的页当成对话页截图
            repeat(3) {
                if (rule.onAllNodes(hasText(tr("模型管理"))).fetchSemanticsNodes().isNotEmpty()) { Thread.sleep(500); back() }
            }
        }
    }

    private fun back() {
        scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
    }

    private fun tap(text: String, scroll: Boolean = false) {
        val n = rule.onAllNodes(hasText(text)).onFirst()
        if (scroll) runCatching { n.performScrollTo() }
        n.performClick()
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
    }

    private fun tapDesc(desc: String) {
        rule.onAllNodes(hasContentDescription(desc)).onFirst().performClick()
        rule.mainClock.advanceTimeBy(600); rule.waitForIdle()
    }

    private fun menu(item: String) { tapDesc(tr("更多")); tap(item, scroll = true) }

    private fun shot(c: Config, page: String) {
        rule.waitForIdle()
        Thread.sleep(350)
        val bmp: Bitmap? = inst.uiAutomation.takeScreenshot()
        val half = bmp?.let { Bitmap.createScaledBitmap(it, it.width / 2, it.height / 2, true) }
        half?.let { b -> File(dir, "${c.name}_$page.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 82, it) } }
    }

    // ---------- 自动量 ----------

    private fun note(c: Config, page: String, kind: String, what: String, bad: Boolean) {
        if (bad) severe++
        report.append(if (bad) "严重" else "提示").append(" | ").append(c.name).append(" | ").append(page)
            .append(" | ").append(kind).append(" | ").append(what.replace('\n', ' ')).append('\n')
    }

    private fun name(n: SemanticsNode): String {
        fun of(x: SemanticsNode): String = x.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
            ?: x.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text } ?: ""
        val own = of(n)
        return (own.ifBlank { n.children.joinToString(" ") { of(it) } }).take(40)
    }

    private fun all(n: SemanticsNode, out: MutableList<SemanticsNode>) { out += n; n.children.forEach { all(it, out) } }
    private fun isAncestor(a: SemanticsNode, b: SemanticsNode): Boolean {
        var p = b.parent
        while (p != null) { if (p.id == a.id) return true; p = p.parent }
        return false
    }
    private fun full(n: SemanticsNode) = Rect(n.positionInRoot.x, n.positionInRoot.y, n.positionInRoot.x + n.size.width, n.positionInRoot.y + n.size.height)

    /** 面对面倒过来的上半屏：节点左上角在屏幕上变成右下角 */
    private fun rotated(n: SemanticsNode): Boolean {
        val v = n.boundsInRoot
        return n.positionInRoot.x > v.left + 2 && n.positionInRoot.y > v.top + 2
    }
    private fun inSideScroll(n: SemanticsNode): Boolean {
        var p = n.parent
        while (p != null) { if (p.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null) return true; p = p.parent }
        return false
    }

    /**
     * 读界面树（config、children）一律放到主线程：Compose 读这些时会登记“谁读了哪些状态”，
     * 测试线程读的同时主线程正好在排版，就报 Detected multithreaded access to SnapshotStateObserver（PR 202 云端碰到过）。
     * 里面抛的错带回测试线程再抛，不能在主线程上直接崩掉 App。
     */
    private fun <T> onMain(f: () -> T): T {
        var r: Result<T>? = null
        inst.runOnMainSync { r = runCatching(f) }
        return r!!.getOrThrow()
    }

    private fun treeRoots() = rule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()

    private fun check(c: Config, page: String) {
        val roots = treeRoots()
        onMain { checkNodes(c, page, roots) }
    }

    private fun checkNodes(c: Config, page: String, roots: List<SemanticsNode>) {
        val dp = c.dpi / 160f
        val seen = HashSet<String>()
        fun once(kind: String, what: String, bad: Boolean) { if (seen.add(kind + what)) note(c, page, kind, what, bad) }
        val allClick = mutableListOf<List<SemanticsNode>>()
        roots.forEach { root ->
            val nodes = mutableListOf<SemanticsNode>().also { all(root, it) }
                // 列表滚走后留着备用的旧节点、引导页没显示的那几页也在树里，没真正摆上屏幕的不算
                .filter { it.layoutInfo.isPlaced && it.boundsInRoot.width > 0 && it.boundsInRoot.height > 0 }
            val click = nodes.filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
            for (n in click) {
                val w = n.size.width / dp; val h = n.size.height / dp
                if (w < 31.5f || h < 27.5f) once("挤扁", "${name(n)} ${w.toInt()}x${h.toInt()}dp", true)
            }
            for (i in click.indices) for (j in i + 1 until click.size) {
                val a = click[i]; val b = click[j]
                if (isAncestor(a, b) || isAncestor(b, a)) continue
                val o = a.boundsInRoot.intersect(b.boundsInRoot)
                if (o.width > 3 * dp && o.height > 3 * dp) once("重叠", "“${name(a)}”和“${name(b)}” ${(o.width / dp).toInt()}x${(o.height / dp).toInt()}dp", true)
            }
            val texts = nodes.mapNotNull { n ->
                val f = n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action ?: return@mapNotNull null
                val r = mutableListOf<TextLayoutResult>()
                f(r)
                r.firstOrNull()?.let { n to it }
            }
            for ((n, r) in texts) {
                val t = r.layoutInput.text.text
                if (t.isBlank()) continue
                // 倒过来给对方看的那半屏坐标是反的、横着能滑的标签本来就会有一半在外面，这两种不按“出屏”算
                val vis = n.boundsInRoot
                if (vis.width < 2 * dp || vis.height < 6 * dp) continue
                val dots = (0 until r.lineCount).any { r.isLineEllipsized(it) }
                if (dots) once("省略号", t.take(50), false)
                else {
                    val wide = (0 until r.lineCount).maxOf { r.getLineRight(it) - r.getLineLeft(it) }
                    val cut = r.lineCount > 0 && r.getLineEnd(r.lineCount - 1, true) < t.trimEnd().length
                    if (cut || wide > n.size.width + 2 * dp || r.getLineBottom(r.lineCount - 1) > n.size.height + 4 * dp) once("截断", t.take(50), true)
                }
                if (r.lineCount >= 3 && t.length / r.lineCount <= 2) once("竖排", t.take(50), true)
                val b = full(n)
                if (!rotated(n) && !inSideScroll(n) && (b.left < -1 || b.right > root.size.width + 1)) once("出屏", t.take(50), true)
            }
            allClick.add(click)
            for (i in texts.indices) for (j in i + 1 until texts.size) {
                val o = texts[i].first.boundsInRoot.intersect(texts[j].first.boundsInRoot)
                if (o.width > 3 * dp && o.height > 4 * dp) {
                    val a = texts[i].second.layoutInput.text.text; val b = texts[j].second.layoutInput.text.text
                    if (a.isNotBlank() && b.isNotBlank()) once("字叠字", "“${a.take(20)}”和“${b.take(20)}”", true)
                }
            }
        }
        structure(c, page, allClick, ::once)
    }

    private fun inVerticalScroll(n: SemanticsNode): Boolean {
        var p = n.parent
        // 左右滑的一排（常用句分类）露出几个随字长变，也不比
        while (p != null) {
            if (p.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null) return true
            if (p.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null) return true
            p = p.parent
        }
        return false
    }

    /**
     * 排版结构和中文比（12-31 用户：“你看排版都跟中文界面不一致”）：同屏宽、同字号下，
     * 固定区域（顶栏、底下按钮区、弹窗按钮）能点的东西按行分组，每行几个必须和中文一样；
     * 外语字长只能靠缩小字/换行适配，不许把按钮挤到下一行、改变布局。滚动列表里的行数会随字长变，不比。
     */
    private var zhPartner: Lang? = null

    private fun structure(c: Config, page: String, perRoot: List<List<SemanticsNode>>, once: (String, String, Boolean) -> Unit) {
        // 每个窗口（主页面、弹窗、菜单）各自按行分组，坐标各算各的；不同窗口之间用 0 隔开
        val sig = perRoot.flatMapIndexed { idx, click ->
            val fixed = click.filter { !inVerticalScroll(it) && !rotated(it) }.map { it.boundsInRoot }.sortedBy { it.center.y }
            val rows = mutableListOf<MutableList<Rect>>()
            for (r in fixed) {
                val row = rows.lastOrNull()
                if (row != null && row.any { o -> minOf(o.bottom, r.bottom) - maxOf(o.top, r.top) > 0.5f * minOf(o.height, r.height) }) row += r
                else rows += mutableListOf(r)
            }
            (if (idx > 0) listOf(0) else emptyList()) + rows.map { it.size }
        }
        val sameScreen = c.w == 1080 && c.h == 2400 && c.dpi == 450 && c.font == 1.2f
        if (c.name.startsWith("01-")) { zhLayout[page] = sig; zhPartner = c.partner; return }
        // 对方语言不同（16-ar 对方说阿拉伯语）时胶囊里的语言名本来就不同，不和中文基准比
        if (!sameScreen || c.lang == Lang.ZH || c.partner != zhPartner) return
        val zh = zhLayout[page] ?: return
        if (zh != sig) once("和中文排版不一致", "中文每行按钮数 $zh，这里 $sig", true)
    }

    private fun page(c: Config, name: String, go: () -> Unit) {
        val t0 = System.currentTimeMillis()
        try {
            go(); shot(c, name); check(c, name)
            // 每页用时记进日志：某页一直排版停不下来（等空闲要一分钟才超时）时，能看出是哪页
            android.util.Log.i("OnDeviceTest", "PAGE ${c.name} $name ${System.currentTimeMillis() - t0} ms")
        } catch (e: Throwable) {
            note(c, name, "没打开", (e.message ?: e.toString()).take(160), true)
            report.append(e.stackTraceToString().lines().take(25).joinToString("\n", postfix = "\n") { "    $it" })
            runCatching { shot(c, name + "-fail") }
        }
    }

    // ---------- 全部页面 ----------

    private fun sweep(c: Config) {
        app.settings.onboarded = false
        // R114：选语言页是多选常用语言，至少两种才能“下一步”；这里预先勾上这对（再加一种，截图看多选的样子）
        app.settings.commonLangs = setOf(Lang.ZH, c.partner, Lang.JA)
        page(c, "01-welcome") { open() }
        page(c, "02-langs") { tap(tr("开始设置")) }
        page(c, "03-mic") { tap(tr("下一步")) }
        page(c, "04-models-intro") { tap(tr("下一步")) }
        app.settings.onboarded = true

        page(c, "10-self-empty") { open() }
        page(c, "11-self-chat") { open(chat = true) }
        page(c, "12-self-scrolled-up") {
            rule.onNodeWithTag(TAG_LIST).performTouchInput { swipeDown(startY = height * 0.3f, endY = height * 0.7f, durationMillis = 600) }
            rule.mainClock.advanceTimeBy(800); rule.waitForIdle()
            val roots = treeRoots()
            val (jump, list) = onMain {
                val nodes = mutableListOf<SemanticsNode>().also { out -> roots.forEach { all(it, out) } }
                fun at(tag: String) = nodes.firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == tag }?.boundsInRoot
                at(TAG_JUMP) to at(TAG_LIST)
            }
            assertTrue("往回翻后没有出现“回到最新”", jump != null)
            assertTrue("找不到对话列表", list != null)
            assertTrue("“回到最新”盖住了对话", !jump!!.overlaps(list!!))
        }
        page(c, "13-menu") { tapDesc(tr("更多")) }
        // 顶栏自定义（用户 12-27）：换成自己挑的几个按钮、排好顺序后的样子；截完改回默认，不影响后面各页
        app.settings.topBar = "SPEAK,INTIMATE,PHOTO,CAPTION,MODE"
        page(c, "13b-custom-bar") { open(chat = true) }
        app.settings.topBar = null
        // R125 嘈杂环境开关（底下一行朗读、嘈杂两个小圆图标，用户 12-30 挑的）：开着时的样子；放在 12、13 之后（那两页接着上一页界面操作）
        app.settings.noisyMode = true
        page(c, "11a-self-noisy-on") { open(chat = true) }
        page(c, "11c-auto-noisy-on") { open(auto = true, chat = true) }
        page(c, "18b-face-noisy-on") { open(flip = true, chat = true) }
        app.settings.noisyMode = false
        page(c, "14-lang-menu") { open(chat = true); tapDesc("${tr("对方说")}：${c.partner.label}") }
        page(c, "15-self-speaking") {
            open(chat = true)
            inst.runOnMainSync { app.controller.updateStateForTest { it.copy(speaking = true) } }
            rule.mainClock.advanceTimeBy(600)
        }
        inst.runOnMainSync { app.controller.updateStateForTest { it.copy(speaking = false) } }
        page(c, "16-self-auto") { open(auto = true, chat = true) }
        page(c, "17-face-empty") { open(flip = true) }
        page(c, "18-face-chat") { open(flip = true, chat = true) }
        // 每种界面语言进来时这个开关状态要一样，否则“和中文排版比”比的不是同一个页面
        app.settings.listenDiarize = false
        page(c, "19-listen-empty") { open(listen = true) }
        app.settings.listenDiarize = true
        page(c, "20-listen-chat") { open(listen = true, chat = true) }
        app.settings.listenDiarize = false

        page(c, "21-type") { open(chat = true); tap(tr("打字翻译")) }
        page(c, "22-phrases") { open(chat = true); tap(tr("常用句")) }
        page(c, "23-summary") { open(chat = true); menu(tr("对话摘要")) }
        page(c, "24-bubble-menu") {
            open(); app.controller.showDemoMessages(demo.take(2)); rule.waitForIdle()
            rule.onNodeWithTag(bubbleTag(2)).performTouchInput { longClick() }
            rule.mainClock.advanceTimeBy(600)
        }
        page(c, "25-show-card") { tap(tr("全屏给对方看")) }
        page(c, "26-edit") {
            open(); app.controller.showDemoMessages(demo.take(2)); rule.waitForIdle()
            rule.onNodeWithTag(bubbleTag(2)).performTouchInput { longClick() }
            rule.mainClock.advanceTimeBy(600)
            tap(tr("改原文（人名等）"))
        }
        page(c, "30-models") { open(); menu(tr("模型管理")) }
        page(c, "31-history") { open(); menu(tr("对话记录")) }
        page(c, "32-history-detail") { tap("请问最近的地铁站在哪里？") }
        page(c, "33-photo") { open(page = "photo") }
        page(c, "34-file") { open(); menu(tr("翻译录音/视频")) }
        page(c, "40-settings") { open(); menu(tr("设置")) }
        // 界面语言选择框（12-31 用户：“这个界面语言不全，而且很丑”）：22 种一行一种、选中整行高亮
        page(c, "40c-ui-lang") { open(); menu(tr("设置")); tap(tr("界面语言")) }
        page(c, "40b-toolbar") { open(); menu(tr("设置")); tap(tr("显示"), scroll = true); tap(tr("顶栏按钮"), scroll = true) }
        val subs = listOf(
            "语言管理" to "40a-languages", "对话与录音" to "41-talk", "显示" to "42-display", "朗读" to "43-speak", "翻译与词表" to "44-translate",
            "速度与模型" to "45-speed", "实时字幕" to "46-caption", "联网增强" to "47-online", "问题反馈" to "48-feedback", "关于" to "49-about",
        )
        for ((title, file) in subs) page(c, file) {
            open(); menu(tr("设置")); tap(tr(title), scroll = true)
        }
        scenario?.close(); scenario = null
        overlay(c)
    }

    /** 实时字幕悬浮窗：不开内录，直接把一份样例画上去（只截图，人看） */
    private fun overlay(c: Config) {
        val o = com.offlinetranslator.app.media.CaptionOverlay(app) {}
        try {
            inst.runOnMainSync {
                o.show()
                o.render(
                    com.offlinetranslator.app.media.CaptionEngine.View(
                        grayTranslation = "老城区真的很值得去，你可以沿着河边走走，逛逛小店，然后在市场附近吃午饭，下午再去看城门。",
                        grayStable = "Well, the old town is really worth a visit.", notice = tr("请先到“模型管理”下载语音识别模型"),
                    ),
                )
            }
            shot(c, "60-caption-overlay")
        } catch (e: Throwable) {
            note(c, "60-caption-overlay", "没打开", e.toString().take(160), true)
        } finally { inst.runOnMainSync { o.hide() } }
    }

    @Test
    fun everyPageOnEveryScreen() {
        shell("appops set ${app.packageName} SYSTEM_ALERT_WINDOW allow")
        runBlocking {
            app.controller.historyStore.startSession(Lang.ZH, Lang.EN)
            app.controller.historyStore.append(Side.ME, Lang.ZH, Lang.EN, "请问最近的地铁站在哪里？", "Excuse me, where is the nearest subway station?")
        }
        for (c in configs) {
            apply(c)
            sweep(c)
            android.util.Log.i("OnDeviceTest", "LAYOUT ${c.name} 做完，累计严重 $severe")
            File(dir, "report.txt").writeText(report.toString())
        }
        assertTrue("界面有 $severe 处严重显示问题，见 report.txt：\n" + report.lines().filter { it.startsWith("严重") }.take(40).joinToString("\n"), severe == 0)
    }
}
