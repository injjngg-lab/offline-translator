package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.model.LanguagePacks
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelPack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** R114 常用语言多选和语言管理：下载清单、删除时不误删共享模型、选对话两种语言 */
class LanguagePacksTest {
    private val url = { _: QualityTier -> "https://example.com/m.gguf" }
    private val none: (ModelPack) -> Boolean = { false }
    private val all: (ModelPack) -> Boolean = { true }

    private fun ids(l: List<ModelPack>) = l.map { it.id }.toSet()

    @Test
    fun forLangsCoversConversationPhotoAndExtras() {
        val pair = listOf(Lang.ZH, Lang.EN)
        for (t in QualityTier.entries) {
            val got = ids(LanguagePacks.forLangs(pair, t, url(t), true, none))
            assertTrue(got.containsAll(ids(ModelCatalog.packsFor(pair, url(t), t))))
            assertTrue(got.containsAll(ids(ModelCatalog.photoPacksFor(pair))))
            assertTrue(got.containsAll(ids(ModelCatalog.defaultExtrasFor(true, pair, t, none))))
        }
        assertTrue(LanguagePacks.forLangs(emptyList(), QualityTier.STANDARD, "", true, none).isEmpty())
    }

    @Test
    fun deletingLaoRemovesOnlyLaoModels() {
        val common = listOf(Lang.ZH, Lang.EN, Lang.LO)
        val rm = ids(LanguagePacks.removablePacks(Lang.LO, common, url, true, all))
        assertTrue("老挝语专用翻译模型要能删", ModelCatalog.MT_LO.id in rm)
        assertTrue(ModelCatalog.asrPackFor(Lang.LO, QualityTier.STANDARD).id in rm)
        // 共用的一个都不能删
        for (shared in listOf(ModelCatalog.VAD, ModelCatalog.ASR_SENSEVOICE, ModelCatalog.TTS_SUPERTONIC, ModelCatalog.TTS_ZH, ModelCatalog.OCR_DET,
            ModelCatalog.mtPackFor(QualityTier.STANDARD, ""), ModelCatalog.mtPackFor(QualityTier.HIGH, ""))) {
            assertFalse("${shared.id} 别的语言还要用", shared.id in rm)
        }
    }

    @Test
    fun deletingJapaneseKeepsSharedTts() {
        // D-002R 起英语、越南语有自己的朗读模型（nano-edge、VietTiny），和日语共用 Supertonic 的是韩语等
        val rm = ids(LanguagePacks.removablePacks(Lang.JA, listOf(Lang.ZH, Lang.KO, Lang.JA), url, true, all))
        assertTrue(ModelCatalog.asrPackFor(Lang.JA, QualityTier.STANDARD).id in rm)
        assertFalse("韩语也用 Supertonic 朗读", ModelCatalog.TTS_SUPERTONIC.id in rm)
        // 剩下的语言都不用 Supertonic 了，它才可以跟着删；英语自己的朗读模型不能删
        val rm2 = ids(LanguagePacks.removablePacks(Lang.JA, listOf(Lang.ZH, Lang.EN, Lang.JA), url, true, all))
        assertTrue("没有语言再用 Supertonic，可以删", ModelCatalog.TTS_SUPERTONIC.id in rm2)
        assertFalse("英语朗读模型还要用", ModelCatalog.TTS_EN.id in rm2)
    }

    /** 删任何一种别的常用语言，都不会删到当前这对（两档）要用的模型 */
    @Test
    fun neverRemovesWhatThePairNeeds() {
        val pairs = listOf(Lang.ZH to Lang.EN, Lang.ZH to Lang.LO, Lang.ZH to Lang.KO, Lang.EN to Lang.JA, Lang.ZH to Lang.TH)
        for ((a, b) in pairs) {
            val common = Lang.entries.toList()
            val pairIds = LanguagePacks.idsAllTiers(listOf(a, b), url, true, all)
            for (l in common.filter { it != a && it != b }) {
                val rm = ids(LanguagePacks.removablePacks(l, common, url, true, all))
                assertTrue("删 $l 碰到了 $a-$b 的 ${rm intersect pairIds}", (rm intersect pairIds).isEmpty())
            }
        }
    }

    /** 能删的都是这种语言加进来才需要的：删完再点下载，标准档删掉的会全部下回来 */
    @Test
    fun removableEqualsWhatComesBackOnDownload() {
        val common = listOf(Lang.ZH, Lang.EN, Lang.VI, Lang.TH, Lang.JA)
        for (l in listOf(Lang.VI, Lang.TH, Lang.JA)) {
            val rm = LanguagePacks.removablePacks(l, common, url, true, all)
            val gone = ids(rm)
            val back = ids(LanguagePacks.toDownload(l, Lang.ZH, common - l, QualityTier.STANDARD, url(QualityTier.STANDARD), true) { it.id !in gone })
            val stdRm = gone intersect ids(LanguagePacks.forLangs(common, QualityTier.STANDARD, url(QualityTier.STANDARD), true, all))
            assertTrue("$l 删掉的标准档模型 ${stdRm - back} 再下载时没回来", back.containsAll(stdRm))
        }
    }

    @Test
    fun toDownloadSkipsInstalled() {
        val common = listOf(Lang.ZH, Lang.EN)
        val need = LanguagePacks.toDownload(Lang.KO, Lang.ZH, common, QualityTier.STANDARD, "", true, none)
        assertTrue(ModelCatalog.asrPackFor(Lang.KO, QualityTier.STANDARD).id in ids(need))
        assertTrue(LanguagePacks.toDownload(Lang.KO, Lang.ZH, common, QualityTier.STANDARD, "", true, all).isEmpty())
        assertEquals(need.size, ids(need).size)
    }

    @Test
    fun fixPairKeepsPairInsideCommon() {
        assertEquals(Lang.ZH to Lang.EN, LanguagePacks.fixPair(listOf(Lang.ZH, Lang.EN), Lang.ZH, Lang.EN))
        // 对方语言被取消勾选：换成勾着的另一种
        assertEquals(Lang.ZH to Lang.JA, LanguagePacks.fixPair(listOf(Lang.ZH, Lang.JA), Lang.ZH, Lang.EN))
        // 没勾中文：“我说”取第一个
        assertEquals(Lang.EN to Lang.JA, LanguagePacks.fixPair(listOf(Lang.EN, Lang.JA), Lang.ZH, Lang.EN))
        // 只勾了一种：两种不能一样
        val (m, p) = LanguagePacks.fixPair(listOf(Lang.ZH), Lang.ZH, Lang.EN)
        assertEquals(Lang.ZH, m); assertTrue(p != m)
        val (m2, p2) = LanguagePacks.fixPair(listOf(Lang.ZH), Lang.ZH, Lang.ZH)
        assertEquals(Lang.ZH, m2); assertTrue(p2 != m2)
    }

    @Test
    fun encodeDecode() {
        val s = setOf(Lang.LO, Lang.ZH, Lang.EN)
        assertEquals("zh,en,lo", LanguagePacks.encode(s))
        assertEquals(s, LanguagePacks.decode(LanguagePacks.encode(s)))
        assertTrue(LanguagePacks.decode(null).isEmpty())
        assertEquals(setOf(Lang.JA), LanguagePacks.decode("ja,xx,"))
    }
}
