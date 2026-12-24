package com.offlinetranslator.app

import com.offlinetranslator.app.core.DeviceProfile
import org.junit.Assert.assertEquals
import org.junit.Test

/** 读提示词用几个线程：只算大核（小核会拖慢整批） */
class DeviceProfileTest {
    @Test
    fun countsOnlyFastCores() {
        // 骁龙 8 Elite：2 × 4.32GHz + 6 × 3.53GHz，全是大核
        assertEquals(8, DeviceProfile.fastCoreCount(listOf(4320000L, 4320000L) + List(6) { 3530000L }, 8))
        // 骁龙 8 Gen 3：1 × 3.3 + 3 × 3.15 + 2 × 2.96 + 2 × 2.27（小核不算）
        assertEquals(6, DeviceProfile.fastCoreCount(listOf(3300000L) + List(3) { 3150000L } + List(2) { 2960000L } + List(2) { 2270000L }, 8))
        // 4 大 4 小
        assertEquals(4, DeviceProfile.fastCoreCount(List(4) { 2400000L } + List(4) { 1800000L - 1 }, 8))
    }

    @Test
    fun fallsBackToHalfWhenFrequenciesUnreadable() {
        assertEquals(4, DeviceProfile.fastCoreCount(emptyList(), 8))
        assertEquals(1, DeviceProfile.fastCoreCount(emptyList(), 1))
        // 只读到一部分核
        assertEquals(2, DeviceProfile.fastCoreCount(listOf(3000000L, 3000000L), 4))
    }

    @Test
    fun smallTranslatorLeavesCoresForRecognition() {
        assertEquals(2, DeviceProfile.vnxThreads(6, 8))   // 8 核手机：识别和草稿同时在跑，翻译只用 2 个
        assertEquals(2, DeviceProfile.vnxThreads(4, 4))
        assertEquals(3, DeviceProfile.vnxThreads(8, 12))
        assertEquals(1, DeviceProfile.vnxThreads(1, 8))   // 不超过设置
        assertEquals(1, DeviceProfile.vnxThreads(4, 1))
        assertEquals(4, DeviceProfile.vnxPromptThreads(6, 8))
        assertEquals(2, DeviceProfile.vnxPromptThreads(4, 4))
        assertEquals(4, DeviceProfile.vnxPromptThreads(8, 12))
        assertEquals(3, DeviceProfile.vnxPromptThreads(3, 8))
        assertEquals(1, DeviceProfile.vnxPromptThreads(1, 8))
    }
}
