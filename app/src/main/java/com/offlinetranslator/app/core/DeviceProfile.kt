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
}

/** 按手机总内存推荐档位：标称 12GB 及以上用高质量档，否则标准档 */
fun recommendedTier(context: Context): QualityTier =
    if (DeviceProfile.totalMemBytes(context) >= DeviceProfile.HIGH_TIER_MIN_TOTAL_BYTES) QualityTier.HIGH
    else QualityTier.STANDARD
