package com.offlinetranslator.app

import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.VnxBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** D-010L：VoxNexus 翻译小模型只在支持 dotprod 的 CPU 上加载；只翻表里的方向；没转存前不下载 */
class VnxBridgeTest {
    @Test
    fun dotprodDetectedFromCpuinfo() {
        val sd8 = "processor\t: 0\nFeatures\t: fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp cpuid asimdrdm lrcpc dcpop asimddp\n"
        val old = "processor\t: 0\nFeatures\t: fp asimd evtstrm aes pmull sha1 sha2 crc32 cpuid\n"
        assertTrue(VnxBridge.cpuHasDotprod(sd8))
        assertFalse(VnxBridge.cpuHasDotprod(old))
        assertFalse(VnxBridge.cpuHasDotprod(null))
    }

    @Test
    fun directionsAndPacks() {
        assertTrue("en-zh" in ModelCatalog.VNX_DIRECTIONS)
        assertTrue("zh-ar" in ModelCatalog.VNX_DIRECTIONS && "ar-zh" in ModelCatalog.VNX_DIRECTIONS)   // D-001A 阿拉伯语两向都不低于 1.8B
        assertTrue("ja-zh" in ModelCatalog.VNX_DIRECTIONS && "zh-ko" in ModelCatalog.VNX_DIRECTIONS)   // D-007H 日/韩↔中普通句和 1.8B 持平、快 8–13 倍
        assertTrue("zh-vi" in ModelCatalog.VNX_DIRECTIONS && "th-zh" in ModelCatalog.VNX_DIRECTIONS)   // D-008H 中→越、泰→中普通句不低于 1.8B
        assertFalse("zh-vi" in ModelCatalog.VNX_ADULT_DIRECTIONS || "th-zh" in ModelCatalog.VNX_ADULT_DIRECTIONS)   // 成人句它差，照旧混元
        assertFalse("ja-zh" in ModelCatalog.VNX_ADULT_DIRECTIONS)   // 成人句日→中明显差，照旧混元
        assertFalse(ModelCatalog.VNX_DIRECTIONS.any { "lo" in it })   // 不含老挝语
        val packs = ModelCatalog.mtExtraPacksFor(listOf(Lang.ZH, Lang.EN)).map { it.id }
        assertEquals(ModelCatalog.VNX_PUBLISHED, ModelCatalog.MT_VNX.id in packs)
        // D-007H 起中日也用快模型，选了日语同样下载；老挝语和中文之间没有它能翻的方向
        assertEquals(ModelCatalog.VNX_PUBLISHED, ModelCatalog.MT_VNX.id in ModelCatalog.mtExtraPacksFor(listOf(Lang.ZH, Lang.JA)).map { it.id })
        assertFalse(ModelCatalog.MT_VNX.id in ModelCatalog.mtExtraPacksFor(listOf(Lang.ZH, Lang.LO)).map { it.id })
    }
}
