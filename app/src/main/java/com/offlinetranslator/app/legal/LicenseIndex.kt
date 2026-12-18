package com.offlinetranslator.app.legal

/**
 * 开源许可索引（assets/licenses/licenses.json）中的一项。
 *
 * @property name 组件名称
 * @property usage 在本 App 中的用途
 * @property license 许可名称
 * @property url 项目主页
 * @property file 许可全文文件名（位于 assets/licenses/ 下）
 */
data class LicenseEntry(
    val name: String,
    val usage: String,
    val license: String,
    val url: String,
    val file: String,
)

/**
 * 解析 licenses.json。纯 Kotlin 实现，不依赖安卓的 org.json，便于在 JVM 单元测试中直接运行。
 *
 * 文件格式：顶层为数组，每项是含 name / usage / license / url / file 字段的对象。
 * name、license、file 必填；usage、url 缺省时为空字符串；多余字段忽略。
 */
object LicenseIndex {
    /** 许可文件在 assets 中所在的目录 */
    const val ASSET_DIR = "licenses"

    /** 索引文件在 assets 中的路径 */
    const val INDEX_PATH = "$ASSET_DIR/licenses.json"

    /** 解析索引；格式错误时抛出 [IllegalArgumentException]，信息中带出错位置。 */
    fun parse(json: String): List<LicenseEntry> {
        val root = MiniJson(json).parseDocument()
        val array = root as? List<*> ?: throw IllegalArgumentException("licenses.json 顶层必须是数组")
        return array.mapIndexed { index, item ->
            val obj = item as? Map<*, *>
                ?: throw IllegalArgumentException("licenses.json 第 ${index + 1} 项不是对象")

            fun field(key: String, required: Boolean): String {
                val v = obj[key]
                if (v is String) {
                    if (required && v.isBlank()) {
                        throw IllegalArgumentException("licenses.json 第 ${index + 1} 项的 $key 不能为空")
                    }
                    return v
                }
                if (v == null && !required) return ""
                throw IllegalArgumentException("licenses.json 第 ${index + 1} 项缺少文本字段 $key")
            }

            val file = field("file", required = true)
            // 只允许纯文件名，防止索引指向 assets 目录之外
            if (file.contains('/') || file.contains('\\') || file.startsWith(".")) {
                throw IllegalArgumentException("licenses.json 第 ${index + 1} 项的 file 必须是纯文件名：$file")
            }
            LicenseEntry(
                name = field("name", required = true),
                usage = field("usage", required = false),
                license = field("license", required = true),
                url = field("url", required = false),
                file = file,
            )
        }
    }

    /** 许可全文在 assets 中的路径 */
    fun assetPath(entry: LicenseEntry): String = "$ASSET_DIR/${entry.file}"
}

/**
 * 极简 JSON 解析器：支持对象、数组、字符串（含 \uXXXX 转义）、数字、true/false/null。
 * 对象解析为 Map<String, Any?>，数组为 List<Any?>，数字为 Double。
 */
internal class MiniJson(private val s: String) {
    private var i = 0

    fun parseDocument(): Any? {
        // 允许文件开头带 UTF-8 BOM
        if (s.isNotEmpty() && s[0] == '﻿') i = 1
        val v = value()
        skipWs()
        if (i != s.length) fail("末尾有多余内容")
        return v
    }

    private fun fail(msg: String): Nothing =
        throw IllegalArgumentException("licenses.json 第 ${i + 1} 个字符处：$msg")

    private fun skipWs() {
        while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++
    }

    private fun value(): Any? {
        skipWs()
        if (i >= s.length) fail("内容意外结束")
        val c = s[i]
        return when {
            c == '{' -> obj()
            c == '[' -> arr()
            c == '"' -> str()
            c == 't' -> literal("true", true)
            c == 'f' -> literal("false", false)
            c == 'n' -> literal("null", null)
            c == '-' || c in '0'..'9' -> num()
            else -> fail("无法识别的字符 '$c'")
        }
    }

    private fun literal(word: String, result: Any?): Any? {
        if (!s.startsWith(word, i)) fail("应为 $word")
        i += word.length
        return result
    }

    private fun obj(): Map<String, Any?> {
        i++ // 跳过 {
        val map = LinkedHashMap<String, Any?>()
        skipWs()
        if (i < s.length && s[i] == '}') {
            i++
            return map
        }
        while (true) {
            skipWs()
            if (i >= s.length || s[i] != '"') fail("应为字段名")
            val key = str()
            skipWs()
            if (i >= s.length || s[i] != ':') fail("字段名后应为冒号")
            i++
            map[key] = value()
            skipWs()
            if (i >= s.length) fail("对象未结束")
            when (s[i]) {
                ',' -> i++
                '}' -> {
                    i++
                    return map
                }
                else -> fail("对象中应为逗号或 }")
            }
        }
    }

    private fun arr(): List<Any?> {
        i++ // 跳过 [
        val list = ArrayList<Any?>()
        skipWs()
        if (i < s.length && s[i] == ']') {
            i++
            return list
        }
        while (true) {
            list.add(value())
            skipWs()
            if (i >= s.length) fail("数组未结束")
            when (s[i]) {
                ',' -> i++
                ']' -> {
                    i++
                    return list
                }
                else -> fail("数组中应为逗号或 ]")
            }
        }
    }

    private fun str(): String {
        i++ // 跳过开头的引号
        val sb = StringBuilder()
        while (true) {
            if (i >= s.length) fail("字符串未结束")
            val c = s[i++]
            when {
                c == '"' -> return sb.toString()
                c == '\\' -> {
                    if (i >= s.length) fail("转义未结束")
                    when (val e = s[i++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (i + 4 > s.length) fail("\\u 转义不完整")
                            val hex = s.substring(i, i + 4)
                            if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                                fail("\\u 转义不是十六进制：$hex")
                            }
                            sb.append(hex.toInt(16).toChar())
                            i += 4
                        }
                        else -> fail("未知的转义 \\$e")
                    }
                }
                c < ' ' -> fail("字符串中不能直接出现控制字符")
                else -> sb.append(c)
            }
        }
    }

    private fun num(): Double {
        val start = i
        if (s[i] == '-') i++
        if (i >= s.length || s[i] !in '0'..'9') fail("数字格式错误")
        while (i < s.length && (s[i] in '0'..'9' || s[i] == '.' || s[i] == 'e' || s[i] == 'E' || s[i] == '+' || s[i] == '-')) i++
        return s.substring(start, i).toDoubleOrNull() ?: run {
            i = start
            fail("数字格式错误")
        }
    }
}
