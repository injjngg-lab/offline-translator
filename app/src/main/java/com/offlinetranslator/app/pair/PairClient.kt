package com.offlinetranslator.app.pair

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 双机对话 App 对 App（R105）当“对方”时连主机的 WebSocket 客户端。
 *
 * 为什么不用 OkHttp：安卓 9 起默认不许 App 走不加密的 http/ws，OkHttp 会按系统规则拒连（报 CLEARTEXT not permitted）；
 * 为这一处把整个 App 放开明文不划算，系统的网络安全配置又只能按域名不能按网段放行。
 * 这里只连同一局域网/热点里的另一台手机，自己开 Socket 走 RFC 6455，帧读写和服务端共用 [WsFrames]。
 * 纯 JVM 代码，单元测试直接连真的 [PairServer]。
 *
 * 用法：[connect] 会一直阻塞到连接断开（在后台协程/线程里调），收到的文字从 [onText] 回调；[send] 任何线程都能调。
 */
class PairClient(
    private val hostPort: String,
    private val key: String,
    private val onOpen: () -> Unit,
    private val onText: (String) -> Unit,
) {
    @Volatile private var socket: Socket? = null
    @Volatile private var out: OutputStream? = null
    private val closed = AtomicBoolean(false)
    private val rnd = SecureRandom()

    val isOpen: Boolean get() = out != null && !closed.get()

    /** 怎么断的（诊断用）：connect_fail 连不上、handshake 口令错或握手失败、timeout 15 秒没收到主机任何东西、peer_close 主机关的、eof/io 连接断了、local 本机结束 */
    @Volatile var closeReason: String = ""
        private set
    private fun why(r: String) { if (closeReason.isEmpty()) closeReason = r }

    /** 连上并一直读到断开；连不上或断开都正常返回（不抛异常），由调用方决定要不要重连 */
    fun connect() {
        val host = hostPort.substringBeforeLast(':')
        val port = hostPort.substringAfterLast(':').toIntOrNull() ?: return
        val s = Socket()
        socket = s
        try {
            try { s.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS) } catch (e: IOException) { why("connect_fail"); throw e }
            s.tcpNoDelay = true
            s.soTimeout = HANDSHAKE_TIMEOUT_MS
            val o = s.getOutputStream()
            val input = BufferedInputStream(s.getInputStream())
            val wsKey = Base64.getEncoder().encodeToString(ByteArray(16).also { rnd.nextBytes(it) })
            val q = "/ws?k=" + java.net.URLEncoder.encode(key, "UTF-8") + "&app=1"
            o.write(("GET $q HTTP/1.1\r\nHost: $hostPort\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                "Sec-WebSocket-Key: $wsKey\r\nSec-WebSocket-Version: 13\r\n\r\n").toByteArray())
            o.flush()
            if (!handshakeOk(input, wsKey)) { why("handshake"); return }
            s.soTimeout = PairServer.READ_TIMEOUT_MS
            out = o
            if (closed.get()) return
            onOpen()
            readLoop(input)
        } catch (_: IOException) {
            why("io")
        } finally {
            why("eof")
            close()
        }
    }

    private fun handshakeOk(input: InputStream, wsKey: String): Boolean {
        val resp = Http.readRequest(input) ?: return false   // 回应和请求格式一样：首行 + 头
        // 首行是 “HTTP/1.1 101 Switching Protocols”：readRequest 把它拆成 method=HTTP/1.1、path=101
        if (resp.path != "101") return false
        return resp.headers["sec-websocket-accept"] == WsFrames.acceptKey(wsKey)
    }

    private fun readLoop(input: InputStream) {
        val parts = ByteArrayOutputStream()
        var lastSeen = System.currentTimeMillis()
        var lastPing = lastSeen
        while (!closed.get()) {
            val now = System.currentTimeMillis()
            // 主机每 5 秒 ping 一次；15 秒什么都没收到 = 主机锁屏走远了，断开让外面重连
            if (now - lastSeen > PairServer.DEAD_MS) { why("timeout"); return }
            if (now - lastPing > PairServer.PING_MS) { lastPing = now; sendFrame(WsFrames.OP_PING, ByteArray(0)) }
            val f = try { WsFrames.read(input) } catch (e: SocketTimeoutException) { continue } ?: run { why("eof"); return }
            lastSeen = System.currentTimeMillis()
            when (f.op) {
                WsFrames.OP_TEXT, WsFrames.OP_CONT -> {
                    parts.write(f.payload)
                    if (parts.size() > PairServer.MAX_MSG) return
                    if (f.fin) {
                        val text = parts.toString(Charsets.UTF_8.name()); parts.reset()
                        try { onText(text) } catch (_: RuntimeException) {}
                    }
                }
                WsFrames.OP_PING -> sendFrame(WsFrames.OP_PONG, f.payload)
                WsFrames.OP_CLOSE -> { why("peer_close"); return }
                else -> {}
            }
        }
    }

    /** 发一条文字；没连上或发失败返回 false */
    fun send(text: String): Boolean = sendFrame(WsFrames.OP_TEXT, text.toByteArray(Charsets.UTF_8))

    private fun sendFrame(op: Int, payload: ByteArray): Boolean {
        val o = out ?: return false
        if (closed.get()) return false
        // 客户端发的帧必须加掩码（RFC 6455 5.3）
        val mask = ByteArray(4).also { rnd.nextBytes(it) }
        return try {
            val frame = WsFrames.encode(op, payload, mask)
            synchronized(o) { o.write(frame); o.flush() }
            true
        } catch (e: IOException) { close(); false }
    }

    fun close() {
        why("local")
        if (!closed.compareAndSet(false, true)) return
        out?.let { o -> try { synchronized(o) { o.write(WsFrames.encode(WsFrames.OP_CLOSE, ByteArray(0), ByteArray(4))); o.flush() } } catch (_: IOException) {} }
        try { socket?.close() } catch (_: IOException) {}
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 4_000
        const val HANDSHAKE_TIMEOUT_MS = 5_000
    }
}
