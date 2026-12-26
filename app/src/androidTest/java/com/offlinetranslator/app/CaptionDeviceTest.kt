package com.offlinetranslator.app

import android.content.Intent
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.media.CaptureService
import com.offlinetranslator.app.media.ProjectionRequestActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 实时字幕 V1 整机（R55）：开字幕模式（内录 + 悬浮窗）→ 本应用用媒体用途念一句英语（模拟别的软件放视频）→
 * 字幕里应出现灰字、定稿原文和中文译文；记下“开始念到第一次出灰字/定稿/译文出来”的时间；× 关掉后服务结束。
 * 为了能录到自己念的声音，这里不排除本应用（真实使用时排除，避免把自己的朗读再识别一遍）。
 */
@RunWith(AndroidJUnit4::class)
class CaptionDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private fun log(msg: String) = android.util.Log.i("OnDeviceTest", "CAPTION $msg")

    private fun shell(cmd: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
    }

    private fun waitUntil(ms: Long, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (!cond()) {
            if (System.currentTimeMillis() > end) return false
            Thread.sleep(50)
        }
        return true
    }

    @Test
    fun captionsEnglishMediaIntoChinese() = runBlocking {
        assumeTrue("安卓 10 以下没有内录", Build.VERSION.SDK_INT >= 29)
        assumeTrue("没有英语离线朗读", app.controller.speaker.hasOfflineVoice(Lang.EN))
        app.controller.settings.myLang = Lang.ZH
        app.controller.settings.partnerLang = Lang.EN
        com.offlinetranslator.app.media.CaptionLang.set(app, null) // 默认自动：英语/中文之间每句判断
        shell("appops set ${app.packageName} SYSTEM_ALERT_WINDOW allow")
        shell("appops set ${app.packageName} PROJECT_MEDIA allow")
        app.startActivity(
            Intent(app, ProjectionRequestActivity::class.java)
                .putExtra(CaptureService.EXTRA_EXCLUDE_SELF, false)
                .putExtra(CaptureService.EXTRA_CAPTION, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        val on = waitUntil(10000) { CaptureService.state.value.captioning }
        log("字幕模式启动=$on 错误=${CaptureService.state.value.error}")
        assertTrue("字幕模式没启动：${CaptureService.state.value.error}", on)
        Thread.sleep(800)

        var firstGray = -1L
        var firstFinal = -1L
        var firstTr = -1L
        val t0 = System.currentTimeMillis()
        val watcher = Thread {
            while (System.currentTimeMillis() - t0 < 40000) {
                val v = CaptureService.captionView.value
                val now = System.currentTimeMillis() - t0
                if (firstGray < 0 && (v.grayStable.isNotBlank() || v.grayTail.isNotBlank())) firstGray = now
                if (firstFinal < 0 && v.lines.isNotEmpty()) firstFinal = now
                if (firstTr < 0 && v.lines.any { it.translation.isNotBlank() }) firstTr = now
                // 等到“有原文的那一行拿到中文译文”才收：慢机器上句尾可能另切出一小段先定稿，不能看到别的行定稿就走
                if (v.lines.any { l -> l.done && l.original.isNotBlank() && l.translation.any { it.code in 0x4E00..0x9FFF } }) break
                Thread.sleep(20)
            }
        }
        watcher.start()
        val sentence = "Excuse me, where is the train station? I want to buy two tickets to the airport, please."
        app.controller.speaker.speak(sentence, Lang.EN, 1.0f)
        val speakMs = System.currentTimeMillis() - t0
        watcher.join(45000)
        val v = CaptureService.captionView.value
        log("念完用时 $speakMs ms；第一次灰字 $firstGray ms、第一次定稿 $firstFinal ms、第一次译文 $firstTr ms（从开始念算）")
        log("定稿：" + v.lines.joinToString(" | ") { "${it.original} → ${it.translation}" })
        assertTrue("没出灰字也没定稿", firstGray >= 0 || firstFinal >= 0)
        val heard = v.lines.joinToString(" ") { it.original }.lowercase()
        assertTrue("识别结果里没有 station/ticket/airport：$heard",
            listOf("station", "ticket", "airport").any { heard.contains(it) })
        assertTrue("没有中文译文", v.lines.any { t -> !t.translation.startsWith("（") && t.translation.any { it.code in 0x4E00..0x9FFF } })
        // 一键上传诊断数据里要有字幕的逐句记录（原文、译文、各段耗时），真机慢在哪一步靠它看
        val capRec = waitUntil(20000) { com.offlinetranslator.app.diag.DiagJournal.snapshot().any { it.contains("\"kind\":\"caption\"") } }
        log("诊断记录：" + com.offlinetranslator.app.diag.DiagJournal.snapshot().lastOrNull { it.contains("\"kind\":\"caption\"") }.orEmpty().take(600))
        assertTrue("诊断记录里没有字幕逐句记录", capRec)

        CaptureService.stop(app)
        assertTrue("关掉后服务没结束", waitUntil(5000) { !CaptureService.state.value.active })
        // 关掉后要能可靠地再打开（再开一次、再关一次）
        Thread.sleep(500)
        app.startActivity(
            Intent(app, ProjectionRequestActivity::class.java)
                .putExtra(CaptureService.EXTRA_EXCLUDE_SELF, false)
                .putExtra(CaptureService.EXTRA_CAPTION, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        val again = waitUntil(10000) { CaptureService.state.value.captioning }
        log("关掉后再开=$again 错误=${CaptureService.state.value.error}")
        assertTrue("关掉后再开没启动：${CaptureService.state.value.error}", again)
        CaptureService.stop(app)
        assertTrue("第二次关掉后服务没结束", waitUntil(5000) { !CaptureService.state.value.active })
    }
}
