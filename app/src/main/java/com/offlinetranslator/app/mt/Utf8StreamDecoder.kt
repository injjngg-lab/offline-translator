package com.offlinetranslator.app.mt

/**
 * UTF-8 增量解码器：翻译模型逐 token 输出原始字节，一个汉字（3 字节）或表情（4 字节）可能被切在两个 token 里。
 * 每次 [feed] 只解码到最后一个完整字符为止，不完整的尾巴留到下次再拼，保证绝不吐出半个字符。
 * 非法字节按标准替换成 U+FFFD，不会抛异常。不是线程安全的，同一时间只能由一个线程使用。
 */
class Utf8StreamDecoder {
    private var pending = ByteArray(0)
    private val decoded = StringBuilder()

    /** 到目前为止解码出的全部文本 */
    val text: String get() = decoded.toString()

    /** 喂入一段新字节，返回这次新解码出的文本（可能为空） */
    fun feed(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val buf = if (pending.isEmpty()) bytes else pending + bytes
        val ready = completePrefixLength(buf, buf.size)
        pending = if (ready < buf.size) buf.copyOfRange(ready, buf.size) else ByteArray(0)
        if (ready == 0) return ""
        val s = String(buf, 0, ready, Charsets.UTF_8)
        decoded.append(s)
        return s
    }

    /** 输出结束：把剩下的不完整字节也解码掉（会变成 U+FFFD），返回这部分文本 */
    fun flush(): String {
        if (pending.isEmpty()) return ""
        val s = String(pending, Charsets.UTF_8)
        pending = ByteArray(0)
        decoded.append(s)
        return s
    }

    /** 清空状态，便于复用 */
    fun reset() {
        pending = ByteArray(0)
        decoded.setLength(0)
    }

    companion object {
        /**
         * 返回 b[0, len) 中以完整 UTF-8 字符结尾的最长前缀长度（与 C++ 的 complete_utf8_prefix 规则一致）：
         * 只检查末尾最多 4 个字节，若末尾是一个尚未凑齐的多字节字符，则把它排除在外。
         */
        fun completePrefixLength(b: ByteArray, len: Int = b.size): Int {
            var i = len
            var back = 0
            while (i > 0 && back < 4) {
                val c = b[i - 1].toInt() and 0xFF
                if ((c and 0xC0) == 0x80) {
                    i--; back++; continue
                }
                val need = when {
                    (c and 0x80) == 0 -> 1
                    (c and 0xE0) == 0xC0 -> 2
                    (c and 0xF0) == 0xE0 -> 3
                    (c and 0xF8) == 0xF0 -> 4
                    else -> 1  // 非法的首字节，当作完整字符交给解码器替换
                }
                return if (back + 1 >= need) len else i - 1
            }
            return len
        }
    }
}
