package com.offlinetranslator.app.mt

import java.io.File

/** 译文变长时回调（完整字符）；返回 false 停止这次翻译 */
fun interface TextCallback {
    fun onText(textSoFar: String): Boolean
}

/**
 * VoxNexus-MT-0.6B 翻译小模型的 JNI 接口（见 app/src/main/cpp/vnx_jni.cpp，D-010L 标准档提速）。
 * 运行库整套静态编进 libvnx_jni.so、符号隐藏，和混元用的 llama.cpp 互不干扰。
 * arm64 编了两版：通用版（要求 dotprod 指令）和新芯片版（再加 i8mm，排查清单 N3），按 cpuinfo 挑；
 * 老芯片（没有 dotprod）上 [available] 为 false，不加载本库，照旧全用混元。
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
        // N3：有 i8mm 的新芯片先试新芯片版（同样的 JNI 函数，只是矩阵乘用新指令），加载不了再用通用版
        cpuOk && ((abi.startsWith("arm64") && cpuHas("i8mm") && runCatching { System.loadLibrary("vnx_jni_i8mm") }.isSuccess.also { if (it) variant = "i8mm" }) ||
            runCatching { System.loadLibrary("vnx_jni") }.isSuccess.also { if (it) variant = "dotprod" })
    }

    /** 实际加载的是哪一版（诊断、自测里看）：i8mm / dotprod / 空 = 没加载 */
    @Volatile var variant: String = ""
        private set

    /** /proc/cpuinfo 的 Features 里有没有 [flag] */
    internal fun cpuHas(flag: String, cpuinfo: String? = runCatching { File("/proc/cpuinfo").readText() }.getOrNull()): Boolean =
        cpuinfo?.lineSequence()?.filter { it.startsWith("Features") }?.any { flag in it.split(Regex("\\s+")) } == true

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
    external fun nativeCancel(handle: Long)
    external fun nativeFree(handle: Long)
}
