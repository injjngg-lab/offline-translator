package com.offlinetranslator.app.asr

import java.io.File

/**
 * 识别模型（sherpa-onnx / onnxruntime）的省电设置（R103，D-005S）。
 *
 * onnxruntime 的多线程默认“空转等活”：每算完一步，帮忙的线程不睡，原地转一会儿等下一步，
 * 延迟低一点，但处理器一直被占着（官方文档：session.intra_op.allow_spinning，关掉可明显减少处理器占用）。
 * 云端量尺 2f6fccf 上一来一回说话 3 分钟：识别本线程处理器 87 秒，整个进程 314 秒，多出来的大多在帮忙线程上。
 * 识别结果逐位不变（只改等活方式，不改计算），只可能慢一点点——用整链路时间线和速度门禁核对。
 *
 * sherpa-onnx 2.0.4 支持 provider = "cpu:<配置文件>"，文件里 SessionConfig. 开头的键原样交给 onnxruntime。
 */
object OrtTuning {
    /** 关掉空转（默认关；量出来变慢太多就改回 false） */
    @Volatile var noSpin = true

    const val FILE = "ort-nospin.cfg"
    private const val TEXT = "SessionConfig.session.intra_op.allow_spinning=0\nSessionConfig.session.inter_op.allow_spinning=0\n"

    @Volatile private var path: String? = null

    /** 给 sherpa 的 provider 字符串 */
    fun provider(dir: File): String {
        if (!noSpin) return "cpu"
        path?.let { return "cpu:$it" }
        return runCatching {
            val f = File(dir, FILE)
            if (!f.exists() || f.readText() != TEXT) f.writeText(TEXT)
            f.path.also { path = it }
        }.map { "cpu:$it" }.getOrDefault("cpu")
    }
}
