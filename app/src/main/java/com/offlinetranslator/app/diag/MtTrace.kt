package com.offlinetranslator.app.diag

import java.util.concurrent.ConcurrentHashMap

/**
 * 真正送进翻译模型的内容（R115，用户 12-27“加上”）：以前诊断包里只有原文和译文，带了哪几句前文、词表换了哪些词（占位符）、
 * 用的哪个模型只能猜。这里在两个翻译引擎的入口各记一行 `mt`：送进去的原样文字（快速档小模型是换过词/占位符之后的句子和前文；
 * 混元等大模型是整段提示词，里面有术语表和上文）、出来的原样文字、用时、模型。只记录，不改翻译；出错只丢记录。
 * 草稿翻译每拍都会来一次，提示词开头大段相同（术语表、上文），相同的开头只在变了的时候记全文，其余只记结尾。
 */
object MtTrace {
    const val MAX_PROMPT = 3000
    const val TAIL = 400
    const val MAX_OUT = 800

    private val names = ConcurrentHashMap<Long, String>()
    @Volatile private var lastHead = ""
    private var sameRun = 0
    /** 连着这么多次只记结尾之后，再记一次全文（记录是滚动的，免得全文那行被挤掉后只剩结尾） */
    const val FULL_EVERY = 40

    /** 清除诊断数据后：下一次重新记全文 */
    fun reset() = synchronized(this) { lastHead = ""; sameRun = 0 }

    /** 模型加载好时登记名字（记录里写模型文件名，不写路径） */
    fun name(handle: Long, path: String?) {
        if (handle != 0L && path != null) names[handle] = path.substringAfterLast('/').removeSuffix(".gguf")
    }

    /** 提示词怎么记（纯计算）：开头（去掉最后 [TAIL] 字）和上一次一样 → 只记结尾；不一样 → 记全文（太长留头尾）。返回 记录内容 和 新的开头 */
    fun promptFields(prompt: String, prevHead: String): Pair<Map<String, Any?>, String> {
        val head = prompt.dropLast(TAIL)
        if (head.isNotEmpty() && head == prevHead) return linkedMapOf<String, Any?>("sameHead" to true, "promptLen" to prompt.length, "promptTail" to prompt.takeLast(TAIL)) to head
        val shown = if (prompt.length <= MAX_PROMPT) prompt else prompt.take(MAX_PROMPT - TAIL - 20) + "…省${prompt.length - MAX_PROMPT + 20}字…" + prompt.takeLast(TAIL)
        return linkedMapOf<String, Any?>("promptLen" to prompt.length, "prompt" to shown) to head
    }

    /** 混元等大模型翻一次 */
    inline fun llama(handle: Long, prompt: String, maxTokens: Int, run: () -> String): String {
        val t0 = System.nanoTime()
        val out = run()
        llamaDone(handle, prompt, maxTokens, out, t0)
        return out
    }

    fun llamaDone(handle: Long, prompt: String, maxTokens: Int, out: String, t0: Long) {
        runCatching {
            val f = synchronized(this) {
                if (sameRun >= FULL_EVERY) { lastHead = ""; sameRun = 0 }
                val (fields, head) = promptFields(prompt, lastHead)
                lastHead = head
                if (fields["sameHead"] == true) sameRun++ else sameRun = 0
                fields
            }
            DiagJournal.record("mt", linkedMapOf<String, Any?>("engine" to "llama", "model" to (names[handle] ?: "h$handle"),
                "ms" to (System.nanoTime() - t0) / 1_000_000, "maxTokens" to maxTokens) + f + mapOf("out" to out.take(MAX_OUT), "outLen" to out.length))
        }
    }

    /** 快速档小模型翻一次：[input] = 换过词/占位符的本句，[ctxSource]/[ctxTarget] = 一起给它的前文和前文译文（没带就是 null） */
    fun vnx(model: String?, from: String, to: String, input: String, ctxSource: String?, ctxTarget: String?, out: String?, t0: Long) {
        runCatching {
            DiagJournal.record("mt", linkedMapOf("engine" to "vnx", "model" to model?.substringAfterLast('/')?.removeSuffix(".gguf"),
                "ms" to (System.nanoTime() - t0) / 1_000_000, "from" to from, "to" to to, "input" to input.take(MAX_PROMPT),
                "ctxSource" to ctxSource?.takeLast(1200), "ctxTarget" to ctxTarget?.takeLast(1200),
                "out" to out?.take(MAX_OUT), "empty" to if (out.isNullOrBlank()) true else null))
        }
    }
}
