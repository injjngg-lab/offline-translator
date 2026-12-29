package com.offlinetranslator.app

import com.offlinetranslator.app.core.ThermalGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 提前防热（D-010S）：发热预报到 0.7 就算快热了；读不到（NaN）不算 */
class ThermalGuardTest {
    @Test fun headroomThreshold() {
        assertFalse(ThermalGuard.isWarm(Float.NaN))
        assertFalse(ThermalGuard.isWarm(0.5f))
        assertTrue(ThermalGuard.isWarm(0.7f))
        assertTrue(ThermalGuard.isWarm(1.1f))
    }
}
