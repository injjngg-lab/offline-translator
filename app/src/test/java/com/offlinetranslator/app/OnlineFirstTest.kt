package com.offlinetranslator.app

import com.offlinetranslator.app.core.OnlineFirst
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Collections

/** 联网优先、离线同时跑：联网失败要马上接上离线，联网成功要停掉离线 */
class OnlineFirstTest {
    private fun shown() = Collections.synchronizedList(ArrayList<String>())

    @Test
    fun onlineWinsAndOfflineIsStopped() = runBlocking {
        val ui = shown()
        var offlineCancelled = false
        val r = OnlineFirst().run(
            online = { cb -> delay(50); cb("Hel"); delay(20); cb("Hello"); "Hello" },
            offline = { cb ->
                try {
                    cb("离线1"); delay(5_000); "离线"
                } catch (e: kotlinx.coroutines.CancellationException) {
                    offlineCancelled = true; throw e
                }
            },
            onPartial = { ui.add(it) },
            onSwitch = { ui.add("<switch>") },
        )
        assertTrue(r.viaOnline)
        assertEquals("Hello", r.text)
        assertTrue("联网出字后要停掉离线", offlineCancelled)
        assertEquals(listOf("Hel", "Hello"), ui) // 离线的半成品从没显示过
    }

    @Test
    fun onlineFailsBeforeFirstWordReusesOfflineAlreadyRunning() = runBlocking {
        val ui = shown()
        val offlineDone = CompletableDeferred<Unit>()
        var offlineRuns = 0
        val t0 = System.currentTimeMillis()
        val r = OnlineFirst().run(
            online = { _ -> offlineDone.await(); delay(10); throw IOException("联网翻译超时") },
            offline = { cb -> offlineRuns++; cb("你"); cb("你好"); offlineDone.complete(Unit); "你好" },
            onPartial = { ui.add(it) },
            onSwitch = { ui.add("<switch>") },
        )
        assertFalse(r.viaOnline)
        assertEquals("你好", r.text)
        assertEquals("离线只跑一次（接上后台已经跑完的结果）", 1, offlineRuns)
        assertEquals(listOf("<switch>", "你好"), ui)
        assertTrue(System.currentTimeMillis() - t0 < 2_000)
        assertTrue(r.error is IOException)
    }

    @Test
    fun onlineFailsMidwayRestartsOffline() = runBlocking {
        val ui = shown()
        var offlineRuns = 0
        val r = OnlineFirst().run(
            online = { cb -> delay(30); cb("I'm sorry"); throw IOException("联网模型拒绝翻译这句") },
            offline = { cb -> offlineRuns++; delay(100); cb("爸爸"); "爸爸的小宝贝" },
            onPartial = { ui.add(it) },
            onSwitch = { ui.add("<switch>") },
        )
        assertFalse(r.viaOnline)
        assertEquals("爸爸的小宝贝", r.text)
        assertEquals("后台那次被停掉了，所以从头再跑一次", 2, offlineRuns)
        assertEquals(listOf("I'm sorry", "<switch>", "爸爸"), ui)
    }

    @Test
    fun offlineFailureDoesNotBreakOnline() = runBlocking {
        val r = OnlineFirst().run(
            online = { cb -> delay(50); cb("Hi"); "Hi" },
            offline = { _ -> throw IOException("离线模型没下载") },
            onPartial = {},
            onSwitch = {},
        )
        assertTrue(r.viaOnline)
        assertEquals("Hi", r.text)
    }

    @Test
    fun bothFailingSurfacesOfflineError() = runBlocking {
        try {
            withTimeout(2_000) {
                OnlineFirst().run(
                    online = { _ -> delay(20); throw IOException("断网") },
                    offline = { _ -> throw IOException("离线模型没下载") },
                    onPartial = {},
                    onSwitch = {},
                )
            }
            throw AssertionError("应当抛出离线的错误")
        } catch (e: IOException) {
            assertEquals("离线模型没下载", e.message)
        }
    }
}
