package com.offlinetranslator.app.lang

import com.offlinetranslator.app.asr.SpeechRecognizer
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.PauseDefaults
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.model.LanguagePacks
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelPack
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * 搬迁前后行为不变（用户 12-29：“弄好以后之前的语言确保没问题，表现没变差”）。
 *
 * 每种语言一份快照 `src/test/resources/lang_snapshot/<代码>.tsv`：这种语言的样例句（`lang_samples/<代码>.txt`）
 * 过一遍各段按语言不同的文字处理（识别后清理、丢外文、口语数字、送翻译前清理、译文整理、中文数字、朗读读法），
 * 加上这种语言选哪个识别/朗读模型、要下哪些模型、停顿默认、对方按钮文字。
 *
 * - 把代码从公共文件搬进 lang/<代码>/ 时，所有语言的快照必须一字不差——这就是“搬完不变”的证明。
 * - 某条语言线**有意**改了自己语言的行为：只重录自己那一份（PR 里能看到改了哪些句子），别的语言的快照不许变；
 *   别的语言跟着变了 = 改动漏到了别的语言，要查。
 * - 快照里还没有的语言（刚加的新语言）只提示、不失败；它接好后录一份。
 *
 * 重录：云端“编译安装包 + 单元测试”会把这次算出的快照传成 lang-snapshot 附件，
 * `python3 tests/lang/fetch_snapshot.py <运行编号> [语言代码…]` 取回并覆盖（见 docs/lang/ADD-A-LANGUAGE.md）。
 */
class LangSnapshotTest {
    private val all: (ModelPack) -> Boolean = { true }
    private val none: (ModelPack) -> Boolean = { false }

    private fun samples(lang: Lang): List<String>? =
        javaClass.classLoader?.getResource("lang_samples/${lang.code}.txt")?.readText()?.split('\n')?.dropLastWhile { it.isEmpty() }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")
    private fun v(block: () -> Any?): String = esc(runCatching { block().toString() }.getOrElse { "错误:" + it.javaClass.simpleName })
    private fun ids(ps: Collection<ModelPack>) = ps.map { it.id }.sorted().joinToString(",")

    /** 一种语言的快照：键 → 值（键里带样例句序号） */
    private fun snapshot(lang: Lang): LinkedHashMap<String, String> {
        val m = LinkedHashMap<String, String>()
        val mod = Langs.of(lang)
        m["ui"] = v { mod.ui }
        m["rtl"] = v { lang.rtl }
        m["pauseSeconds"] = v { PauseDefaults.secondsFor(lang) }
        m["ttsLangCode"] = v { mod.ttsLangCode }
        m["senseVoiceLang"] = v { SpeechRecognizer.senseVoiceLang(lang) }
        m["isSenseVoice"] = v { SpeechRecognizer.isSenseVoice(lang) }
        m["autoDetectWith"] = v { Lang.entries.filter { it != lang && SpeechRecognizer.canAutoDetect(lang, it) }.joinToString(",") { it.code } }
        for (t in QualityTier.entries) {
            m["asr.$t"] = v { ModelCatalog.asrPackFor(lang, t).id }
            m["asr.$t.usableAll"] = v { ModelCatalog.usableAsrPackFor(lang, t, all).id }
            m["asr.$t.usableNone"] = v { ModelCatalog.usableAsrPackFor(lang, t, none).id }
            m["asr.$t.noisy"] = v { ModelCatalog.noisyAsrPackFor(lang, t, ModelCatalog.asrPackFor(lang, t))?.id }
            m["keep.$t"] = v { ids(ModelCatalog.keepPacksFor(listOf(lang), t, all)) }
            m["download.$t"] = v { ids(LanguagePacks.forLangs(listOf(Lang.ZH, lang), t, "", false, none)) }
        }
        m["asr.quiet"] = v { ModelCatalog.quietAsrPackFor(lang)?.id }
        m["asr.draft"] = v { ModelCatalog.draftAsrPackFor(lang, all).id }
        m["tts"] = v { ModelCatalog.ttsPackFor(lang)?.id }
        val other = if (lang == Lang.ZH) Lang.EN else Lang.ZH
        samples(lang)?.forEachIndexed { i, s ->
            val input = esc(s)
            m["$i.in"] = input
            // 和原句一样的记成“=”，快照文件小一半，改了的一眼看得出
            fun put(k: String, block: () -> Any?) { m["$i.$k"] = v(block).let { if (it == input) "=" else it } }
            put("cleanup") { SpeechRecognizer.cleanup(s, lang) }
            put("dropForeign") { SpeechRecognizer.dropForeign(s, lang) }
            put("spokenNumbers") { com.offlinetranslator.app.mt.SpokenNumbers.normalize(s, lang) }
            put("afterAsr") { mod.afterAsr(s) }
            put("beforeMt") { mod.beforeMt(s) }
            put("afterMt") { mod.afterMt(s, "", other) }
            put("zhOut") { com.offlinetranslator.app.mt.ZhOut.finish(lang, s) }
            put("ttsText") { mod.ttsText(s) }
        }
        return m
    }

    @Test
    fun everyLanguageBehavesAsRecorded() {
        val outDir = File("build/lang-snapshot").apply { mkdirs() }
        val problems = mutableListOf<String>()
        val notRecorded = mutableListOf<String>()
        for (lang in Lang.entries) {
            val now = snapshot(lang)
            File(outDir, "${lang.code}.tsv").writeText(now.entries.joinToString("\n", postfix = "\n") { "${it.key}\t${it.value}" })
            val expected = javaClass.classLoader?.getResource("lang_snapshot/${lang.code}.tsv")?.readText()
            if (expected == null) { notRecorded += lang.code; continue }
            val want = expected.split('\n').filter { it.isNotEmpty() }.associate { it.substringBefore('\t') to it.substringAfter('\t', "") }
            val diffs = want.filter { (k, w) -> now[k] != w }
            if (diffs.isNotEmpty()) {
                problems += "${lang.code}：${diffs.size} 处和快照不同，例如\n" + diffs.entries.take(8).joinToString("\n") { (k, w) ->
                    val base = k.substringBefore('.')
                    val input = if (base.all { it.isDigit() }) "（原句：${want["$base.in"]}）" else ""
                    "    $k$input\n      快照：$w\n      现在：${now[k]}"
                }
            }
        }
        if (notRecorded.isNotEmpty()) println("LangSnapshotTest：这些语言还没录快照（新语言接好后录一份）：${notRecorded.joinToString(",")}")
        if (problems.isNotEmpty()) fail(
            "下面这些语言的行为和录下的快照不一样。搬迁代码时这里必须全部一致；如果是有意改了某种语言自己的行为，" +
                "只重录那一种语言（tests/lang/fetch_snapshot.py），别的语言变了说明改动漏到了别的语言。\n" + problems.joinToString("\n"),
        )
    }
}
