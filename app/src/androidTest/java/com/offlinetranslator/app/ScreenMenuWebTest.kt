package com.offlinetranslator.app

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.TextLang
import com.offlinetranslator.app.screen.Box
import com.offlinetranslator.app.screen.ScreenTranslate
import com.offlinetranslator.app.screen.ScreenTranslateService
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 屏幕翻译 · 真实在线菜单（R121，D-002ST；用户 12-30“谷歌地图的商家不是有很多菜单可以扫码点餐吗，你找找测试下”）。
 * 在 WebView 里依次打开公开的餐馆在线菜单页（越/泰/日/韩/老挝/英，来源是外卖点单页、点餐平台店铺页、谷歌商家菜单页），
 * 只看不点、不登录、不下单；页面内容不进仓库，只在这里记网址。每页量：
 * - 打开后读到几块外文、多少块在 8 秒内盖上译文、第一块多快；
 * - 往下滑一屏（系统 input swipe，和手指一样）后，新的一屏多快全部盖上；
 * - 读到的外文按语言判断是不是这页的语言（看语种判断会不会把菜名判错、漏翻）。
 * 翻译用假的（前缀 + 原文），只量“读屏→盖译文→跟着滑”这条链路在真实网页上灵不灵；图片里的字（菜单照片）这一阶段读不到，留给截窗口认字（S2）。
 * 打不开的页（被网站拦、超时）只记下来不算失败；能打开的页里链路出问题才算失败。结果写 files/ci/screen-menus.json。
 */
@RunWith(AndroidJUnit4::class)
class ScreenMenuWebTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private fun log(msg: String) = android.util.Log.i("OnDeviceTest", "SCREEN MENU $msg")
    private var prevServices = ""
    private val prefix = "【译】"

    data class Page(val lang: Lang, val kind: String, val url: String)

    companion object {
        val PAGES = listOf(
            // 越南语：GrabFood 店铺页（菜名越南语为主，常带英文小字）、谷歌商家菜单页
            Page(Lang.VI, "外卖店铺", "https://food.grab.com/vn/vi/restaurant/qu%C3%A1n-mai-b%C3%BAn-ch%E1%BA%A3-obama-delivery/5-CZKCELCWPBN3A6"),
            Page(Lang.VI, "外卖店铺", "https://food.grab.com/vn/vi/restaurant/ph%E1%BB%9F-hi%E1%BB%87u-delivery/5-C3LUEB5AJYCZRE"),
            Page(Lang.VI, "外卖店铺", "https://food.grab.com/vn/vi/restaurant/b%C3%BAn-b%C3%B2-hu%E1%BA%BF-l%C3%BD-quy%C3%AAn-delivery/5-CZJJGXUTNELGJA"),
            Page(Lang.VI, "外卖店铺", "https://food.grab.com/vn/vi/restaurant/hi%E1%BB%81n-l%C3%A0nh-delivery/5-C23JR6VGVRDBUA"),
            Page(Lang.VI, "外卖店铺", "https://food.grab.com/vn/vi/restaurant/b%C3%A1nh-m%C3%AC-vi%E1%BB%87t-nam-789-delivery/5-C7KVPB2ANECUGX"),
            Page(Lang.VI, "谷歌商家菜单", "https://business.google.com/v/hanoi-corner-restaurant/017088824524028992656/a2a3/_/fullmenu/"),
            // 泰语：Wongnai 店铺菜单页、点外卖页
            Page(Lang.TH, "点餐平台菜单", "https://www.wongnai.com/restaurants/194997be-vietnamese-and-more/menu?menuGroupId=items"),
            Page(Lang.TH, "点餐平台菜单", "https://www.wongnai.com/restaurants/1674284lz--/menu?menuGroupId=items"),
            Page(Lang.TH, "点餐平台菜单", "https://www.wongnai.com/restaurants/3026079rg-wandd/menu?menuGroupId=favourites"),
            Page(Lang.TH, "外卖店铺", "https://www.wongnai.com/delivery/businesses/538575wT/order"),
            Page(Lang.TH, "外卖店铺", "https://www.wongnai.com/delivery/businesses/244013NA/order"),
            Page(Lang.TH, "外卖店铺", "https://www.wongnai.com/delivery/businesses/128495pZ/order"),
            // 日语：グルなび菜单页、LINE 店铺商品页
            Page(Lang.JA, "点餐平台菜单", "https://r.gnavi.co.jp/mrhpaed60000/menu1/"),
            Page(Lang.JA, "点餐平台菜单", "https://r.gnavi.co.jp/agt6s8fb0000/menu1/"),
            Page(Lang.JA, "店铺商品页", "https://page.line.me/471aaxvx/showcase/1446379307901873"),
            Page(Lang.JA, "店铺商品页", "https://page.line.me/183kudml/showcase/1382805497099266"),
            // 韩语：식신 点评菜单 + 韩国餐饮品牌自己的菜单页（粥店、吐司店、咖啡店）。
            // 当근 本地商家页去掉了：12-31 单独跑时开到它模拟器整台掉线（模拟器本身崩，不是 App），后面全测不了
            Page(Lang.KO, "点评菜单", "https://www.siksinhot.com/P/195174"),
            Page(Lang.KO, "品牌菜单页", "https://www.bonif.co.kr/menu/list"),
            Page(Lang.KO, "品牌菜单页", "https://www.isaac-toast.co.kr/menu/menu.php"),
            Page(Lang.KO, "品牌菜单页", "https://www.paikdabang.com/menu/menu_coffee/"),
            Page(Lang.KO, "品牌菜单页", "https://www.ediya.com/contents/drink.html"),
            Page(Lang.KO, "品牌菜单页", "https://www.starbucks.co.kr/menu/drink_list.do"),
            // 老挝语：foodpanda 老挝店铺页（老挝文页面）
            Page(Lang.LO, "外卖店铺", "https://www.foodpanda.la/restaurant/nzq7/bwng"),
            Page(Lang.LO, "外卖店铺", "https://www.foodpanda.la/restaurant/s2at/lao-homely-restaurant"),
            Page(Lang.LO, "外卖店铺", "https://www.foodpanda.la/en/restaurant/nayc/aahaanhlwngphabaang"),
            Page(Lang.LO, "外卖店铺", "https://www.foodpanda.la/en/restaurant/byly/khop-chai-deu-restaurant"),
            Page(Lang.LO, "外卖店铺", "https://www.foodpanda.la/en/restaurant/milf/limkong-restaurant"),
            // 英语：餐馆自己的菜单页、点餐页
            Page(Lang.EN, "餐馆菜单页", "https://vientianenoodleshop.getbento.com/menus"),
            Page(Lang.EN, "餐馆菜单页", "https://www.brunningandprice.co.uk/whitehartchipstead/menus/click-and-collect-drinks/"),
            Page(Lang.EN, "餐馆菜单页", "https://www.markettaverns.co.uk/food"),
            Page(Lang.EN, "外卖店铺", "https://food.grab.com/vn/en/restaurant/sabaidee-lao-thai-cuisine-c%C6%A1-s%E1%BB%9F-1-delivery/5-C6TUALDWNTECNE"),
            Page(Lang.EN, "酒店客房菜单", "https://www.taste.banyantree.com/bt-bangkok-pd-en"),
        )
        const val TOTAL_BUDGET_MS = 14 * 60_000L
    }

    private fun shell(cmd: String): String {
        // 一定要带 FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES：默认的 UiAutomation 一连上就把系统里别的无障碍服务全部停掉，
        // 本服务永远连不上（12-30 第一次云端跑就是这样红的）
        val pfd = inst.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }.trim()
    }

    /** 现在系统焦点在哪个窗口（排查测试页拿不到焦点用） */
    private fun focusInfo(): String = shell("dumpsys window displays").lines()
        .filter { "mCurrentFocus" in it || "mFocusedApp" in it }.joinToString(" | ") { it.trim() }

    /** 点亮屏幕、解锁、关掉系统弹窗（模拟器刚开机常有“某某没有响应”） */
    private fun clearSystemDialogs() {
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        shell("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS")
        Thread.sleep(500)
    }

    private fun waitUntil(ms: Long, cond: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + ms
        while (!cond()) {
            if (SystemClock.elapsedRealtime() > end) return false
            Thread.sleep(50)
        }
        return true
    }

    private fun drawn(): List<Pair<Box, String>> = ScreenTranslateService.instance?.drawnForTest() ?: emptyList()

    @Before
    fun setUp() {
        prevServices = shell("settings get secure enabled_accessibility_services").let { if (it == "null") "" else it }
        shell("settings put secure enabled_accessibility_services ${app.packageName}/${ScreenTranslateService::class.java.name}")
        shell("settings put secure accessibility_enabled 1")
        clearSystemDialogs()
        assertTrue("无障碍服务没连上", waitUntil(15000) { ScreenTranslate.state.value.connected })
        // 测试页放在调试包里，包名和本 App 一样，要放开“本 App 不翻”这条
        ScreenTranslate.allowSelf = true
        app.controller.settings.myLang = Lang.ZH
        ScreenTranslate.clearCache()
        ScreenTranslate.translatorOverride = { t, _, _ -> delay(30); prefix + t }
    }

    @After
    fun tearDown() {
        ScreenTranslate.stop()
        ScreenTranslate.translatorOverride = null
        ScreenTranslate.allowSelf = false
        runCatching { shell("am start -n $webCmp --ez finish true") }
        shell("settings put secure enabled_accessibility_services ${prevServices.ifEmpty { "\"\"" }}")
    }

    private val stateFile get() = File(app.filesDir, "ci/web-state.txt")
    private val webCmp get() = "${app.packageName}/${WebMenuActivity::class.java.name}"

    /** 网页页面写的状态：loading / done / error，码，网址 */
    private fun webState(url: String): Pair<String, Int>? {
        val parts = runCatching { stateFile.readText() }.getOrNull()?.split(" ", limit = 3) ?: return null
        if (parts.size < 3 || parts[2] != url) return null
        return parts[0] to (parts[1].toIntOrNull() ?: 0)
    }

    /** 用 am start 让网页页面（单独进程）打开这个网址；第一次要等页面拿到焦点 */
    private fun openUrl(url: String, first: Boolean) {
        stateFile.delete()
        // UiAutomation 的 shell 不经过 sh，按空格切参数：网址里没有空格，不用加引号
        val out = shell("am start -n $webCmp --es url $url")
        if (!first) return
        log("打开网页测试页：$out")
        var focused = waitUntil(10000) { "WebMenuActivity" in focusInfo() }
        if (!focused) {
            log("测试页没拿到焦点：${focusInfo()}")
            clearSystemDialogs()
            focused = waitUntil(8000) { "WebMenuActivity" in focusInfo() }
        }
        assertTrue("网页测试页没打开（${focusInfo()}）", focused)
    }

    private fun writeSummary(sum: JSONObject) {
        File(app.filesDir, "ci").mkdirs()
        File(app.filesDir, "ci/screen-menus.json").writeText(sum.toString(1))
    }

    /** 当前画着的译文里，原文（去掉前缀）按语种判断属于这页语言的比例 */
    private fun langHit(lang: Lang): Pair<Int, Int> {
        val src = drawn().map { it.second.removePrefix(prefix) }
        val hit = src.count { TextLang.guess(it, listOf(lang, Lang.EN)) == lang }
        return hit to src.size
    }

    @Test
    fun realOnlineMenus() {
        val h = app.resources.displayMetrics.heightPixels
        val w = app.resources.displayMetrics.widthPixels
        val results = JSONArray()
        val tStart = SystemClock.elapsedRealtime()
        var loaded = 0; var good = 0; var tested = 0
        val bad = ArrayList<String>()
        for (p in PAGES) {
            if (SystemClock.elapsedRealtime() - tStart > TOTAL_BUDGET_MS) { log("超出总时长，剩下的不测：${p.url}"); break }
            log("开始 ${p.lang} ${p.url}")
            val r = JSONObject().put("lang", p.lang.name).put("kind", p.kind).put("url", p.url)
            ScreenTranslate.stop()
            app.controller.settings.partnerLang = p.lang
            openUrl(p.url, first = results.length() == 0)
            val fin = waitUntil(20000) { webState(p.url)?.first.let { it == "done" || it == "error" } }
            Thread.sleep(2500) // 等脚本把菜单画出来
            val code = webState(p.url)?.let { if (it.first == "error") it.second.takeIf { c -> c != 0 } ?: -1 else 0 } ?: 0
            r.put("http", code).put("finished", fin)
            if (code != 0 || !fin) {
                log("${p.lang} 打不开（$code，完成=$fin）：${p.url}")
                results.put(r.put("loaded", false)); writeSummary(JSONObject().put("partial", true).put("results", results)); continue
            }
            val t0 = SystemClock.elapsedRealtime()
            ScreenTranslate.start(app)
            waitUntil(2500) { ScreenTranslate.state.value.items > 0 }
            val items0 = ScreenTranslate.state.value.items
            if (items0 < 3) {
                // 读到的外文不到 3 块：被拦成验证页、或全是图片菜单。记下来，不算链路失败
                log("${p.lang} 页面打开但外文太少（$items0 块，可能是拦截页或图片菜单）：${p.url}")
                results.put(r.put("loaded", true).put("items", items0).put("tooFew", true)); loaded++
                writeSummary(JSONObject().put("partial", true).put("results", results)); continue
            }
            loaded++; tested++
            val gotFirst = waitUntil(6000) { drawn().isNotEmpty() }
            val firstMs = SystemClock.elapsedRealtime() - t0
            val full = waitUntil(8000) { ScreenTranslate.state.value.let { it.items > 0 && it.shown >= it.items } }
            val fullMs = SystemClock.elapsedRealtime() - t0
            val s1 = ScreenTranslate.state.value
            val (hit1, n1) = langHit(p.lang)
            // 往下滑一屏
            shell("input swipe ${w / 2} ${h * 3 / 4} ${w / 2} ${h / 4} 350")
            val ts = SystemClock.elapsedRealtime()
            Thread.sleep(400)
            val full2 = waitUntil(6000) { ScreenTranslate.state.value.let { it.items > 0 && it.shown >= it.items } }
            val scrollMs = SystemClock.elapsedRealtime() - ts
            val s2 = ScreenTranslate.state.value
            val sample = drawn().take(4).map { it.second.removePrefix(prefix).take(40) }
            val ok = gotFirst && full && full2
            if (ok) good++ else bad.add("${p.lang} ${p.url}")
            log("${p.lang} ${p.kind}：外文 ${s1.items} 块，盖上 ${s1.shown}，首块 ${firstMs}ms，整屏 ${fullMs}ms（$full），读屏 ${s1.readMs}ms；" +
                "本语种 $hit1/$n1；下滑后 ${s2.shown}/${s2.items} 用 ${scrollMs}ms（$full2）；例 $sample")
            results.put(r.put("loaded", true).put("items", s1.items).put("shown", s1.shown).put("firstMs", firstMs).put("fullMs", fullMs)
                .put("full", full).put("readMs", s1.readMs).put("langHit", hit1).put("langTotal", n1)
                .put("scrollItems", s2.items).put("scrollShown", s2.shown).put("scrollMs", scrollMs).put("scrollFull", full2).put("ok", ok))
            // 每页写一次：模拟器中途掉线也留得下前面几页的数字
            writeSummary(JSONObject().put("partial", true).put("results", results))
        }
        ScreenTranslate.stop()
        val sum = JSONObject().put("pages", PAGES.size).put("loaded", loaded).put("tested", tested).put("ok", good).put("bad", JSONArray(bad)).put("results", results)
        writeSummary(sum)
        log("汇总：共 ${PAGES.size} 页，打开 $loaded，可测 $tested，通过 $good；没过：$bad")
        // 网站拦不拦模拟器不由我们定，打开得少只记录；能测的页里九成以上要过
        if (tested > 0) assertTrue("真实菜单页里屏幕翻译没跟上：$good/$tested 通过，没过 $bad", good * 10 >= tested * 9)
    }
}
