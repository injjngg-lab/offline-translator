package com.offlinetranslator.app

import com.offlinetranslator.app.pair.PairClient
import com.offlinetranslator.app.pair.PairDiff
import com.offlinetranslator.app.pair.PairNet
import com.offlinetranslator.app.pair.PairProtocol
import com.offlinetranslator.app.pair.PairServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    /** 审查 #1：App 对 App 不走 OkHttp（系统默认禁明文 ws），自己的客户端要能和服务端真连上、双向收发、断了能发现 */
    @Test fun appClientTalksToServer() {
        val fromClient = CopyOnWriteArrayList<String>()
        val gotSay = CountDownLatch(1)
        val srv = PairServer("k9", page = { ByteArray(0) }, listener = object : PairServer.Listener {
            override fun onOpen(peer: PairServer.Peer) { peer.send(PairProtocol.hello("en", "zh")) }
            override fun onText(peer: PairServer.Peer, text: String) { fromClient += text; gotSay.countDown() }
            override fun onClose(peer: PairServer.Peer) {}
        })
        server = srv
        val port = srv.start(0)
        val fromHost = CopyOnWriteArrayList<String>()
        val opened = CountDownLatch(1)
        val hello = CountDownLatch(1)
        val gotDel = CountDownLatch(1)
        val cl = PairClient("127.0.0.1:$port", "k9", onOpen = { opened.countDown() },
            onText = { fromHost += it; if (it.contains("hello")) hello.countDown(); if (it.contains("del")) gotDel.countDown() })
        val t = Thread { cl.connect() }.apply { isDaemon = true; start() }
        assertTrue(opened.await(3, TimeUnit.SECONDS))
        assertTrue(hello.await(3, TimeUnit.SECONDS))
        assertEquals(PairProtocol.Hello("en", "zh"), PairProtocol.parseHello(fromHost.first()))
        val say = PairProtocol.say(PairProtocol.Said(3, "en", "zh", "How far is it? ${"y".repeat(200)}", "有多远？", true))
        assertTrue(cl.send(say))
        assertTrue(gotSay.await(3, TimeUnit.SECONDS))
        assertEquals(3L, PairProtocol.parseSay(fromClient.single())!!.id)
        srv.broadcast(PairProtocol.del(5))
        assertTrue(gotDel.await(3, TimeUnit.SECONDS))
        assertEquals(5L, PairProtocol.parseDel(fromHost.last()))
        // 主机关掉：客户端的 connect() 要返回（外面才能重连）
        srv.stop(); server = null
        t.join(5000)
        assertFalse(t.isAlive)
        assertFalse(cl.isOpen)
    }

    /** 口令错的客户端连不上，也不会卡住 */
    @Test fun appClientWrongKeyReturns() {
        val srv = PairServer("right", page = { ByteArray(0) }, listener = object : PairServer.Listener {
            override fun onOpen(peer: PairServer.Peer) {}
            override fun onText(peer: PairServer.Peer, text: String) {}
            override fun onClose(peer: PairServer.Peer) {}
        })
        server = srv
        val port = srv.start(0)
        var opened = false
        val cl = PairClient("127.0.0.1:$port", "wrong", onOpen = { opened = true }, onText = {})
        val t = Thread { cl.connect() }.apply { isDaemon = true; start() }
        t.join(6000)
        assertFalse(t.isAlive); assertFalse(opened)
    }

    /** 审查 #3：开双机之前屏幕上的话不发给对方；之后的照常发，清屏照常发 clear */
    @Test fun diffSkipsBubblesFromBeforePairing() {
        val d = PairDiff { "en" }
        d.startAfter(listOf(1L, 2L))
        val old = listOf(bubble(1, true, "旧的一句", "old"), bubble(2, false, "old two", "旧二"))
        assertTrue(d.update(old).isEmpty())
        val out = d.update(old + bubble(3, true, "新的", "new"))
        assertEquals(1, out.size); assertEquals(3L, JSONObject(out[0]).getLong("id"))
        assertTrue(d.snapshot().none { JSONObject(it).getLong("id") in setOf(1L, 2L) })
        assertEquals("clear", JSONObject(d.update(emptyList()).single()).getString("t"))
    }

    /** 审查 #4、#6：删除/清空能认出来；语言代码不是正常写法的一律不认 */
    @Test fun delClearAndLangCodes() {
        assertEquals(9L, PairProtocol.parseDel(PairProtocol.del(9)))
        assertTrue(PairProtocol.isClear(PairProtocol.clear()))
        assertNull(PairProtocol.parseDel(PairProtocol.clear()))
        assertFalse(PairProtocol.isClear("not json"))
        val ok = PairProtocol.say(PairProtocol.Said(1, "zh-TW", "en", "a", "b", true))
        assertEquals("zh-TW", PairProtocol.parseSay(ok)!!.from)
        assertNull(PairProtocol.parseSay(PairProtocol.say(PairProtocol.Said(1, "../../x", "en", "a", "b", true))))
        assertNull(PairProtocol.parseSay(PairProtocol.say(PairProtocol.Said(1, "en", "", "a", "b", true))))
        assertNull(PairProtocol.parseHello(PairProtocol.hello("en<script>", "zh")))
    }

    /** 审查 #6：帧读到一半超时不能把剩下的半帧当成新帧（以前会错位，后面全乱） */
    @Test fun frameSurvivesMidFrameTimeout() {
        val frame = com.offlinetranslator.app.pair.WsFrames.encode(1, "你好世界".toByteArray(Charsets.UTF_8), byteArrayOf(9, 8, 7, 6))
        var calls = 0
        // 先给 2 个字节，下一次读超时，再给剩下的
        val src = object : InputStream() {
            var pos = 0
            override fun read(): Int = if (pos < frame.size) frame[pos++].toInt() and 0xFF else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                calls++
                if (calls == 2) throw java.net.SocketTimeoutException()
                if (pos >= frame.size) return -1
                val n = minOf(len, if (calls == 1) 1 else len, frame.size - pos)
                System.arraycopy(frame, pos, b, off, n); pos += n; return n
            }
        }
        val f = com.offlinetranslator.app.pair.WsFrames.read(src)!!
        assertEquals("你好世界", String(f.payload, Charsets.UTF_8))
        assertEquals(-1, src.read())
    }

    /** 审查 #6：只给局域网/热点/本机地址用 */
    @Test fun onlyLocalAddressesServed() {
        fun a(s: String) = java.net.InetAddress.getByName(s)
        for (s in listOf("192.168.43.10", "10.0.0.2", "172.20.1.1", "127.0.0.1", "169.254.3.3", "fe80::1", "fd12::3"))
            assertTrue(s, PairServer.isLocal(a(s)))
        for (s in listOf("8.8.8.8", "172.32.0.1", "100.64.1.1", "2001:db8::1"))
            assertFalse(s, PairServer.isLocal(a(s)))
    }

    /** 诊断：回执/切后台消息能认出来；服务端知道对方是 App 还是浏览器、怎么断的；客户端知道怎么断的 */
    @Test fun diagnosticsReasons() {
        assertEquals(12L, PairProtocol.parseAck(PairProtocol.ack(12)))
        assertNull(PairProtocol.parseAck(PairProtocol.del(12)))
        assertEquals(true, PairProtocol.parseVis("""{"t":"vis","hidden":true}"""))
        assertNull(PairProtocol.parseVis(PairProtocol.ack(1)))

        val closed = CountDownLatch(1)
        val seen = CopyOnWriteArrayList<PairServer.Peer>()
        val joined = CountDownLatch(1)
        val srv = PairServer("d1", page = { ByteArray(0) }, listener = object : PairServer.Listener {
            override fun onOpen(peer: PairServer.Peer) { seen += peer; peer.send(PairProtocol.hello("en", "zh")); joined.countDown() }
            override fun onText(peer: PairServer.Peer, text: String) {}
            override fun onClose(peer: PairServer.Peer) { closed.countDown() }
        })
        server = srv
        val port = srv.start(0)
        val opened = CountDownLatch(1)
        val cl = PairClient("127.0.0.1:$port", "d1", onOpen = { opened.countDown() }, onText = {})
        val t = Thread { cl.connect() }.apply { isDaemon = true; start() }
        assertTrue(opened.await(3, TimeUnit.SECONDS))
        assertTrue(joined.await(3, TimeUnit.SECONDS))   // 客户端握手完时服务端可能还没登记完，等它
        assertTrue(seen.single().isApp)
        cl.close()   // 对方（App）主动结束
        assertTrue(closed.await(3, TimeUnit.SECONDS))
        assertEquals("peer_close", seen.single().closeReason)
        assertEquals(1, seen.single().sentCount)
        t.join(3000)
        assertEquals("local", cl.closeReason)

        // 主机结束：客户端看到 peer_close
        val opened2 = CountDownLatch(1)
        val cl2 = PairClient("127.0.0.1:$port", "d1", onOpen = { opened2.countDown() }, onText = {})
        val t2 = Thread { cl2.connect() }.apply { isDaemon = true; start() }
        assertTrue(opened2.await(3, TimeUnit.SECONDS))
        srv.stop(); server = null
        t2.join(5000)
        assertTrue(cl2.closeReason, cl2.closeReason in setOf("peer_close", "eof", "io"))
        // 连不上：占住一个端口但不监听（刚关掉的端口可能被同时跑的别的测试拿去监听，连上了就不是 connect_fail）
        java.net.Socket().use { hold ->
            hold.bind(java.net.InetSocketAddress("127.0.0.1", 0))
            val cl3 = PairClient("127.0.0.1:${hold.localPort}", "d1", onOpen = {}, onText = {})
            cl3.connect()
            assertEquals("connect_fail", cl3.closeReason)
        }
    }

    /** 对方刚连上、主机正好结束：每次都要关掉，不能留一条没人管的连接（改之前约百分之一会挂着，PR 210 云端碰到） */
    @Test fun stopWhileJoiningClosesPeer() {
        repeat(300) {
            val srv = PairServer("d1", page = { ByteArray(0) }, listener = object : PairServer.Listener {
                override fun onOpen(peer: PairServer.Peer) {}
                override fun onText(peer: PairServer.Peer, text: String) {}
                override fun onClose(peer: PairServer.Peer) {}
            })
            server = srv
            val port = srv.start(0)
            val opened = CountDownLatch(1)
            val cl = PairClient("127.0.0.1:$port", "d1", onOpen = { opened.countDown() }, onText = {})
            val t = Thread { cl.connect() }.apply { isDaemon = true; start() }
            assertTrue(opened.await(3, TimeUnit.SECONDS))
            srv.stop(); server = null
            t.join(3000)
            assertTrue("第 $it 次没断开", !t.isAlive)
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
