package com.offlinetranslator.app.core

import android.content.Context
import android.os.Build
import android.os.PowerManager

/**
 * 发热时自动降档（清单 D2，R103，D-005S；12-28 改成提前防热，D-010S）。
 *
 * 原来：听安卓的发热状态，热到“中等”起草稿从每 0.5 秒放慢到 1 秒。但 b70b46e 真机用户觉得烫时系统报的状态一直是 0（正常），
 * 降档从没触发；放慢刷新用户也不要。现在（用户 12-28“可以就这样”）：
 *  - 提前：除了发热状态到“轻微”，还看安卓的发热预报（PowerManager.getThermalHeadroom，安卓 11 起，1.0 = 要开始限流），
 *    10 秒后的预报到 [WARM_HEADROOM] 就动作；
 *  - 动作：英语吵时的草稿只用小模型（不再请 Nano 核对），刷新照旧 0.5 秒；正式识别和正式译文不变。
 * 凉下来自动恢复。进出状态记进诊断记录（thermal 行）。
 */
object ThermalGuard {
    /** 当前发热状态：0 正常，1 轻微，2 中等，3 严重……（安卓 10 以下一直 0） */
    @Volatile var status: Int = 0
        private set

    /** 最近一次读到的 10 秒后发热预报（NaN = 读不到） */
    @Volatile var headroom: Float = Float.NaN
        private set

    /** 测试用：强制当成某个发热状态（null = 用系统的） */
    @Volatile var forced: Int? = null

    private const val LIGHT = 1      // PowerManager.THERMAL_STATUS_LIGHT
    /** 预报到这个数就提前动作（1.0 = 系统要开始限流） */
    const val WARM_HEADROOM = 0.7f
    /** 预报接口一秒内多读会返回 NaN，隔这么久读一次 */
    private const val POLL_MS = 5_000L

    private var pm: PowerManager? = null
    @Volatile private var polledAt = 0L
    @Volatile private var wasWarm = false

    fun start(context: Context) {
        if (Build.VERSION.SDK_INT < 29) return
        runCatching {
            val p = context.getSystemService(PowerManager::class.java) ?: return
            pm = p
            status = p.currentThermalStatus
            p.addThermalStatusListener(context.mainExecutor) { s ->
                if (s != status) com.offlinetranslator.app.diag.DiagJournal.record("thermal", mapOf("status" to s, "was" to status))
                status = s
            }
        }
    }

    private fun now(): Int = forced ?: status

    private fun pollHeadroom(): Float {
        val p = pm ?: return Float.NaN
        if (Build.VERSION.SDK_INT < 30) return Float.NaN
        val t = System.currentTimeMillis()
        if (t - polledAt >= POLL_MS) {
            polledAt = t
            headroom = runCatching { p.getThermalHeadroom(10) }.getOrDefault(Float.NaN)
        }
        return headroom
    }

    /** 手机快热了（发热状态到“轻微”，或 10 秒后的预报到 [WARM_HEADROOM]）：草稿只用小模型 */
    fun warm(): Boolean {
        val f = forced
        val w = if (f != null) f >= LIGHT else status >= LIGHT || isWarm(pollHeadroom())
        if (w != wasWarm) {
            wasWarm = w
            com.offlinetranslator.app.diag.DiagJournal.record("thermal", mapOf("warm" to w, "status" to now(), "headroom" to headroom.takeUnless { it.isNaN() }?.toDouble()))
        }
        return w
    }

    /** 预报数字算不算“快热了”（单元测试用） */
    fun isWarm(headroom: Float): Boolean = !headroom.isNaN() && headroom >= WARM_HEADROOM

    /** 是不是在降档 */
    fun throttling(): Boolean = warm()

    /** 实验用（会撤回） */
    fun draftStepFactor(): Int = if (now() >= 2) 2 else 1
}
