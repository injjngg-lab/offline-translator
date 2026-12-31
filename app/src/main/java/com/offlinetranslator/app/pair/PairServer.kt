package com.offlinetranslator.app.pair

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 双机对话（R105，D-001SJ）的本机小服务：只在手机自己的局域网/热点上开，不经过任何外部服务。
 *
 * - `GET /?k=口令` 回对方浏览器看的页面（[page]）；
 * - `GET /ws?k=口令` 升级成 WebSocket（RFC 6455，只用文字帧），一台对方手机一条连接；
 * - 口令不对一律 403：同一个 Wi-Fi 里别人扫不到、猜不到就看不到对话。
 *
 * 不引新库：只传短 JSON 文字，几百行自己写比带一个 HTTP 框架省体积、省内存、启动快。
 * 纯 JVM 代码（不碰安卓类），单元测试直接开真端口测。
 */
class PairServer(
    private val token: String,
    /** 对方浏览器打开的页面（HTML 全文） */
    private val page: () -> ByteArray,
    private val listener: Listener,
) {
    interface Listener {
        /** 新的对方连上了（还没收到任何消息）：一般在这里把整段对话发给它 */
        fun onOpen(peer: Peer)
        fun onText(peer: Peer, text: String)
        fun onClose(peer: Peer)
    }

    /** 一条连上的对方。发消息线程安全，可以从任何线程调 */
    inner class Peer internal constructor(private val socket: Socket, /** 对方是 App（不是浏览器页面） */ val isApp: Boolean = false) {
        private val out: OutputStream = socket.getOutputStream()
        private val closed = AtomicBoolean(false)
        val address: String = socket.inetAddress?.hostAddress ?: ""
        val openedAt: Long = System.currentTimeMillis()
        /** 发出去几条文字（诊断用） */
        @Volatile var sentCount: Int = 0
            private set
        /** 怎么断的（诊断用）：peer_close 对方关的、timeout 15 秒没回音、eof 连接断了、io 读写出错、server_stop 本机结束、too_big 消息太大 */
        @Volatile var closeReason: String = ""
            private set
        @Volatile var lastSeen: Long = System.currentTimeMillis()
            internal set
        /** 收消息的限速桶（[MSG_RATE] 条/秒，最多攒 [MSG_BURST] 条）：防止有人狂发把手机拖慢 */
        private var tokens = MSG_BURST.toDouble()
        private var refilled = System.currentTimeMillis()

        internal fun allow(now: Long = System.currentTimeMillis()): Boolean {
            tokens = (tokens + (now - refilled) * MSG_RATE / 1000.0).coerceAtMost(MSG_BURST.toDouble())
            refilled = now
            if (tokens < 1.0) return false
            tokens -= 1.0
            return true
        }

        fun send(text: String): Boolean {
            if (closed.get()) return false
            return try {
                val frame = WsFrames.encodeText(text)
                synchronized(out) { out.write(frame); out.flush(); sentCount++ }
                true
            } catch (e: IOException) {
                close("io"); false
            }
        }

        internal fun sendRaw(bytes: ByteArray) {
            if (closed.get()) return
            try { synchronized(out) { out.write(bytes); out.flush() } } catch (e: IOException) { close("io") }
        }

        fun close(reason: String = "local") {
            if (!closed.compareAndSet(false, true)) return
            closeReason = reason
            try { synchronized(out) { out.write(WsFrames.encode(WsFrames.OP_CLOSE, ByteArray(0))); out.flush() } } catch (_: IOException) {}
            try { socket.close() } catch (_: IOException) {}
            peers.remove(this)
            listener.onClose(this)
        }

        val isOpen: Boolean get() = !closed.get()
    }

    private val peers = CopyOnWriteArrayList<Peer>()
    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "pair-server").apply { isDaemon = true } }
    private val pinger = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "pair-ping").apply { isDaemon = true } }
    @Volatile private var running = false

    val port: Int get() = server?.localPort ?: -1
    val connected: List<Peer> get() = peers.toList()

    /** 在 [preferred] 起几个端口里找一个能用的开起来；返回实际端口 */
    fun start(preferred: Int = DEFAULT_PORT): Int {
        var last: IOException? = null
        for (p in listOf(preferred, preferred + 1, preferred + 2, 0)) {
            try {
                val s = ServerSocket()
                s.reuseAddress = true
                s.bind(InetSocketAddress(p))
                server = s
                break
            } catch (e: IOException) { last = e }
        }
        val s = server ?: throw last ?: IOException("no port")
        running = true
        pool.execute { acceptLoop(s) }
        // 心跳：浏览器自己会回 pong；手机锁屏、走出范围时连接会挂着不报错，靠这个及时发现、让对方页面重连
        pinger.scheduleWithFixedDelay({
            val now = System.currentTimeMillis()
            for (p in peers) {
                if (now - p.lastSeen > DEAD_MS) p.close("timeout") else p.sendRaw(WsFrames.encode(WsFrames.OP_PING, ByteArray(0)))
            }
        }, PING_MS, PING_MS, TimeUnit.MILLISECONDS)
        return s.localPort
    }

    fun broadcast(text: String) { for (p in peers) p.send(text) }

    fun stop() {
        running = false
        try { server?.close() } catch (_: IOException) {}
        for (p in peers) p.close("server_stop")
        // 还在握手、没进 peers 的连接也关掉（shutdownNow 打断不了阻塞的网络读写，不关的话对方要等到 15 秒超时）
        for (c in sockets) try { c.close() } catch (_: IOException) {}
        pinger.shutdownNow()
        pool.shutdownNow()
    }

    private val active = java.util.concurrent.atomic.AtomicInteger(0)
    private val sockets = java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()

    private fun acceptLoop(s: ServerSocket) {
        while (running) {
            val c = try { s.accept() } catch (e: IOException) { if (running) continue else return }
            // 只给同一局域网/热点里的手机用：外面来的地址直接断（手机开着移动数据时服务也挂在那张网卡上）
            if (!isLocal(c.inetAddress) || active.get() >= MAX_SOCKETS) { try { c.close() } catch (_: IOException) {}; continue }
            active.incrementAndGet()
            sockets.add(c)
            try { pool.execute { try { serve(c) } finally { sockets.remove(c); active.decrementAndGet() } } }
            catch (e: java.util.concurrent.RejectedExecutionException) { sockets.remove(c); active.decrementAndGet(); try { c.close() } catch (_: IOException) {} }
        }
    }

    private fun serve(c: Socket) {
        try {
            c.tcpNoDelay = true // 一句一句的小包，别攒着等
            c.soTimeout = HEADER_TIMEOUT_MS
            val input = BufferedInputStream(c.getInputStream())
            val req = Http.readRequest(input) ?: run { c.close(); return }
            val path = req.path.substringBefore('?')
            val key = Http.query(req.path)["k"]
            if (key != token) {
                Http.respond(c.getOutputStream(), 403, "text/plain; charset=utf-8", "forbidden".toByteArray())
                c.close(); return
            }
            when {
                path == "/ws" && req.headers["upgrade"]?.equals("websocket", true) == true -> {
                    val wsKey = req.headers["sec-websocket-key"] ?: run { c.close(); return }
                    if (peers.size >= MAX_PEERS) {
                        Http.respond(c.getOutputStream(), 503, "text/plain", "busy".toByteArray()); c.close(); return
                    }
                    val accept = WsFrames.acceptKey(wsKey)
                    val out = c.getOutputStream()
                    out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                        "Sec-WebSocket-Accept: $accept\r\n\r\n").toByteArray())
                    out.flush()
                    c.soTimeout = READ_TIMEOUT_MS
                    val peer = Peer(c, isApp = Http.query(req.path)["app"] == "1")
                    peers.add(peer)
                    // 握手刚回完、还没进名单时本机正好结束：stop() 关名单里的连接时看不到它，得自己关，不然对方一直挂着
                    if (!running) { peer.close("server_stop"); return }
                    listener.onOpen(peer)
                    // 101 已发出、对方已算连上，但这时主机可能正好 stop()：stop 先置 running=false 再关 peers，
                    // 晚一步才加进来的这条它关不到（线程池 shutdownNow 打断不了阻塞读），对方要等 15 秒超时才发现 → 这里补关
                    if (!running) { peer.close("server_stop"); return }
                    readLoop(peer, input)
                }
                path == "/" || path == "/index.html" ->
                    { Http.respond(c.getOutputStream(), 200, "text/html; charset=utf-8", page()); c.close() }
                else -> { Http.respond(c.getOutputStream(), 404, "text/plain", "not found".toByteArray()); c.close() }
            }
        } catch (e: IOException) {
            try { c.close() } catch (_: IOException) {}
        }
    }

    private fun readLoop(peer: Peer, input: InputStream) {
        val parts = ByteArrayOutputStream()
        while (peer.isOpen) {
            var why = "eof"
            val f = try { WsFrames.read(input) } catch (e: SocketTimeoutException) { continue } catch (e: IOException) {
                why = if (e.message == "frame too big") "too_big" else "io"; null
            }
            if (f == null) { peer.close(why); return }
            peer.lastSeen = System.currentTimeMillis()
            when (f.op) {
                WsFrames.OP_TEXT, WsFrames.OP_CONT -> {
                    parts.write(f.payload)
                    if (parts.size() > MAX_MSG) { peer.close("too_big"); return }
                    if (f.fin) {
                        val text = parts.toString(Charsets.UTF_8.name()); parts.reset()
                        // 超过限速的直接丢（边说边出的中间稿丢一条没关系，下一条会带上全句）
                        if (peer.allow()) try { listener.onText(peer, text) } catch (_: RuntimeException) {}
                    }
                }
                WsFrames.OP_PING -> peer.sendRaw(WsFrames.encode(WsFrames.OP_PONG, f.payload))
                WsFrames.OP_PONG -> {}
                WsFrames.OP_CLOSE -> { peer.close("peer_close"); return }
                else -> {}
            }
        }
    }

    companion object {
        const val DEFAULT_PORT = 8765
        const val PING_MS = 5_000L
        /** 15 秒一点回音都没有就当断了（3 次心跳） */
        const val DEAD_MS = 15_000L
        const val HEADER_TIMEOUT_MS = 8_000
        const val READ_TIMEOUT_MS = 3_000
        const val MAX_MSG = 64 * 1024
        /** 同时最多几台对方手机；再多回 503 */
        const val MAX_PEERS = 4
        /** 同时最多处理几条连接（含还没升级的），线程不会无限涨 */
        const val MAX_SOCKETS = 12
        const val MSG_RATE = 30
        const val MSG_BURST = 60

        /** 局域网、热点、本机地址（10.x、172.16–31.x、192.168.x、169.254.x、fe80::、fc00::/7、回环） */
        fun isLocal(a: java.net.InetAddress?): Boolean {
            if (a == null) return false
            if (a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress) return true
            val b = a.address
            if (a is java.net.Inet6Address && (b[0].toInt() and 0xFE) == 0xFC) return true
            // IPv4 映射成 IPv6 的写法（::ffff:192.168.x.x）
            if (a is java.net.Inet6Address && b.size == 16 && (0 until 10).all { b[it].toInt() == 0 } &&
                b[10].toInt() == -1 && b[11].toInt() == -1) {
                return isLocal(java.net.InetAddress.getByAddress(b.copyOfRange(12, 16)))
            }
            return false
        }
    }
}

/** 最小 HTTP：只读请求行和头，够开页面和升级 WebSocket */
internal object Http {
    data class Request(val method: String, val path: String, val headers: Map<String, String>)

    fun readRequest(input: InputStream): Request? {
        val lines = ArrayList<String>()
        val line = StringBuilder()
        var total = 0
        while (true) {
            val b = input.read()
            if (b < 0) return null
            if (++total > 16 * 1024) return null
            if (b == '\n'.code) {
                val l = line.toString().trimEnd('\r'); line.setLength(0)
                if (l.isEmpty()) break
                lines += l
            } else line.append(b.toChar())
        }
        val first = lines.firstOrNull()?.split(' ') ?: return null
        if (first.size < 2) return null
        val headers = HashMap<String, String>()
        for (h in lines.drop(1)) {
            val i = h.indexOf(':')
            if (i > 0) headers[h.substring(0, i).trim().lowercase()] = h.substring(i + 1).trim()
        }
        return Request(first[0], first[1], headers)
    }

    fun query(path: String): Map<String, String> {
        val q = path.substringAfter('?', "")
        if (q.isEmpty()) return emptyMap()
        return q.split('&').mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i) to java.net.URLDecoder.decode(it.substring(i + 1), "UTF-8")
        }.toMap()
    }

    fun respond(out: OutputStream, code: Int, type: String, body: ByteArray) {
        val reason = when (code) { 200 -> "OK"; 403 -> "Forbidden"; 503 -> "Service Unavailable"; else -> "Not Found" }
        out.write(("HTTP/1.1 $code $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
        out.write(body)
        out.flush()
    }
}

/** WebSocket 帧（RFC 6455）：服务端发的不加掩码，收的必须有掩码 */
internal object WsFrames {
    const val OP_CONT = 0x0
    const val OP_TEXT = 0x1
    const val OP_CLOSE = 0x8
    const val OP_PING = 0x9
    const val OP_PONG = 0xA
    private const val GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

    class Frame(val fin: Boolean, val op: Int, val payload: ByteArray)

    fun acceptKey(key: String): String =
        Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key.trim() + GUID).toByteArray()))

    fun encodeText(text: String): ByteArray = encode(OP_TEXT, text.toByteArray(Charsets.UTF_8))

    /** [mask] 只有当客户端时（App 连 App、测试）才给 */
    fun encode(op: Int, payload: ByteArray, mask: ByteArray? = null): ByteArray {
        val out = ByteArrayOutputStream(payload.size + 14)
        out.write(0x80 or op)
        val m = if (mask != null) 0x80 else 0
        val n = payload.size
        when {
            n < 126 -> out.write(m or n)
            n < 65536 -> { out.write(m or 126); out.write(n ushr 8); out.write(n and 0xFF) }
            else -> { out.write(m or 127); for (i in 7 downTo 0) out.write(((n.toLong() ushr (8 * i)) and 0xFF).toInt()) }
        }
        if (mask != null) {
            out.write(mask)
            out.write(ByteArray(n) { (payload[it].toInt() xor mask[it % 4].toInt()).toByte() })
        } else out.write(payload)
        return out.toByteArray()
    }

    /**
     * 读一帧。连接空闲时读第一个字节可以超时（调用方接着等）；第一个字节读到以后整帧必须读完，
     * 中间超时就接着等（最多 [MID_FRAME_MS]），否则剩下的半帧会被当成下一帧的帧头，后面全部错位。
     */
    fun read(input: InputStream): Frame? {
        val b0 = input.read(); if (b0 < 0) return null
        val started = System.currentTimeMillis()
        val b1 = readN(input, 1, started)[0].toInt() and 0xFF
        var len = (b1 and 0x7F).toLong()
        if (len == 126L) { val x = readN(input, 2, started); len = (((x[0].toInt() and 0xFF) shl 8) or (x[1].toInt() and 0xFF)).toLong() }
        else if (len == 127L) { len = 0; for (b in readN(input, 8, started)) len = (len shl 8) or (b.toLong() and 0xFF) }
        if (len < 0 || len > PairServer.MAX_MSG) throw IOException("frame too big")
        val mask = if (b1 and 0x80 != 0) readN(input, 4, started) else null
        val payload = readN(input, len.toInt(), started)
        if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
        return Frame(b0 and 0x80 != 0, b0 and 0x0F, payload)
    }

    private fun readN(input: InputStream, n: Int, started: Long): ByteArray {
        val buf = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = try { input.read(buf, off, n - off) } catch (e: SocketTimeoutException) {
                if (System.currentTimeMillis() - started > MID_FRAME_MS) throw IOException("frame stalled") else continue
            }
            if (r < 0) throw IOException("eof")
            off += r
        }
        return buf
    }

    /** 一帧读到一半最多等多久（再久就当连接坏了） */
    const val MID_FRAME_MS = 15_000L
}
