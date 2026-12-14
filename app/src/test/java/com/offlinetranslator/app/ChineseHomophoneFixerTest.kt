package com.offlinetranslator.app

import com.offlinetranslator.app.asr.ChineseHomophoneFixer
import com.offlinetranslator.app.asr.JiebaLite
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.TermGlossary
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * 与 jieba.lcut(HMM=False) 和评估线程的 zh_correct.py 逐句比对（zh_fix_expected.json 由 Python 生成，
 * 含 80 句成人词同音错误、30 句普通句子/中英混排/空格/数字）。
 */
class ChineseHomophoneFixerTest {
    private val assets = File("src/main/assets")
    private val glossary by lazy { TermGlossary.parse(File(assets, "lexicon/adult_lexicon.json").readText()) }
    private val fixer by lazy {
        ChineseHomophoneFixer.create(
            File(assets, "zh_fix/jieba_words.gz.dat").inputStream(),
            File(assets, "zh_fix/char_pinyin.tsv").inputStream(),
            glossary.hotwords(Lang.ZH),
        )
    }
    private val jieba by lazy { GZIPInputStream(File(assets, "zh_fix/jieba_words.gz.dat").inputStream()).use { JiebaLite.read(it) } }
    private val cases by lazy { JSONArray(javaClass.classLoader!!.getResource("zh_fix_expected.json")!!.readText()) }

    @Test
    fun tokenizationMatchesJieba() {
        val bad = mutableListOf<String>()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val exp = c.getJSONArray("tokens").let { a -> (0 until a.length()).map { a.getString(it) } }
            val got = jieba.cut(c.getString("in"))
            if (got != exp) bad += "${c.getString("in")}\n  期望 $exp\n  实际 $got"
        }
        assertTrue("分词与 jieba 不一致：\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun correctionMatchesReference() {
        val bad = mutableListOf<String>()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val got = fixer.correct(c.getString("in")).first
            if (got != c.getString("out")) bad += "${c.getString("in")} → 期望 ${c.getString("out")} 实际 $got"
        }
        assertTrue("同音纠错与参考实现不一致：\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    /** 成人语境下的补充纠错（玩低了→玩滴蜡、那射→内射、口角→口交）与 zh_correct.py 的 correct_ctx 一致，普通说法不误改 */
    @Test
    fun adultContextCorrectionMatchesReference() {
        val bad = mutableListOf<String>()
        var changed = 0
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val got = fixer.correctAdult(fixer.correct(c.getString("in")).first)
            if (got != c.getString("ctx_out")) bad += "${c.getString("in")} → 期望 ${c.getString("ctx_out")} 实际 $got"
            if (c.getString("ctx_out") != c.getString("out")) changed++
        }
        assertTrue("成人语境纠错与参考实现不一致：\n" + bad.joinToString("\n"), bad.isEmpty())
        assertTrue(changed >= 6)
    }

    @Test
    fun commonFixesNeedClearContext() {
        // 真机 12-14 第四组
        assertEquals("我想跟你多待会儿，也想亲你，那就待会再说，先亲一下，行吧",
            ChineseHomophoneFixer.correctCommon("我想跟你多待会儿，也想亲你，那就待会再说，先清一下，行吧"))
        assertEquals("可以等前台补卡收五十。", ChineseHomophoneFixer.correctCommon("可以等前台补卡收五时。"))
        // 没说到亲/吻、或者是钟点的，不动
        assertEquals("缓存先清一下吧", ChineseHomophoneFixer.correctCommon("缓存先清一下吧"))
        assertEquals("先清一下，行吗", ChineseHomophoneFixer.correctCommon("先清一下，行吗"))
        assertEquals("他们下午五时到", ChineseHomophoneFixer.correctCommon("他们下午五时到"))
    }
}
