package com.offlinetranslator.app

import com.offlinetranslator.app.core.IntimatePrivacy
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.history.HistoryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** M6（用户 12-27 同意）：亲密模式下默认不存对话记录、诊断不留原话和录音 */
class IntimatePrivacyTest {
    private val dir = Files.createTempDirectory("m6").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After fun tearDown() {
        IntimatePrivacy.on.value = false
        IntimatePrivacy.keepHistory = false
        scope.cancel()
        dir.deleteRecursively()
    }

    @Test fun intimateOnSkipsHistoryByDefault() = runBlocking {
        val store = HistoryStore(dir, clock = { 1_700_000_000_000L }, scope = scope)
        IntimatePrivacy.on.value = true
        assertNull(store.append(Side.PARTNER, Lang.EN, Lang.ZH, "Take it off", "脱了"))
        assertTrue(store.listSessions().isEmpty())
        IntimatePrivacy.keepHistory = true   // 设置里选了“亲密模式下也保存”
        assertNotNull(store.append(Side.PARTNER, Lang.EN, Lang.ZH, "Take it off", "脱了"))
        IntimatePrivacy.keepHistory = false
        IntimatePrivacy.on.value = false     // 关着亲密模式照常存
        assertNotNull(store.append(Side.ME, Lang.ZH, Lang.EN, "去机场", "To the airport"))
        assertEquals(2, store.listSessions().sumOf { it.count })
    }

    @Test fun diagTextOnlyKeepsLengthInIntimateMode() {
        val f = mapOf("msg" to 7L, "heard" to "脱了吧", "src" to "脱了吧", "dst" to "Take it off", "model" to "vnx", "asrMs" to 120L)
        assertEquals(f, IntimatePrivacy.scrub(f))   // 关着：原样
        IntimatePrivacy.on.value = true
        val s = IntimatePrivacy.scrub(f)
        assertEquals("${IntimatePrivacy.SCRUBBED} 3", s["src"])
        assertEquals("${IntimatePrivacy.SCRUBBED} 11", s["dst"])
        assertEquals("vnx", s["model"])
        assertEquals(120L, s["asrMs"])
        assertFalse(s.values.any { it is String && ("脱" in it || "Take" in it) })
    }
}
