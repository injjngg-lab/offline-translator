package com.offlinetranslator.app

import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.OfflineTranslator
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
        assertTrue("zh-en" in ModelCatalog.VNX_DIRECTIONS)   // D-006E 普通句交原版快模型 + 专名词表
        assertFalse("zh-en" in ModelCatalog.VNX_ADULT_DIRECTIONS)   // 中→英成人句照旧混元（谁对谁做错，R37）
        assertTrue("zh-ar" in ModelCatalog.VNX_DIRECTIONS && "ar-zh" in ModelCatalog.VNX_DIRECTIONS)   // D-001A 阿拉伯语两向都不低于 1.8B
        assertTrue("ja-zh" in ModelCatalog.VNX_DIRECTIONS && "zh-ko" in ModelCatalog.VNX_DIRECTIONS)   // D-007H 日/韩↔中普通句和 1.8B 持平、快 8–13 倍
        assertTrue("zh-vi" in ModelCatalog.VNX_DIRECTIONS && "th-zh" in ModelCatalog.VNX_DIRECTIONS)   // D-008H 中→越、泰→中普通句不低于 1.8B
        assertFalse("zh-vi" in ModelCatalog.VNX_ADULT_DIRECTIONS || "th-zh" in ModelCatalog.VNX_ADULT_DIRECTIONS)   // 成人句它差，照旧混元
        assertFalse("ja-zh" in ModelCatalog.VNX_ADULT_DIRECTIONS)   // 成人句日→中明显差，照旧混元
        assertTrue(listOf("es-zh", "zh-es", "pt-zh", "zh-pt").all { it in ModelCatalog.VNX_DIRECTIONS })   // D-001SP 西葡↔中小模型不低于 1.8B
        assertFalse("es-zh" in ModelCatalog.VNX_ADULT_DIRECTIONS || "zh-pt" in ModelCatalog.VNX_ADULT_DIRECTIONS)   // 成人句照旧混元
        // D-001FD 中→法/德交小模型；法/德→中正式译文照旧混元，只给草稿
        assertTrue("zh-fr" in ModelCatalog.VNX_DIRECTIONS && "zh-de" in ModelCatalog.VNX_DIRECTIONS)
        assertFalse("fr-zh" in ModelCatalog.VNX_DIRECTIONS || "de-zh" in ModelCatalog.VNX_DIRECTIONS)
        assertTrue("fr-zh" in ModelCatalog.VNX_DRAFT_DIRECTIONS && "de-zh" in ModelCatalog.VNX_DRAFT_DIRECTIONS)
        assertTrue(listOf("id-zh", "zh-id", "tl-zh", "zh-tl").all { it in ModelCatalog.VNX_DIRECTIONS })   // D-001IT 印尼语、菲律宾语普通句
        assertTrue("ms-zh" in ModelCatalog.VNX_DIRECTIONS && "zh-ms" in ModelCatalog.VNX_DIRECTIONS)   // D-001HM 马来语意思对和 1.8B 分不开、快约 5 倍
        // 12-30 第一拨扩充语言：土意波孟乌↔中十个方向小模型口语都高于混元 1.8B
        assertTrue(listOf("tr", "it", "fa", "bn", "ur").all { "$it-zh" in ModelCatalog.VNX_DIRECTIONS && "zh-$it" in ModelCatalog.VNX_DIRECTIONS })
        assertFalse(ModelCatalog.VNX_DIRECTIONS.any { "lo" in it })   // 不含老挝语
        val packs = ModelCatalog.mtExtraPacksFor(listOf(Lang.ZH, Lang.EN)).map { it.id }
        assertEquals(ModelCatalog.VNX_PUBLISHED, ModelCatalog.MT_VNX.id in packs)
        // D-007H 起中日也用快模型，选了日语同样下载（12-22 起普通句用原版）；老挝语和中文之间没有它能翻的方向
        assertEquals(ModelCatalog.VNX_PUBLISHED, ModelCatalog.MT_VNX_BASE.id in ModelCatalog.mtExtraPacksFor(listOf(Lang.ZH, Lang.JA)).map { it.id })
        assertFalse(ModelCatalog.MT_VNX.id in ModelCatalog.mtExtraPacksFor(listOf(Lang.ZH, Lang.LO)).map { it.id })
    }

    /**
     * 12-22（字幕线日语）：成人口语微调版普通句会冒性话（イチャつかれても→被这么操、撃つ→射）→ 普通句用原版，微调版只翻成人句；
     * 原版每组有快模型方向都下载，微调版只在有成人句交给它的方向（英/越→中、中→泰，或可选的中→英）时下载。
     */
    @Test
    fun normalSentencesUseBaseModel() {
        assertEquals(ModelCatalog.MT_VNX_BASE, ModelCatalog.vnxPackFor(adult = false))
        assertEquals(ModelCatalog.MT_VNX, ModelCatalog.vnxPackFor(adult = true))
        assertTrue(ModelCatalog.MT_VNX_BASE.files.first().url.endsWith("/VoxNexus-MT-0.6B-Q4_0.gguf"))
        assertTrue(ModelCatalog.MT_VNX_BASE.id != ModelCatalog.MT_VNX.id)   // 各占一个目录，换版本清理时互不删
        if (!ModelCatalog.VNX_PUBLISHED) return
        fun ids(vararg l: Lang) = ModelCatalog.mtExtraPacksFor(l.toList()).map { it.id }
        assertTrue(ModelCatalog.MT_VNX_BASE.id in ids(Lang.ZH, Lang.JA))
        assertFalse(ModelCatalog.MT_VNX.id in ids(Lang.ZH, Lang.JA))       // 日↔中成人句走混元，不用微调版
        assertFalse(ModelCatalog.MT_VNX.id in ids(Lang.ZH, Lang.KO))
        assertTrue(ModelCatalog.MT_VNX.id in ids(Lang.ZH, Lang.EN) && ModelCatalog.MT_VNX_BASE.id in ids(Lang.ZH, Lang.EN))
        assertTrue(ModelCatalog.MT_VNX.id in ids(Lang.ZH, Lang.VI) && ModelCatalog.MT_VNX.id in ids(Lang.ZH, Lang.TH))
        assertFalse(ModelCatalog.MT_VNX_BASE.id in ids(Lang.ZH, Lang.LO))
    }

    /** D-022：成人微调版在普通句把“我爸”翻成 daddy 是外溢，非成人语境中→英改回 dad；成人语境和别的方向不动 */
    @Test
    fun englishNamesGoToHunyuan() {
        // 与 tests/adult_dialogue/prompts.en_has_name 同一批例句
        assertTrue(OfflineTranslator.hasEnName("Let's visit the Temple of Heaven tomorrow."))
        assertTrue(OfflineTranslator.hasEnName("I met John at the bar."))
        assertTrue(OfflineTranslator.hasEnName("We flew to Sydney. It was great, Sarah said."))
        assertFalse(OfflineTranslator.hasEnName("Fuck me harder, Daddy. Yes, baby!"))
        assertFalse(OfflineTranslator.hasEnName("I'm so wet. I want you inside me."))
        assertFalse(OfflineTranslator.hasEnName("Oh God, don't stop. OK? I'll come."))
        assertFalse(OfflineTranslator.hasEnName("Where is the bathroom? Thanks."))
        assertFalse(OfflineTranslator.hasEnName("I need a USB cable and an SOS kit."))
    }

    @Test
    fun plainDaddyOnlyOutsideAdultZhEn() {
        assertEquals("My dad will come to see me tomorrow.", OfflineTranslator.plainVnx("My daddy will come to see me tomorrow.", Lang.ZH, Lang.EN, adult = false))
        assertEquals("Dad, what got you so fancy?", OfflineTranslator.plainVnx("Daddy, what got you so fancy?", Lang.ZH, Lang.EN, adult = false))
        assertEquals("Yes daddy.", OfflineTranslator.plainVnx("Yes daddy.", Lang.ZH, Lang.EN, adult = true))
        assertEquals("daddy issues", OfflineTranslator.plainVnx("daddy issues", Lang.EN, Lang.ZH, adult = false))
        assertEquals("Granddaddy", OfflineTranslator.plainVnx("Granddaddy", Lang.ZH, Lang.EN, adult = false))
        // N1：越南语叫服务员“Em ơi”别译成“亲爱的”；谈情说爱的句子、成人语境照旧（与 prompts.vnx_plain 一致）
        assertEquals("你好,这里的鸡是本地产的吗?", OfflineTranslator.plainVnx("亲爱的,这里的鸡是本地产的吗?", Lang.VI, Lang.ZH, adult = false, src = "Em ơi, gà ở đây là gà ta hay gà công nghiệp?"))
        assertEquals("你好,我正在开会", OfflineTranslator.plainVnx("亲爱的,我正在开会", Lang.VI, Lang.ZH, adult = false, src = "alo em ơi anh đang họp"))
        assertEquals("亲爱的,我非常想念你", OfflineTranslator.plainVnx("亲爱的,我非常想念你", Lang.VI, Lang.ZH, adult = false, src = "Em ơi, anh nhớ em lắm"))
        assertEquals("亲爱的,过来", OfflineTranslator.plainVnx("亲爱的,过来", Lang.VI, Lang.ZH, adult = true, src = "Em ơi, lại đây"))
        assertEquals("亲爱的,过来", OfflineTranslator.plainVnx("亲爱的,过来", Lang.VI, Lang.ZH, adult = false))
    }
}
