package com.offlinetranslator.app

import com.offlinetranslator.app.core.ControlRules
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.PauseDefaults
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelPack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R96（用户 12-25“用户选择对应的两张语言默认，自动调整使用最适合的模型”“还有对应的策略是否自动，是否选择正确”）：
 * 中文配英/越/泰/老挝/日/韩、快速档和高质量档，识别和两个翻译方向各用哪个模型，和选型结论一张表对死。
 * 换模型时改这张表，免得只改了正式识别、漏了草稿或文件翻译（老挝语就是这样漏的）。
 */
class AutoModelTest {
    private val std = QualityTier.STANDARD
    private val high = QualityTier.HIGH
    private val focus = listOf(Lang.EN, Lang.VI, Lang.TH, Lang.LO, Lang.JA, Lang.KO)

    /** 这一对这一档“该下的都下了”的手机 */
    private fun phone(other: Lang, tier: QualityTier): (ModelPack) -> Boolean {
        val ids = (ModelCatalog.packsFor(listOf(Lang.ZH, other), "u", tier) + ModelCatalog.asrExtrasFor(listOf(Lang.ZH, other), tier)).map { it.id }.toSet()
        return { it.id in ids }
    }

    @Test
    fun recognizerPerLanguageAndTier() {
        // 语言 to（快速档, 高质量档），每档：主模型 / 安静换 / 吵时换 / 边说边出草稿
        val sv = "asr-sensevoice"; val vnx = "asr-en-voxnexus"; val nano = "asr-cohere2-nano"; val big = "asr-ar-cohere2"
        val vi = "asr-vi-30m"; val th = "asr-th-chaophraya"; val ja = "asr-ja-haas15"; val q = "asr-ko-qwen3"
        val koT = "asr-ko-tiny"; val loT = "asr-lo-tiny"
        val table = mapOf(
            (Lang.ZH to std) to listOf("asr-zh-xiaomi", null, null, "asr-zh-xiaomi"),
            (Lang.ZH to high) to listOf(q, null, null, "asr-zh-xiaomi"),   // 高质量档也默认下小米（D-035L 收尾），草稿跟着用（A3）
            (Lang.EN to std) to listOf(vnx, null, null, vnx),   // 吵时换大号走 noisyEnPack，见 ModelCatalogTest
            (Lang.EN to high) to listOf(big, null, null, vnx),
            (Lang.VI to std) to listOf(vi, null, null, vi),
            (Lang.VI to high) to listOf(vi, null, big, vi),
            (Lang.TH to std) to listOf(th, null, null, th),
            (Lang.TH to high) to listOf(th, null, null, th),
            (Lang.LO to std) to listOf(loT, null, null, loT),   // D-001Y
            (Lang.LO to high) to listOf(loT, null, null, loT),
            (Lang.JA to std) to listOf(ja, null, null, ja),
            (Lang.JA to high) to listOf(ja, null, null, ja),
            (Lang.KO to std) to listOf(koT, null, null, koT),   // D-001Y
            (Lang.KO to high) to listOf(koT, null, big, koT),
            // D-004R：俄语高质量档正式识别用多语 v2，草稿仍用快速档 GigaAM v4（要跟着下，见 draftModelDownloadedForEveryLanguage）
            (Lang.RU to std) to listOf("asr-ru-gigaam4", null, null, "asr-ru-gigaam4"),
            (Lang.RU to high) to listOf("asr-ru-gigaml2", null, null, "asr-ru-gigaam4"),
        )
        checkTable(table)
    }

    /** D-001Y：TinyASR 在这台手机上用不了时，韩语、老挝语回到换之前的整套选法 */
    @Test
    fun recognizerWhenTinyAsrIsBroken() {
        val sv = "asr-sensevoice"; val nano = "asr-cohere2-nano"; val big = "asr-ar-cohere2"
        val loT = "asr-th"; val loQ = "asr-lo-omni300"; val loF = "asr-lo-fastconf"
        try {
            ModelCatalog.tinyBroken = true
            checkTable(mapOf(
                (Lang.LO to std) to listOf(loT, loQ, loF, loF),
                (Lang.LO to high) to listOf(loT, loQ, loF, loF),
                (Lang.KO to std) to listOf(sv, null, nano, sv),
                (Lang.KO to high) to listOf(nano, null, big, sv),
            ))
        } finally { ModelCatalog.tinyBroken = false }
    }

    private fun checkTable(table: Map<Pair<Lang, QualityTier>, List<String?>>) {
        for ((k, want) in table) {
            val (lang, tier) = k
            val has = phone(if (lang == Lang.ZH) Lang.EN else lang, tier)
            val main = ModelCatalog.asrPackFor(lang, tier)
            val got = listOf(main.id, ModelCatalog.quietAsrPackFor(lang)?.id, ModelCatalog.noisyAsrPackFor(lang, tier, main)?.id,
                ModelCatalog.draftAsrPackFor(lang, has).id)
            assertEquals("$lang $tier", want, got)
        }
    }

    @Test
    fun everythingUsedIsInTheDownloadList() {
        for (l in focus) for (t in QualityTier.entries) {
            val has = phone(l, t)
            for (x in listOf(Lang.ZH, l)) {
                val main = ModelCatalog.asrPackFor(x, t)
                val used = listOfNotNull(main, ModelCatalog.quietAsrPackFor(x), ModelCatalog.noisyAsrPackFor(x, t, main),
                    // 普通话高质量档草稿用 SenseVoice；英语高质量档草稿用 VoxNexus，以前不在高质量档清单里 → 整段没有草稿
                    ModelCatalog.draftAsrPackFor(x, has))
                for (p in used) assertTrue("$x（中↔$l $t）用到 ${p.id} 但不会下载", has(p))
            }
        }
    }

    /** D-004R：每种语言（不只六种重点语言）两档用到的识别模型都会下；俄语/马来语/阿拉伯语高质量档以前缺草稿模型 */
    @Test
    fun draftModelDownloadedForEveryLanguage() {
        for (l in Lang.entries.filter { it != Lang.ZH }) for (t in QualityTier.entries) {
            val has = phone(l, t)
            for (x in listOf(Lang.ZH, l)) {
                val main = ModelCatalog.asrPackFor(x, t)
                val used = listOfNotNull(main, ModelCatalog.quietAsrPackFor(x), ModelCatalog.noisyAsrPackFor(x, t, main),
                    ModelCatalog.draftAsrPackFor(x, has))
                for (p in used) assertTrue("$x（中↔$l $t）用到 ${p.id} 但不会下载", has(p))
            }
            // 加了草稿模型不能把必需的挤出去
            assertTrue("中↔$l $t 必需清单里要有 SenseVoice", ModelCatalog.packsFor(listOf(Lang.ZH, l), "u", t).any { it.id == "asr-sensevoice" })
        }
    }

    @Test
    fun extrasAreNotRequired() {
        // 放进必需清单的话，高质量档老用户更新后一打开就被带去模型页
        assertFalse(ModelCatalog.packsFor(listOf(Lang.ZH, Lang.EN), "u", high).any { it.id == "asr-en-voxnexus" })
        assertEquals(listOf("asr-en-voxnexus", "asr-zh-xiaomi"), ModelCatalog.asrExtrasFor(listOf(Lang.ZH, Lang.EN), high).map { it.id })
        // D-035L 收尾：高质量档普通话安静时用小米，也不进必需清单
        assertFalse(ModelCatalog.packsFor(listOf(Lang.ZH, Lang.EN), "u", high).any { it.id == "asr-zh-xiaomi" })
        // 普通话标准档的小米模型同理：没下完之前 SenseVoice 顶上，不挡对话
        assertFalse(ModelCatalog.packsFor(listOf(Lang.ZH, Lang.EN), "u", std).any { it.id == "asr-zh-xiaomi" })
        assertTrue(ModelCatalog.packsFor(listOf(Lang.ZH, Lang.EN), "u", std).any { it.id == "asr-sensevoice" })
        assertEquals(listOf("asr-zh-xiaomi"), ModelCatalog.asrExtrasFor(listOf(Lang.ZH, Lang.EN), std).map { it.id })
    }

    @Test
    fun draftFallsBackInsteadOfNothing() {
        val only = { ids: Set<String> -> { p: ModelPack -> p.id in ids } }
        assertEquals("英语专用模型没下：SenseVoice 兜底", "asr-sensevoice", ModelCatalog.draftAsrPackFor(Lang.EN, only(setOf("asr-sensevoice"))).id)
        assertEquals("老挝新模型没下：照旧用泰语模型", "asr-th", ModelCatalog.draftAsrPackFor(Lang.LO, only(setOf("asr-th"))).id)
        assertEquals("越南语 SenseVoice 不认识，不能拿它兜底", "asr-vi-30m", ModelCatalog.draftAsrPackFor(Lang.VI, only(setOf("asr-sensevoice"))).id)
    }

    @Test
    fun translatorPerDirection() {
        for (l in focus) for ((a, b) in listOf(Lang.ZH to l, l to Lang.ZH)) {
            val dir = "${a.code}-${b.code}"
            // 普通句：除老挝语外都交原版快速小模型；老挝语小模型不会，走专用模型
            assertEquals(dir, l != Lang.LO, dir in ModelCatalog.VNX_DIRECTIONS)
            // 亲密句只有这三个方向小模型不输混元
            assertEquals(dir, dir in setOf("en-zh", "vi-zh", "zh-th"), dir in ModelCatalog.VNX_ADULT_DIRECTIONS)
        }
        val extra = { l: Lang -> ModelCatalog.mtExtraPacksFor(listOf(Lang.ZH, l)).map { it.id } }
        assertEquals(listOf("mt-lo"), extra(Lang.LO))
        assertEquals("韩语亲密句不用微调版，不下", listOf("mt-vnx-base"), extra(Lang.KO))
        // D-002JP：日→中普通句改由日语专用小模型翻，选了日语多下它；中→日和它没下载时仍用原版小模型
        assertEquals("日语", listOf("mt-plamo", "mt-vnx-base"), extra(Lang.JA))
        for (l in listOf(Lang.EN, Lang.VI, Lang.TH)) assertEquals("$l", listOf("mt-vnx-base", "mt-vnx"), extra(l))
    }

    @Test
    fun switchingPairDropsWhatTheNewPairDoesNotUse() {
        val zhKo = ModelCatalog.asrPacksFor(listOf(Lang.ZH, Lang.KO), high).map { it.id }.toSet()
        val pair = listOf(Lang.ZH, Lang.KO)
        assertFalse("英语那份大号不留", ModelCatalog.keepRecognizer("asr-ar-cohere2@en", zhKo, pair))
        assertTrue(ModelCatalog.keepRecognizer("asr-ar-cohere2@ko", zhKo, pair))
        assertTrue(ModelCatalog.keepRecognizer("asr-sensevoice", zhKo, pair))
        assertTrue(ModelCatalog.keepRecognizer("asr-sensevoice@zh", zhKo, pair))
        assertFalse(ModelCatalog.keepRecognizer("asr-sensevoice@ja", zhKo, pair))
        assertFalse(ModelCatalog.keepRecognizer("asr-en-voxnexus", zhKo, pair))
        assertFalse("老挝语翻译模型只有中↔老挝留", ModelCatalog.mtExtraPacksFor(listOf(Lang.ZH, Lang.EN)).any { it.id == "mt-lo" })
    }

    /** 更新后 TinyASR 还没下载的人：换语言时正在顶着用的旧模型不能放掉，也不留别的语言的 */
    @Test
    fun switchingPairKeepsTheOldModelsStillInUse() {
        val old = setOf("asr-sensevoice", "asr-th", "asr-lo-omni300", "asr-lo-fastconf", "asr-cohere2-nano", "asr-ar-cohere2")
        val keep = { l: Lang, t: QualityTier -> ModelCatalog.keepPacksFor(listOf(Lang.ZH, l), t) { it.id in old }.map { it.id } }
        assertTrue(keep(Lang.LO, std).containsAll(listOf("asr-lo-fastconf", "asr-lo-omni300")))
        assertTrue(keep(Lang.KO, std).containsAll(listOf("asr-sensevoice", "asr-cohere2-nano")))
        assertTrue(keep(Lang.KO, high).containsAll(listOf("asr-cohere2-nano", "asr-ar-cohere2")))
        assertFalse("asr-lo-fastconf" in keep(Lang.KO, std))
        val all = ModelCatalog.keepPacksFor(listOf(Lang.ZH, Lang.LO), std) { true }.map { it.id }
        assertFalse("TinyASR 装好了就不再占旧模型的内存", "asr-lo-fastconf" in all || "asr-th" in all)
    }

    @Test
    fun contextOnlyFromTheSamePair() {
        assertTrue(ControlRules.samePair(Lang.ZH, Lang.JA, Lang.JA, Lang.ZH))
        assertFalse("英中聊过再换日语：英文译文不能当日语上文", ControlRules.samePair(Lang.ZH, Lang.EN, Lang.JA, Lang.ZH))
    }

    @Test
    fun pausePerLanguage() {
        val want = mapOf(Lang.ZH to 0.8f, Lang.EN to 0.8f, Lang.KO to 0.7f, Lang.VI to 0.6f, Lang.TH to 0.6f, Lang.LO to 0.6f, Lang.JA to 0.6f)
        for ((l, s) in want) assertEquals("$l", s, PauseDefaults.secondsFor(l), 0f)
        // 提前识别：说英语等 0.6 秒，其他 0.5 秒（用户 12-24 最终定）
        for (l in want.keys) assertEquals("$l", if (l == Lang.EN) 0.6f else 0.5f, PauseDefaults.earlyPause(want.getValue(l), l == Lang.EN), 0.001f)
    }
}
