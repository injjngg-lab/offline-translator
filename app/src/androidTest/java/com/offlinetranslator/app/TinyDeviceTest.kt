package com.offlinetranslator.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offlinetranslator.app.asr.SpeechRecognizer
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.model.ModelCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * D-001Y：韩语、老挝语 TinyASR 走 App 自己的 SpeechRecognizer 加载、识别、出草稿、反复释放再加载。
 * 由 .github/workflows/tiny-device.yml 单独跑（只装这两个模型，录音 testdata/ko.wav、lo.wav）；没有模型时跳过。
 */
@RunWith(AndroidJUnit4::class)
class TinyDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private fun log(msg: String) = android.util.Log.i("TinyDeviceTest", msg)

    private fun moveTree(from: File, to: File) {
        if (from.isDirectory) {
            to.mkdirs(); from.listFiles()?.forEach { moveTree(it, File(to, it.name)) }; from.delete()
        } else if (!from.renameTo(to)) { from.copyTo(to, overwrite = true); from.delete() }
    }

    private fun wav(f: File): FloatArray {
        val b = f.readBytes()
        var p = 12
        while (p + 8 <= b.size) {
            val id = String(b, p, 4); val n = ByteBuffer.wrap(b, p + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (id == "data") {
                val sb = ByteBuffer.wrap(b, p + 8, minOf(n, b.size - p - 8)).order(ByteOrder.LITTLE_ENDIAN)
                return FloatArray(sb.remaining() / 2) { sb.short / 32768f }
            }
            p += 8 + n
        }
        error("不是 wav：$f")
    }

    @Test
    fun koreanAndLaoRecognize() {
        val ci = File(app.filesDir, "ci")
        File(ci, "models").listFiles()?.forEach { moveTree(it, File(app.models.root, it.name)) }
        if (!app.models.isInstalled(ModelCatalog.ASR_KO_TINY) || !app.models.isInstalled(ModelCatalog.ASR_LO_TINY)) { log("没有 TinyASR，跳过"); return }
        val rec = SpeechRecognizer(app.models, { QualityTier.STANDARD }) { 4 }
        for ((lang, file, script) in listOf(Triple(Lang.KO, "ko.wav", '\uAC00'..'\uD7A3'), Triple(Lang.LO, "lo.wav", '\u0E80'..'\u0EFF'))) {
            val x = wav(File(ci, "testdata/$file"))
            var first = ""
            repeat(3) { round ->
                var t = System.currentTimeMillis()
                rec.preload(lang)
                val load = System.currentTimeMillis() - t
                t = System.currentTimeMillis()
                val text = rec.recognize(lang, x)
                log("${lang.code} 第 ${round + 1} 轮：加载 $load ms，识别 ${x.size / 16000.0} 秒录音 ${System.currentTimeMillis() - t} ms：$text")
                assertTrue("${lang.code} 该认出本国文字：$text", text.count { it in script } >= 5)
                if (round == 0) first = text else assertEquals("重新加载后结果该一样", first, text)
                assertTrue("草稿也该出字", rec.recognizeDraft(lang, x).isNotBlank())
                assertEquals("", rec.recognize(lang, FloatArray(16000 * 2)))   // 静音不出字、不崩
                rec.release()
            }
        }
        assertFalse("没崩就不该退回原来的模型", ModelCatalog.tinyBroken)
        assertFalse(File(app.models.root, ".loading-asr-tiny").exists())
    }
}
