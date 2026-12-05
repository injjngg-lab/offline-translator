package com.offlinetranslator.app.mt

fun interface TokenCallback {
    fun onPartial(textSoFar: String)
}

/** llama.cpp 的 JNI 接口（见 app/src/main/cpp/llama_jni.cpp） */
object LlamaBridge {
    init {
        System.loadLibrary("translator_jni")
    }

    external fun nativeLoad(path: String, nThreads: Int, nCtx: Int): Long
    external fun nativeGenerate(handle: Long, prompt: String, maxTokens: Int, callback: TokenCallback?): String
    external fun nativeCancel(handle: Long)
    external fun nativeFree(handle: Long)
}
