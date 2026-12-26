package com.offlinetranslator.app.core

import android.app.ActivityManager
import android.content.Context

/** 手机内存信息与按内存推荐的离线模型档位 */
object DeviceProfile {
    private const val GIB = 1024L * 1024 * 1024

    /**
     * 判定“12GB 手机”的门槛。系统报告的总内存（MemoryInfo.totalMem）会扣掉内核、显存等预留，
     * 标称 12GB 的手机通常只报 11.xGiB，所以按 11GiB 判断；标称 8GB 的手机约 7.xGiB，不会误判。
     */
    const val HIGH_TIER_MIN_TOTAL_BYTES = 11L * GIB

    private fun memoryInfo(context: Context): ActivityManager.MemoryInfo? = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    }.getOrNull()

    /** 总内存（字节），取不到返回 0 */
    fun totalMemBytes(context: Context): Long = memoryInfo(context)?.totalMem ?: 0L

    /** 当前可用内存（字节），取不到返回 -1 */
    fun availMemBytes(context: Context): Long = memoryInfo(context)?.availMem ?: -1L

    /** 系统是否已经报内存紧张（开始杀后台了） */
    fun lowMemory(context: Context): Boolean = memoryInfo(context)?.lowMemory ?: false

    fun formatGb(bytes: Long): String = "%.1f".format(bytes.toDouble() / GIB)

    /**
     * 大核个数：最高频率不低于最快那颗 75% 的核。读提示词是一批 token 一起算、吃算力，
     * 用上全部大核能快一倍左右；小核会拖慢整批（各线程要互相等），所以不算进来。
     * 读不到频率时按总核数的一半估计。
     */
    fun fastCores(): Int {
        val n = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val freqs = (0 until n).mapNotNull { i ->
            runCatching {
                java.io.File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong()
            }.getOrNull()
        }
        return fastCoreCount(freqs, n)
    }

    /** [fastCores] 的计算部分（单元测试用） */
    fun fastCoreCount(maxFreqs: List<Long>, cores: Int): Int {
        val top = maxFreqs.maxOrNull()
        val n = if (top == null || top <= 0 || maxFreqs.size < cores) (cores / 2)
        else maxFreqs.count { it * 4 >= top * 3 }
        return n.coerceIn(1, minOf(cores, 8).coerceAtLeast(1))
    }

    /**
     * 翻译小模型（VoxNexus）用几个线程（D-012E）：核数的四分之一，至少 2 个，不超过设置里的线程数 [setting]。
     * 它翻译时正式识别、草稿识别多半也在跑。计算库的各线程每一步都空转着互相等，总线程一超过核数，
     * 只要一个线程没排上，其余全部干等：12-25 真机上平时 0.1～0.4 秒的句子
     * 有 9 次拖到 1～3.4 秒，还把同时在跑的识别从 1.4 秒拖到 2.3～3.1 秒。
     * 云端 4 核、识别占 3 核时：翻译 4 线程一句约 10 秒，2 线程 0.3 秒，识别那边还快七成。
     */
    fun vnxThreads(setting: Int, cores: Int): Int = maxOf(2, cores / 4).coerceAtMost(minOf(setting, cores).coerceAtLeast(1))

    /**
     * 同上，读原文（编码）那一步用几个：核数的一半，最多 4 个、不少于 [vnxThreads]。这一步很短，多给两个线程，
     * 没人抢核时每句快一到两成，抢核时不变慢；运行库作者给手机的建议也是出字 2、读原文 4。
     */
    fun vnxPromptThreads(setting: Int, cores: Int): Int =
        maxOf(vnxThreads(setting, cores), (cores / 2).coerceAtMost(4).coerceAtMost(minOf(setting, cores).coerceAtLeast(1)))
}

/**
 * 默认档位：一律快速档（标准档）。用户 12-22：“默认使用快速模式”——原来按内存 12GB 以上推荐高质量档，
 * 高质量档要用户自己到“模型管理”里选。
 */
@Suppress("UNUSED_PARAMETER")
fun recommendedTier(context: Context): QualityTier = QualityTier.STANDARD
