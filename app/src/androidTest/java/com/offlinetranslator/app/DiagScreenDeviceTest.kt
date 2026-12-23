package com.offlinetranslator.app

import android.media.MediaMetadataRetriever
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offlinetranslator.app.diag.ScreenRecorder
import kotlinx.coroutines.delay
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * R71 第二批（D-002G）对话页录屏：只截本 App 窗口、编码成 mp4，能播放、时长对得上、画面里有字。
 * 抽一帧存到 files/ci/shots/diag-screen-frame.png（CI 取回界面截图时一起带出来看）。
 */
@RunWith(AndroidJUnit4::class)
class DiagScreenDeviceTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun recordsOwnWindowToMp4() {
        rule.setContent {
            var n by remember { mutableIntStateOf(0) }
            LaunchedEffect(Unit) { while (true) { delay(100); n++ } }
            Text("诊断录屏测试 第 $n 帧")
        }
        rule.waitForIdle()
        val act = rule.activity
        val dir = ScreenRecorder.dir(act)
        dir.listFiles()?.forEach { it.delete() }
        rule.runOnUiThread { ScreenRecorder.start(act) { true } }
        // 测试里 Compose 的时钟不会自己走，手动推进让界面真的每 0.1 秒重画
        repeat(40) { rule.mainClock.advanceTimeBy(100); Thread.sleep(100) }
        rule.runOnUiThread { ScreenRecorder.stop() }
        Thread.sleep(2500)
        val vids = dir.listFiles()?.filter { it.name.endsWith(".mp4") }.orEmpty()
        assertTrue("应有录屏文件：${dir.list()?.toList()}", vids.isNotEmpty())
        val v = vids.maxByOrNull { it.length() }!!
        assertTrue("录屏文件太小：${v.length()}", v.length() > 2_000)
        val r = MediaMetadataRetriever()
        r.setDataSource(v.absolutePath)
        val durMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        assertTrue("时长不对：$durMs ms", durMs in 2000..6000)
        assertTrue("宽度不对：$w", w in 100..ScreenRecorder.WIDTH)
        val frame = r.getFrameAtTime(durMs * 500L)
        r.release()
        assertTrue("取不到画面", frame != null)
        val shots = File(act.filesDir, "ci/shots").apply { mkdirs() }
        File(shots, "diag-screen-frame.png").outputStream().use { frame!!.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        android.util.Log.i("OnDeviceTest", "诊断录屏：${v.name} ${v.length()} 字节，${durMs} ms，宽 $w")
    }
}
