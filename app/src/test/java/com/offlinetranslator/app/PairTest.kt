package com.offlinetranslator.app

import com.offlinetranslator.app.pair.PairDiff
import com.offlinetranslator.app.pair.PairNet
import com.offlinetranslator.app.pair.PairProtocol
import com.offlinetranslator.app.pair.PairServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.Socket
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 双机对话（R105，D-001SJ）：本机小服务、协议、只发变了的、挑本机地址 */
class PairTest {
    private var server: PairServer? = null
    @After fun tearDown() { server?.stop() }

    private fun bubble(id: Long, byHost: Boolean, src: String, tr: String, done: Boolean = true) =
        PairProtocol.Bubble(id, byHost, if (byHost) "zh" else "en", if (byHost) "en" else "zh", src, tr, done)

    @Test fun guestSeesOwnLanguageFirst() {
        // 主机说中文 → 对方（英语）大字是英文译文；对方说英语 → 大字是他自己的原话
        val a = JSONObject(PairProtocol.msg(bubble(1, true, "你好", "Hello"), "en"))
        assertEquals("Hello", a.getString("mine")); assertEquals("你好", a.getString("other")); assertEquals("host", a.getString("who"))
        val b = JSONObject(PairProtocol.msg(bubble(2, false, "Where is the station?", "车站在哪里？"), "en"))
        assertEquals("Where is the station?", b.getString("mine")); assertEquals("guest", b.getString("who"))
    }

    @Test fun diffSendsOnlyChanges() {
        val d = PairDiff { "en" }
        assertEquals(1, d.update(listOf(bubble(1, true, "你好", "Hel", done = false))).size)
        assertEquals(0, d.update(listOf(bubble(1, true, "你好", "Hel", done = false))).size)
        assertEquals(1, d.update(listOf(bubble(1, true, "你好", "Hello"))).size)
        // 一条没了 → del；全没了 → clear
        d.update(listOf(bubble(1, true, "你好", "Hello"), bubble(2, true, "谢谢", "Thanks")))
        val del = d.update(listOf(bubble(2, true, "谢谢", "Thanks")))
        assertEquals("del", JSONObject(del.single()).getString("t"))
        val clr = d.update(emptyList())
        assertEquals("clear", JSONObject(clr.single()).getString("t"))
        assertTrue(d.snapshot().isEmpty())
    }

    @Test fun typedTextParsed() {
        assertEquals("hi there", PairProtocol.parseTyped("""{"t":"text","text":"  hi there "}"""))
        assertNull(PairProtocol.parseTyped("""{"t":"text","text":"   "}"""))
        assertNull(PairProtocol.parseTyped("not json"))
        assertEquals(PairProtocol.MAX_TYPED, PairProtocol.parseTyped(JSONObject().put("t", "text").put("text", "a".repeat(2000)).toString())!!.length)
    }

    @Test fun appToAppMessagesRoundTrip() {
        val said = PairProtocol.Said(5, "en", "zh", "How much is it?", "多少钱？", true)
        assertEquals(said, PairProtocol.parseSay(PairProtocol.say(said)))
        assertNull(PairProtocol.parseSay(PairProtocol.del(5)))
        assertEquals(PairProtocol.Hello("en", "zh"), PairProtocol.parseHello(PairProtocol.hello("en", "zh")))
        val line = PairProtocol.parseLine(PairProtocol.msg(bubble(9, true, "你好", "Hello"), "en"))!!
        assertTrue(line.byHost); assertEquals("Hello", line.mine); assertEquals("你好", line.other)
    }

    @Test fun joinLinkOnlyLan() {
        assertEquals("192.168.43.1:8765" to "abc123", PairProtocol.validJoin("192.168.43.1:8765", "abc123"))
        assertEquals("10.0.0.2:8766" to "k", PairProtocol.validJoin("10.0.0.2:8766", "k"))
        assertNull(PairProtocol.validJoin("8.8.8.8:8765", "abc"))          // 外网地址不连
        assertNull(PairProtocol.validJoin("example.com:80", "abc"))
        assertNull(PairProtocol.validJoin("192.168.1.2:8765", "a/b"))
        assertNull(PairProtocol.validJoin("172.32.0.1:8765", "abc"))
    }

    @Test fun pickAddressPrefersRightInterface() {
        val c = listOf("rmnet0" to "10.1.2.3", "wlan0" to "192.168.1.20", "ap0" to "192.168.43.1")
        assertEquals("192.168.1.20", PairNet.pickAddress(c, preferHotspot = false))
        assertEquals("192.168.43.1", PairNet.pickAddress(c, preferHotspot = true))
        assertNull(PairNet.pickAddress(listOf("rmnet0" to "10.1.2.3"), false))
    }

    @Test fun wifiQrEscapes() {
        assertEquals("WIFI:T:WPA;S:a\\;b;P:p\\:w;;", PairNet.wifiQr("a;b", "p:w", false))
    }

    @Test fun serverPageWebSocketAndToken() {
        val opened = CountDownLatch(1)
        val gotText = CopyOnWriteArrayList<String>()
        val textLatch = CountDownLatch(1)
        val srv = PairServer("tok123", page = { "<html>ok</html>".toByteArray() }, listener = object : PairServer.Listener {
            override fun onOpen(peer: PairServer.Peer) { peer.send(PairProtocol.hello("en", "zh")); opened.countDown() }
            override fun onText(peer: PairServer.Peer, text: String) { gotText += text; textLatch.countDown() }
            override fun onClose(peer: PairServer.Peer) {}
        })
        server = srv
        val port = srv.start(0)

        // 口令不对：403
        Socket("127.0.0.1", port).use { s ->
            s.getOutputStream().write("GET /?k=bad HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
            assertTrue(readAll(s.getInputStream()).startsWith("HTTP/1.1 403"))
        }
        // 页面
        Socket("127.0.0.1", port).use { s ->
            s.getOutputStream().write("GET /?k=tok123 HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
            val r = readAll(s.getInputStream())
            assertTrue(r.startsWith("HTTP/1.1 200")); assertTrue(r.endsWith("<html>ok</html>"))
        }
        // WebSocket：握手、收 hello、发一条（带掩码，中文）、收广播
        Socket("127.0.0.1", port).use { s ->
            s.soTimeout = 5000
            val key = Base64.getEncoder().encodeToString(ByteArray(16) { it.toByte() })
            s.getOutputStream().write(("GET /ws?k=tok123 HTTP/1.1\r\nHost: x\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n").toByteArray())
            val inp = BufferedInputStream(s.getInputStream())
            val head = readHead(inp)
            assertTrue(head, head.startsWith("HTTP/1.1 101"))
            // RFC 6455 第 1.3 节的例子：这个 key 的 accept 值
            assertTrue(head.contains("Sec-WebSocket-Accept: " + acceptOf(key)))
            assertTrue(opened.await(3, TimeUnit.SECONDS))
            assertEquals("hello", JSONObject(readText(inp)).getString("t"))

            val msg = """{"t":"text","text":"你好，长一点的句子 ${"x".repeat(300)}"}"""
            s.getOutputStream().write(maskedText(msg))
            assertTrue(textLatch.await(3, TimeUnit.SECONDS))
            assertEquals(msg, gotText.single())

            srv.broadcast(PairProtocol.del(7))
            assertEquals(7L, JSONObject(readText(inp)).getLong("id"))
            assertEquals(1, srv.connected.size)
        }
    }

    private fun acceptOf(key: String): String = Base64.getEncoder().encodeToString(
        java.security.MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))

    private fun readAll(i: InputStream) = String(i.readBytes(), Charsets.UTF_8)

    private fun readHead(i: InputStream): String {
        val sb = StringBuilder()
        while (!sb.endsWith("\r\n\r\n")) { val b = i.read(); if (b < 0) break; sb.append(b.toChar()) }
        return sb.toString()
    }

    /** 读一条服务端发来的文字帧（跳过心跳） */
    private fun readText(i: InputStream): String {
        while (true) {
            val b0 = i.read(); val b1 = i.read()
            var len = b1 and 0x7F
            if (len == 126) len = (i.read() shl 8) or i.read()
            val p = ByteArray(len); var off = 0
            while (off < len) off += i.read(p, off, len - off)
            if (b0 and 0x0F == 1) return String(p, Charsets.UTF_8)
        }
    }

    private fun maskedText(text: String): ByteArray {
        val p = text.toByteArray(Charsets.UTF_8)
        val mask = byteArrayOf(1, 2, 3, 4)
        val out = java.io.ByteArrayOutputStream()
        out.write(0x81)
        if (p.size < 126) out.write(0x80 or p.size) else { out.write(0x80 or 126); out.write(p.size shr 8); out.write(p.size and 0xFF) }
        out.write(mask)
        out.write(ByteArray(p.size) { (p[it].toInt() xor mask[it % 4].toInt()).toByte() })
        return out.toByteArray()
    }
}
