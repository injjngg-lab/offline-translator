package com.offlinetranslator.app.ocr

/**
 * 拍照翻译（D-001P）跑 ONNX 文字检测/识别模型的 JNI 接口（app/src/main/cpp/ocr_jni.cpp）。
 * 用 sherpa-onnx 自带的 libonnxruntime.so，不另带一份。只支持单输入单输出的 float 模型（PP-OCR 检测/识别、老挝识别都是）。
 */
object OrtBridge {
    val available: Boolean by lazy { runCatching { System.loadLibrary("ocr_jni") }.isSuccess }

    /** 返回会话句柄，失败为 0 */
    external fun nativeCreate(path: String, threads: Int): Long

    /** 跑一次：输入数据 + 形状；输出形状写进 outShape（长度 4，不足补 0）；失败返回 null */
    external fun nativeRun(handle: Long, input: FloatArray, shape: LongArray, outShape: LongArray): FloatArray?

    external fun nativeRelease(handle: Long)
}

/** 一个 ONNX 会话。run 和 close 互斥：识别还在跑时关页面，等这一次跑完再释放原生会话（审查 A2，否则原生闪退） */
class OrtModel(path: String, threads: Int) : AutoCloseable {
    // 先确认 libocr_jni.so 加载了（没编进安装包时得到 ok=false，不会 UnsatisfiedLinkError 闪退）
    private var h: Long = if (OrtBridge.available) OrtBridge.nativeCreate(path, threads) else 0L
    val ok: Boolean get() = h != 0L

    /** 返回 (数据, 形状) */
    @Synchronized
    fun run(input: FloatArray, shape: LongArray): Pair<FloatArray, LongArray>? {
        if (h == 0L) return null
        val os = LongArray(4)
        val out = OrtBridge.nativeRun(h, input, shape, os) ?: return null
        return out to os
    }

    @Synchronized
    override fun close() {
        if (h != 0L) OrtBridge.nativeRelease(h)
        h = 0L
    }
}
