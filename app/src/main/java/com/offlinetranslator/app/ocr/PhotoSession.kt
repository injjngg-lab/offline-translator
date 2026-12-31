package com.offlinetranslator.app.ocr

import com.offlinetranslator.app.i18n.tr
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.DeviceProfile
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelManager
import com.offlinetranslator.app.mt.AdultContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * 拍照翻译的一次会话（D-001P）：可以连拍多页；每页 识别文字 → 分块 → 逐块翻译（边翻边显示）。
 * 状态都是 Compose 快照状态，界面直接读。
 *
 * - 翻译按语言方向自动挑模型（复用对话的 [ConversationController.translateBlock]，联网可用时联网优先）。
 * - 价格/纯数字块不翻译，原样显示；同一会话里一样的原文只翻一次。
 * - 亲密语境和对话隔开：开始翻某页前存下对话的状态、换成本会话的状态，翻完换回去（拍了按摩价目表不会让之后的普通对话带上成人语气）。
 */
class PhotoSession(private val context: Context, private val controller: ConversationController, private val models: ModelManager) {
    enum class Stage { LOADING, RECOGNIZING, TRANSLATING, REFINING, DONE, FAILED }

    class Page(val id: Long, val bitmap: Bitmap) {
        var stage by mutableStateOf(Stage.LOADING)
        var error by mutableStateOf<String?>(null)
        var lines by mutableStateOf<List<OcrLine>>(emptyList())
        var blocks by mutableStateOf<List<OcrBlock>>(emptyList())
        /** 块下标 → 译文（翻译中是逐字增长的部分译文） */
        val translations = mutableStateMapOf<Int, String>()
        var translated by mutableStateOf(0)
        var online by mutableStateOf(false)
        /** 各段耗时（毫秒）：识别找字、认字、整页翻译 */
        var detMs by mutableStateOf(0L)
        var recMs by mutableStateOf(0L)
        var mtMs by mutableStateOf(0L)
        var firstMs by mutableStateOf(0L)
        /** 高质量档第二遍：要用 7B 重翻的块数、已换好的块数、第二遍耗时 */
        var refineTotal by mutableStateOf(0)
        var refined by mutableStateOf(0)
        var refineMs by mutableStateOf(0L)
        val toTranslate: Int get() = blocks.count { !it.price }
        /** 不翻也不盖译文的块：认得没把握的乱码（[OcrLayout.junk]）、原文已经是译文那种语言（[OcrLayout.inTarget]）；12-31 */
        var skip by mutableStateOf<Set<Int>>(emptySet())
    }

    val pages = mutableStateListOf<Page>()
    /** 默认把对方的语言翻成我的语言（以前固定译成中文，我的语言不是中文时方向是反的） */
    var from by mutableStateOf(controller.settings.partnerLang)
    var to by mutableStateOf(controller.settings.myLang)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ocrLock = Mutex()
    /** 多页时一页一页翻（识别下一页可以和翻译这一页同时进行） */
    private val mtPageLock = Mutex()
    private var engine: OcrEngine? = null
    private var engineKey: String? = null
    /** 本次打开拍照页翻过的（原文→译文）；最多留 [CACHE_MAX] 条，最久没用的先丢；离开拍照页整个放掉 */
    private val cache: MutableMap<String, String> = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > CACHE_MAX
    })
    private var adultState: AdultContext.Snapshot? = null
    private val ids = java.util.concurrent.atomic.AtomicLong(1)
    private val jobs = HashMap<Long, Job>()

    /** 当前源语言要下载、还没装好的模型包 */
    fun missingPacks() = ModelCatalog.ocrPacksFor(from).filterNot { models.isInstalled(it) }

    fun addImage(uri: Uri) {
        scope.launch {
            val bmp = runCatching { decode(uri) }.getOrNull()
            // 本 App 相机拍的那张（缓存目录 photos/）：已经读进内存，文件马上删，不等离开拍照页（12-31 用户问会不会越用越占空间）
            if (bmp != null && uri.authority == context.packageName + ".photos") runCatching { context.contentResolver.delete(uri, null, null) }
            withContext(Dispatchers.Main) {
                if (bmp == null) controllerNotice(tr("这张图片打不开，换一张试试")) else addBitmap(bmp)
            }
        }
    }

    fun addBitmap(bmp: Bitmap) {
        val page = Page(ids.getAndIncrement(), bmp)
        pages.add(page)
        process(page)
    }

    fun remove(page: Page) {
        jobs.remove(page.id)?.cancel()
        pages.remove(page)
    }

    /** 换了语言方向：所有页重新识别、重新翻译 */
    fun redoAll() {
        cache.clear()
        adultState = null
        pages.toList().forEach { process(it) }
    }

    fun retranslate(page: Page) = process(page)

    private fun process(page: Page) {
        val old = jobs.remove(page.id)
        val job = scope.launch {
            old?.cancelAndJoin()
            page.translations.clear()
            page.translated = 0
            page.refined = 0
            page.refineTotal = 0
            page.error = null
            try {
                recognize(page)
                mtPageLock.withLock { translate(page) }
                refine(page)
                page.stage = Stage.DONE
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                page.stage = Stage.FAILED
                page.error = e.message?.takeIf { com.offlinetranslator.app.i18n.L10n.looksFriendly(it) } ?: tr("识别或翻译出错，请重试")
            }
        }
        jobs[page.id] = job
    }

    private suspend fun recognize(page: Page) {
        page.stage = Stage.RECOGNIZING
        val lang = from
        val (lines, timing) = ocrLock.withLock {
            val eng = engineFor(lang) ?: throw IllegalStateException(tr("文字识别模型还没下载好"))
            withContext(Dispatchers.Default) {
                eng.recognize(page.bitmap).mapNotNull { l ->
                    OcrFix.apply(l.text, lang.code).takeIf { it.isNotBlank() }?.let { l.copy(text = it) }
                } to eng.lastTiming
            }
        }
        page.detMs = timing?.detMs ?: 0
        page.recMs = timing?.recMs ?: 0
        page.lines = lines
        val blocks = OcrLayout.blocks(lines.map { it.quad }, lines.map { it.text }, rtl = lang.rtl)
        page.skip = skipOf(blocks, lines, lang, to)
        page.blocks = blocks
        if (page.blocks.isEmpty()) throw IllegalStateException(tr("没有找到文字：请拍正、拍近一点，光线亮一些"))
    }

    // R52：拍的是菜单、合同、文档，不是对话——不管亲密模式开没开都按“关”的规则（见 AdultContext.document）
    private suspend fun translate(page: Page) = AdultContext.document { translateInDocument(page) }

    private suspend fun translateInDocument(page: Page) {
        page.stage = Stage.TRANSLATING
        val f = from
        val t = to
        val t0 = System.nanoTime()
        // 亲密语境：换成本会话的状态，翻完换回对话的状态
        val conv = AdultContext.snapshot()
        adultState?.let { AdultContext.restore(it) } ?: AdultContext.reset()
        try {
            val done = ArrayList<Pair<String, String>>()
            // 菜单/价目表页：菜名词表 + 菜单场景说明（只在实测有提升的语言开，见 MenuTerms.HINT_LANGS）
            val menu = MenuTerms.isMenuPage(page.blocks.map { it.price }, page.blocks.map { it.text })
            val terms = if (menu) MenuTerms.current else null
            // 碎片小块（叠在大块里的几个字：泰文掉下来的声调、杂点认成的字母）不翻也不画，见 OcrLayout.fragments
            val frags = OcrLayout.fragments(page.blocks)
            val todo = ArrayList<Pair<Int, com.offlinetranslator.app.mt.PhotoItem>>()
            page.blocks.forEachIndexed { i, b ->
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (b.price) {
                    page.translations[i] = shownPrice(b.text, page.blocks.map { it.text })
                    return@forEachIndexed
                }
                if (i in frags || i in page.skip) {
                    // 原文本来就是中文（韩国菜单上并排的中文名）：对照列表里照原文列出，画面上不盖
                    if (i in page.skip && OcrLayout.inTarget(b.text, f.code, t.code)) page.translations[i] = b.text
                    page.translated++
                    return@forEachIndexed
                }
                // 菜单页整块正好是词表里的一道菜/饮品：直接用词表译名，不调翻译模型（盲测 403 道菜里 95 道，译名还更准）
                // 菜名后面带份量/价格（“고로케 6개”“오징어볶음 15,000원”）去掉数字小段后命中也直接用词表（D-008P 真实菜单实拍）
                val cached = cache["${f.code}>${t.code}:${b.text}"]
                    ?: if (menu) terms?.exact(b.text, f.code, t.code) ?: terms?.exactTail(b.text, f.code, t.code) else null
                // 文档/合同页也带一个（menu=false）：告诉翻译这是拍照的，高质量档也用快模型（见 OfflineTranslator.PHOTO_FAST）
                val extra = if (!menu) com.offlinetranslator.app.mt.PhotoExtras(emptyList(), false, menu = false)
                else com.offlinetranslator.app.mt.PhotoExtras(terms?.lookup(b.text, f.code, t.code).orEmpty(), f.code in MenuTerms.HINT_LANGS)
                // 菜单页（D-012P）：先记下来，下面几块一起翻（上文只用前两块原文，和一块一块翻的提示词一样）
                if (menu && cached == null) {
                    todo.add(i to com.offlinetranslator.app.mt.PhotoItem(b.text,
                        done.takeLast(CONTEXT_BLOCKS).map { com.offlinetranslator.app.mt.Turn(f, it.first, it.second) }, extra))
                    done.add(b.text to "")
                    return@forEachIndexed
                }
                val out = cached ?: controller.translateBlock(b.text, f, t, done.takeLast(CONTEXT_BLOCKS), extra) { p ->
                    if (page.firstMs == 0L && p.isNotBlank()) page.firstMs = (System.nanoTime() - t0) / 1_000_000
                    page.translations[i] = p
                }.also { (_, viaOnline) -> if (viaOnline) page.online = true }.first
                    // 原文是韩元/日元/泰铢…译文却写成“15,000元”：改回当地货币（D-008P）
                    .let { MenuTerms.fixCurrency(b.text, it, f.code, t.code) }
                page.translations[i] = shownText(b.text, out)
                cache["${f.code}>${t.code}:${b.text}"] = out
                done.add(b.text to out)
                page.translated++
            }
            // 几块一起翻（一次 BATCH 块，每批之间放开翻译锁，对话/取景不用等整页）
            for (chunk in todo.chunked(com.offlinetranslator.app.mt.OfflineTranslator.BATCH)) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val put: (Int, String) -> Unit = { k, raw ->
                    val (i, item) = chunk[k]
                    val out = MenuTerms.fixCurrency(item.text, raw, f.code, t.code)
                    if (page.firstMs == 0L && out.isNotBlank()) page.firstMs = (System.nanoTime() - t0) / 1_000_000
                    page.translations[i] = out
                    cache["${f.code}>${t.code}:${item.text}"] = out
                    page.translated++
                }
                val res = controller.translateBlocks(chunk.map { it.second }, f, t, put)
                if (res == null) chunk.forEachIndexed { k, (_, item) ->
                    // 联网翻译开着：一块一块走联网（联网优先、离线兜底）
                    val r = controller.translateBlock(item.text, f, t, item.history.map { it.source to it.translation }, item.extra) { }
                    if (r.second) page.online = true
                    put(k, r.first)
                }
            }
        } finally {
            adultState = AdultContext.snapshot()
            AdultContext.restore(conv)
        }
        page.mtMs = (System.nanoTime() - t0) / 1_000_000
    }

    /**
     * 实时取景（E10）认一帧：和拍照用同一个识别引擎、同一把锁；返回 (文字行, 分块)，模型没下载好返回 null。
     * 碎片小块（OcrLayout.fragments）在这里就去掉，取景画面上不画也不翻。
     */
    suspend fun recognizeFrame(bmp: Bitmap): Pair<List<OcrLine>, List<OcrBlock>>? {
        val lang = from
        val lines = ocrLock.withLock {
            val eng = engineFor(lang) ?: return null
            withContext(Dispatchers.Default) {
                eng.recognize(bmp).mapNotNull { l -> OcrFix.apply(l.text, lang.code).takeIf { it.isNotBlank() }?.let { l.copy(text = it) } }
            }
        }
        val blocks = OcrLayout.blocks(lines.map { it.quad }, lines.map { it.text }, rtl = lang.rtl)
        val frags = OcrLayout.fragments(blocks)
        // 认得没把握的乱码、本来就是译文那种语言的块（同拍照的 [skipOf]）：取景画面上也不翻不盖
        val skip = skipOf(blocks, lines, lang, to)
        return lines to blocks.filterIndexed { i, _ -> i !in frags && i !in skip }
    }

    /** 不翻也不盖的块（见 [Page.skip]） */
    fun skipOf(blocks: List<OcrBlock>, lines: List<OcrLine>, from: Lang, to: Lang): Set<Int> =
        OcrLayout.junk(blocks, lines.map { it.score }) + blocks.indices.filter { !blocks[it].price && OcrLayout.inTarget(blocks[it].text, from.code, to.code) }

    /** 取景画面上已经翻过的（同一原文直接出，不调模型） */
    fun cachedLive(text: String): String? = cache["${from.code}>${to.code}:$text"]?.let { shownText(text, it) }

    /** 显示用（12-31 价格带货币）：只写价格的块带上货币名和约合人民币；这一页出现的货币符号帮着判断只写数字的价格 */
    fun shownPrice(text: String, pageTexts: List<String>): String = com.offlinetranslator.app.core.PriceNote.priceBlock(
        text, from.code, to.code, pageTexts.flatMap { com.offlinetranslator.app.core.PriceNote.currenciesIn(it) }.toSet())

    /** 显示用：译文里的价格后附约合人民币（缓存、上文里存的仍是原样译文） */
    fun shownText(src: String, out: String): String = com.offlinetranslator.app.core.PriceNote.apply(src, out, from.code, to.code)

    /**
     * 实时取景翻一块：和拍照同一个缓存（取景时翻过的，拍下来细看不用再翻）、同样的菜单词表/货币修正、同样和对话隔开亲密语境；
     * 一律走快模型（PhotoExtras.quick），取景时要的是快。
     */
    suspend fun translateLive(text: String, menu: Boolean): String {
        val f = from
        val t = to
        val key = "${f.code}>${t.code}:$text"
        cache[key]?.let { return it }
        val terms = if (menu) MenuTerms.current else null
        terms?.exact(text, f.code, t.code)?.let { cache[key] = it; return it }
        terms?.exactTail(text, f.code, t.code)?.let { cache[key] = it; return it }
        val extra = if (!menu) com.offlinetranslator.app.mt.PhotoExtras(emptyList(), false, menu = false)
        else com.offlinetranslator.app.mt.PhotoExtras(terms?.lookup(text, f.code, t.code).orEmpty(), f.code in MenuTerms.HINT_LANGS)
        val out = mtPageLock.withLock {
            AdultContext.document {
                val conv = AdultContext.snapshot()
                adultState?.let { AdultContext.restore(it) } ?: AdultContext.reset()
                try {
                    MenuTerms.fixCurrency(text, controller.translateBlock(text, f, t, emptyList(), extra) { }.first, f.code, t.code)
                } finally {
                    adultState = AdultContext.snapshot()
                    AdultContext.restore(conv)
                }
            }
        }
        if (out.isNotBlank() && f == from && t == to) cache[key] = out
        return out
    }

    /**
     * 实时取景一次翻几块（D-012P）：先查缓存/菜单词表，剩下的几块一起翻（[ConversationController.translateBlocks]，
     * 联网开着时一块一块走 [translateLive]）。[onDone] 每块出来回调一次（第几块, 译文）。
     */
    suspend fun translateLiveBatch(texts: List<String>, menu: Boolean, onDone: (Int, String) -> Unit) {
        val f = from
        val t = to
        val terms = if (menu) MenuTerms.current else null
        val todo = ArrayList<Pair<Int, com.offlinetranslator.app.mt.PhotoItem>>()
        texts.forEachIndexed { k, text ->
            val key = "${f.code}>${t.code}:$text"
            val hit = cache[key] ?: terms?.exact(text, f.code, t.code) ?: terms?.exactTail(text, f.code, t.code)
            if (hit != null) { cache[key] = hit; onDone(k, hit); return@forEachIndexed }
            val extra = if (!menu) com.offlinetranslator.app.mt.PhotoExtras(emptyList(), false, menu = false)
            else com.offlinetranslator.app.mt.PhotoExtras(terms?.lookup(text, f.code, t.code).orEmpty(), f.code in MenuTerms.HINT_LANGS)
            todo.add(k to com.offlinetranslator.app.mt.PhotoItem(text, emptyList(), extra))
        }
        if (todo.isEmpty()) return
        val put: (Int, String) -> Unit = { j, raw ->
            val (k, item) = todo[j]
            val out = MenuTerms.fixCurrency(item.text, raw, f.code, t.code)
            if (out.isNotBlank() && f == from && t == to) cache["${f.code}>${t.code}:${item.text}"] = out
            onDone(k, out)
        }
        val res = mtPageLock.withLock {
            AdultContext.document {
                val conv = AdultContext.snapshot()
                adultState?.let { AdultContext.restore(it) } ?: AdultContext.reset()
                try { controller.translateBlocks(todo.map { it.second }, f, t, put) } finally {
                    adultState = AdultContext.snapshot()
                    AdultContext.restore(conv)
                }
            }
        }
        if (res == null) todo.forEach { (k, item) -> onDone(k, translateLive(item.text, menu)) }
    }

    /**
     * 一进拍照页（和换了源语言时）就在后台把文字识别模型加载好、翻译模型预热，
     * 第一张照片不用再等加载（12-21 真机“拍照翻译有点慢”）。没下载好就什么也不做。
     */
    fun prepare() {
        val lang = from
        scope.launch {
            runCatching { ocrLock.withLock { engineFor(lang) } }
            controller.prepareTranslate(lang, to)
        }
    }

    /**
     * 高质量档第二遍（12-21 真机“拍照翻译有点慢”）：第一遍全用快模型，整页几秒内就能看；
     * 本来该由 7B 翻的长段（合同条款、文档段落；本机 72 段 7B 比 1.8B 高 2–10 分 chrF，但每段慢约 5 倍）
     * 再在后台逐段用 7B 重翻，翻好一段换一段（不逐字刷新，免得已经能看的译文闪成半句）。
     * 每段单独拿一次翻译锁：中途又拍了新的一页，新页的第一遍先翻。联网翻的不再重翻。
     */
    private suspend fun refine(page: Page) {
        val f = from
        val t = to
        val frags = OcrLayout.fragments(page.blocks)
        val todo = page.blocks.indices.filter { i ->
            val b = page.blocks[i]
            !b.price && i !in frags && i !in page.skip && !page.online && controller.photoRefines(b.text, f, t)
        }
        if (todo.isEmpty()) return
        page.stage = Stage.REFINING
        page.refineTotal = todo.size
        val t0 = System.nanoTime()
        val menu = MenuTerms.isMenuPage(page.blocks.map { it.price }, page.blocks.map { it.text })
        val terms = if (menu) MenuTerms.current else null
        for (i in todo) {
            val b = page.blocks[i]
            mtPageLock.withLock {
                AdultContext.document {
                    val conv = AdultContext.snapshot()
                    val mine = adultState
                    mine?.let { AdultContext.restore(it) } ?: AdultContext.reset()
                    try {
                        val ctx = (maxOf(0, i - CONTEXT_BLOCKS) until i).filter { !page.blocks[it].price && it !in frags }
                            .mapNotNull { j -> page.translations[j]?.let { page.blocks[j].text to com.offlinetranslator.app.core.PriceNote.strip(it) } }
                        val extra = com.offlinetranslator.app.mt.PhotoExtras(
                            terms?.lookup(b.text, f.code, t.code).orEmpty(), menu && f.code in MenuTerms.HINT_LANGS, menu = menu, quick = false)
                        val out = MenuTerms.fixCurrency(b.text, controller.translateBlock(b.text, f, t, ctx, extra) { }.first, f.code, t.code)
                        if (out.isNotBlank() && f == from && t == to) {
                            page.translations[i] = shownText(b.text, out)
                            cache["${f.code}>${t.code}:${b.text}"] = out
                        }
                    } finally {
                        // 第二遍不算进本会话的亲密语境（第一遍已经记过这些块）
                        mine?.let { adultState = it }
                        AdultContext.restore(conv)
                    }
                }
            }
            page.refined++
        }
        page.refineMs = (System.nanoTime() - t0) / 1_000_000
    }

    private fun engineFor(lang: Lang): OcrEngine? {
        val packs = ModelCatalog.ocrPacksFor(lang)
        if (packs.any { !models.isInstalled(it) } || !OrtBridge.available) return null
        val key = packs.joinToString { it.id }
        if (key != engineKey) {
            engine?.close()
            engine = OcrEngine(models.dirOf(packs[0]), models.dirOf(packs[1]), max(2, DeviceProfile.fastCores()),
                altDir = packs.getOrNull(2)?.let { models.dirOf(it) }).takeIf { it.ok }
            engineKey = if (engine != null) key else null
        }
        return engine
    }

    /** 读图：按 EXIF 转正，长边缩到 2000 以内（和测试集一致，也省内存） */
    private fun decode(uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= 28) {
            val src = ImageDecoder.createSource(context.contentResolver, uri)
            return ImageDecoder.decodeBitmap(src) { dec, info, _ ->
                val s = MAX_SIDE.toFloat() / max(info.size.width, info.size.height)
                if (s < 1f) dec.setTargetSize((info.size.width * s).toInt(), (info.size.height * s).toInt())
                dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }.copy(Bitmap.Config.ARGB_8888, false)
        }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var sample = 1
        while (max(o.outWidth, o.outHeight) / sample > MAX_SIDE * 2) sample *= 2
        val bmp = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val s = MAX_SIDE.toFloat() / max(bmp.width, bmp.height)
        return if (s < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true) else bmp
    }

    private fun controllerNotice(msg: String) {
        lastNotice = msg
    }

    var lastNotice by mutableStateOf<String?>(null)

    /** 整个会话的对照文本（复制/分享用）：每页每块 原文 → 译文 */
    fun exportText(): String = buildString {
        pages.forEachIndexed { pi, p ->
            if (pages.size > 1) append(tr("—— 第 {0} 页 ——\n", pi + 1))
            p.blocks.forEachIndexed { i, b ->
                if (b.price) return@forEachIndexed
                val price = p.blocks.withIndex().filter { it.value.price && it.value.labelOf == i }.joinToString(" ") { it.value.text }
                append(b.text)
                if (price.isNotEmpty()) append("  ").append(price)
                append('\n')
                append(p.translations[i].orEmpty())
                // 价格带货币名和约合人民币（12-31）：和原样不同时译文行也写上
                val shown = p.blocks.withIndex().filter { it.value.price && it.value.labelOf == i }
                    .mapNotNull { (j, pb) -> p.translations[j]?.takeIf { it != pb.text } }.joinToString(" ")
                if (shown.isNotEmpty()) append("  ").append(shown)
                append("\n\n")
            }
        }
    }.trim()

    fun close() {
        // 先停任务，再等正在跑的那次识别放开 ocrLock 后才释放引擎（审查 A2）
        scope.launch {
            jobs.values.forEach { it.cancel() }
            controller.releasePhotoBatch()
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                ocrLock.withLock { engine?.close(); engine = null }
            }
        }
    }

    companion object {
        const val MAX_SIDE = 2000
        /** 每块带前几块（原文, 译文）当上文 */
        const val CONTEXT_BLOCKS = 2
        const val CACHE_MAX = 3000
    }
}

/** 从右往左书写的文字（阿拉伯文）：版面按右对齐并段、同一行从右往左（D-010P） */
private val Lang.rtl: Boolean get() = this == Lang.AR
