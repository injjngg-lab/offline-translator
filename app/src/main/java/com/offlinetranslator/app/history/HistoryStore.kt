package com.offlinetranslator.app.history

import android.content.Context
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Side
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * 对话记录存储：[dir] 下每个会话一个 JSON 文件（<会话id>.json）。
 * - 全部会话启动时读进内存（只有文字，体量很小），搜索、列表都在内存里做；
 * - 每次修改只重写对应的那一个文件，先写临时文件再改名，断电也不会写坏；
 * - 所有文件读写都在 Dispatchers.IO，修改操作用互斥锁串行，可在任意线程调用；
 * - 没有句子的会话不落盘，也不出现在列表里。
 *
 * 只依赖 java.io 与 org.json，可直接在 JVM 单元测试中使用（传入临时目录）。
 */
class HistoryStore(
    private val dir: File,
    private val clock: () -> Long = System::currentTimeMillis,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val mutex = Mutex()
    @Volatile private var loadedFromDisk = false

    /** 全部已落盘的会话，按 id 索引 */
    private val all = MutableStateFlow<Map<String, Session>>(emptyMap())

    /** 正在进行、但还没有句子的会话（startSession 之后、第一句 append 之前） */
    private var pending: Session? = null

    /** 当前会话 id：append 时优先续写它 */
    private var currentId: String? = null

    private val _sessions = MutableStateFlow<List<SessionSummary>>(emptyList())
    /** 会话摘要列表，最近活跃的在前；任何修改后自动更新 */
    val sessions: StateFlow<List<SessionSummary>> = _sessions.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    /** 首次从磁盘读取完成后变为 true；界面可据此避免先闪一下空状态 */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    init {
        scope.launch { runCatching { ensureLoaded() } }
    }

    // ---------------- 读取 ----------------

    /** 会话列表（新的在前） */
    suspend fun listSessions(): List<SessionSummary> {
        ensureLoaded()
        return _sessions.value
    }

    suspend fun getSession(id: String): Session? {
        ensureLoaded()
        return all.value[id] ?: pending?.takeIf { it.id == id }
    }

    /** 内存中会话的即时快照（不等待读盘），供界面首帧使用 */
    fun peekSession(id: String): Session? = all.value[id]

    /** 观察单个会话，会话被删除时发出 null */
    fun sessionFlow(id: String): Flow<Session?> = all.map { it[id] }.distinctUntilChanged()

    /** 关键词匹配原文或译文（忽略大小写），结果按时间倒序；空白关键词返回空列表 */
    suspend fun search(query: String): List<SearchHit> {
        ensureLoaded()
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return collectHits { it.srcText.contains(q, ignoreCase = true) || it.dstText.contains(q, ignoreCase = true) }
    }

    /** 所有收藏的句子，按时间倒序 */
    suspend fun favorites(): List<SearchHit> {
        ensureLoaded()
        return collectHits { it.favorite }
    }

    // ---------------- 写入 ----------------

    /** 强制开始一段新会话（例如用户点了“新对话”）。在第一句 append 之前不会落盘。 */
    suspend fun startSession(langA: Lang, langB: Lang, title: String? = null): Session {
        ensureLoaded()
        return mutex.withLock {
            val now = clock()
            val s = Session(id = newId(now), startedAt = now, langA = langA, langB = langB, title = title)
            pending = s
            currentId = s.id
            s
        }
    }

    /**
     * 记录一句完成的翻译。会自动决定续写当前会话还是开新会话
     * （规则见 [SessionRules.shouldStartNew]：超过 30 分钟或语言对变化）。
     * 原文和译文都为空时忽略，返回 null。
     */
    suspend fun append(
        side: Side,
        srcLang: Lang,
        dstLang: Lang,
        srcText: String,
        dstText: String,
        timestamp: Long = clock(),
        /** 这句话开始处理时的 [epoch]；之后整个清除过（[wipe]）就不再写回来。null = 不管 */
        since: Int? = null,
    ): Utterance? {
        if (srcText.isBlank() && dstText.isBlank()) return null
        // M6：亲密模式开着、没选“亲密模式下也保存”：这句不进记录
        if (com.offlinetranslator.app.core.IntimatePrivacy.skipHistory) return null
        ensureLoaded()
        return mutex.withLock {
            if (since != null && since != epoch) return@withLock null
            val current = currentSessionLocked()
            val target = if (SessionRules.shouldStartNew(current, timestamp, srcLang, dstLang)) {
                Session(id = newId(timestamp), startedAt = timestamp, langA = srcLang, langB = dstLang)
            } else {
                current!!
            }
            val u = Utterance(
                id = newId(timestamp),
                timestamp = timestamp,
                side = side,
                srcLang = srcLang,
                dstLang = dstLang,
                srcText = srcText.trim(),
                dstText = dstText.trim(),
            )
            val updated = target.copy(utterances = (target.utterances + u).sortedBy { it.timestamp })
            if (pending?.id == updated.id) pending = null
            currentId = updated.id
            saveLocked(updated)
            u
        }
    }

    /**
     * 改原文 / 换个译法之后：把对话记录里原来那句（同一边、同一语言对、原文译文都等于 [oldSrc]/[oldDst] 的最近一句）
     * 换成新原文、新译文，时间和收藏不变；找不到（比如那句还没记进去、已删掉）就照常新记一句。
     * 全方位再审查 12-27：以前重翻成功后新记一句，旧的还在，记录里同一句出现两次。
     */
    suspend fun replaceOrAppend(
        side: Side,
        srcLang: Lang,
        dstLang: Lang,
        oldSrc: String,
        oldDst: String,
        srcText: String,
        dstText: String,
        since: Int? = null,
    ): Utterance? {
        if (srcText.isBlank() && dstText.isBlank()) return null
        // M6：亲密模式开着、没选“亲密模式下也保存”：改过的这句也不写进记录（原来那句本来也没记）
        if (com.offlinetranslator.app.core.IntimatePrivacy.skipHistory) return null
        ensureLoaded()
        val replaced = mutex.withLock {
            if (since != null && since != epoch) return@withLock null
            val os = oldSrc.trim()
            val od = oldDst.trim()
            // 先找当前会话，再找最近的其他会话（跨了 30 分钟、开了新会话也能找到原来那句）
            val sessions = listOfNotNull(currentSessionLocked()) +
                all.value.values.sortedByDescending { it.lastActiveAt }.take(3)
            for (sess in sessions.distinctBy { it.id }) {
                val u = sess.utterances.lastOrNull {
                    it.side == side && it.srcLang == srcLang && it.dstLang == dstLang && it.srcText == os && it.dstText == od
                } ?: continue
                val nu = u.copy(srcText = srcText.trim(), dstText = dstText.trim())
                saveLocked(sess.copy(utterances = sess.utterances.map { if (it.id == u.id) nu else it }))
                return@withLock nu
            }
            null
        }
        return replaced ?: append(side, srcLang, dstLang, srcText, dstText, since = since)
    }

    /** M3：把 [id] 这段设成当前会话，之后的句子续写在它后面（重新打开 App 时把最近一段放回对话页用）；找不到返回 null */
    suspend fun resume(id: String): Session? {
        ensureLoaded()
        return mutex.withLock {
            val s = all.value[id] ?: return@withLock null
            currentId = s.id
            pending = null
            s
        }
    }

    /** 切换收藏状态，返回新的状态；找不到该句时返回 null */
    suspend fun toggleFavorite(sessionId: String, utteranceId: String): Boolean? {
        ensureLoaded()
        return mutex.withLock {
            val s = all.value[sessionId] ?: return@withLock null
            val u = s.utterances.firstOrNull { it.id == utteranceId } ?: return@withLock null
            val flipped = !u.favorite
            saveLocked(s.copy(utterances = s.utterances.map { if (it.id == utteranceId) it.copy(favorite = flipped) else it }))
            flipped
        }
    }

    /** 删除一句；会话里删到一句不剩时整个会话一起删除。返回是否删除了内容 */
    suspend fun deleteUtterance(sessionId: String, utteranceId: String): Boolean {
        ensureLoaded()
        return mutex.withLock {
            val s = all.value[sessionId] ?: return@withLock false
            val rest = s.utterances.filterNot { it.id == utteranceId }
            if (rest.size == s.utterances.size) return@withLock false
            if (rest.isEmpty()) deleteLocked(sessionId) else saveLocked(s.copy(utterances = rest))
            true
        }
    }

    suspend fun deleteSession(sessionId: String): Boolean {
        ensureLoaded()
        return mutex.withLock {
            if (pending?.id == sessionId) pending = null
            if (!all.value.containsKey(sessionId)) return@withLock false
            deleteLocked(sessionId)
            true
        }
    }

    /** 整体写回一个会话快照（用于“撤销删除”）；空会话等同删除 */
    suspend fun restore(session: Session) {
        ensureLoaded()
        mutex.withLock {
            if (session.utterances.isEmpty()) deleteLocked(session.id) else saveLocked(session)
        }
    }

    /** 修改会话标题，传 null 或空白恢复默认 */
    suspend fun rename(sessionId: String, title: String?) {
        ensureLoaded()
        mutex.withLock {
            val s = all.value[sessionId] ?: return@withLock
            saveLocked(s.copy(title = title?.trim()?.takeIf { it.isNotEmpty() }))
        }
    }

    /** 整个清除过几次（见 [wipe]） */
    @Volatile var epoch = 0
        private set

    /** 清空全部记录，而且清除之前就开始处理的话以后也不许写回来（“清除历史和诊断数据”用） */
    suspend fun wipe() = clearAll(voidPending = true)

    /**
     * 按设置“对话记录保留多久”（12-31）删掉太久没再说话的对话：最后一句早于 [cutoffMs] 的整次对话删掉；
     * 收藏过句子的、正在续写的那次不删。返回删了几次对话。
     */
    suspend fun pruneOlderThan(cutoffMs: Long): Int {
        ensureLoaded()
        return mutex.withLock {
            val old = HistoryPrune.expired(all.value.values, cutoffMs, currentId)
            for (s in old) deleteLocked(s.id)
            old.size
        }
    }

    /** 清空全部记录 */
    suspend fun clearAll(voidPending: Boolean = false) {
        ensureLoaded()
        mutex.withLock {
            if (voidPending) epoch++
            withContext(Dispatchers.IO) {
                dir.listFiles()?.forEach { f ->
                    if (f.name.endsWith(EXT) || f.name.endsWith(TMP)) f.delete()
                }
            }
            pending = null
            currentId = null
            publish(emptyMap())
        }
    }

    // ---------------- 内部 ----------------

    private suspend fun ensureLoaded() {
        if (loadedFromDisk) return
        mutex.withLock {
            if (loadedFromDisk) return@withLock
            val map = withContext(Dispatchers.IO) {
                dir.mkdirs()
                val result = HashMap<String, Session>()
                dir.listFiles()?.forEach { f ->
                    when {
                        // 上次写到一半留下的临时文件，直接丢弃
                        f.name.endsWith(TMP) -> f.delete()
                        f.name.endsWith(EXT) -> {
                            val s = runCatching { HistoryJson.decode(f.readText(Charsets.UTF_8)) }.getOrNull()
                            if (s != null && s.utterances.isNotEmpty()) result[s.id] = s
                        }
                    }
                }
                result
            }
            // 最近的会话作为“当前会话”，是否续写由时间和语言对决定
            currentId = map.values.maxByOrNull { it.lastActiveAt }?.id
            publish(map)
            loadedFromDisk = true
            _loaded.value = true
        }
    }

    private fun currentSessionLocked(): Session? {
        val id = currentId ?: return null
        return all.value[id] ?: pending?.takeIf { it.id == id }
    }

    private fun collectHits(match: (Utterance) -> Boolean): List<SearchHit> =
        all.value.values.flatMap { s ->
            val summary by lazy(LazyThreadSafetyMode.NONE) { s.toSummary() }
            s.utterances.filter(match).map { SearchHit(summary, it) }
        }.sortedByDescending { it.utterance.timestamp }

    private suspend fun saveLocked(s: Session) {
        withContext(Dispatchers.IO) { writeAtomically(fileOf(s.id), HistoryJson.encode(s)) }
        publish(all.value + (s.id to s))
    }

    private suspend fun deleteLocked(id: String) {
        withContext(Dispatchers.IO) { fileOf(id).delete() }
        if (currentId == id) currentId = null
        publish(all.value - id)
    }

    private fun publish(map: Map<String, Session>) {
        all.value = map
        _sessions.value = map.values.map { it.toSummary() }.sortedByDescending { it.lastActiveAt }
    }

    private fun fileOf(id: String) = File(dir, id + EXT)

    /** 先写同目录下的临时文件并刷盘，再原子改名覆盖目标文件 */
    private fun writeAtomically(target: File, text: String) {
        dir.mkdirs()
        val tmp = File(dir, target.name + TMP)
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            out.fd.sync()
        }
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: Exception) {
            // 个别文件系统不支持原子移动时退回普通改名
            if (!tmp.renameTo(target)) {
                tmp.delete()
                throw e
            }
        }
    }

    private fun newId(time: Long): String = "${time}-${UUID.randomUUID().toString().substring(0, 8)}"

    companion object {
        private const val EXT = ".json"
        private const val TMP = ".tmp"

        @Volatile private var instance: HistoryStore? = null

        /** App 内共用一个实例，数据位于 filesDir/history/ */
        fun get(context: Context): HistoryStore =
            instance ?: synchronized(this) {
                instance ?: HistoryStore(File(context.applicationContext.filesDir, "history")).also { instance = it }
            }
    }
}
