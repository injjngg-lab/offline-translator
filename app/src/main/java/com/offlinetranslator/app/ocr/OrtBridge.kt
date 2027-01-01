package com.offlinetranslator.app.ocr

/**
 * 拍照翻译（D-001P）跑 ONNX 文字检测/识别模型的 JNI 接口（app/src/main/cpp/ocr_jni.cpp）。
 * 用 sherpa-onnx 自带的 libonnxruntime.so，不另带一份。
 * 单输入单输出的 float 模型（PP-OCR 检测/识别、老挝识别）用 [nativeRun]；中文标点模型（asr/ZhPunct）吃词元编号，用 [nativeRunTokens]。
 */
object OrtBridge {
    val available: Boolean by lazy { runCatching { System.loadLibrary("ocr_jni") }.isSuccess }

    /** 返回会话句柄，失败为 0 */
    external fun nativeCreate(path: String, threads: Int): Long

    /** 跑一次：输入数据 + 形状；输出形状写进 outShape（长度 4，不足补 0）；失败返回 null */
    external fun nativeRun(handle: Long, input: FloatArray, shape: LongArray, outShape: LongArray): FloatArray?

    /** 词元类模型：输入 int32 的 [1, n] 词元编号和 [1] 长度，输出 float；其余同 [nativeRun] */
    external fun nativeRunTokens(handle: Long, ids: IntArray, outShape: LongArray): FloatArray?

    /**
     * 朗读模型（tts/OrtTts）：按名字喂多个输入。kinds 里 0 = float（datas 放 FloatArray），1 = int64（datas 放 LongArray）；
     * outName 为空取第一个输出，输出必须是 float；其余同 [nativeRun]
     */
    external fun nativeRunNamed(
        handle: Long, names: Array<String>, kinds: IntArray, datas: Array<Any>, shapes: Array<LongArray>, outName: String?, outShape: LongArray,
    ): FloatArray?

    /** 同 [nativeRunNamed]，一次取多个输出；outShapes 长度 = 4 × 输出个数 */
    external fun nativeRunMulti(
        handle: Long, names: Array<String>, kinds: IntArray, datas: Array<Any>, shapes: Array<LongArray>, outNames: Array<String>, outShapes: LongArray,
    ): Array<FloatArray>?

    /** 声音特征类模型（“说完没有”）：输入 float 的 [1, 帧数, dim] 特征和 int64 的 [1] 帧数，输出 float；其余同 [nativeRun] */
    external fun nativeRunFeats(handle: Long, feats: FloatArray, dim: Int, outShape: LongArray): FloatArray?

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

    /** 词元编号进、每个词元的分数出，返回 (数据, 形状) */
    @Synchronized
    fun runTokens(ids: IntArray): Pair<FloatArray, LongArray>? {
        if (h == 0L || ids.isEmpty()) return null
        val os = LongArray(4)
        val out = OrtBridge.nativeRunTokens(h, ids, os) ?: return null
        return out to os
    }

    /** 按名字喂多个输入（FloatArray 或 LongArray），返回 (数据, 形状)；朗读模型用 */
    @Synchronized
    fun runNamed(inputs: List<Triple<String, Any, LongArray>>, outName: String? = null): Pair<FloatArray, LongArray>? {
        if (h == 0L || inputs.isEmpty()) return null
        val os = LongArray(4)
        val out = OrtBridge.nativeRunNamed(
            h, Array(inputs.size) { inputs[it].first }, IntArray(inputs.size) { if (inputs[it].second is LongArray) 1 else 0 },
            Array(inputs.size) { inputs[it].second }, Array(inputs.size) { inputs[it].third }, outName, os,
        ) ?: return null
        return out to os
    }

    /** 按名字喂多个输入、取多个输出；返回每个输出的 (数据, 形状)。形状固定给 8 格，不足的补 0；整数输出也按 float 交回 */
    @Synchronized
    fun runMulti(inputs: List<Triple<String, Any, LongArray>>, outNames: List<String>): List<Pair<FloatArray, LongArray>>? {
        if (h == 0L || inputs.isEmpty() || outNames.isEmpty()) return null
        val os = LongArray(8 * outNames.size)
        val out = OrtBridge.nativeRunMulti(
            h, Array(inputs.size) { inputs[it].first }, IntArray(inputs.size) { if (inputs[it].second is LongArray) 1 else 0 },
            Array(inputs.size) { inputs[it].second }, Array(inputs.size) { inputs[it].third }, outNames.toTypedArray(), os,
        ) ?: return null
        if (out.size != outNames.size) return null
        return out.indices.map { out[it] to os.copyOfRange(it * 8, it * 8 + 8) }
    }

    /** 声音特征进（每帧 [dim] 个数，一帧接一帧），返回 (数据, 形状) */
    @Synchronized
    fun runFeats(feats: FloatArray, dim: Int): Pair<FloatArray, LongArray>? {
        if (h == 0L || feats.size < dim) return null
        val os = LongArray(4)
        val out = OrtBridge.nativeRunFeats(h, feats, dim, os) ?: return null
        return out to os
    }

    @Synchronized
    override fun close() {
        if (h != 0L) OrtBridge.nativeRelease(h)
        h = 0L
    }
}
