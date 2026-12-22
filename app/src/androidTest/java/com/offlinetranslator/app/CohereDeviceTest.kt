package com.offlinetranslator.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offlinetranslator.app.asr.SpeechRecognizer
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.model.ModelCatalog
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 12-22 真机 0.1.0-8078e25 闪退（onnxruntime SIGSEGV）排查：Cohere Transcribe 2.0（2.2 GB，外置权重 .onnx.data）
 * 在 App 里从没真正加载过（模拟器测试不装它）。这里走 App 自己的 SpeechRecognizer 加载并识别：
 * 阿拉伯语（language=ar）、英语高质量档（language=en）、英语 preload（预热半秒静音）。进程崩了 instrumentation 会报 Process crashed。
 * 只由 .github/workflows/cohere-device.yml 单独跑（普通模拟器测试没有这个模型，会自动跳过）。
 */
@RunWith(AndroidJUnit4::class)
class CohereDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private fun log(msg: String) = android.util.Log.i("CohereDeviceTest", msg)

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
    fun cohereLoadsAndRecognizes() {
        val ci = File(app.filesDir, "ci")
        File(ci, "models").listFiles()?.forEach { moveTree(it, File(app.models.root, it.name)) }
        if (!app.models.isInstalled(ModelCatalog.ASR_AR_COHERE)) { log("没有 Cohere，跳过"); return }
        val en = wav(File(ci, "testdata/en.wav"))
        log("Cohere 已就位，英语录音 ${en.size / 16000.0} 秒")
        val rec = SpeechRecognizer(app.models, { QualityTier.HIGH }) { 4 }
        // D-004E：阿拉伯语仍用 Omnilingual（AR_USE_COHERE=false），这里只测英语用的 2B
        assertTrue("英语高质量档该用 2B", ModelCatalog.asrPackFor(Lang.EN, QualityTier.HIGH) == ModelCatalog.ASR_EN_COHERE)
        var t = System.currentTimeMillis()
        val e1 = rec.recognizeAccurate(Lang.EN, en)
        log("英语识别器加载+识别 ${System.currentTimeMillis() - t} ms：$e1")
        t = System.currentTimeMillis()
        val e2 = rec.recognizeAccurate(Lang.EN, en)
        log("英语第二次识别 ${System.currentTimeMillis() - t} ms：$e2")
        rec.preload(Lang.EN)
        log("preload(EN) 完成")
        val long = FloatArray(16000 * 25) { en[it % en.size] }
        t = System.currentTimeMillis()
        val e3 = rec.recognizeAccurate(Lang.EN, long)
        log("25 秒长段 ${System.currentTimeMillis() - t} ms：${e3.length} 字")
        rec.release()
        assertTrue("英语没认出字", e1.isNotBlank())
        assertTrue("加载完 2B 的保险标记该删掉", !File(app.models.root, ".loading-${ModelCatalog.ASR_EN_COHERE.id}").exists())
        assertTrue("没崩就不该退回 Nano", !ModelCatalog.cohere2bBroken)
    }
}
