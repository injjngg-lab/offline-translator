package com.offlinetranslator.app

import com.offlinetranslator.app.asr.ChineseHomophoneFixer
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.EnSound
import com.offlinetranslator.app.mt.NewWords
import com.offlinetranslator.app.mt.OfflineTranslator
import com.offlinetranslator.app.mt.SceneTerms
import com.offlinetranslator.app.mt.TermGlossary
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 新词表（R70，D-001W）必须与对照实现 tests/bench/new_words.py 逐句一致：
 * new_words_expected.json 由 tests/bench/new_words/gen_expected.py 生成（新词例句、不该命中的句子、普通句子；
 * 识别听错的新词——写好的错写、读音声调都一样的别的字——和不该被改的干净句子）。
 */
class NewWordsTest {
    init { ZhDict.install() }

    private val assets = File("src/main/assets")
    private val nw by lazy { NewWords.parse(File(assets, "lexicon/new_words.json").readText()) }
    private val glossary by lazy { TermGlossary.parse(File(assets, "lexicon/adult_lexicon.json").readText()) }
    private val exp by lazy { JSONObject(javaClass.classLoader!!.getResource("new_words_expected.json")!!.readText()) }

    /** D-004W：英语读音纠错、生词保留要词频表 */
    @Before
    fun setUp() {
        NewWords.Scene.reset()
        if (!EnSound.loaded) EnSound.install(File(assets, "lexicon/en_freq.tsv").readText(), File(assets, "lexicon/adult_lexicon.json").readText())
    }

    @After
    fun tearDown() {
        NewWords.install(null)
        SceneTerms.install(null)
    }

    private fun pairs(a: JSONArray) = (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } }

    @Test
    fun lookupMatchesPython() {
        assertEquals("期望值文件和词表版本不一致，重跑 gen_expected.py", exp.getInt("version"), nw.version)
        NewWords.install(nw)
        SceneTerms.install(SceneTerms.parse(File(assets, "lexicon/scene_terms.json").readText()))
        val arr = exp.getJSONArray("lookup")
        val bad = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val src = Lang.fromCode(c.getString("src"))!!
            val tgt = Lang.fromCode(c.getString("tgt"))!!
            val text = c.getString("text")
            val got = nw.lookup(text, src, tgt)
            if (got != pairs(c.getJSONArray("terms"))) bad += "$text [$src→$tgt] 期望 ${pairs(c.getJSONArray("terms"))} 实际 $got"
            val plain = nw.plain(text, src)
            if (plain != c.getString("plain")) bad += "$text 普通说法期望 ${c.getString("plain")} 实际 $plain"
            // D-008W：交给快模型的写法（名词类占位符、其余直接换译法）
            val (mixed, ins) = nw.mixPh(text, src, tgt)
            if (mixed != c.getString("mix") || ins != pairs(c.getJSONArray("ph"))) bad += "$text [$src→$tgt] 快模型写法期望 ${c.getString("mix")} ${c.getJSONArray("ph")} 实际 $mixed $ins"
            // 亲密模式开着：成人向新词也算
            val gotI = nw.lookup(text, src, tgt, intimate = true)
            if (gotI != pairs(c.getJSONArray("terms_i"))) bad += "$text [$src→$tgt 亲密] 期望 ${pairs(c.getJSONArray("terms_i"))} 实际 $gotI"
            val plainI = nw.plain(text, src, intimate = true)
            if (plainI != c.getString("plain_i")) bad += "$text 亲密普通说法期望 ${c.getString("plain_i")} 实际 $plainI"
            val merged = SceneTerms.merge(glossary.lookup(text, src, tgt), text, src, tgt, TermGlossary.LIMIT)
            if (merged != pairs(c.getJSONArray("merged"))) bad += "$text [$src→$tgt] 合并期望 ${pairs(c.getJSONArray("merged"))} 实际 $merged"
        }
        assertTrue("${bad.size}/${arr.length()} 处不一致：\n" + bad.take(20).joinToString("\n"), bad.isEmpty())
        assertTrue(arr.length() > 1000)
    }

    /** D-008W（真机 b62bc61：团播→群组直播、主播→主持人、打赏榜没译出）：名词用占位符保住；普通话题里的 host/room 不动 */
    @Test
    fun placeholderKeepsLiveStreamTerms() {
        val (t, ins) = nw.mixPh("And the tipping leader board in this group live stream is refreshing.", Lang.EN, Lang.ZH)
        assertEquals("And the Z1 in this Z2 is refreshing.", t)
        assertEquals("团播里的打赏榜在刷新", com.offlinetranslator.app.mt.ProperNamesAsia.fixOutput("Z2 里的 Z1 在刷新", ins, "zh"))
        assertEquals("占位符丢了要重翻", null, com.offlinetranslator.app.mt.ProperNamesAsia.fixOutput("群组直播里的 Z1 在刷新", ins, "zh"))
        assertEquals("主播正在跳舞。", nw.fixCopied("主持人正在跳舞。", "The host is dancing in the tuanbo room.", Lang.EN, Lang.ZH))
        // 12-27 中英真机包（英语线回放）：group live stream 后面还跟着 rooms，占位符只盖 group、rooms 原样带上（不然 Z1 rooms 被猜成客房/设备）
        assertEquals("Every single day in China, 8,000 of these Z1 live stream rooms go live." to listOf("Z1" to "团播"),
            nw.mixPh("Every single day in China, 8,000 of these group live stream rooms go live.", Lang.EN, Lang.ZH).let { (t, i) -> t.replace("开播", "go live") to i })
        assertEquals("Z1 are getting popular.", nw.mixPh("Group live streams are getting popular.", Lang.EN, Lang.ZH).first)
        // 12-27 中英真机包：同位语两个新词都译成团播，占位换回后连成“团播直播间或团播”，留长的那个；只有一个新词的句子不动
        val appo = "you scroll into a tuanbo Room, a group live stream"
        assertEquals("切换到团播直播间", nw.fixCopied("切换到团播直播间或团播", appo, Lang.EN, Lang.ZH))
        assertEquals("你刷进一个团播直播间", nw.fixCopied("你刷进一个团播直播间，团播", appo, Lang.EN, Lang.ZH))
        assertEquals("团播或团播直播间", nw.fixCopied("团播或团播直播间", "Is this a group live stream?", Lang.EN, Lang.ZH))
        for (s in listOf("The host danced with the bride.", "The talk show host thanked the viewers for watching.", "Who's going to host the meeting tomorrow?",
            "There were gifts all over the room.", "We watched the live stream of the wedding in the hotel room.")) {
            assertEquals(s, nw.mixPh(s, Lang.EN, Lang.ZH).first)
            assertEquals("主持人", nw.fixCopied("主持人", s, Lang.EN, Lang.ZH))
        }
        // 专名接着往下编号，不和新词撞；原文自带 Z1 的不用占位符
        assertTrue(nw.mixPh("Z1 is a tuanbo room.", Lang.EN, Lang.ZH).second.isEmpty())
        assertEquals("我们明天去冰雪大世界玩吧。", nw.mixPh("我们明天去冰雪大世界玩吧。", Lang.ZH, Lang.JA).first)
    }

    /** D-004W：英语专名读音纠错（带前文）、人名统一、生词占位与 Python 逐句一致；用户真机那几种听法要纠回，普通句不动 */
    @Test
    fun enSoundMatchesPython() {
        val bad = mutableListOf<String>()
        val snd = exp.getJSONArray("sound")
        for (i in 0 until snd.length()) {
            val c = snd.getJSONObject(i)
            val got = nw.fixAsr(c.getString("text"), Lang.EN, prev = c.getString("prev"))
            if (got != c.getString("out")) bad += "${c.getString("text")} 期望 ${c.getString("out")} 实际 $got"
            val gotI = nw.fixAsr(c.getString("text"), Lang.EN, intimate = true, prev = c.getString("prev"))
            if (gotI != c.getString("out_i")) bad += "${c.getString("text")} [亲密] 期望 ${c.getString("out_i")} 实际 $gotI"
        }
        val book = EnSound.NameBook()
        val names = exp.getJSONArray("names")
        for (i in 0 until names.length()) {
            val c = names.getJSONObject(i)
            val got = book.unify(c.getString("text"))
            if (got != c.getString("out")) bad += "人名 ${c.getString("text")} 期望 ${c.getString("out")} 实际 $got"
        }
        NewWords.install(nw)
        val oov = exp.getJSONArray("oov")
        for (i in 0 until oov.length()) {
            val c = oov.getJSONObject(i)
            val got = EnSound.oovMask(c.getString("text"), NewWords.enKeep()).first
            if (got != c.getString("out")) bad += "生词 ${c.getString("text")} 期望 ${c.getString("out")} 实际 $got"
        }
        assertTrue("${bad.size} 处不一致：\n" + bad.take(20).joinToString("\n"), bad.isEmpty())
        assertTrue(snd.length() > 20)
        // 用户真机：Twan Bull / twinn bowl → 团播，pornogium → 抖音（前文说着直播）；同一句普通话题不改
        assertEquals("We watched a tuanbo live stream last night.", nw.fixAsr("We watched a Twan Bull live stream last night.", Lang.EN))
        assertEquals("The douyin livestream had big tips.", nw.fixAsr("The pornogium livestream had big tips.", Lang.EN))
        assertEquals("Everyone in China is doing twan bo now.", nw.fixAsr("Everyone in China is doing twan bo now.", Lang.EN, prev = "The live stream economy is booming."))
        assertEquals("I had a twin bowl of soup for lunch.", nw.fixAsr("I had a twin bowl of soup for lunch.", Lang.EN))
        // 用户 12-23 第二次诊断（4e3b1e7）：Duan Bull、Twonbo room
        assertEquals("You scroll into a tuanbo, a group live stream.", nw.fixAsr("You scroll into a Duan Bull, a group live stream.", Lang.EN))
        assertEquals("the tuanbo room looks like a lifeline.", nw.fixAsr("the Twonbo room looks like a lifeline.", Lang.EN))
        assertEquals("I booked a room near the beach.", nw.fixAsr("I booked a room near the beach.", Lang.EN))
        assertEquals("He signs a contract with the agency.", nw.fixAsr("He signs a contract with the agency.", Lang.EN))
        // 生词保留：翻完换回原词；成人词表里的词不当生词
        val (m, pairs) = EnSound.oovMask("The pornogium livestream had big tips.")
        assertEquals("The XQZ livestream had big tips.", m)
        assertEquals("pornogium 直播", EnSound.oovRestore("XQZ 直播", pairs))
        assertEquals(emptyList<Pair<String, String>>(), EnSound.oovMask("she is such a cumslut and cocktease").second)
        // 混元：生词补“X 翻译成 X”已关（D-009W 交叉评审：英→中 46 句整句意思变差、1 句变好）
        assertTrue(!NewWords.merge(emptyList(), "The pornogium livestream had big tips.", Lang.EN, Lang.ZH, intimate = false).contains("pornogium" to "pornogium"))
    }

    /** 12-28 真机 b70b46e：前几句一直在说直播，这句只有 tips / the Big Tippers 也按直播译；exclude 仍只看这一句；停 5 分钟清掉 */
    @Test
    fun sceneContextCarriesAcrossSentences() {
        val s = "Thanks for all the tips tonight."
        assertTrue(nw.hits(s, Lang.EN).none { it.entry.id == "en-tips-live" })
        NewWords.Scene.note(Lang.EN, "Welcome back to the live stream, everyone.", 1_000L)
        assertEquals("Welcome back to the live stream, everyone.", NewWords.Scene.prev(Lang.EN, s, 2_000L))
        assertTrue(nw.hits(s, Lang.EN, prev = NewWords.Scene.prev(Lang.EN, s, 2_000L)).any { it.entry.id == "en-tips-live" })
        // 同一段话的草稿/定稿不算前文
        NewWords.Scene.note(Lang.EN, "Thanks for all the", 3_000L)
        NewWords.Scene.note(Lang.EN, s, 3_500L)
        assertEquals("Welcome back to the live stream, everyone.", NewWords.Scene.prev(Lang.EN, s, 4_000L))
        // exclude 只看这一句：前文是直播，这句说旅游小贴士，不换
        assertTrue(nw.hits("Any travel tips for Bali?", Lang.EN, prev = "Welcome back to the live stream, everyone.").none { it.entry.id == "en-tips-live" })
        assertEquals("", NewWords.Scene.prev(Lang.EN, s, 3_500L + NewWords.IDLE_MS + 1))
        NewWords.Scene.reset()
        assertEquals("", NewWords.Scene.prev(Lang.EN, s, 4_000L))
    }

    /** 英语前文和人名：草稿再定稿不重复记；停 5 分钟算新的一段 */
    @Test
    fun enSessionKeepsContextAndNames() {
        NewWords.install(nw)
        NewWords.EnSession.reset()
        val t0 = 1_000_000L
        fun fix(s: String, t: Long) = NewWords.EnSession.fix(s, t) { prev -> nw.fixAsr(s, Lang.EN, prev = prev) }
        fix("The live stream economy is booming.", t0)
        assertEquals("Most of them stream on douyin.", fix("Most of them stream on Jovian.", t0 + 1000))
        assertEquals("Then I met Liu Kwame Yang.", fix("Then I met Liu Kwame Yang.", t0 + 2000))
        assertEquals("And Liu Kwame Yang said hi.", fix("And Leo Kwame Yang said hi.", t0 + 3000))
        // 停了 5 分钟以上：人名表清掉，Leo 不再改
        assertEquals("And Leo Kwame Yang said hi.", fix("And Leo Kwame Yang said hi.", t0 + 3000 + NewWords.IDLE_MS + 1))
        NewWords.EnSession.reset()
    }

    @Test
    fun asrFixMatchesPython() {
        ChineseHomophoneFixer.tonePinyin = File(assets, "zh_fix/char_pinyin_tone.tsv").inputStream().use { ChineseHomophoneFixer.readPinyin(it) }
        val base = ChineseHomophoneFixer.create(
            File(assets, "zh_fix/jieba_words.gz.dat").inputStream(), File(assets, "zh_fix/char_pinyin.tsv").inputStream(), emptyList(),
        )
        val zh = base.toneVariant(nw.zhForms())!!
        val zhI = base.toneVariant(nw.zhForms(true))!!
        val arr = exp.getJSONArray("asr")
        val bad = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val lang = Lang.fromCode(c.getString("lang"))!!
            val text = c.getString("text")
            val got = nw.fixAsr(text, lang, zh)
            if (got != c.getString("out")) bad += "$text [$lang] 期望 ${c.getString("out")} 实际 $got"
            val gotI = nw.fixAsr(text, lang, zhI, intimate = true)
            if (gotI != c.getString("out_i")) bad += "$text [$lang 亲密] 期望 ${c.getString("out_i")} 实际 $gotI"
        }
        assertTrue("${bad.size}/${arr.length()} 处不一致：\n" + bad.take(20).joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun tuanboGetsTermAndPlainForFastModel() {
        NewWords.install(nw)
        val p = OfflineTranslator.buildPrompt("最近团播特别火，你看过吗？", Lang.ZH, Lang.EN, adult = false)
        assertTrue(p, p.contains("团播 翻译成 group livestream"))
        assertEquals("最近多人一起直播特别火", nw.plain("最近团播特别火", Lang.ZH))
        // D-002W：标准档快模型不认术语表，新词先直接换成目标语言译法；没有新词的句子原样不动
        assertEquals("我昨晚看group livestream看到两点", nw.mix("我昨晚看团播看到两点", Lang.ZH, Lang.EN))
        assertEquals("I watched a 团播 last night", nw.mix("I watched a tuanbo last night", Lang.EN, Lang.ZH))
        assertEquals("今天天气不错", nw.mix("今天天气不错", Lang.ZH, Lang.EN))
        // 普通句子不带新词术语
        val q = OfflineTranslator.buildPrompt("我们下午三点在地铁站见。", Lang.ZH, Lang.EN, adult = false)
        assertTrue(q, !q.contains("参考下面的翻译"))
        // 用户真机 12-22 两次报“tuanbowl 团播没译出来”：识别写成拼音/英文样子也要纠回团播并给术语
        assertEquals("我昨晚看团播看到两点", nw.fixAsr("我昨晚看tuanbowl看到两点", Lang.ZH))
        // 英语听成 tuan bowl：先按识别纠错换成 tuanbo，再给术语（字幕组核验后 tuan bowl 从写法挪进纠错写法）
        // 用户 12-23 真机第 4 次：英语一段讲团播的话里 Tuanbo 被认成 twine bowl（“卷进一个绳状碗里”）
        val twine = nw.fixAsr("and you scroll into a twine bowl.", Lang.EN)
        assertTrue(twine, nw.lookup(twine, Lang.EN, Lang.ZH).any { it.second == "团播" })
        val fixed = nw.fixAsr("I watched a tuan bowl last night", Lang.EN)
        assertTrue(fixed, nw.lookup(fixed, Lang.EN, Lang.ZH).any { it.second == "团播" })
    }

    @Test
    fun adultNewWordsOnlyInIntimateMode() {
        NewWords.install(nw)
        val text = "她专拍擦边，粉丝很多。"   // “擦边主播”“擦边视频”另有更长的词条（会先匹配），这里只测单独的“擦边”
        assertTrue(nw.lookup(text, Lang.ZH, Lang.EN).none { it.first == "擦边" })
        assertTrue(nw.lookup(text, Lang.ZH, Lang.EN, intimate = true).any { it.first == "擦边" })
        // 亲密模式关（AdultContext.forced 为假）时合并出的术语里没有成人向新词，开着才有
        com.offlinetranslator.app.mt.AdultContext.always = false
        assertTrue(NewWords.merge(emptyList(), text, Lang.ZH, Lang.EN).none { it.first == "擦边" })
        com.offlinetranslator.app.mt.AdultContext.always = true
        try {
            assertTrue(NewWords.merge(emptyList(), text, Lang.ZH, Lang.EN).any { it.first == "擦边" })
        } finally { com.offlinetranslator.app.mt.AdultContext.always = false }
    }

    @Test
    fun userWordsWinAndAreGated() {
        NewWords.install(nw)
        try {
            val ws = listOf(
                com.offlinetranslator.app.mt.UserWords.Word("团播", Lang.ZH, Lang.EN, "group live show", listOf("团剥")),
                com.offlinetranslator.app.mt.UserWords.Word("阿强", Lang.ZH, Lang.EN, "Ah Qiang", listOf("阿墙")),
                com.offlinetranslator.app.mt.UserWords.Word("小野猫", Lang.ZH, Lang.EN, "sex kitten", adult = true),
            )
            val json = com.offlinetranslator.app.mt.UserWords.toJson(ws)
            assertEquals(ws, com.offlinetranslator.app.mt.UserWords.parse(json))
            NewWords.setUser(com.offlinetranslator.app.mt.UserWords.entries(ws))
            val cur = NewWords.current!!
            // 用户的译法优先于新词表；用户写的“常被听成”换回来
            assertTrue(cur.lookup("我昨晚看团播", Lang.ZH, Lang.EN).contains("团播" to "group live show"))
            assertEquals("阿强明天来", cur.fixAsr("阿墙明天来", Lang.ZH))
            assertTrue(cur.lookup("阿强明天来", Lang.ZH, Lang.EN).contains("阿强" to "Ah Qiang"))
            // 标了只在亲密模式用的，关着不出
            assertTrue(cur.lookup("你这个小野猫", Lang.ZH, Lang.EN).none { it.first == "小野猫" })
            assertTrue(cur.lookup("你这个小野猫", Lang.ZH, Lang.EN, intimate = true).contains("小野猫" to "sex kitten"))
            // 新词表本身照常（没被用户词表盖掉的词）
            assertTrue(cur.lookup("我们去团建", Lang.ZH, Lang.EN).isNotEmpty())
        } finally {
            NewWords.setUser(emptyList())
        }
    }

    @Test
    fun copiedNewWordReplaced() {
        // RW15：用户 12-23 真机截图，英语说团播被认成 Tuanvo，译文“Tuanvo（图安沃）房间”
        NewWords.install(nw)
        val src = "After this, you open your phone and you scroll into a Tuanvo room."
        assertEquals("之后，你打开手机，滑动进入一个团播房间。",
            nw.fixCopied("之后，你打开手机，滑动进入一个Tuanvo（图安沃）房间。", src, Lang.EN, Lang.ZH))
        assertTrue(nw.lookup(src, Lang.EN, Lang.ZH).contains("tuanvo room" to "团播直播间"))
        assertTrue(nw.lookup("I saw Tuanvo today", Lang.EN, Lang.ZH).contains("tuanvo" to "团播"))
        // 长词已经译对了，不再动里面的短词
        assertEquals("进入团播直播间", nw.fixCopied("进入Tuanvo room", src, Lang.EN, Lang.ZH))
        // 译法本来就带原词的不算抄错；没空格的英文不按字母切
        val nft = "Are NFTs even worth anything anymore?"
        assertEquals("NFT数字收藏品还有价值吗?", nw.fixCopied("NFT数字收藏品还有价值吗?", nft, Lang.EN, Lang.ZH))
        // 拉丁字母译文（越南语）里留原词不算抄错，不动
        assertEquals("Đây là Tuanvo", nw.fixCopied("Đây là Tuanvo", src, Lang.EN, Lang.VI))
    }

    @Test
    fun updateDedupesAndKeepsBlockedWordsOut() {
        // 用户 12-23“别忘了每次更新去重，以前删掉的词也不会再被收回来”
        val dup = JSONObject().put("version", 99).put("entries", org.json.JSONArray()
            .put(JSONObject().put("id", "a").put("src", "zh").put("forms", org.json.JSONArray(listOf("团播"))).put("tr", JSONObject().put("en", "group livestream")))
            .put(JSONObject().put("id", "b").put("src", "zh").put("forms", org.json.JSONArray(listOf("团播", "团建"))).put("tr", JSONObject().put("en", "X")))
            .put(JSONObject().put("id", "a").put("src", "zh").put("forms", org.json.JSONArray(listOf("躺平"))).put("tr", JSONObject().put("en", "Y")))
            .put(JSONObject().put("id", "c").put("src", "th").put("forms", org.json.JSONArray(listOf("เฟล มาก"))).put("tr", JSONObject().put("zh", "1")))
            .put(JSONObject().put("id", "d").put("src", "th").put("forms", org.json.JSONArray(listOf("เฟลมาก"))).put("tr", JSONObject().put("zh", "2"))))
        val got = NewWords.parse(dup.toString())
        assertEquals(3, got.size)   // 重复编号 a 第二条、写法全被占的 d 不要
        assertEquals(listOf("团播" to "group livestream"), got.lookup("看团播", Lang.ZH, Lang.EN))
        assertEquals(listOf("团建" to "X"), got.lookup("去团建", Lang.ZH, Lang.EN))
        NewWords.install(nw)
        try {
            val bl = listOf(com.offlinetranslator.app.mt.UserWords.Blocked(Lang.ZH, "团播"))
            assertEquals(bl, com.offlinetranslator.app.mt.UserWords.parseBlocked(com.offlinetranslator.app.mt.UserWords.toJson(emptyList(), bl)))
            NewWords.setUser(emptyList(), com.offlinetranslator.app.mt.UserWords.blockedKeys(bl))
            assertTrue(NewWords.current!!.lookup("我昨晚看团播", Lang.ZH, Lang.EN).none { it.first == "团播" })
            // 词表更新（版本更高）装上后，停用的词照样不回来
            NewWords.install(NewWords.parse(JSONObject(File(assets, "lexicon/new_words.json").readText()).put("version", nw.version + 1).toString()))
            assertTrue(NewWords.current!!.lookup("我昨晚看团播", Lang.ZH, Lang.EN).none { it.first == "团播" })
            assertTrue(NewWords.current!!.lookup("我们去团建", Lang.ZH, Lang.EN).isNotEmpty())
            assertTrue(NewWords.builtin("zh", "团播") != null)
        } finally {
            NewWords.setUser(emptyList(), emptySet())
            NewWords.install(nw)
        }
    }

    @Test
    fun updaterAcceptsOnlyNewerValidList() {
        NewWords.install(nw)
        val newer = JSONObject(File(assets, "lexicon/new_words.json").readText()).put("version", nw.version + 1).toString()
        assertEquals(nw.version + 1, NewWords.parse(newer).version)
        val tooNewFormat = JSONObject(newer).put("format", NewWords.FORMAT + 1).toString()
        assertTrue(runCatching { NewWords.parse(tooNewFormat) }.isFailure)
    }
}
