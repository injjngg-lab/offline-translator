package com.offlinetranslator.app

import com.offlinetranslator.app.asr.AsrSplit
import com.offlinetranslator.app.asr.TinyText
import com.offlinetranslator.app.asr.TinyText.Piece
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TinyTextTest {
    @Test
    fun joinMarksAreRespected() {
        // join = 和前一片连写：不看它韩语会变成逐字空格
        assertEquals("세계 경제가 많이", TinyText.join(listOf(Piece("세계", false), Piece("경제", false), Piece("가", true), Piece("많이", false))))
        assertEquals("ເປັນໄປໄດ້", TinyText.join(listOf(Piece("ເປັນ", false), Piece("ໄປ", true), Piece("ໄດ້", true))))
        assertEquals("", TinyText.join(emptyList()))
    }

    @Test
    fun quietSpeechIsMadeLouder() {
        val quiet = floatArrayOf(0.1f, -0.2f, 0.05f)
        assertEquals(0.5f, -TinyText.louder(quiet)[1], 1e-6f)
        assertEquals(0.25f, TinyText.louder(quiet)[0], 1e-6f)
        val ok = floatArrayOf(0.5f, -0.1f)
        assertTrue("够响的一个采样都不改", TinyText.louder(ok) === ok)
        assertEquals("最多 8 倍，几乎没声音的不放成噪声", 0.08f, TinyText.louder(floatArrayOf(0.01f))[0], 1e-6f)
        val silent = FloatArray(4)
        assertTrue(TinyText.louder(silent) === silent)
    }

    @Test
    fun longVietnameseIsCutAtAQuietSpot() {
        val s = 16000
        val short = FloatArray(16 * s) { 0.3f }
        assertEquals("16 秒以内不切", listOf(0 to 16 * s), AsrSplit.pieces(short))
        val x = FloatArray(25 * s) { if (it in 13 * s until 13 * s + 1600) 0.001f else 0.3f }
        assertEquals("切在 13 秒的停顿正中", listOf(0 to 13 * s + 800, 13 * s + 800 to 25 * s), AsrSplit.pieces(x))
        val long = AsrSplit.pieces(FloatArray(40 * s) { 0.3f })
        assertTrue(long.all { (a, b) -> b - a in 1..16 * s })
        assertEquals("首尾相接，不丢录音", 0 to 40 * s, long.first().first to long.last().second)
        assertTrue(long.zipWithNext().all { (p, q) -> p.second == q.first })
        // D-001DN：16 秒多一点、停顿在最后的段，不能切出不到 1 秒的尾巴（越南语模型收到太短的片会报错）
        val n = 16 * s + 300
        val tail = FloatArray(n) { if (it >= n - 2000) 0.0001f else 0.3f }
        val p = AsrSplit.pieces(tail)
        assertTrue(p.toString(), p.all { (a, b) -> b - a >= AsrSplit.MIN_TAIL && b - a <= 16 * s })
        assertEquals(n, p.last().second)
    }

    @Test
    fun guardGivesNewVersionOneMoreTry() {
        val dir = java.nio.file.Files.createTempDirectory("tiny").toFile()
        try {
            fun start(v: String) = com.offlinetranslator.app.asr.TinyGuard(dir, v)
            assertFalse(start("1").onStart())
            start("1").beforeLoad()                       // 断在加载里
            assertFalse("断一次还用", start("1").onStart())
            start("1").beforeLoad()
            assertTrue("连着两次就不用了", start("1").onStart())
            assertTrue("同一版一直不用", start("1").onStart())
            assertFalse("换版本再试一次", start("2").onStart())
            start("2").beforeLoad()
            assertTrue("新版又断，直接算用不了", start("2").onStart())
            assertFalse(start("3").onStart())
            start("3").run { beforeLoad(); afterLoad(); worked() }
            start("3").beforeLoad()
            assertFalse("加载成功过，从头数", start("3").onStart())
        } finally { dir.deleteRecursively() }
    }

    /** D-017E：大号 Cohere 用同一个保险；以前的版本断一次就永久停用，留下的标记更新后要能重新试 */
    @Test
    fun oldPermanentCohereMarkIsRetried() {
        val dir = java.nio.file.Files.createTempDirectory("guard").toFile()
        try {
            val id = com.offlinetranslator.app.model.ModelCatalog.ASR_EN_COHERE.id
            fun start(v: String) = com.offlinetranslator.app.asr.TinyGuard(dir, v, id)
            java.io.File(dir, ".broken-$id").writeText("1766600000000")   // 旧版写的是时间
            assertFalse("更新后重新试大号", start("2").onStart())
            start("2").run { beforeLoad(); afterLoad(); worked() }
            assertFalse("能加载就一直用", start("2").onStart())
            start("2").run { beforeLoad(); afterLoad() }                    // 报错没崩
            assertFalse("只是报错，下次再试", start("2").onStart())
            java.io.File(dir, ".broken-$id").writeText("1766600000000")
            assertFalse(start("3").onStart())
            start("3").beforeLoad()
            assertTrue("重试又断：这一版不用，不反复闪退", start("3").onStart())
            assertFalse("和 TinyASR 的标记互不影响", com.offlinetranslator.app.asr.TinyGuard(dir, "3").onStart())
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun koreanWhisperRescue() {
        assertTrue("整段没出字、不是纯噪声：补听", TinyText.koNeedsRescue("", 3.0, 16.0))
        assertTrue("5 秒只出 3 个字也补", TinyText.koNeedsRescue("그래서.", 5.0, 16.0))
        assertFalse("正常语速不补", TinyText.koNeedsRescue("그렇게 해야 되는데", 1.8, 40.0))
        assertFalse("很吵、多半是噪声", TinyText.koNeedsRescue("", 3.0, 6.0))
        assertFalse(TinyText.koNeedsRescue("", 0.1, null))
        assertTrue(TinyText.koRescueBetter("", "박준영 돈 안되는"))
        assertFalse("噪声里常冒出的单字不要", TinyText.koRescueBetter("", "그."))
        assertFalse("写成别的语言不要", TinyText.koRescueBetter("", "嗯那个什么"))
        assertFalse("没比原来多", TinyText.koRescueBetter("네 알겠어요", "네"))
        // D-001T 老挝语再听一遍
        assertTrue("整段没出字：再听", TinyText.loNeedsRescue(""))
        assertTrue("只出了标点也算没出字", TinyText.loNeedsRescue(" . "))
        assertFalse("出了字就不再听", TinyText.loNeedsRescue("ສະບາຍດີ"))
        assertTrue(TinyText.loRescueBetter("ມື້ນີ້ຂ້ອຍຈະໄປຕະຫຼາດກັບແມ່"))
        assertFalse("噪声里冒出来的短句不要", TinyText.loRescueBetter("ທຸກຄົນທີ່"))
        assertFalse("不是老挝文不要", TinyText.loRescueBetter("this is some english text here"))
    }
}
