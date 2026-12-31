package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.NewWords
import com.offlinetranslator.app.mt.SceneTerms
import com.offlinetranslator.app.mt.TermGlossary
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 场景术语（机场 gate→登机口 等）必须与评测对照实现 tests/bench/scene_terms.py 逐句一致。
 * scene_terms_expected.json 由 tests/bench/gen_scene_terms_expected.py 生成，含普通对话回归集、成人对话句（不得触发）和边界句。
 */
class SceneTermsTest {
    init { ZhDict.install() }

    private val scene by lazy { SceneTerms.parse(File("src/main/assets/lexicon/scene_terms.json").readText()) }
    private val glossary by lazy { TermGlossary.parse(File("src/main/assets/lexicon/adult_lexicon.json").readText()) }

    @After
    fun tearDown() { SceneTerms.install(null); NewWords.install(null) }

    private fun pairs(a: JSONArray) = (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } }

    @Test
    fun sceneModeForcesNamedContext() {
        // 场景模式“交通出行”：gate 不用等句子里出现 flight 也译登机口；默认（日常）和以前一样
        assertTrue(scene.lookup("go to gate 12", Lang.EN, Lang.ZH).isEmpty())
        SceneTerms.forcedContexts = SceneTerms.contextsForScene("transit")
        try {
            assertEquals(listOf("gate" to "登机口"), scene.lookup("go to gate 12", Lang.EN, Lang.ZH))
        } finally { SceneTerms.forcedContexts = emptySet() }
        assertTrue(SceneTerms.contextsForScene("").isEmpty())
    }

    @Test
    fun matchesPythonReference() {
        SceneTerms.install(scene)
        // Python 的 scene_terms.merge 总会补新词表（new_words.merge），这边也装上，含新词的句子（tests/general 长段英语等）才对得上
        NewWords.install(NewWords.parse(File("src/main/assets/lexicon/new_words.json").readText()))
        val cases = JSONArray(javaClass.classLoader!!.getResource("scene_terms_expected.json")!!.readText())
        val failures = mutableListOf<String>()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val src = Lang.fromCode(c.getString("src"))!!
            val tgt = Lang.fromCode(c.getString("tgt"))!!
            val text = c.getString("text")
            val got = scene.lookup(text, src, tgt)
            if (got != pairs(c.getJSONArray("scene"))) failures += "$text [$src→$tgt] 场景期望 ${pairs(c.getJSONArray("scene"))} 实际 $got"
            val merged = SceneTerms.merge(glossary.lookup(text, src, tgt), text, src, tgt, TermGlossary.LIMIT)
            if (merged != pairs(c.getJSONArray("merged"))) failures += "$text [$src→$tgt] 合并期望 ${pairs(c.getJSONArray("merged"))} 实际 $merged"
            // N1：快速档译完核对少了哪些场景术语、写进原文再翻
            val mix = scene.mix(text, src, tgt)
            if (mix != c.getString("mix")) failures += "$text [$src→$tgt] 写进原文期望 ${c.getString("mix")} 实际 $mix"
            val probe = c.getString("probe")
            val miss = scene.missing(probe, text, src, tgt)
            val wantMiss = c.getJSONArray("missing").let { a -> (0 until a.length()).map { a.getString(it) } }
            if (miss != wantMiss) failures += "$text [$src→$tgt] 译文「$probe」少了 期望 $wantMiss 实际 $miss"
        }
        assertTrue(failures.take(20).joinToString("\n"), failures.isEmpty())
        assertTrue("期望值文件太少：${cases.length()}", cases.length() >= 30)
    }
}
