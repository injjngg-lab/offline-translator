package com.offlinetranslator.app

import com.offlinetranslator.app.update.UpdateInfo
import com.offlinetranslator.app.update.UpdateRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** R63 App 内更新：update.json 解析、新旧判断、签名判断、自动检查节流 */
class AppUpdateTest {
    private val json = """
        {"versionCode": 1037520, "versionName": "0.1.0-abc1234", "sha": "abc1234",
         "builtAt": "2026-12-22 01:00 UTC", "size": 38604454,
         "sha256": "ABCDEF0123", "certSha256": "AA:BB:cc:dd", "apk": "offline-translator.apk"}
    """.trimIndent()

    @Test fun parse() {
        val i = UpdateInfo.parse(json)
        assertEquals(1037520L, i.versionCode)
        assertEquals("abc1234", i.sha)
        assertEquals(38604454L, i.size)
        assertEquals("abcdef0123", i.sha256)
        assertEquals("aabbccdd", i.certSha256)
        assertEquals("offline-translator.apk", i.apkName)
    }

    @Test fun parseMinimal() {
        val i = UpdateInfo.parse("""{"versionCode": 5}""")
        assertEquals(5L, i.versionCode)
        assertEquals("offline-translator.apk", i.apkName)
        assertEquals("", i.certSha256)
    }

    /** 去开“安装未知应用”时进程被重启：存下来的说明要能原样读回，过了一小时就不再自动接着装 */
    @Test fun pendingSurvivesRestart() {
        val i = UpdateInfo.parse(json)
        assertEquals(i, UpdateInfo.parse(i.toJson()))
        assertTrue(UpdateRules.pendingValid(1_000L, 1_000L + UpdateRules.PENDING_KEEP_MS))
        assertFalse(UpdateRules.pendingValid(1_000L, 1_001L + UpdateRules.PENDING_KEEP_MS))
        assertFalse("没存过", UpdateRules.pendingValid(0L, 5L))
        assertFalse("手机时间往回调了", UpdateRules.pendingValid(2_000L, 1_000L))
    }

    @Test fun newer() {
        val i = UpdateInfo.parse(json)
        assertTrue(UpdateRules.isNewer(i, 1037000, "fff0000"))
        assertFalse("同版本号不提示", UpdateRules.isNewer(i, 1037520, "fff0000"))
        assertFalse("手机上更新（比如装了分支预览包）不提示，免得降级", UpdateRules.isNewer(i, 1040000, "fff0000"))
        assertFalse("同一个提交重打的包不算新版", UpdateRules.isNewer(i, 1000, "abc1234"))
        assertTrue("老包版本号是 1", UpdateRules.isNewer(i, 1, ""))
    }

    @Test fun shaOfVersionName() {
        assertEquals("abc1234", UpdateRules.shaOf("0.1.0-abc1234"))
        assertEquals("", UpdateRules.shaOf("0.1.0-dev"))
        assertEquals("", UpdateRules.shaOf(null))
    }

    @Test fun signature() {
        val i = UpdateInfo.parse(json)
        assertFalse(UpdateRules.signatureMismatch(i, listOf("aabbccdd")))
        assertFalse("大小写、冒号不影响", UpdateRules.signatureMismatch(i, listOf("AA:BB:CC:DD")))
        assertTrue(UpdateRules.signatureMismatch(i, listOf("11223344")))
        assertFalse("不知道手机上的签名时交给系统判断", UpdateRules.signatureMismatch(i, emptyList()))
        assertFalse("服务器没写签名时交给系统判断", UpdateRules.signatureMismatch(UpdateInfo.parse("""{"versionCode": 5}"""), listOf("11")))
    }

    @Test fun autoCheckThrottle() {
        val h = 3600_000L
        assertTrue(UpdateRules.autoCheckAllowed(1037000, 0, 10 * h, true))
        assertFalse("关了不查", UpdateRules.autoCheckAllowed(1037000, 0, 10 * h, false))
        assertFalse("半小时内不重复查", UpdateRules.autoCheckAllowed(1037000, 10 * h - 10 * 60_000, 10 * h, true))
        assertTrue("过了半小时再查", UpdateRules.autoCheckAllowed(1037000, 10 * h - 31 * 60_000, 10 * h, true))
        assertFalse("开发包/模拟器测试包不自动查", UpdateRules.autoCheckAllowed(1, 0, 10 * h, true))
    }

    /** 全方位再审查 12-27：联网翻译默认模型名随 update.json 下来；老文件没有这栏也能读；乱写的名字和不认识的服务商不收 */
    @Test fun llmModelsFromUpdateJson() {
        assertTrue(UpdateInfo.parse(json).llmModels.isEmpty())
        val withModels = json.trimEnd().removeSuffix("}") + ""","llmModels": {"deepseek": "deepseek-flash", "zhipu": ""}}"""
        val info = UpdateInfo.parse(withModels)
        assertEquals(mapOf("deepseek" to "deepseek-flash"), info.llmModels)
        assertEquals(info, UpdateInfo.parse(info.toJson()))
        val clean = com.offlinetranslator.app.core.LlmRemoteDefaults.sanitize(
            mapOf("deepseek" to " deepseek-flash ", "zhipu" to "glm 4 <x>", "nobody" to "m1", "custom" to "m2", "groq" to "qwen/qwen3.8-27b"),
        )
        assertEquals(mapOf("deepseek" to "deepseek-flash", "groq" to "qwen/qwen3.8-27b"), clean)
    }
}
