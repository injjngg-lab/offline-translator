package com.offlinetranslator.app.mt

fun interface TokenCallback {
    fun onPartial(textSoFar: String)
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
        if (backendInfo.isEmpty()) backendInfo = nativeInit(nativeLibDir)
    }

    private external fun nativeInit(libDir: String): String
    external fun nativeLoad(path: String, nThreads: Int, nCtx: Int): Long
    external fun nativeGenerate(handle: Long, prompt: String, maxTokens: Int, callback: TokenCallback?): String
    external fun nativeCancel(handle: Long)
    external fun nativeFree(handle: Long)
}
