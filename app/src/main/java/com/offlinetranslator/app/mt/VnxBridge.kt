package com.offlinetranslator.app.mt

import java.io.File

/** 译文变长时回调（完整字符）；返回 false 停止这次翻译 */
fun interface TextCallback {
    fun onText(textSoFar: String): Boolean
}

/**
 * VoxNexus-MT-0.6B 翻译小模型的 JNI 接口（见 app/src/main/cpp/vnx_jni.cpp，D-010L 标准档提速）。
 * 运行库整套静态编进 libvnx_jni.so、符号隐藏，和混元用的 llama.cpp 互不干扰。
 * 计算部分只编了一个 arm64 版本（要求 dotprod 指令），老芯片上 [available] 为 false，不加载本库，照旧全用混元。
 */
object VnxBridge {
    /** 能不能用：库在、CPU 支持（第一次访问时判断并加载库） */
    val available: Boolean by lazy {
        val abi = android.os.Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
        val cpuOk = when {
            abi.startsWith("arm64") -> cpuHasDotprod()
            abi.startsWith("x86") -> true   // 模拟器：编的是不用 AVX 的通用版本
            else -> false
        }
        cpuOk && runCatching { System.loadLibrary("vnx_jni") }.isSuccess
    }

    /** /proc/cpuinfo 的 Features 里有 asimddp（ARMv8.2 dotprod）才行 */
    internal fun cpuHasDotprod(cpuinfo: String? = runCatching { File("/proc/cpuinfo").readText() }.getOrNull()): Boolean =
        cpuinfo?.lineSequence()?.filter { it.startsWith("Features") }?.any { "asimddp" in it.split(Regex("\\s+")) } == true

    external fun nativeVersion(): String
    /** 返回句柄，失败为 0 */
    external fun nativeLoad(path: String, nThreads: Int, nThreadsBatch: Int): Long
    /**
     * 返回译文；失败或被取消为 null。语言用两字母代码（zh/en/th/vi …）。
     * [prefix]：译文已知的开头（[text] 里前文那部分的译文，D-002N），直接给模型、不重新译，返回和回调的译文里都不含它；没有传 null。
     */
    external fun nativeTranslate(handle: Long, text: String, source: String, target: String, prefix: String?, callback: TextCallback?): String?
    /**
     * I2（D-038L）：边说边出的草稿译文。和 [nativeTranslate] 一样带 [prefix]（已上屏的译文），但只返回原文到目前为止撑得住的那截：
     * 解码时看第 3 层交叉注意力，某个词主要看的是原文最后 [frames] 个词元（后面的话还可能改它）就停（AlignAtt）。失败为 null。
     */
    external fun nativeTranslateAligned(handle: Long, text: String, source: String, target: String, prefix: String?, frames: Int): String?
    external fun nativeCancel(handle: Long)
    external fun nativeFree(handle: Long)
}
