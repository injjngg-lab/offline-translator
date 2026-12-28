package com.offlinetranslator.app.core

import android.content.Context
import android.os.Build
import android.os.PowerManager

/**
 * 发热时自动降档（清单 D2，R103，D-005S）：听安卓的发热状态（PowerManager.addThermalStatusListener，安卓 10 起），
 * 手机热到“中等”（THERMAL_STATUS_MODERATE）起，边说边出的草稿从每 0.5 秒重认一次放慢到每 1 秒一次——
 * 草稿是连续对话里最反复的计算（同一段话被重认好几遍），放慢一半能少一大块；停顿后的正式识别和正式译文不受影响。
 * 凉下来（回到“轻微”及以下）自动恢复。状态变化记进诊断记录（thermal 行）。
 * 以前只有诊断包读一次发热状态，平时不看。
 */
object ThermalGuard {
    /** 当前发热状态：0 正常，1 轻微，2 中等，3 严重……（安卓 10 以下一直 0） */
    @Volatile var status: Int = 0
        private set

    /** 测试用：强制当成某个发热状态（null = 用系统的） */
    @Volatile var forced: Int? = null

    private const val MODERATE = 2   // PowerManager.THERMAL_STATUS_MODERATE

    fun start(context: Context) {
        if (Build.VERSION.SDK_INT < 29) return
        runCatching {
            val pm = context.getSystemService(PowerManager::class.java) ?: return
            status = pm.currentThermalStatus
            pm.addThermalStatusListener(context.mainExecutor) { s ->
                if (s != status) com.offlinetranslator.app.diag.DiagJournal.record("thermal", mapOf("status" to s, "was" to status))
                status = s
            }
        }
    }

    private fun now(): Int = forced ?: status

    /** 草稿间隔放大几倍：中等发热起 2 倍（0.5 秒 → 1 秒） */
    fun draftStepFactor(): Int = if (now() >= MODERATE) 2 else 1

    /** 是不是在降档 */
    fun throttling(): Boolean = now() >= MODERATE
}
