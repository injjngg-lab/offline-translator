package com.offlinetranslator.app.pair

import android.content.Context
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.core.UiState
import com.offlinetranslator.app.diag.DiagJournal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.security.SecureRandom

/**
 * 双机对话（R105，D-001SJ）：把这台手机上的对话实时发到对方手机上，对方看他自己的语言。
 *
 * 一切都在两台手机之间：本机开小服务（[PairServer]），对方连同一个 Wi-Fi 或本机的临时热点后扫码打开页面；
 * 不经过任何外部服务器，也不上网。只在用户打开“双机对话”时开，结束或长时间没人连就关（不白白耗电）。
 */
object PairHub {
    data class State(
        val running: Boolean = false,
        /** 对方扫的页面地址（带口令） */
        val url: String? = null,
        /** 开了临时热点时：对方先扫的 Wi-Fi 码 */
        val hotspot: PairNet.Hotspot? = null,
        /** 正在开热点 */
        val startingHotspot: Boolean = false,
        val peers: Int = 0,
        /** 开过以来连上过几次（连上过再断开 = 对方手机锁屏、走远） */
        val everConnected: Boolean = false,
        val error: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private var server: PairServer? = null
    private var watch: Job? = null
    private var idleStop: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var controller: ConversationController? = null
    private var appCtx: Context? = null
    @Volatile private var guestLang = ""
    @Volatile private var hostLang = ""
    private val diff = PairDiff { guestLang }

    /** 打开（已开就只刷新地址，例如换了 Wi-Fi）。preferHotspot = 不连 Wi-Fi 时用临时热点 */
    @Synchronized
    fun start(ctx: Context, c: ConversationController) {
        appCtx = ctx.applicationContext
        controller = c
        if (server == null) {
            val token = newToken()
            val srv = PairServer(token, page = { PairPage.html(ctx.applicationContext) }, listener = Listener())
            val port = try { srv.start() } catch (e: Exception) {
                _state.value = State(error = e.message ?: "start failed"); return
            }
            server = srv
            tokenPort = token to port
            DiagJournal.record("pair", mapOf("event" to "start", "port" to port))
            watch = scope.launch { watchConversation(c) }
        }
        refreshAddress()
        armIdleStop()
    }

    private var tokenPort: Pair<String, Int>? = null

    /** 重新找本机地址（连了/断了 Wi-Fi、热点开好了） */
    fun refreshAddress() {
        val tp = tokenPort ?: return
        val hot = PairNet.hotspotOn
        val ip = PairNet.localAddress(preferHotspot = hot)
        _state.update {
            it.copy(running = true, url = ip?.let { a -> "http://$a:${tp.second}/?k=${tp.first}" }, error = null)
        }
    }

    /** 这台没连 Wi-Fi 时开临时热点（权限已给） */
    fun startHotspot(ctx: Context) {
        _state.update { it.copy(startingHotspot = true) }
        PairNet.startHotspot(ctx) { h ->
            _state.update { it.copy(hotspot = h, startingHotspot = false, error = if (h == null) "hotspot" else null) }
            // 热点网卡起来要一会儿，地址晚点再取
            scope.launch { repeat(6) { refreshAddress(); if (_state.value.url != null && PairNet.hotspotOn) return@launch; delay(500) } }
        }
    }

    @Synchronized
    fun stop() {
        idleStop?.cancel(); idleStop = null
        watch?.cancel(); watch = null
        server?.stop(); server = null
        tokenPort = null
        PairNet.stopHotspot()
        diff.reset()
        _state.value = State()
        DiagJournal.record("pair", mapOf("event" to "stop"))
    }

    /** 开着却一直没人连：10 分钟后自己关；对方断开后也是 10 分钟 */
    private fun armIdleStop() {
        idleStop?.cancel()
        idleStop = scope.launch {
            delay(IDLE_STOP_MS)
            if ((server?.connected?.size ?: 0) == 0) stop()
        }
    }

    private suspend fun watchConversation(c: ConversationController) {
        // 边说边出时每 50 ms 一变：发完歇一下、中间的只留最新一次（对方看起来同样跟得上，少发很多包）
        c.state.conflate().collect { st ->
            push(st, c)
            delay(SEND_EVERY_MS)
        }
    }

    private fun push(st: UiState, c: ConversationController) {
        val srv = server ?: return
        val g = c.langOf(Side.PARTNER).code
        val h = c.langOf(Side.ME).code
        if (g != guestLang || h != hostLang) {
            guestLang = g; hostLang = h
            diff.reset()
            srv.broadcast(PairProtocol.hello(g, h))
        }
        val bubbles = st.shown.mapNotNull { m ->
            if (m.status == MsgStatus.UNCLEAR || m.status == MsgStatus.FAILED) return@mapNotNull null
            PairProtocol.Bubble(
                id = m.id, byHost = m.side == Side.ME, fromLang = m.fromLang.code, toLang = m.toLang.code,
                source = m.fullSource, translation = m.fullTranslation,
                done = m.status == MsgStatus.DONE && !m.draft && m.tailSource.isEmpty() && m.tailTranslation.isEmpty(),
            )
        }
        if (srv.connected.isEmpty()) { diff.update(bubbles); return }
        for (msg in diff.update(bubbles)) srv.broadcast(msg)
    }

    private class Listener : PairServer.Listener {
        override fun onOpen(peer: PairServer.Peer) {
            val c = controller
            if (c != null) {
                guestLang = c.langOf(Side.PARTNER).code; hostLang = c.langOf(Side.ME).code
            }
            peer.send(PairProtocol.hello(guestLang, hostLang))
            for (m in diff.snapshot()) peer.send(m)
            idleStop?.cancel()
            _state.update { it.copy(peers = server?.connected?.size ?: 1, everConnected = true) }
            DiagJournal.record("pair", mapOf("event" to "open", "peers" to (server?.connected?.size ?: 0)))
        }

        override fun onText(peer: PairServer.Peer, text: String) {
            val typed = PairProtocol.parseTyped(text) ?: return
            // 对方在页面里打字：当成“对方说”的话翻译，两边都出
            controller?.submitText(Side.PARTNER, typed)
        }

        override fun onClose(peer: PairServer.Peer) {
            val n = server?.connected?.size ?: 0
            _state.update { it.copy(peers = n) }
            if (n == 0) armIdleStop()
            DiagJournal.record("pair", mapOf("event" to "close", "peers" to n))
        }
    }

    private fun newToken(): String {
        val abc = "abcdefghijkmnpqrstuvwxyz23456789"
        val r = SecureRandom()
        return String(CharArray(10) { abc[r.nextInt(abc.length)] })
    }

    const val SEND_EVERY_MS = 80L
    const val IDLE_STOP_MS = 10 * 60_000L
}
