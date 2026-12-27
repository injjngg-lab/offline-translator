package com.offlinetranslator.app.asr

/** TinyASR 的 JNI 接口（见 app/src/main/cpp/tiny_jni.cpp）。同一个句柄不能同时在两个线程上用，SpeechRecognizer 的锁保证这一点 */
object TinyBridge {
    /** 库在不在（第一次访问时加载） */
    val available: Boolean by lazy { runCatching { System.loadLibrary("tiny_jni") }.isSuccess }

    /** 返回句柄，失败为 0 */
    external fun nativeLoad(model: String, vad: String, threads: Int): Long
    /** 每行一个片段数组的 JSON（UTF-8），失败为 null；[context] = 逗号隔开的偏向词（我的词表），null 不偏向 */
    external fun nativeDecode(handle: Long, samples: FloatArray, lang: String, context: String?): ByteArray?
    external fun nativeFree(handle: Long)
}
