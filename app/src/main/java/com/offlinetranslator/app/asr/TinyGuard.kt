package com.offlinetranslator.app.asr

import java.io.File

/**
 * TinyASR 和大号 Cohere（D-017E）共用的加载保险（D-001Y），各用各的 [id]：加载前留个标记，加载完就删；下次打开 App 标记还在，说明上次断在加载里。
 * 连着两次才算这台手机用不了（只断一次可能是正好被系统关掉），退回原来的模型。
 * 换了 App 版本再给一次机会，免得偶然坏过就永远不用；这次再断就直接算用不了，不会每个版本崩两回。
 */
class TinyGuard(root: File, private val version: String, id: String = "asr-tiny") {
    private val loading = File(root, ".loading-$id")
    private val crashed = File(root, ".crashed-$id")
    private val broken = File(root, ".broken-$id")

    /** 打开 App 时调一次；返回 true = 这个版本先不用这个模型 */
    fun onStart(): Boolean {
        if (loading.exists()) {
            if (crashed.exists()) broken.writeText(version) else crashed.writeText(version)
            loading.delete()
        }
        if (broken.exists() && broken.readText() != version) {
            broken.delete()
            crashed.writeText(version)
        }
        return broken.exists()
    }

    fun beforeLoad() { runCatching { loading.writeText(version) } }
    /** 加载结束（成功或正常报错）都要调 */
    fun afterLoad() { loading.delete() }
    /** 加载成功：之前断过的那次不算数了 */
    fun worked() { crashed.delete() }
}
