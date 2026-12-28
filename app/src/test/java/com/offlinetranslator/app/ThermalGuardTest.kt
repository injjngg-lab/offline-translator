package com.offlinetranslator.app

import com.offlinetranslator.app.core.ThermalGuard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** 草稿节拍：平时 0.5 秒；手机中等发热、或草稿在用大一号模型（英语小声/吵时的 Nano，用户 12-28 真机发热）时 1 秒 */
class ThermalGuardTest {
    @After fun reset() { ThermalGuard.forced = null; ThermalGuard.heavyDraft = false }

    @Test
    fun draftStep() {
        ThermalGuard.forced = 0
        assertEquals(1, ThermalGuard.draftStepFactor())
        ThermalGuard.heavyDraft = true
        assertEquals(2, ThermalGuard.draftStepFactor())
        ThermalGuard.heavyDraft = false
        ThermalGuard.forced = 2
        assertEquals(2, ThermalGuard.draftStepFactor())
    }
}
