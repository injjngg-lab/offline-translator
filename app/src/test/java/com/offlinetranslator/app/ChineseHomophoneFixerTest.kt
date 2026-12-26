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
    init { ZhDict.install() }

    private val assets = File("src/main/assets")
    private val glossary by lazy { TermGlossary.parse(File(assets, "lexicon/adult_lexicon.json").readText()) }
    private val fixer by lazy {
        // 成人语境下两字整换要声调一样（toneOk）要用带声调读音表，App 在 load() 里读同一张表
        ChineseHomophoneFixer.tonePinyin = File(assets, "zh_fix/char_pinyin_tone.tsv").inputStream().use { ChineseHomophoneFixer.readPinyin(it) }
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

    /** 只因亲密模式/成人语境放宽、这句本身没有明确成人说法时：两字整换要声调一样（D-001O，与 zh_correct.correct(tone=True) 一致） */
    @Test
    fun toneCheckMatchesReference() {
        val bad = mutableListOf<String>()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val got = fixer.correct(c.getString("in"), tone = true).first
            if (got != c.getString("tone_out")) bad += "${c.getString("in")} → 期望 ${c.getString("tone_out")} 实际 $got"
        }
        assertTrue("声调把关与参考实现不一致：\n" + bad.joinToString("\n"), bad.isEmpty())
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

    /**
     * 普通对话里（不在成人语境）只在证据足够时才改成成人词，与 zh_correct.py 的 correct(cold=True) 一致。
     * 整链路测试 12-15：真人普通话转写里“你取票了吗→你去嫖了吗”“新伙伴→性伙伴”“他要→塌腰”“没人要→没人妖”。
     */
    @Test
    fun coldContextKeepsOrdinaryWords() {
        val bad = mutableListOf<String>()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val got = fixer.correct(c.getString("in"), cold = true).first
            if (got != c.getString("cold_out")) bad += "${c.getString("in")} → 期望 ${c.getString("cold_out")} 实际 $got"
        }
        assertTrue("普通语境同音纠错与参考实现不一致：\n" + bad.joinToString("\n"), bad.isEmpty())
        for (s in listOf("地铁四十分钟吧。你取票了吗？现在刷身份证就能进站。", "给大家介绍一个新伙伴", "他要出去玩呀", "那十块钱一斤都没人要",
            "找不到人，然后一进寝室", "进菜的时候要进一些新鲜的", "全球好物推荐官惊喜现身", "幺六幺八在走廊尽头，很安静。",
            "总结好经教学过程中的经验", "营业额儿比上个季度下降了百分之十")) {
            assertEquals(s, fixer.correct(s, cold = true).first)
        }
        // 常见说法即使在成人语境里也不改
        for (s in listOf("你取票了吗", "他要出去玩呀", "给大家介绍一个新伙伴")) assertEquals(s, fixer.correct(s).first)
        // 三个字、各自成词的照改；开场一句“我想草你”由平时纠错认出来
        assertEquals("你是我的小母狗", fixer.correct("你是我的小木狗", cold = true).first)
        assertEquals("我想操你", ChineseHomophoneFixer.correctCommon(fixer.correct("我想草你", cold = true).first))
        assertEquals("这棵草你别拔", ChineseHomophoneFixer.correctCommon("这棵草你别拔"))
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
