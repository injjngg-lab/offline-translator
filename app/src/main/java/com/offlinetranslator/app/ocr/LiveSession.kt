package com.offlinetranslator.app.ocr

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.hypot

/**
 * 实时取景翻译（E10，用户 12-27 同意清单第二轮）：对着菜单、路牌，停稳就认字，译文叠在取景画面上。
 * 照片模式（[PhotoSession] 的拍一张/选图）不变；这里借用它的识别引擎、翻译缓存和菜单词表，所以取景时翻过的拍下来细看不用再翻。
 *
 * 省电：每帧只算小图（[LiveGate]，每秒最多 10 次），在晃不认、同一画面不重复认、手机热了间隔自动拉长；
 * 认一次字后画面小幅平移只挪译文不重认。默认间隔见 [LiveGate.DEFAULT_INTERVAL_MS]（按模拟器耗电量尺定，真机待确认）。
 */
class LiveSession(
    private val context: Context,
    val photo: PhotoSession,
    /** 翻一块（默认走拍照的 [PhotoSession.translateLive]；耗电量尺换成不翻，只量认字） */
    private val translate: suspend (String, Boolean) -> String = { text, menu -> photo.translateLive(text, menu) },
    /** 一次翻几块（D-012P，App 里接 [PhotoSession.translateLiveBatch]）；null 时一块一块用 [translate] */
    private val translateMany: (suspend (List<String>, Boolean, (Int, String) -> Unit) -> Unit)? = null,
) {
    val gate = LiveGate()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val busy = AtomicBoolean(false)
    /** 画面换了：正在翻的这一批不用翻完了，好让新画面早点认 */
    @Volatile private var stale = false
    private var lastThumbAt = 0L
    private var lastThermalAt = 0L

    /** 最近一次认字用的帧（已转正）和它的结果 */
    var frame by mutableStateOf<Bitmap?>(null)
        private set
    var blocks by mutableStateOf<List<OcrBlock>>(emptyList())
        private set
    var lines by mutableStateOf<List<OcrLine>>(emptyList())
        private set
    val translations = mutableStateMapOf<Int, String>()
    /** 相对认字那帧的平移（原图像素）；译文跟着挪 */
    var shiftX by mutableStateOf(0f)
        private set
    var shiftY by mutableStateOf(0f)
        private set
    /**
     * 重认那一刻画面已经相对上一帧挪了多少（原图像素）：新结果出来之前，旧译文要接着停在挪过的位置
     * （以前重认一开始平移归零，旧译文先跳回原位、一两秒后新结果出来再跳过去——“晃动乱跳”的一个来源，12-31）
     */
    private var baseX = 0f
    private var baseY = 0f
    var overlayVisible by mutableStateOf(false)
        private set
    var moving by mutableStateOf(false)
        private set
    /** 定住：不再认新画面，画面停在最近认字那一帧（译文和字完全对齐，可以慢慢看） */
    var frozen by mutableStateOf(false)
    var noModel by mutableStateOf(false)
        private set
    var hot by mutableIntStateOf(1)
        private set

    /** 统计（耗电量尺 OnDeviceTest.c5_photoLivePower 读）：认了几次、认字总毫秒、小图判断总纳秒和次数 */
    @Volatile var recognitions = 0
        private set
    @Volatile var recognizeMs = 0L
        private set
    @Volatile var gateNs = 0L
        private set
    @Volatile var gateCalls = 0
        private set

    /**
     * 相机来一帧：[thumb] 是转正后的 64×48 灰度小图（[LiveGate.thumbFromY]），[frameOf] 要认字时才调（转成位图较费时）。
     * 每秒最多判断 [THUMBS_PER_SECOND] 次，多出来的帧直接丢。
     */
    fun onThumb(thumb: () -> IntArray, now: Long, frameOf: () -> Bitmap?) {
        if (frozen) return
        if (now - lastThumbAt < 1000L / THUMBS_PER_SECOND) return
        lastThumbAt = now
        if (now - lastThermalAt > 5000) { lastThermalAt = now; readThermal() }
        val t0 = System.nanoTime()
        val d = gate.decide(thumb(), now, busy.get())
        gateNs += System.nanoTime() - t0
        gateCalls++
        moving = d.action == LiveGate.Action.MOVING
        val f = frame
        if (d.action == LiveGate.Action.PROCESS) {
            // 新的参照帧：旧译文停在当前挪到的位置，之后的平移在这个基础上累加
            baseX = shiftX; baseY = shiftY
        } else if (f != null) {
            shiftX = baseX + d.fx * f.width.toFloat() / LiveGate.W
            shiftY = baseY + d.fy * f.height.toFloat() / LiveGate.H
        }
        overlayVisible = d.overlay && blocks.isNotEmpty()
        if (!d.overlay) stale = true
        if (d.action != LiveGate.Action.PROCESS) return
        val bmp = frameOf() ?: return
        if (!busy.compareAndSet(false, true)) return
        stale = false
        val carryX = baseX
        val carryY = baseY
        scope.launch {
            try { process(bmp, carryX, carryY) } finally { busy.set(false) }
        }
    }

    /** [carryX]/[carryY]：上次认字那帧到这一帧画面挪了多少（原图像素），用来把新块和旧块对上（[LiveTrack]） */
    private suspend fun process(bmp: Bitmap, carryX: Float = 0f, carryY: Float = 0f) {
        val t0 = System.nanoTime()
        val r = runCatching { photo.recognizeFrame(bmp) }.getOrNull()
        recognizeMs += (System.nanoTime() - t0) / 1_000_000
        recognitions++
        if (r == null) { noModel = photo.missingPacks().isNotEmpty(); return }
        noModel = false
        val (ls, bs) = r
        if (frozen) return
        // 和上一帧画面上的块对上（LiveTrack）：同一块直接沿用旧译文，不闪、不重翻；认字差一两个字母也算同一块
        val oldBs = blocks
        val oldLs = lines
        val keep = HashMap<Int, String>()
        if (oldBs.isNotEmpty() && frame != null && frame!!.width == bmp.width && frame!!.height == bmp.height) {
            val m = LiveTrack.match(oldBs.map { LiveTrack.spot(it, oldLs) }, oldBs.map { it.text },
                bs.map { LiveTrack.spot(it, ls) }, bs.map { it.text }, carryX, carryY)
            m.forEachIndexed { j, i -> if (i != null && !bs[j].price) translations[i]?.takeIf { it.isNotBlank() }?.let { keep[j] = it } }
        }
        // 一起换：新帧、新块、沿用的和能从缓存直接出的译文
        translations.clear()
        bs.forEachIndexed { i, b -> (if (b.price) photo.shownPrice(b.text, bs.map { it.text }) else keep[i] ?: photo.cachedLive(b.text))?.let { translations[i] = it } }
        frame = bmp
        lines = ls
        blocks = bs
        baseX = 0f; baseY = 0f
        shiftX = 0f; shiftY = 0f
        overlayVisible = bs.isNotEmpty()
        val menu = MenuTerms.isMenuPage(bs.map { it.price }, bs.map { it.text })
        // 先翻离画面中心近、字大的块（用户正对着看的那几行先出）
        val cx = bmp.width / 2f
        val cy = bmp.height / 2f
        val order = bs.indices.filter { !bs[it].price && translations[it] == null }.sortedBy { i ->
            val q = ls.filterIndexed { k, _ -> k in bs[i].lines }.map { it.quad }
            val x = q.map { it.cx }.average().toFloat()
            val y = q.map { it.cy }.average().toFloat()
            val hgt = q.map { it.maxY - it.minY }.average().toFloat().coerceAtLeast(1f)
            hypot(x - cx, y - cy) / hgt
        }
        val many = translateMany
        if (many != null) {
            // 一次几块一起翻（D-012P），正对着看的几块在第一批
            for (chunk in order.chunked(com.offlinetranslator.app.mt.OfflineTranslator.BATCH)) {
                if (stale || frozen && frame !== bmp) break
                runCatching { many(chunk.map { bs[it].text }, menu) { k, out -> if (blocks === bs && out.isNotBlank()) translations[chunk[k]] = out } }
            }
            return
        }
        for (i in order) {
            if (stale || frozen && frame !== bmp) break
            val out = runCatching { translate(bs[i].text, menu) }.getOrNull() ?: continue
            if (blocks === bs && out.isNotBlank()) translations[i] = photo.shownText(bs[i].text, out)
        }
    }

    private fun readThermal() {
        if (Build.VERSION.SDK_INT < 29) return
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        hot = when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE, PowerManager.THERMAL_STATUS_LIGHT -> 1
            PowerManager.THERMAL_STATUS_MODERATE -> 2
            else -> 4
        }
        gate.thermalFactor = hot
    }

    /** 取消定住：从下一帧起重新判断 */
    fun unfreeze() {
        frozen = false
        gate.reset()
    }

    /** 换了语言方向：清掉画面上的结果，从下一帧重新认 */
    fun clearResults() {
        stale = true
        translations.clear()
        blocks = emptyList()
        lines = emptyList()
        frame = null
        baseX = 0f; baseY = 0f
        overlayVisible = false
        frozen = false
        gate.reset()
    }

    fun close() = scope.cancel()

    companion object {
        /** 每秒最多算几次小图（相机 30 帧/秒，多的丢掉；对齐计算约每次 1 百万次加减） */
        const val THUMBS_PER_SECOND = 10
    }
}
