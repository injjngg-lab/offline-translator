package com.offlinetranslator.app

import com.offlinetranslator.app.diag.DiagJournal
import com.offlinetranslator.app.diag.DiagPackage
import com.offlinetranslator.app.diag.DiagUploader
import com.offlinetranslator.app.diag.ScreenRecorder
import com.offlinetranslator.app.diag.RawAudio
import com.offlinetranslator.app.audio.CaptureDiag
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * R71“上传诊断数据”：加密包格式、密钥类设置不进包、录音只留最近几段、上传凭据混淆。
 * 加密出来的样例写到 build/diag-selftest.otdiag，CI 传到收件箱后由开发者用私钥解开核对（tests/tools/diag_decrypt.py）。
 */
class DiagPackageTest {
    private val pubPem = listOf(File("src/main/assets/diag/diag_pub.pem"), File("app/src/main/assets/diag/diag_pub.pem"))
        .first { it.exists() }.readText()

    @Test fun encryptFormat() {
        val zip = DiagPackage.zip(mapOf("info.txt" to "诊断自检 selftest".toByteArray(), "journal.jsonl" to "{\"kind\":\"turn\"}\n".toByteArray()))
        val enc = DiagPackage.encrypt(zip, pubPem)
        assertArrayEquals(DiagPackage.MAGIC, enc.copyOfRange(0, DiagPackage.MAGIC.size))
        val wrappedLen = ((enc[8].toInt() and 0xff) shl 8) or (enc[9].toInt() and 0xff)
        assertEquals(384, wrappedLen)   // RSA-3072
        assertEquals(DiagPackage.MAGIC.size + 2 + 384 + 12 + zip.size + 16, enc.size)
        // 每次随机密钥：两次加密结果不同
        assertFalse(enc.contentEquals(DiagPackage.encrypt(zip, pubPem)))
        val out = File("build/diag-selftest.otdiag").apply { parentFile?.mkdirs() }
        out.writeBytes(enc)
    }

    @Test fun secretSettingsAreDropped() {
        listOf("geminiKey", "apiKey", "online_token", "mimoSecret", "password").forEach { assertTrue(it, DiagPackage.isSecretKey(it)) }
        listOf("myLang", "qualityTier", "showTiming", "diagKeepAudio", "pauseSec").forEach { assertFalse(it, DiagPackage.isSecretKey(it)) }
    }

    @Test fun maskRoundTrip() {
        val t = "github_pat_ABCdef123_xyz"
        val m = DiagUploader.mask(t)
        assertFalse(m.contains("github_pat"))
        assertEquals(t, DiagUploader.unmask(m))
        assertEquals("", DiagUploader.unmask(""))
        assertEquals("", DiagUploader.unmask("abc"))
    }

    @Test fun clipsPrunedToNewest() {
        val dir = Files.createTempDirectory("diagclips").toFile()
        val files = (1..35).map { i -> File(dir, "c$i.wav").apply { writeText("x"); setLastModified(1_000_000L + i * 1000) } }
        assertEquals(5, DiagJournal.pruneClips(dir, DiagJournal.MAX_CLIPS))
        assertFalse(files[0].exists()); assertTrue(files[34].exists())
        assertEquals(30, dir.listFiles()!!.size)
    }

    @Test fun wavHeader() {
        val s = FloatArray(16000) { if (it % 2 == 0) 0.5f else -2f }
        val w = DiagJournal.wav(s, 8000, 8000)
        assertEquals(44 + 16000, w.size)
        assertEquals("RIFF", String(w, 0, 4)); assertEquals("WAVE", String(w, 8, 4))
        assertEquals(DiagJournal.safeName("1766-12/ab:c"), "1766-12_ab_c")
    }

    @Test fun screenSizeAndPrune() {
        assertEquals(540 to 1200, ScreenRecorder.scaledSize(1080, 2400))
        assertEquals(540 to 1172, ScreenRecorder.scaledSize(1220, 2650))   // 都是偶数
        assertEquals(480 to 852, ScreenRecorder.scaledSize(480, 853))      // 小屏不放大
        val dir = Files.createTempDirectory("diagscreen").toFile()
        val n = ScreenRecorder.KEEP_SEGMENTS + 3
        val files = (1..n).map { i -> File(dir, "screen-${1_766_000_000_000L + i * 30_000}.mp4").apply { writeText("x") } }
        assertEquals(3, ScreenRecorder.prune(dir, ScreenRecorder.KEEP_SEGMENTS))
        assertFalse(files[2].exists()); assertTrue(files[3].exists()); assertTrue(files[n - 1].exists())
    }

    @Test fun rawPruneKeepsAboutTenMinutes() {
        val dir = Files.createTempDirectory("diagraw").toFile()
        val minute = RawAudio.BITRATE / 8 * 60   // 一分钟大约这么多字节
        val n = RawAudio.KEEP_SEC / 60 + 4
        val files = (0 until n).map { i -> File(dir, "raw-1766000000000-${i * 60_000}.m4a").apply { writeBytes(ByteArray(minute)) } }
        assertEquals(4, RawAudio.prune(dir, RawAudio.KEEP_SEC))
        assertFalse(files[3].exists()); assertTrue(files[4].exists()); assertTrue(files[n - 1].exists())
        assertEquals(1766000000000L to 120000L, RawAudio.key("raw-1766000000000-120000.m4a"))
    }

    @Test fun codecLogLinesAreFiltered() {
        assertTrue(DiagPackage.isCodecNoise("12-23 06:17:21.714  5020  5121 D CCodecBufferChannel: [c2.android.avc.encoder#123] queue"))
        assertTrue(DiagPackage.isCodecNoise("12-23 06:17:21.714  5020  5121 I MPEG4Writer: Received total/0-length (12/0) buffers"))
        assertFalse(DiagPackage.isCodecNoise("12-23 06:17:21.714  5020  5121 I ConversationController: 切段"))
        assertFalse(DiagPackage.isCodecNoise("--------- beginning of main"))
    }

    @Test fun captureDiagSegmentStats() {
        CaptureDiag.rawEnabled = false
        val d = CaptureDiag()
        d.begin()
        val loud = FloatArray(512) { 0.1f }
        // 前 1 秒倍数 1，后 1 秒倍数 4
        repeat(32) { d.raw(loud, 512); d.window(512, 1f, true, true) }
        repeat(32) { d.raw(loud, 512); d.window(512, 4f, true, null) }
        d.cut("pause", 16000, 16000)
        val m = d.takeSeg()!!
        assertEquals("pause", m["cut"])
        assertEquals(1000L, m["segStartMs"]); assertEquals(2000L, m["segEndMs"])
        assertEquals(4.0, m["gainMed"]); assertEquals(-20.0, m["rawRmsDb"])
        assertEquals(null, d.takeSeg())   // 取一次就清掉
        d.rebase()
        d.cut("force", 0, 8000, mid = true)
        assertEquals(2048L, d.takeSeg()!!["segStartMs"])   // 重置后的编号从收音时钟 64 窗 × 512 = 2.048 秒算起
        d.end()
    }
}
