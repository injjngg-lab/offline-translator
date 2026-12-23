package com.offlinetranslator.app

import com.offlinetranslator.app.diag.DiagJournal
import com.offlinetranslator.app.diag.DiagPackage
import com.offlinetranslator.app.diag.DiagUploader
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
}
