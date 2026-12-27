package com.offlinetranslator.app.tts

/**
 * 传给 sherpa-onnx OfflineTts.generateWithConfigAndCallback 的回调。
 *
 * sherpa-onnx 的 JNI 用 GetMethodID(cls, "invoke", "([F)Ljava/lang/Integer;") 查找回调方法。
 * 显式类重写泛型 Function1<FloatArray, Int>.invoke 时，Kotlin 会生成这个签名；
 * lambda / 函数引用编译后只有 invoke(Object)Object，在真机发布版上会因找不到方法而 SIGABRT。
 * proguard-rules.pro 里保留了本类的 invoke，防止被 R8 改名或内联掉。
 *
 * [onChunk] 返回 true 继续生成，false 停止。
 */
class AudioChunkCallback(private val onChunk: (FloatArray) -> Boolean) : (FloatArray) -> Int {
    override fun invoke(samples: FloatArray): Int = if (onChunk(samples)) 1 else 0
}
