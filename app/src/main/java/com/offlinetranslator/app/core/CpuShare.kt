package com.offlinetranslator.app.core

/**
 * 识别和翻译分处理器（D-013E）：记着正在跑的识别一共用几个线程，告诉混元等 llama.cpp 翻译模型，让它只用剩下的核
 * （见 TranslatorEngine::share_threads，每出一个词元调一次，识别一结束马上恢复）。
 * 计算库的线程每一步都空转着互相等，总线程超过核数时少一个没排上就全体干等：
 * 云端 4 核、识别占 3 核时，混元一句 19.7 秒 → 1.0 秒；没有识别时线程数不变，译文逐字不变。
 * 识别在跑时再多空出一个核给收音、界面和草稿（D-001D）。
 */
object CpuShare {
    private var busy = 0

    /** 翻译库加载后才设（没加载时不必通知，也避免识别这边把翻译库带起来） */
    private var sink: ((Int) -> Unit)? = null

    @Synchronized
    fun attach(notify: (Int) -> Unit) {
        sink = notify
        notify(busy)
    }

    /** 跑一次识别，期间占用 [threads] 个线程；几次识别同时跑就相加 */
    inline fun <T> recognizing(threads: Int, block: () -> T): T {
        change(threads)
        try {
            return block()
        } finally {
            change(-threads)
        }
    }

    @PublishedApi
    @Synchronized
    internal fun change(delta: Int) {
        busy = (busy + delta).coerceAtLeast(0)
        sink?.invoke(busy)
    }
}
