package com.offlinetranslator.app.lang

import com.offlinetranslator.app.core.Lang

/**
 * 语言模块登记处：Lang → 它的 [LangModule]。加一种语言 = core/Lang.kt 加一行 + 下面 [modules] 加一个 + lang/<代码>/ 一个目录。
 * 删一种语言反过来删这三处，公共代码不用动。
 */
object Langs {
    private val modules: Map<Lang, LangModule> by lazy {
        listOf(
            com.offlinetranslator.app.lang.zh.ZhModule,
            com.offlinetranslator.app.lang.en.EnModule,
            com.offlinetranslator.app.lang.ja.JaModule,
            com.offlinetranslator.app.lang.vi.ViModule,
            com.offlinetranslator.app.lang.th.ThModule,
            com.offlinetranslator.app.lang.ko.KoModule,
            com.offlinetranslator.app.lang.lo.LoModule,
            com.offlinetranslator.app.lang.hi.HiModule,
            com.offlinetranslator.app.lang.ms.MsModule,
            com.offlinetranslator.app.lang.ar.ArModule,
            com.offlinetranslator.app.lang.ru.RuModule,
            com.offlinetranslator.app.lang.es.EsModule,
            com.offlinetranslator.app.lang.pt.PtModule,
            com.offlinetranslator.app.lang.fr.FrModule,
            com.offlinetranslator.app.lang.de.DeModule,
            com.offlinetranslator.app.lang.id.IdModule,
            com.offlinetranslator.app.lang.tl.TlModule,
            com.offlinetranslator.app.lang.tr.TrModule,
            com.offlinetranslator.app.lang.it.ItModule,
            com.offlinetranslator.app.lang.fa.FaModule,
            com.offlinetranslator.app.lang.bn.BnModule,
            com.offlinetranslator.app.lang.ur.UrModule,
        ).associateBy { it.lang }
    }

    /** 这种语言的模块；还没登记的（新语言接入一半）先用 [Unregistered]，不至于闪退 */
    fun of(lang: Lang): LangModule = modules[lang] ?: Unregistered(lang)

    /** 所有已登记的模块，按上面登记的先后（打字猜语言打平时排前的优先） */
    fun all(): Collection<LangModule> = modules.values

    /** 已登记的语言（单元测试核对每个 Lang 都登记了） */
    fun registered(): Set<Lang> = modules.keys

    /** 没登记的语言：界面文字借英语，其余全走默认 */
    private class Unregistered(override val lang: Lang) : LangModule {
        override val ui: LangUi get() = com.offlinetranslator.app.lang.en.EN_UI
    }
}
