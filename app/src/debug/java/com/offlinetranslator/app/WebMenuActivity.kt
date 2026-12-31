package com.offlinetranslator.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.File

/**
 * 屏幕翻译真实菜单测试用：一个只装 WebView 的页面，像手机浏览器 / 扫码点餐网页那样打开公开的在线菜单（只看，不点不下单）。
 * 跑在单独的进程（清单里 android:process=":web"），和真实使用一样“别的 App 在别的进程”：
 * 12-30 和服务同一进程时，服务在主线程读节点要等同一主线程上的 WebView 回话，一次读屏 900 毫秒只读到几个节点。
 * 测试用 am start --es url 换页，页面把加载状态写进 files/ci/web-state.txt（同一个 App，两个进程都能读）。
 */
class WebMenuActivity : Activity() {
    private lateinit var web: WebView
    private var url: String? = null
    private val state get() = File(filesDir, "ci/web-state.txt")

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // 模拟器用软件模拟显卡（swiftshader）：网页走硬件加速时两次跑到中途模拟器整台崩（12-31，崩的页面每次不同），改软件绘制
            setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, u: String) { write("done", 0) }
                override fun onReceivedHttpError(view: WebView, req: android.webkit.WebResourceRequest, resp: android.webkit.WebResourceResponse) {
                    if (req.isForMainFrame) write("error", resp.statusCode)
                }
                override fun onReceivedError(view: WebView, req: android.webkit.WebResourceRequest, err: android.webkit.WebResourceError) {
                    if (req.isForMainFrame) write("error", -1)
                }
            }
        }
        setContentView(web)
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        if (i?.getBooleanExtra("finish", false) == true) { finish(); return }
        val u = i?.getStringExtra("url") ?: return
        url = u
        write("loading", 0)
        web.loadUrl(u)
    }

    /** 一行：状态 码 网址。出错后不被随后的 onPageFinished 盖掉 */
    private fun write(s: String, code: Int) {
        val u = url ?: return
        if (s == "done" && state.exists() && state.readText().startsWith("error")) return
        state.parentFile?.mkdirs()
        state.writeText("$s $code $u")
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
