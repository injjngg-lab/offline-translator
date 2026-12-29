package com.offlinetranslator.app

import com.offlinetranslator.app.diag.AmpAudio
import com.offlinetranslator.app.diag.AsrTrace
import com.offlinetranslator.app.diag.DiagFlag
import com.offlinetranslator.app.diag.DiagSys
import com.offlinetranslator.app.diag.MtTrace
import com.offlinetranslator.app.diag.RawAudio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** R115 诊断包新增数据的记录格式（纯计算部分）：电脑上的报告工具 tests/tools/diag_report.py 按这些栏读 */
class DiagTraceTest {
    @Test fun tokensWithTimes() {
        assertEquals("你@0.32 好@0.48 。@0.48", AsrTrace.toks(arrayOf("你", "好", "。"), floatArrayOf(0.32f, 0.48f, 0.48f)))
        // 没有时刻的模型只记字；词元里的空格写成 ▁，免得和分隔的空格混
        assertEquals("▁hello ▁world", AsrTrace.toks(arrayOf(" hello", " world"), FloatArray(0)))
        val many = Array(AsrTrace.MAX_TOKENS + 50) { "字" }
        val s = AsrTrace.toks(many, FloatArray(0))
        assertTrue(s, s.contains("省50个"))
        assertEquals(AsrTrace.MAX_TOKENS, s.split(' ').count { it == "字" })
    }

    /** 真机包里见过的那类情况（例句是编的）：带前 3 秒一起听，“今天”的“今”时刻落在切口前、前一段又没有它 → 记录里要看得出按时刻裁掉了什么 */
    @Test fun pieceShowsWhatWasTrimmed() {
        val toks = arrayOf("苹", "果", "今", "天", "下", "雨", "了", "好")
        val times = floatArrayOf(1.0f, 1.3f, 2.9f, 3.1f, 3.4f, 3.6f, 3.9f, 6.2f)
        val m = AsrTrace.piece(7, toks, times, lo = 3.0, hi = 6.0, beforeSec = 3.0, coreSec = 3.0, afterSec = 1.5, kept = "天下雨了", prev = "我买苹果")
        assertEquals(7L, m["of"])
        assertEquals("苹果今", m["head"])
        assertEquals("好", m["tail"])
        assertEquals("天下雨了", m["byTime"])
        assertEquals(false, m["seamChanged"])
        assertEquals(3.0, m["lo"]); assertEquals(6.0, m["hi"])
        // 切口对字把“今”补回来了：记录标出和按时刻的不一样
        val fixed = AsrTrace.piece(7, toks, times, 3.0, 6.0, 3.0, 3.0, 1.5, kept = "今天下雨了", prev = "我买苹果")
        assertEquals(true, fixed["seamChanged"])
        // 开头没带前文、末尾没带后文：lo/hi 不记
        val open = AsrTrace.piece(8, toks, times, -1.0, Double.MAX_VALUE, 0.0, 7.0, 0.0, "苹果今天下雨了好", "")
        assertNull(open["lo"]); assertNull(open["hi"])
        assertEquals("", open["head"]); assertEquals("", open["tail"])
    }

    @Test fun decodedRow() {
        val m = AsrTrace.decoded(3, "asr-zh-xiaomi", "zh", 32000, "你好", arrayOf("你", "好"), floatArrayOf(0.5f, 0.75f), 120)
        assertEquals(2.0, m["sec"]); assertEquals(2, m["n"]); assertEquals("你@0.5 好@0.75", m["toks"]); assertEquals("asr-zh-xiaomi", m["model"])
    }

    @Test fun promptRecordedOnceWhenHeadRepeats() {
        val head = "术语表……".repeat(200)
        val a = head + "上文一句。".repeat(100) + "把这句翻成英文：今天天气不错"
        val (f1, h1) = MtTrace.promptFields(a, "")
        assertEquals(a.length, f1["promptLen"])
        assertTrue((f1["prompt"] as String).length <= MtTrace.MAX_PROMPT + 20)
        assertTrue((f1["prompt"] as String).endsWith("今天天气不错"))
        assertNull(f1["sameHead"])
        // 草稿下一拍：开头一样，只是结尾多了几个字 → 只记结尾
        val b = a.dropLast(MtTrace.TAIL) + a.takeLast(MtTrace.TAIL).dropLast(2) + "很好"
        val (f2, h2) = MtTrace.promptFields(b, h1)
        assertEquals(true, f2["sameHead"])
        assertEquals(MtTrace.TAIL, (f2["promptTail"] as String).length)
        assertTrue((f2["promptTail"] as String).endsWith("很好"))
        assertEquals(h1, h2)
        // 开头变了（换了上文）→ 重新记全文
        val (f3, _) = MtTrace.promptFields("新的上文。" + b, h2)
        assertNull(f3["sameHead"]); assertTrue(f3.containsKey("prompt"))
        // 短提示词原样记
        assertEquals("短句", MtTrace.promptFields("短句", "").first["prompt"])
    }

    @Test fun sysParsing() {
        assertEquals(812345L, DiagSys.rssKb("Name:\tapp\nVmRSS:\t  812345 kB\nThreads:\t80\n"))
        assertNull(DiagSys.rssKb("Name:\tapp\n"))
        val root = Files.createTempDirectory("cpufreq").toFile()
        fun policy(n: Int, cur: Long, max: Long, hw: Long) = File(root, "policy$n").apply {
            mkdirs(); File(this, "scaling_cur_freq").writeText("$cur\n"); File(this, "scaling_max_freq").writeText("$max\n"); File(this, "cpuinfo_max_freq").writeText("$hw\n")
        }
        policy(0, 1_200_000, 2_000_000, 2_000_000); policy(6, 2_400_000, 2_800_000, 3_200_000)
        File(root, "policy4").mkdirs()   // 读不到的那组不记
        val s = DiagSys.cpuPolicies(root)
        assertEquals("1200/2000/2000 2400/2800/3200", s)
        assertTrue(DiagSys.throttled(s))
        assertFalse(DiagSys.throttled("1200/2000/2000 2400/3200/3200"))
        assertFalse(DiagSys.throttled(""))
        assertEquals("", DiagSys.cpuPolicies(File(root, "none")))
        root.deleteRecursively()
    }

    /** 亲密模式下（M6）新加的记录也不留原话：识别原样的字、切口留字、送进翻译模型和出来的内容都只剩字数 */
    @Test fun intimateModeScrubsNewTextFields() {
        val p = com.offlinetranslator.app.core.IntimatePrivacy
        val rows = listOf(
            AsrTrace.decoded(1, "m", "zh", 16000, "你好", arrayOf("你", "好"), floatArrayOf(0.1f, 0.2f), 5),
            AsrTrace.piece(1, arrayOf("你", "好"), floatArrayOf(0.1f, 3.2f), 3.0, 6.0, 3.0, 3.0, 0.0, "好", "你"),
            MtTrace.promptFields("把这句翻成英文：你好", "").first,
            mapOf("input" to "你好", "ctxSource" to "前文", "ctxTarget" to "context", "out" to "hello", "latest" to "你好", "promptTail" to "你好"),
            DiagFlag.row(1, "asr", "zh", "en", "你好", "hello"),
        )
        try {
            p.on.value = true
            for (r in rows) for ((k, v) in p.scrub(r)) if (v is String && k !in setOf("model", "lang", "type", "from", "to"))
                assertTrue("$k 没去掉原话：$v", v.startsWith(p.SCRUBBED) || v.isEmpty())
        } finally { p.on.value = false }
    }

    @Test fun flagRowAndTypes() {
        assertEquals(listOf("asr", "mt", "missed", "slow"), DiagFlag.TYPES)
        val m = DiagFlag.row(12, "missed", "zh", "en", "原文", "译文")
        assertEquals(12L, m["msg"]); assertEquals("missed", m["type"]); assertEquals("原文", m["src"]); assertEquals("译文", m["dst"])
    }

    /** 放大后的录音和放大前的各管各的文件：互不清对方的 */
    @Test fun ampAndRawPruneOwnFilesOnly() {
        val dir = Files.createTempDirectory("amp").toFile()
        val minute = RawAudio.BITRATE / 8 * 60
        val n = RawAudio.KEEP_SEC / 60 + 3
        for (i in 0 until n) File(dir, "amp-1766000000000-${i * 60000L}.m4a").writeBytes(ByteArray(minute))
        File(dir, "raw-1766000000000-0.m4a").writeBytes(ByteArray(minute))
        assertEquals(3, AmpAudio.prune(dir, RawAudio.KEEP_SEC))
        assertTrue(File(dir, "raw-1766000000000-0.m4a").exists())
        assertFalse("最旧的应先删", File(dir, "amp-1766000000000-0.m4a").exists())
        assertEquals(1766000000000L to 120000L, AmpAudio.key("amp-1766000000000-120000.m4a"))
        dir.deleteRecursively()
    }
}
