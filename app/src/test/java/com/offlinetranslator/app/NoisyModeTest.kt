package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelPack
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R125 对话页“嘈杂环境”开关（用户 12-30：“做好，别逻辑，调用错了”）：
 * 每种语言、每个档位，开关打开时正式识别到底调到哪个模型；大号用不了、没下载时退到哪；下载清单和内存保留跟不跟着开关走。
 */
class NoisyModeTest {
    @After fun reset() { ModelCatalog.cohere2bBroken = false; ModelCatalog.noisyMode = false }

    private val all: (ModelPack) -> Boolean = { true }
    private val big = ModelCatalog.ASR_EN_COHERE.id
    private val nano = ModelCatalog.ASR_EN_COHERE_NANO.id

    /** 只有量过“吵时明显更准、安静不更差”的语言才换：英/韩/越大号 Cohere；其余语言开关不换模型（照常自动选） */
    @Test
    fun everyLanguageEveryTier() {
        val want = mapOf(Lang.EN to big, Lang.KO to big, Lang.VI to big)
        for (t in QualityTier.entries) for (l in Lang.entries) {
            assertEquals("$l $t", want[l], ModelCatalog.noisyModePackFor(l, t, all)?.id)
        }
    }

    /** 大号在这台手机加载崩过：英语退 Nano，韩/越不换（Nano 吵时不比它们现用的快模型准） */
    @Test
    fun bigBrokenFallsBack() {
        ModelCatalog.cohere2bBroken = true
        for (t in QualityTier.entries) {
            assertEquals(nano, ModelCatalog.noisyModePackFor(Lang.EN, t, all)?.id)
            assertNull(ModelCatalog.noisyModePackFor(Lang.KO, t, all))
            assertNull(ModelCatalog.noisyModePackFor(Lang.VI, t, all))
        }
    }

    /** 大号还没下载完：英语先用已装好的 Nano；都没装时不换（照常自动选，不会没模型可用） */
    @Test
    fun notInstalledFallsBack() {
        val onlyNano: (ModelPack) -> Boolean = { it.id == nano }
        assertEquals(nano, ModelCatalog.noisyModePackFor(Lang.EN, QualityTier.STANDARD, onlyNano)?.id)
        assertNull(ModelCatalog.noisyModePackFor(Lang.KO, QualityTier.STANDARD, onlyNano))
        val none: (ModelPack) -> Boolean = { false }
        for (l in Lang.entries) assertNull(ModelCatalog.noisyModePackFor(l, QualityTier.STANDARD, none))
    }

    /** 开着才把大号放进默认下载清单和换语言时保留的清单；关着中文↔韩语这对不下 2 GB 的大号 */
    @Test
    fun downloadAndKeepFollowSwitch() {
        val pair = listOf(Lang.ZH, Lang.KO)
        val t = QualityTier.STANDARD
        ModelCatalog.noisyMode = false
        assertFalse(ModelCatalog.defaultExtrasFor(false, pair, t, all).any { it.id == big })
        assertFalse(ModelCatalog.keepPacksFor(pair, t, all).any { it.id == big })
        ModelCatalog.noisyMode = true
        assertTrue(ModelCatalog.defaultExtrasFor(false, pair, t, all).any { it.id == big })
        assertTrue(ModelCatalog.keepPacksFor(pair, t, all).any { it.id == big })
        // 大号用不了的手机不去下它
        ModelCatalog.cohere2bBroken = true
        assertFalse(ModelCatalog.defaultExtrasFor(false, pair, t, all).any { it.id == big })
        // 不影响“缺了就不能对话”的必需清单（开关开着也不会把用户带去模型页）
        ModelCatalog.cohere2bBroken = false
        assertEquals(
            ModelCatalog.packsFor(pair, "", t).map { it.id },
            run { ModelCatalog.noisyMode = false; ModelCatalog.packsFor(pair, "", t).map { it.id } },
        )
    }

    /** 关着时英语吵的时候定稿用 Nano（用户 12-30“吵的时候 nano…打开嘈杂开关用大号”），开着才用大号 */
    @Test
    fun offUsesNanoForNoisyEnglish() {
        assertTrue(ModelCatalog.NOISY_OFF_EN_NANO)
        assertEquals(ModelCatalog.ASR_EN_COHERE_NANO.id, ModelCatalog.noisyEnPack(ModelCatalog.NOISY_OFF_EN_NANO, all).id)
        assertEquals(big, ModelCatalog.noisyModePackFor(Lang.EN, QualityTier.STANDARD) { true }?.id)
    }

    /** D-001DN：识别前降噪只给孟加拉、乌尔都（越泰老日韩等吃降噪声更差）；降噪模型跟着开关进下载清单，中文↔英语这对不下 */
    @Test
    fun denoiseOnlyBengaliUrdu() {
        for (t in QualityTier.entries) for (l in Lang.entries) {
            assertEquals("$l $t", if (l == Lang.BN || l == Lang.UR) 0.2f else null, com.offlinetranslator.app.lang.Langs.of(l).noisyDenoise(t))
        }
        val dn = ModelCatalog.DENOISE_DPDF.id
        val t = QualityTier.STANDARD
        ModelCatalog.noisyMode = false
        assertFalse(ModelCatalog.defaultExtrasFor(false, listOf(Lang.ZH, Lang.BN), t, all).any { it.id == dn })
        ModelCatalog.noisyMode = true
        assertTrue(ModelCatalog.defaultExtrasFor(false, listOf(Lang.ZH, Lang.BN), t, all).any { it.id == dn })
        assertTrue(ModelCatalog.defaultExtrasFor(false, listOf(Lang.UR, Lang.ZH), t, all).any { it.id == dn })
        assertFalse(ModelCatalog.defaultExtrasFor(false, listOf(Lang.ZH, Lang.EN), t, all).any { it.id == dn })
        ModelCatalog.noisyMode = false
    }
}
