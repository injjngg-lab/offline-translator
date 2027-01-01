package com.offlinetranslator.app.pair

import android.content.Context
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.core.UiState
import com.offlinetranslator.app.diag.DiagJournal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
        /** 这台是“对方”：扫了别人的码、用 App 连过去（[join]） */
        val joined: Boolean = false,
        /** 当对方时，连没连上主机 */
        val joinedUp: Boolean = false,
        /** 当对方时按主机改了两边语言：对话页据此刷新语言胶囊 */
        val langsRev: Int = 0,
    )

    /** 点了别人页面上的“用 App 说话”带进来、还没确认的连接（主机地址:端口 和口令）；对话页弹框问用户 */
    private val _pendingJoin = MutableStateFlow<Pair<String, String>?>(null)
    val pendingJoin: StateFlow<Pair<String, String>?> = _pendingJoin

    /** 链接进来时只记下，不直接连：要用户在对话页点“连接”（引导没走完时对话页不出现，也就不会连） */
    fun requestJoin(hostPort: String, key: String) { _pendingJoin.value = hostPort to key }
    fun dismissJoin() { _pendingJoin.value = null }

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
        leave()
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
            // 打开双机之前屏幕上的话不发给对方：对方只看到从现在开始说的
            diff.startAfter(c.state.value.messages.map { it.id })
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
        DiagJournal.record("pair", mapOf("event" to "stop_stats", "done_sent" to doneAt.size, "alone_done" to doneAlone.size))
        diff.forget()
        typedAt.clear()
        doneAt.clear(); doneAlone.clear(); acks.clear()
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
        c.state.collect { st ->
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
        val alone = srv.connected.isEmpty()
        val out = diff.update(bubbles)
        if (!alone) for (msg in out) srv.broadcast(msg)
        // 诊断：每句定稿第一次发出的时刻（对方回执时算送达用了多久）；没人连着时定下来的句子数
        if (out.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val skip = diff.skipped
            for (b in bubbles) {
                if (!b.done || doneAt.containsKey(b.id) || b.id in doneAlone || b.id in skip) continue
                if (alone) doneAlone += b.id else doneAt[b.id] = now
            }
        }
    }

    /** 诊断：定稿 id → 第一次发出的时刻 */
    private val doneAt = java.util.concurrent.ConcurrentHashMap<Long, Long>()
    /** 诊断：没有对方连着时定下来的句子（对方断开期间说的话） */
    private val doneAlone = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Long, Boolean>())
    /** 诊断：每条连接收到的回执数 */
    private val acks = java.util.concurrent.ConcurrentHashMap<PairServer.Peer, Int>()

    private val typedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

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
            DiagJournal.record("pair", mapOf("event" to "open", "peers" to (server?.connected?.size ?: 0),
                "client" to if (peer.isApp) "app" else "browser", "alone_done" to doneAlone.size))
        }

        override fun onText(peer: PairServer.Peer, text: String) {
            PairProtocol.parseAck(text)?.let { id ->
                acks.merge(peer, 1, Int::plus)
                val at = doneAt[id] ?: return
                DiagJournal.record("pair", mapOf("event" to "deliver", "id" to id,
                    "ms" to System.currentTimeMillis() - at, "client" to if (peer.isApp) "app" else "browser"))
                return
            }
            PairProtocol.parseVis(text)?.let { hidden ->
                DiagJournal.record("pair", mapOf("event" to "peer_vis", "hidden" to hidden,
                    "client" to if (peer.isApp) "app" else "browser"))
                return
            }
            val c = controller ?: return
            PairProtocol.parseSay(text)?.let { b ->
                // 对方也装了 App：他自己手机识别翻译好的，这边只显示（按朗读开关念译文）
                val from = Lang.fromCode(b.from) ?: return
                val to = Lang.fromCode(b.to) ?: return
                c.upsertRemote("${peer.address}#${b.id}", Side.PARTNER, from, to, b.source, b.translation, b.done)
                return
            }
            val typed = PairProtocol.parseTyped(text) ?: return
            // 打字每台最多 1 秒一句：每句都要占翻译模型，狂发会把本机的对话拖慢
            val now = System.currentTimeMillis()
            val last = typedAt[peer.address] ?: 0L
            if (now - last < TYPED_GAP_MS) return
            typedAt[peer.address] = now
            // 对方在页面里打字：当成“对方说”的话翻译，两边都出
            c.submitText(Side.PARTNER, typed)
        }

        override fun onClose(peer: PairServer.Peer) {
            val n = server?.connected?.size ?: 0
            _state.update { it.copy(peers = n) }
            if (n == 0) armIdleStop()
            val now = System.currentTimeMillis()
            DiagJournal.record("pair", mapOf("event" to "close", "peers" to n,
                "client" to if (peer.isApp) "app" else "browser",
                "reason" to peer.closeReason,
                "secs" to (now - peer.openedAt) / 1000,
                "quiet_ms" to now - peer.lastSeen,
                "sent" to peer.sentCount,
                "done_sent" to doneAt.values.count { it >= peer.openedAt },
                "acked" to (acks.remove(peer) ?: 0)))
        }
    }

    // ==================== 这台当“对方”（App 对 App） ====================

    /**
     * 对方页面上“用 App 说话”带进来的 offlinetr://pair?h=地址:端口&k=口令。
     * 只认局域网地址（10.x、172.16–31.x、192.168.x），别的网页拿这个链接也连不到外面去。
     */
    fun parseJoin(data: android.net.Uri?): Pair<String, String>? {
        if (data == null || data.scheme != "offlinetr" || data.host != "pair") return null
        return PairProtocol.validJoin(data.getQueryParameter("h"), data.getQueryParameter("k"))
    }


    @Volatile private var client: PairClient? = null
    private val ackedHost = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Long, Boolean>())
    private var clientJob: Job? = null
    private val saidSent = HashMap<Long, String>()
    /** 加入之前本机屏幕上已有的话：不发给主机 */
    private val ownBefore = HashSet<Long>()
    /** 加入前本机的两种语言：结束双机时改回来（连接时按主机临时改的） */
    private var savedLangs: Pair<Lang, Lang>? = null

    /**
     * 用户在确认框里点了“连接”：连过去，两边语言照主机的定（这台的“我”= 主机的对方语言），
     * 之后这台的人按自己语言的按钮说，在这台识别翻译，再传过去；主机那边说的传过来显示。
     * 不走 OkHttp：系统默认不许明文 ws，见 [PairClient]。
     */
    @Synchronized
    fun join(ctx: Context, c: ConversationController, hostPort: String, key: String) {
        _pendingJoin.value = null
        if (server != null) stop()
        leave()
        controller = c
        appCtx = ctx.applicationContext
        synchronized(saidSent) { ownBefore.clear(); ownBefore.addAll(c.state.value.messages.map { it.id }) }
        _state.value = State(joined = true)
        DiagJournal.record("pair", mapOf("event" to "join"))
        clientJob = scope.launch(Dispatchers.IO) {
            var wait = 400L
            launch { watchOwn(c) }
            while (isActive) {
                val cl = PairClient(hostPort, key,
                    onOpen = {
                        DiagJournal.record("pair", mapOf("event" to "join_open"))
                        wait = 400L
                        synchronized(saidSent) { saidSent.clear() }   // 重连后自己的句子全部再发一遍
                        _state.update { it.copy(joinedUp = true) }
                    },
                    onText = { onHostText(c, it) })
                client = cl
                if (!isActive) break   // 刚好结束了：别再连
                cl.connect()   // 一直阻塞到断开（结束时 leave() 关掉 Socket，这里就返回）
                DiagJournal.record("pair", mapOf("event" to "join_close", "reason" to cl.closeReason, "up" to _state.value.joinedUp))
                client = null
                _state.update { it.copy(joinedUp = false) }
                delay(wait); wait = (wait * 2).coerceAtMost(3_000L)
            }
        }
    }

    /** 不当对方了（结束、或自己开码当主机） */
    @Synchronized
    fun leave() {
        clientJob?.cancel(); clientJob = null
        client?.close(); client = null
        synchronized(saidSent) { saidSent.clear(); ownBefore.clear() }
        ackedHost.clear()
        val c = controller
        val was = _state.value.joined
        if (was && c != null) {
            // 说完的留在屏幕上（记录里也有），只去掉断开时还没说完的半句
            c.clearRemote(keepDone = true)
            savedLangs?.let { (me, other) ->
                if (c.settings.myLang != me || c.settings.partnerLang != other) {
                    c.settings.myLang = me; c.settings.partnerLang = other
                    c.onLanguagesChanged()
                }
            }
        }
        savedLangs = null
        if (was) _state.value = State(langsRev = _state.value.langsRev + 1)
    }

    private fun onHostText(c: ConversationController, text: String) {
        PairProtocol.parseHello(text)?.let { h ->
            val mine = Lang.fromCode(h.guest) ?: return
            val theirs = Lang.fromCode(h.host) ?: return
            guestLang = h.guest; hostLang = h.host
            if (c.settings.myLang != mine || c.settings.partnerLang != theirs) {
                if (savedLangs == null) savedLangs = c.settings.myLang to c.settings.partnerLang
                c.settings.myLang = mine; c.settings.partnerLang = theirs
                c.onLanguagesChanged()
                _state.update { it.copy(langsRev = it.langsRev + 1) }
            }
            return
        }
        PairProtocol.parseDel(text)?.let { id -> c.removeRemote("host#$id"); return }
        if (PairProtocol.isClear(text)) { c.clearRemote(); return }
        val line = PairProtocol.parseLine(text) ?: return
        // 定稿回个回执（诊断用：主机据此记送达用了多久），每句一次
        if (line.done && ackedHost.add(line.id)) client?.send(PairProtocol.ack(line.id))
        // 主机那边的人说的才显示；这台的人自己说的，本机已经有了
        if (!line.byHost) return
        val g = Lang.fromCode(guestLang) ?: return
        val h = Lang.fromCode(hostLang) ?: return
        c.upsertRemote("host#${line.id}", Side.PARTNER, h, g, line.other, line.mine, line.done)
    }

    private suspend fun watchOwn(c: ConversationController) {
        c.state.collect { st ->
            val cl = client
            if (cl != null && cl.isOpen && _state.value.joinedUp) {
                for (m in st.shown) {
                    if (m.side != Side.ME || c.isRemote(m.id)) continue
                    if (synchronized(saidSent) { m.id in ownBefore }) continue
                    if (m.status == MsgStatus.UNCLEAR || m.status == MsgStatus.FAILED) continue
                    val done = m.status == MsgStatus.DONE && !m.draft && m.tailSource.isEmpty() && m.tailTranslation.isEmpty()
                    val msg = PairProtocol.say(PairProtocol.Said(m.id, m.fromLang.code, m.toLang.code, m.fullSource, m.fullTranslation, done))
                    val changed = synchronized(saidSent) { if (saidSent[m.id] == msg) false else { saidSent[m.id] = msg; true } }
                    if (changed && !cl.send(msg)) synchronized(saidSent) { saidSent.remove(m.id) }
                }
            }
            delay(SEND_EVERY_MS)
        }
    }

    private fun newToken(): String {
        val abc = "abcdefghijkmnpqrstuvwxyz23456789"
        val r = SecureRandom()
        return String(CharArray(10) { abc[r.nextInt(abc.length)] })
    }

    const val SEND_EVERY_MS = 80L
    const val IDLE_STOP_MS = 10 * 60_000L
    const val TYPED_GAP_MS = 1_000L
}
