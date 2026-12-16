package com.offlinetranslator.app.mt

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelManager

/**
 * 看上下文的亲密程度打分小模型的 JNI 接口（见 app/src/main/cpp/intimacy_jni.cpp，推理在 intimacy_core.cpp）。
 * 和翻译模型在同一个 libtranslator_jni.so 里，共用同一份 llama.cpp。
 * 类名、方法名被 C++ 按名字找，proguard-rules.pro 里整类保留，tests/ci/check_jni_signatures.py 在发布包里核对。
 */
object IntimacyBridge {
    init {
        System.loadLibrary("translator_jni")
    }

    /**
     * 加载模型 + 线性头（w 的长度要等于模型输出维度，e5-small 是 384），返回句柄，失败返回 0。
     * 先确保 CPU 计算库已加载（[LlamaBridge.ensureInit]：计算库按手机芯片动态加载，不加载就没有可用后端）。
     */
    fun load(path: String, threads: Int, w: FloatArray, b: Float): Long {
        LlamaBridge.ensureInit()
        return nativeLoad(path, threads, w, b)
    }

    external fun nativeLoad(path: String, nThreads: Int, w: FloatArray, b: Float): Long
    /** 原始分（线性头输出）；ctx 是前面的话，按先后（只用最后 2 句）。出错返回 NaN */
    external fun nativeScore(handle: Long, text: String, ctx: Array<String>): Float
    external fun nativeFree(handle: Long)
}

/**
 * 把下载好的打分小模型装进 [ContextScorer]（App 启动时、这个模型包下载完成时各调一次，都在后台线程）。
 * - 模型没下载（或文件不在）：什么都不做；
 * - ft-meta.json 没接任何语言：不加载（省内存，反正不起作用）；
 * - 加载失败：只记日志，入口照旧只用字面打分，不影响其他功能。
 */
object ContextScorerLoader {
    private const val TAG = "ContextScorer"
    const val THREADS = 2

    @Volatile private var handle = 0L

    val loaded: Boolean get() = handle != 0L

    @Synchronized
    fun loadIfInstalled(context: Context, models: ModelManager) {
        if (handle != 0L) return
        try {
            val pack = ModelCatalog.INTIMACY_FT
            if (!models.isInstalled(pack)) return
            val meta = context.assets.open(ContextScorer.META_ASSET).bufferedReader().use { ContextScorer.parseMeta(it.readText()) }
            val file = models.findFile(pack) { it.name == meta.modelFile }
            if (file == null) {
                Log.w(TAG, "模型目录里没有 ${meta.modelFile}，不加载")
                return
            }
            if (meta.langs.isEmpty()) {
                Log.i(TAG, "ft-meta.json 没接任何语言，不加载")
                return
            }
            val t0 = SystemClock.elapsedRealtime()
            val h = IntimacyBridge.load(file.path, THREADS, meta.w, meta.b)
            if (h == 0L) {
                Log.w(TAG, "加载失败：${file.path}")
                return
            }
            handle = h
            ContextScorer.install(
                ContextScorer(ContextScorer.RawScorer { t, c -> IntimacyBridge.nativeScore(h, t, c.toTypedArray()) }, meta.langs),
            )
            Log.i(TAG, "已加载 ${file.name}（${SystemClock.elapsedRealtime() - t0} ms），接的语言：${meta.langs.keys.sorted()}")
        } catch (t: Throwable) {
            // 包括 UnsatisfiedLinkError：原生库有问题也不能拖垮 App
            Log.w(TAG, "加载出错，入口只用字面打分", t)
        }
    }
}
