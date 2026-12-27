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
 * 把下载好的打分小模型装进 [ContextScorer]（App 启动时、任何一个打分模型包下载完成时各调一次，都在后台线程）。
 * D-010 起可能有几个模型（ft-meta.json 的 models：默认那份英泰老挝中共用，"javi" 越南语专用），每个用到的模型各加载一次：
 * - 模型包没下载（或文件不在）：那个模型不加载，用它的语言入口照旧只用字面打分；
 * - ft-meta.json 没接任何语言：不加载（省内存，反正不起作用）；
 * - 加载失败：只记日志，不影响其他功能；
 * - 已加载的不重复加载；之后再下载完另一个包，再调一次就把它补上，重新装一份 [ContextScorer]。
 */
object ContextScorerLoader {
    private const val TAG = "ContextScorer"
    /**
     * 打分线程数（D-012 提速）：原来固定 2；打分时翻译还在等它的结果（成人语境决定提示词），大核空着，
     * 改成大核数、2 到 4 个。线程数不改分数（本机 491 句越南台词 2/4 线程原始分完全一样）；
     * 本机同程序裸跑每句：越南 e5-base 26.6→17.1 ms（−36%），默认 e5-small 11.2→8.0 ms（−29%）。
     */
    val THREADS: Int by lazy { com.offlinetranslator.app.core.DeviceProfile.fastCores().coerceIn(2, 4) }

    /** 模型名 → 句柄 */
    private val handles = LinkedHashMap<String, Long>()

    val loaded: Boolean get() = synchronized(this) { handles.isNotEmpty() }

    /** 模型的 GGUF 文件名 → 它所在的模型包（和 ModelCatalog 里的 fileName 一致） */
    fun packFor(file: String): com.offlinetranslator.app.model.ModelPack? =
        ModelCatalog.INTIMACY_PACKS.firstOrNull { p -> p.files.any { it.fileName == file } }

    @Synchronized
    fun loadIfInstalled(context: Context, models: ModelManager) {
        try {
            val meta = context.assets.open(ContextScorer.META_ASSET).bufferedReader().use { ContextScorer.parseMeta(it.readText()) }
            if (meta.langs.isEmpty()) {
                Log.i(TAG, "ft-meta.json 没接任何语言，不加载")
                return
            }
            var added = false
            for (name in meta.usedModels) {
                if (name in handles) continue
                val spec = meta.models.getValue(name)
                val pack = packFor(spec.file)
                if (pack == null) {
                    Log.w(TAG, "${spec.file} 不属于任何模型包，不加载")
                    continue
                }
                if (!models.isInstalled(pack)) continue
                val file = models.findFile(pack) { it.name == spec.file }
                if (file == null) {
                    Log.w(TAG, "模型目录里没有 ${spec.file}，不加载")
                    continue
                }
                val t0 = SystemClock.elapsedRealtime()
                val h = IntimacyBridge.load(file.path, THREADS, spec.w, spec.b)
                if (h == 0L) {
                    Log.w(TAG, "加载失败：${file.path}")
                    continue
                }
                handles[name] = h
                added = true
                Log.i(TAG, "已加载 ${file.name}（${SystemClock.elapsedRealtime() - t0} ms），用它的语言：" +
                    meta.langs.filterValues { it.model == name }.keys.sorted())
            }
            if (!added) return
            val raws = handles.mapValues { (_, h) ->
                ContextScorer.RawScorer { t, c -> IntimacyBridge.nativeScore(h, t, c.toTypedArray()) }
            }
            ContextScorer.install(ContextScorer(raws, meta.langs))
            Log.i(TAG, "接上的语言：${meta.langs.filterValues { it.model in raws }.keys.sorted()}")
        } catch (t: Throwable) {
            // 包括 UnsatisfiedLinkError：原生库有问题也不能拖垮 App
            Log.w(TAG, "加载出错，入口只用字面打分", t)
        }
    }
}
