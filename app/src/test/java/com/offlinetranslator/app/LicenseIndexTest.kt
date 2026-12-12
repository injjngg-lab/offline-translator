package com.offlinetranslator.app

import com.offlinetranslator.app.legal.LicenseEntry
import com.offlinetranslator.app.legal.LicenseIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class LicenseIndexTest {
    private fun assertRejected(json: String) {
        try {
            LicenseIndex.parse(json)
            fail("应当拒绝：$json")
        } catch (e: IllegalArgumentException) {
            // 预期
        }
    }

    @Test
    fun parsesBasicEntries() {
        val json = """
            [
              {"name": "A", "usage": "识别", "license": "MIT", "url": "https://a", "file": "a.txt"},
              {"name": "B", "license": "Apache License 2.0", "file": "b.txt", "extra": [1, 2.5, -3e2, true, false, null, {"x": {}}]}
            ]
        """.trimIndent()
        val list = LicenseIndex.parse(json)
        assertEquals(
            listOf(
                LicenseEntry("A", "识别", "MIT", "https://a", "a.txt"),
                LicenseEntry("B", "", "Apache License 2.0", "", "b.txt"),
            ),
            list,
        )
        assertEquals("licenses/a.txt", LicenseIndex.assetPath(list[0]))
    }

    @Test
    fun handlesEscapesAndBom() {
        val json = "﻿[{\"name\":\"Q\\\"\\\\\\/\\n\\t\\u4e2d\\uD83D\\uDE00\",\"license\":\"L\",\"file\":\"f.txt\"}]"
        val e = LicenseIndex.parse(json).single()
        assertEquals("Q\"\\/\n\t中😀", e.name)
    }

    @Test
    fun emptyArray() {
        assertTrue(LicenseIndex.parse(" [ ] ").isEmpty())
    }

    @Test
    fun rejectsMalformed() {
        assertRejected("")
        assertRejected("{}")
        assertRejected("[")
        assertRejected("[{\"name\":\"a\",\"license\":\"b\",\"file\":\"c\"},]")
        assertRejected("[{\"name\":\"a\" \"license\":\"b\",\"file\":\"c\"}]")
        assertRejected("[{\"name\":\"a\",\"license\":\"b\",\"file\":\"c\"}] x")
        assertRejected("[{\"name\":\"a\\x\",\"license\":\"b\",\"file\":\"c\"}]")
        assertRejected("[{\"name\":\"a\\u12\",\"license\":\"b\",\"file\":\"c\"}]")
        assertRejected("[\"不是对象\"]")
        assertRejected("[{\"name\":\"a\",\"license\":\"b\"}]")          // 缺 file
        assertRejected("[{\"name\":1,\"license\":\"b\",\"file\":\"c\"}]") // 类型错误
        assertRejected("[{\"name\":\" \",\"license\":\"b\",\"file\":\"c\"}]") // 必填为空
        assertRejected("[{\"name\":\"a\",\"license\":\"b\",\"file\":\"../x.txt\"}]") // 路径越界
        assertRejected("[{\"name\":\"a\",\"license\":\"b\",\"file\":\"sub/x.txt\"}]")
        assertRejected("[tru]")
        assertRejected("[-]")
        assertRejected("[\"a\nb\"]")
    }

    /** 真实的 assets/licenses/licenses.json 必须能解析，且引用的每个全文文件都存在、非空 */
    @Test
    fun bundledIndexIsValid() {
        // 单元测试的工作目录是 app/
        val dir = listOf(File("src/main/assets/licenses"), File("app/src/main/assets/licenses")).first { it.isDirectory }
        val entries = LicenseIndex.parse(File(dir, "licenses.json").readText())
        assertTrue("许可列表不应为空", entries.isNotEmpty())
        assertEquals("组件名不应重复", entries.size, entries.map { it.name }.toSet().size)
        for (e in entries) {
            val f = File(dir, e.file)
            assertTrue("缺少许可全文：${e.file}", f.isFile && f.length() > 200)
            assertTrue("用途不应为空：${e.name}", e.usage.isNotBlank())
            assertTrue("主页地址应为 https：${e.name}", e.url.startsWith("https://"))
        }
        // 关键模型必须出现在许可列表中
        val names = entries.joinToString("\n") { it.name }
        for (key in listOf("SenseVoice", "Supertonic", "Matcha", "MMS", "Hy-MT2", "Silero", "sherpa-onnx", "llama.cpp")) {
            assertTrue("许可列表缺少 $key", names.contains(key))
        }
        // OpenRAIL-M 要求随模型附带许可全文（含 Attachment A 用途限制）
        val supertonic = entries.first { it.name.contains("Supertonic") }
        assertTrue(File(dir, supertonic.file).readText().contains("Attachment A"))
    }
}
