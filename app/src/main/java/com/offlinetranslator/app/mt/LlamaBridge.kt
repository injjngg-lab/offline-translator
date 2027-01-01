package com.offlinetranslator.app.mt

fun interface TokenCallback {
    fun onPartial(textSoFar: String)
}

/**
 * 逐 token 回调：bytes 是这个 token 新增的原始 UTF-8 字节（可能为空，也可能是半个字符，用 [Utf8StreamDecoder] 拼接）。
 * 返回 false 表示取消生成，C++ 每生成一个 token 都会检查。
 */
/** 几句一起翻时每句翻完回调一次（[LlamaBridge.nativeGenerateBatch]） */
fun interface BatchCallback {
    fun onDone(index: Int, text: String)
}

fun interface TokenBytesCallback {
    fun onBytes(bytes: ByteArray): Boolean
}

/** llama.cpp 的 JNI 接口（见 app/src/main/cpp/llama_jni.cpp） */
object LlamaBridge {
    init {
        System.loadLibrary("translator_jni")
    }

    /** App 的原生库目录（TranslatorApp 启动时设置），CPU 计算库的各个版本都在这里 */
    @Volatile var nativeLibDir: String = ""

    /** 已加载的计算后端信息，用于诊断 */
    @Volatile var backendInfo: String = ""
        private set

    @Synchronized
    fun ensureInit() {
        if (backendInfo.isEmpty()) {
            backendInfo = nativeInit(nativeLibDir)
            com.offlinetranslator.app.core.CpuShare.attach { nativeSetBusyThreads(it) }
        }
    }

    private external fun nativeInit(libDir: String): String
    /** nThreads：生成用的线程数；nThreadsBatch：读提示词用的线程数（吃算力，可以用上全部大核） */
    external fun nativeLoad(path: String, nThreads: Int, nThreadsBatch: Int, nCtx: Int): Long
    external fun nativeGenerate(handle: Long, prompt: String, maxTokens: Int, callback: TokenCallback?): String
    /** 流式生成：每个 token 回调一次新增字节；返回完整译文。调用前须先 [ensureInit] 并 [nativeLoad] */
    external fun nativeGenerateStream(handle: Long, prompt: String, maxTokens: Int, callback: TokenBytesCallback?): String

    /** 带耗电记账的生成（R103，D-005S）：翻译里一律调这两个，不直接调 native */
    fun generate(handle: Long, prompt: String, maxTokens: Int, callback: TokenCallback?): String =
        com.offlinetranslator.app.core.PowerStats.track("翻译（混元等大模型）") { com.offlinetranslator.app.diag.MtTrace.llama(handle, prompt, maxTokens) { nativeGenerate(handle, prompt, maxTokens, callback) } }

    fun generateStream(handle: Long, prompt: String, maxTokens: Int, callback: TokenBytesCallback?): String =
        com.offlinetranslator.app.core.PowerStats.track("翻译（混元等大模型）") { com.offlinetranslator.app.diag.MtTrace.llama(handle, prompt, maxTokens) { nativeGenerateStream(handle, prompt, maxTokens, callback) } }
    /** 几句一起翻（拍照一页多块，D-012P）：同一模型一次解码几句，比一句一句快约三成到一半；译文和逐句翻几乎一样 */
    external fun nativeGenerateBatch(handle: Long, prompts: Array<String>, maxTokens: Int, callback: BatchCallback?): Array<String>

    fun generateBatch(handle: Long, prompts: List<String>, maxTokens: Int, callback: BatchCallback?): List<String> =
        com.offlinetranslator.app.core.PowerStats.track("翻译（混元等大模型）") { nativeGenerateBatch(handle, prompts.toTypedArray(), maxTokens, callback).toList() }

    /** 放掉几句一起翻用的那份上下文（离开拍照页时） */
    external fun nativeReleaseBatch(handle: Long)
    external fun nativeCancel(handle: Long)
    /** 识别正在用几个线程（0 = 没在识别）：全部翻译引擎从下一个词元起让出这些核，见 [com.offlinetranslator.app.core.CpuShare] */
    private external fun nativeSetBusyThreads(threads: Int)
    /**
     * 投机解码：[handle]（高质量档 7B）借 [draftHandle]（已加载的 1.8B）的模型当草稿，每轮猜 [nDraft] 个词元。
     * 只在贪心解码时生效（输出和不投机逐字相同），采样时不起作用。词表不一致等返回 false。
     * 释放 [draftHandle] 之前要先 [nativeDetachDraft]。
     */
    external fun nativeAttachDraft(handle: Long, draftHandle: Long, nDraft: Int): Boolean
    external fun nativeDetachDraft(handle: Long)
    /**
     * 查表投机（D-008L）：[text] 是目标语言文字（每行一句）。老挝文在模型词表里几乎按字节切、一个字要 2–3 个词元，
     * 用这张表接着猜几个词元、主模型一次批量验证，输出和不查表逐字相同（只在贪心解码时生效）。返回表里条目数。
     */
    external fun nativeSetLookupCorpus(handle: Long, text: String, nDraft: Int): Int
    external fun nativeFree(handle: Long)
}
