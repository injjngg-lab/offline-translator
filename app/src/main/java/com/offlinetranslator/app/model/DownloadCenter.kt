package com.offlinetranslator.app.model

import com.offlinetranslator.app.i18n.tr
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 全 App 共用的模型下载管理：下载跑在应用级协程里，离开模型页、切到后台、锁屏都不会中断；
 * 有下载进行时启动前台服务（通知栏显示进度，并持有 Wi‑Fi 锁和唤醒锁，防止系统省电时掐断网络）。
 * 状态用 Compose 的快照状态保存，界面直接读取。
 */
class DownloadCenter(private val context: Context, private val models: ModelManager) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<String, Job>()
    private val titles = HashMap<String, String>()
    /** 正在自动补下（不是用户点的）的包：不用移动数据；用户自己点了下载就从这里去掉 */
    private val autoIds: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** 后台排队等下载的包（见 [enqueue]），第二项 = 是不是自动的 */
    private val queue = ArrayList<Pair<ModelPack, Boolean>>()

    /** 正在下载的包 → 进度 0..1 */
    val progress = mutableStateMapOf<String, Float>()
    /** 下载失败的包 → 中文错误说明 */
    val errors = mutableStateMapOf<String, String>()
    /** 用户暂停的包 → 暂停时进度（再点下载断点续传） */
    val paused = mutableStateMapOf<String, Float>()
    /** 正在下载的包 → 临时状态（“网络中断，5 秒后自动重试”等），正常下载时没有 */
    val status = mutableStateMapOf<String, String>()
    /** 每完成/失败一个下载加一，界面据此刷新已安装状态 */
    val finished = mutableIntStateOf(0)

    /** 用户自己删掉的包：不再自动补下，等他点下载才下（要记到下次启动，否则一打开 App 又下回来） */
    private val prefs = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    val removed: Set<String> get() = prefs.getStringSet(KEY_REMOVED, null)?.toSet() ?: emptySet()

    init {
        // 暂停过的包记到下次启动：关掉 App 再打开，自动补下不会把用户暂停的又下起来，模型页也照样显示“已暂停”（审查遗留）
        prefs.getStringSet(KEY_PAUSED, null)?.forEach { e ->
            val i = e.lastIndexOf('=')
            if (i > 0) paused[e.substring(0, i)] = e.substring(i + 1).toFloatOrNull() ?: 0f
        }
    }

    private fun savePaused() {
        prefs.edit().putStringSet(KEY_PAUSED, paused.entries.map { "${it.key}=${it.value}" }.toSet()).apply()
    }

    /** 没经用户点的后台补下：移动数据等计费网络不下，用户删掉的、暂停的不下 */
    fun autoStart(packs: List<ModelPack>) {
        if (DownloadErrors.isMetered(context)) return
        ModelCatalog.autoPicks(packs, models::isInstalled, removed, paused.keys.toSet()).forEach { start(it, auto = true) }
    }

    /**
     * 后台排队下载（R114 常用语言）：一组语言的模型可能十几个包、好几 GB，同时开太多会让当前这对迟迟下不完，
     * 所以排队、最多同时 [MAX_QUEUE_PARALLEL] 个（用户点的下载不占这个限制，只是排队的会等它们）。
     * auto = true：没经用户点（Wi‑Fi 才下，计费网络时停在队里，下次有 Wi‑Fi 再叫一次 [pump] 接着下）；用户自己删掉的、暂停的不下。
     * auto = false：用户点的（语言管理里点“下载”），移动数据也下（界面先问过）。
     */
    fun enqueue(packs: List<ModelPack>, auto: Boolean = true) {
        synchronized(queue) {
            packs.distinctBy { it.id }.forEach { p ->
                val old = queue.indexOfFirst { it.first.id == p.id }
                if (old >= 0) { if (!auto) queue[old] = p to false } else queue += p to auto
            }
        }
        pump()
    }

    /** 队里还有多少个没开始的（界面显示“排队中”用） */
    fun isQueued(id: String) = synchronized(queue) { queue.any { it.first.id == id } }

    /** 从队里拿掉（用户删语言时，别把刚删的又下回来） */
    fun dequeue(ids: Set<String>) { synchronized(queue) { queue.removeAll { it.first.id in ids } } }

    /** 按顺序把排队的包开起来，直到同时在下的满了；计费网络时自动的那些先停在队里 */
    fun pump() {
        while (true) {
            val next = synchronized(jobs) {
                if (jobs.values.count { it.isActive } >= MAX_QUEUE_PARALLEL) return
                synchronized(queue) {
                    val metered = DownloadErrors.isMetered(context)
                    var pick: Pair<ModelPack, Boolean>? = null
                    val iter = queue.iterator()
                    while (iter.hasNext()) {
                        val e = iter.next()
                        val (p, auto) = e
                        if (models.isInstalled(p) || jobs[p.id] != null || (auto && (p.id in removed || p.id in paused))) { iter.remove(); continue }
                        if (auto && metered) continue
                        iter.remove(); pick = e; break
                    }
                    pick
                }
            } ?: return
            start(next.first, auto = next.second)
        }
    }

    /** 用户在模型页删了这个包 */
    fun markRemoved(id: String) {
        clear(id)
        prefs.edit().putStringSet(KEY_REMOVED, removed + id).apply()
    }

    fun isActive(id: String) = synchronized(jobs) { jobs[id]?.isActive == true }

    fun start(pack: ModelPack, auto: Boolean = false) {
        synchronized(jobs) {
            if (!auto) autoIds.remove(pack.id)
            // 旧任务还没收尾完（正在取消中 isActive 已是 false）也不再起新的：否则两个任务会往同一个文件里写，旧任务收尾还会把新任务的状态清掉
            if (jobs[pack.id] != null) return
            if (pack.id in removed) prefs.edit().putStringSet(KEY_REMOVED, removed - pack.id).apply()
            if (auto) autoIds.add(pack.id)
            errors.remove(pack.id)
            progress[pack.id] = (paused.remove(pack.id) ?: 0f).also { savePaused() }
            titles[pack.id] = pack.title
            jobs[pack.id] = scope.launch {
                try {
                    models.install(pack, onStatus = { s -> if (s == null) status.remove(pack.id) else status[pack.id] = s }, allowMetered = { pack.id !in autoIds }) { p ->
                        progress[pack.id] = p
                        DownloadService.refresh(context)
                    }
                    // 看上下文的打分小模型：下载完马上在后台装上（不用重启 App；另起协程，不拖住下载状态的收尾）
                    if (ModelCatalog.INTIMACY_PACKS.any { it.id == pack.id }) {
                        scope.launch { com.offlinetranslator.app.mt.ContextScorerLoader.loadIfInstalled(context, models) }
                    }
                } catch (e: CancellationException) {
                    paused[pack.id] = progress[pack.id] ?: 0f
                    savePaused()
                } catch (e: MeteredNetworkException) {
                    // 不算失败也不算用户暂停：连上 Wi‑Fi 后下次自动补下时接着下
                } catch (e: Exception) {
                    errors[pack.id] = e.message?.takeIf { com.offlinetranslator.app.i18n.L10n.looksFriendly(it) } ?: DownloadErrors.withNext(e)
                } finally {
                    progress.remove(pack.id)
                    status.remove(pack.id)
                    synchronized(jobs) { jobs.remove(pack.id); autoIds.remove(pack.id) }
                    finished.intValue++
                    DownloadService.refresh(context)
                    // 腾出位子了：接着下排队的（另起协程，这里还在收尾）
                    scope.launch { pump() }
                }
            }
        }
        // startService：下载都是界面可见时点的；用 startForegroundService 的话，下载瞬间结束、服务还没进前台就被停会让 App 闪退（审查 A5）
        runCatching { context.startService(Intent(context, DownloadService::class.java)) }
    }

    fun pause(id: String) {
        synchronized(jobs) { jobs[id] }?.cancel()
    }

    fun clear(id: String) {
        errors.remove(id)
        if (paused.remove(id) != null) savePaused()
    }

    fun anyActive(): Boolean = synchronized(jobs) { jobs.values.any { it.isActive } }

    /** 通知栏文字：正在下载几个、总进度、第一个包名或重试状态 */
    fun summary(): Triple<String, String, Int> {
        val ids = progress.keys.toList()
        if (ids.isEmpty()) return Triple(tr("模型下载"), "", 0)
        val pct = (ids.sumOf { (progress[it] ?: 0f).toDouble() } / ids.size * 100).toInt()
        val title = if (ids.size == 1) tr("正在下载：{0}", titles[ids[0]] ?: tr("模型")) else tr("正在下载 {0} 个模型", ids.size)
        val detail = ids.firstNotNullOfOrNull { status[it] } ?: "$pct%"
        return Triple(title, detail, pct)
    }

    private companion object {
        const val KEY_REMOVED = "removed_by_user"
        const val KEY_PAUSED = "paused_by_user"
        /** 排队下载最多同时几个：一个大的翻译模型 + 一个小的，当前这对不至于被别的语言拖慢 */
        const val MAX_QUEUE_PARALLEL = 2
    }
}
