package com.offlinetranslator.app.update

import org.json.JSONObject

/**
 * 服务器上最新安装包的说明（CI 打包时和 APK 一起传到 release 的 update.json）。
 * 纯逻辑，不碰安卓接口，单元测试 AppUpdateTest 直接测。
 */
data class UpdateInfo(
    /** 按打包时间递增的版本号（CI 用“2025-01-01 起的分钟数”） */
    val versionCode: Long,
    val versionName: String,
    /** 提交号前 7 位，和设置 → 版本里显示的一样 */
    val sha: String,
    /** 打包时间（UTC，形如 2026-12-22 01:23 UTC） */
    val builtAt: String,
    /** APK 大小（字节）和 SHA-256，下完核对，防止下到半截或被换掉的文件 */
    val size: Long,
    val sha256: String,
    /** 签名证书 SHA-256（小写十六进制，不带冒号）；空 = 没写 */
    val certSha256: String,
    /** APK 文件名（和 update.json 在同一个 release 下） */
    val apkName: String,
    /** 联网翻译各家默认模型名（服务商 id → 模型名）；老的 update.json 没有就是空 */
    val llmModels: Map<String, String> = emptyMap(),
) {
    /** 存到本地，进程被系统重启后还能认出“等着装的是哪个包”；[parse] 能原样读回 */
    fun toJson(): String = JSONObject()
        .put("versionCode", versionCode).put("versionName", versionName).put("sha", sha).put("builtAt", builtAt)
        .put("size", size).put("sha256", sha256).put("certSha256", certSha256).put("apk", apkName)
        .put("llmModels", JSONObject(llmModels as Map<*, *>)).toString()

    companion object {
        fun parse(json: String): UpdateInfo {
            val o = JSONObject(json)
            return UpdateInfo(
                versionCode = o.getLong("versionCode"),
                versionName = o.optString("versionName"),
                sha = o.optString("sha").take(7),
                builtAt = o.optString("builtAt"),
                size = o.optLong("size", -1L),
                sha256 = o.optString("sha256").lowercase(),
                certSha256 = normalizeCert(o.optString("certSha256")),
                apkName = o.optString("apk").ifBlank { "offline-translator.apk" },
                llmModels = o.optJSONObject("llmModels")?.let { m ->
                    m.keys().asSequence().mapNotNull { k -> m.optString(k).takeIf { it.isNotBlank() }?.let { k to it } }.toMap()
                }.orEmpty(),
            )
        }

        /** “AB:CD:…”或带空格的写法统一成小写无分隔 */
        fun normalizeCert(s: String): String = s.lowercase().filter { it in '0'..'9' || it in 'a'..'f' }
    }
}

object UpdateRules {
    /**
     * 服务器上的包比手机上装的新才提示。
     * 本地 versionCode ≤ 1 是开发包/模拟器测试包（CI 没传版本号），不自动弹窗，免得挡住自动化测试；手动点“检查更新”仍会查。
     */
    fun isNewer(remote: UpdateInfo, installedCode: Long, installedSha: String): Boolean {
        if (remote.versionCode <= installedCode) return false
        // 同一个提交重新打的包（重跑 CI）不算新版
        if (remote.sha.isNotBlank() && installedSha.isNotBlank() && installedSha.startsWith(remote.sha)) return false
        return true
    }

    fun autoCheckAllowed(installedCode: Long, lastCheckMs: Long, nowMs: Long, enabled: Boolean): Boolean =
        enabled && installedCode > 1 && nowMs - lastCheckMs >= AUTO_INTERVAL_MS

    /**
     * 新包签名和手机上的对不上：系统会拒绝覆盖安装（只能卸载再装，卸载会删掉已下载的模型）。
     * 任一边不知道签名时按“能装”处理，交给系统判断。
     */
    fun signatureMismatch(remote: UpdateInfo, installedCerts: Collection<String>): Boolean {
        if (remote.certSha256.isBlank() || installedCerts.isEmpty()) return false
        return installedCerts.none { UpdateInfo.normalizeCert(it) == remote.certSha256 }
    }

    /** 从版本名“0.1.0-abc1234”里取提交号 */
    fun shaOf(versionName: String?): String = versionName.orEmpty().substringAfterLast('-', "").takeIf { it != "dev" }.orEmpty()

    fun sizeMb(bytes: Long): String = if (bytes <= 0) "?" else String.format(java.util.Locale.ROOT, "%.0f", bytes / 1048576.0)

    /** 去系统设置里允许“安装未知应用”多久内回来还接着装；再久就当用户不装了 */
    const val PENDING_KEEP_MS = 60L * 60 * 1000

    fun pendingValid(savedAtMs: Long, nowMs: Long): Boolean = savedAtMs > 0 && nowMs - savedAtMs in 0..PENDING_KEEP_MS

    const val AUTO_INTERVAL_MS = 30L * 60 * 1000
}
