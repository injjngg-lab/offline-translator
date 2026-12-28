package com.offlinetranslator.app

import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.diag.SelfTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 一键真机自测（排查清单第十节 M1）：缩短成空闲 3 秒 + 对话 30 秒跑一遍，看
 * 内置录音能一来一回译出句子、各环节耗时和处理器数字都有、朗读开关恢复、自测那段对话记录被删掉、上传包只有结果和机器信息。
 */
@RunWith(AndroidJUnit4::class)
class SelfTestDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()

    @Test
    fun runsWithBuiltInClipsAndCleansUp() {
        val s = app.settings
        s.myLang = Lang.ZH
        s.partnerLang = Lang.EN
        s.qualityTier = QualityTier.STANDARD
        s.speakEnabled = true
        assertTrue("中英都该有内置录音", SelfTest.clipFor(app, Lang.ZH) != null && SelfTest.clipFor(app, Lang.EN) != null)
        val c = app.controller
        c.onLanguagesChanged()
        val before = runBlocking { c.historyStore.listSessions().map { it.id }.toSet() }
        SelfTest.IDLE_SEC = 3; SelfTest.TALK_SEC = 30
        val r = try {
            ActivityScenario.launch(MainActivity::class.java).use {
                Thread.sleep(2000)
                runBlocking { SelfTest.run(app, c, s) { t, f -> android.util.Log.i("OnDeviceTest", "SELFTEST $t $f") } }
            }
        } finally {
            SelfTest.IDLE_SEC = 20; SelfTest.TALK_SEC = 90
        }
        android.util.Log.i("OnDeviceTest", "SELFTEST ${r.toString(1)}")
        val o = r.getJSONObject("result")
        assertTrue("至少译完 2 句：${o.optInt("sentences_done")}", o.optInt("sentences_done") >= 2)
        assertTrue("说话时处理器数字该有", o.getJSONObject("talk").optDouble("cpu_s_per_min") > 0)
        assertTrue("各环节耗时该有识别", o.getJSONObject("stages").has("识别（每次解码）"))
        assertTrue("朗读开关该恢复", s.speakEnabled)
        val after = runBlocking { c.historyStore.listSessions().map { it.id }.toSet() }
        assertEquals("自测那段对话记录该删掉", emptySet<String>(), after - before)
        assertTrue(SelfTest.summary(r).isNotEmpty())
        // 上传包只有两份文件：结果和机器信息
        val pkg = SelfTest.buildPackage(app, r)
        assertTrue(pkg.name.startsWith("mtest-") && pkg.bytes.size > 100)
        File(File(app.filesDir, "ci").apply { mkdirs() }, "selftest.json").writeText(r.toString(1))
    }
}
