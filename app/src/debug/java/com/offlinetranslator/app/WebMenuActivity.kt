package com.offlinetranslator.app

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient

/** 屏幕翻译真实菜单测试用：一个只装 WebView 的页面，像手机浏览器 / 扫码点餐网页那样打开公开的在线菜单（只看，不点不下单） */
class WebMenuActivity : Activity() {
    companion object {
        @Volatile var current: WebMenuActivity? = null
    }

    lateinit var web: WebView
    @Volatile var finishedUrl: String? = null
    @Volatile var errorCode: Int = 0

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) { finishedUrl = url }
                override fun onReceivedHttpError(view: WebView, req: android.webkit.WebResourceRequest, resp: android.webkit.WebResourceResponse) {
                    if (req.isForMainFrame) errorCode = resp.statusCode
                }
                override fun onReceivedError(view: WebView, req: android.webkit.WebResourceRequest, err: android.webkit.WebResourceError) {
                    if (req.isForMainFrame) errorCode = -1
                }
            }
        }
        setContentView(web)
        current = this
    }

    fun load(url: String) {
        finishedUrl = null; errorCode = 0
        web.loadUrl(url)
    }

    override fun onDestroy() {
        if (current === this) current = null
        web.destroy()
        super.onDestroy()
    }
}
