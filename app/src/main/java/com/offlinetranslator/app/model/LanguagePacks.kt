package com.offlinetranslator.app.model

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier

/**
 * 常用语言（R114，D-001LM，用户 12-27：首次打开可勾选多种常用语言、自动下模型；设置里“语言管理”可下可删）：
 * 一组语言要哪些模型、某种语言下载/删除时动哪些包。纯逻辑，单元测试 LanguagePacksTest 覆盖。
 *
 * 清单一律从 [ModelCatalog] 现有的选型函数拼出来（正式识别、草稿/吵时/小声识别、语种判断、各方向翻译、朗读、拍照认字），
 * 不另写一份模型表——以后换模型只改 ModelCatalog，这里自动跟上。
 */
object LanguagePacks {

    /**
     * 这组语言在这一档要的全部模型：对话必需的 [ModelCatalog.packsFor] + 默认一起下的（声纹、草稿小模型、TinyASR 升级）
     * + 拍照认字。语言之间互译的专用模型（VoxNexus 各方向、老挝/印地 MiLMMT）按组内任意两种语言配对算。
     */
    fun forLangs(
        langs: Collection<Lang>,
        tier: QualityTier,
        mtUrl: String,
        diarize: Boolean,
        installed: (ModelPack) -> Boolean,
    ): List<ModelPack> {
        if (langs.isEmpty()) return emptyList()
        val l = langs.distinct()
        return (ModelCatalog.packsFor(l, mtUrl, tier) +
            ModelCatalog.defaultExtrasFor(diarize, l, tier, installed) +
            ModelCatalog.photoPacksFor(l)).distinctBy { it.id }
    }

    /** 两个档位合起来要的模型 id（删除时判断“别的语言还要不要”用：另一档下过的模型也算在用） */
    fun idsAllTiers(
        langs: Collection<Lang>,
        urlFor: (QualityTier) -> String,
        diarize: Boolean,
        installed: (ModelPack) -> Boolean,
    ): Set<String> = QualityTier.entries.flatMap { t -> forLangs(langs, t, urlFor(t), diarize, installed) }.map { it.id }.toSet()

    /**
     * 删掉语言 [lang] 时可以删的包：这种语言加进常用后才多出来的（两档都算），减去其余常用语言（两档）还要的。
     * 共用的说话检测、翻译大模型、SenseVoice、别的语言也用的朗读等都不会出现在这里。
     */
    fun removablePacks(
        lang: Lang,
        common: Collection<Lang>,
        urlFor: (QualityTier) -> String,
        diarize: Boolean,
        installed: (ModelPack) -> Boolean,
    ): List<ModelPack> {
        val others = common.filter { it != lang }
        val keep = idsAllTiers(others, urlFor, diarize, installed)
        return QualityTier.entries.flatMap { t -> forLangs(others + lang, t, urlFor(t), diarize, installed) }
            .distinctBy { it.id }
            .filter { it.id !in keep }
    }

    /**
     * 要让 [lang] 完整能用，这一档还要下哪些（没装的）：和 [anchor] 配成一对要的（含拍照认字、默认一起下的），
     * 加上它和其余常用语言配对才多出来的（比如老挝语和中文配对时的老挝语专用翻译模型）。别的语言自己缺的不算在它头上。
     */
    fun toDownload(
        lang: Lang,
        anchor: Lang,
        common: Collection<Lang>,
        tier: QualityTier,
        mtUrl: String,
        diarize: Boolean,
        installed: (ModelPack) -> Boolean,
    ): List<ModelPack> {
        val others = common.filter { it != lang }
        val without = forLangs(others, tier, mtUrl, diarize, installed).map { it.id }.toSet()
        val delta = forLangs(others + lang, tier, mtUrl, diarize, installed).filter { it.id !in without }
        return (forLangs(listOf(anchor, lang).distinct(), tier, mtUrl, diarize, installed) + delta)
            .distinctBy { it.id }.filterNot { installed(it) }
    }

    /**
     * 语言 [lang] 在这一档能不能对话：和 [anchor]（一般是“我说”的语言；[lang] 就是它时用对方语言）配成一对、缺了就没法对话的模型都装了（拍照认字等不算）。
     * 返回这一对还缺的包（空 = 已就绪）。
     */
    fun missingForLang(
        lang: Lang,
        anchor: Lang,
        tier: QualityTier,
        mtUrl: String,
        diarize: Boolean,
        installed: (ModelPack) -> Boolean,
    ): List<ModelPack> =
        ModelCatalog.missingFor(listOf(anchor, lang).distinct(), mtUrl, tier, installed)

    /** 下载先后：当前这对先下（马上能对话），其余常用语言的排后面在后台慢慢下 */
    fun orderForDownload(pairPacks: List<ModelPack>, commonPacks: List<ModelPack>): List<ModelPack> =
        (pairPacks + commonPacks).distinctBy { it.id }

    /**
     * 勾选常用语言后整理“这次对话”的两种语言：都要在常用里、不能相同；中文在常用里时“我说”默认中文（产品以 X↔中 为主）。
     * 常用里不到两种时对方语言保持原样（界面会挡住“下一步”）。
     */
    fun fixPair(common: List<Lang>, my: Lang, partner: Lang): Pair<Lang, Lang> {
        if (common.isEmpty()) return my to partner
        val m = when {
            my in common -> my
            Lang.ZH in common -> Lang.ZH
            else -> common.first()
        }
        val p = when {
            partner in common && partner != m -> partner
            else -> common.firstOrNull { it != m } ?: partner.takeIf { it != m } ?: Lang.entries.first { it != m }
        }
        return m to p
    }

    /** 存设置用：按 [Lang] 原顺序排的代码串 */
    fun encode(langs: Collection<Lang>): String = Lang.entries.filter { it in langs }.joinToString(",") { it.code }

    fun decode(s: String?): Set<Lang> =
        s.orEmpty().split(',').mapNotNull { Lang.fromCode(it.trim()) }.toSet()
}
