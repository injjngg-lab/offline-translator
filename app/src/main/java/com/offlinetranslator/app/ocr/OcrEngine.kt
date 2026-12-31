package com.offlinetranslator.app.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import com.offlinetranslator.app.core.Lang
import org.json.JSONObject
import java.io.File
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 拍照翻译的离线文字识别（D-001P），步骤与 tests/ocr/ocr_engine.py 一致：
 *   缩放到长边 side → PP-OCR 检测（DB）→ 按四边形裁出每行（竖的转正）→ 识别（CTC）→ 行列表。
 * 模型目录（下载包解压后）里有：
 *   det/model.onnx + det/meta.json（thresh/box_thresh/unclip）
 *   rec/model.onnx + rec/keys.txt（一行一个字，第 0 个是空白之后的第一个字）+ rec/meta.json（kind=pp|lao|aster|vie，min_w，flatten）
 * [altDir]：第二个识别模型（D-003P：泰文 OpenThai、韩文 Qota、越南 VieSVTR）：两个都认一遍，每行取平均把握大的（ocr_engine.PairRecognizer）。
 */
class OcrEngine(private val detDir: File, private val recDir: File, private val threads: Int, private val side: Int = 1280,
                private val altDir: File? = null) : AutoCloseable {
    private val det = OrtModel(File(detDir, "model.onnx").path, threads)
    private val detMeta = runCatching { JSONObject(File(detDir, "meta.json").readText()) }.getOrDefault(JSONObject())

    /** 一个识别模型：kind=pp（PP-OCR 格式，高 48，可先拉平）| lao | aster | vie；rtl=从右往左的文字（阿拉伯文，模型按画面从左到右出字，要倒回阅读顺序） */
    private class Rec(val model: OrtModel, val kind: String, val chars: List<String>, val minW: Int, val flat: Boolean, val rtl: Boolean = false)

    private fun loadRec(d: File): Rec {
        val m = OrtModel(File(d, "model.onnx").path, threads)
        val meta = runCatching { JSONObject(File(d, "meta.json").readText()) }.getOrDefault(JSONObject())
        val kind = meta.optString("kind").ifEmpty { "pp" }
        val ch = buildList {
            add("<blank>")
            File(d, "keys.txt").readLines().forEach { add(it) }
            if (kind == "pp") add(" ")   // PP-OCR 字表最后一类是空格
        }
        return Rec(m, kind, ch, meta.optInt("min_w", 320), meta.optBoolean("flatten"), meta.optBoolean("rtl"))
    }

    private val main: Rec = loadRec(recDir)
    /** 第二个识别模型；加载失败就只用第一个 */
    private val alt: Rec? = altDir?.let { d -> runCatching { loadRec(d) }.getOrNull()?.takeIf { it.model.ok || run { it.model.close(); false } } }
    private val rec get() = main.model

    val ok: Boolean get() = det.ok && rec.ok

    data class Timing(val detMs: Long, val recMs: Long, val lines: Int)

    var lastTiming: Timing? = null
        private set

    /** 识别一张图；onLines 每识别完一批行回调一次（界面先把框画出来） */
    fun recognize(src: Bitmap, onProgress: ((Int, Int) -> Unit)? = null): List<OcrLine> {
        val t0 = System.nanoTime()
        val quads = detect(src)
        val t1 = System.nanoTime()
        val texts = recognizeLines(src, quads, onProgress)
        val t2 = System.nanoTime()
        lastTiming = Timing((t1 - t0) / 1_000_000, (t2 - t1) / 1_000_000, quads.size)
        return quads.indices.mapNotNull { i -> texts[i].takeIf { it.first.isNotBlank() }?.let { withInk(src, OcrLine(quads[i], it.first, it.second)) } }
    }

    /**
     * 贴着笔画收紧这一行的底框、取背景色和字色（[InkFit]，12-31 用户“白色底…偏大会覆盖”）。
     * 裁成高 [INK_H] 的小图算（每行约 0.1 毫秒）；竖排的行不收紧。
     */
    fun withInk(src: Bitmap, l: OcrLine): OcrLine {
        val q = l.quad
        if (max(q.height, Quad.dist(q.pts[1], q.pts[2])) >= 1.5f * max(q.width, Quad.dist(q.pts[3], q.pts[2]))) return l
        val (px, w) = runCatching { crop(src, q, INK_H) }.getOrNull() ?: return l
        val f = InkFit.fit(px, w, INK_H) ?: return l
        return l.copy(ink = InkFit.apply(q, f), bg = f.bg, fg = f.fg)
    }

    fun detect(src: Bitmap): List<Quad> {
        val s = side.toFloat() / max(src.width, src.height)
        val nh = max(32, (src.height * s / 32f).roundToInt() * 32)
        val nw = max(32, (src.width * s / 32f).roundToInt() * 32)
        val bmp = Bitmap.createScaledBitmap(src, nw, nh, true)
        val px = IntArray(nw * nh)
        bmp.getPixels(px, 0, nw, 0, 0, nw, nh)
        if (bmp !== src) bmp.recycle()
        val plane = nw * nh
        val x = FloatArray(3 * plane)
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        for (i in 0 until plane) {
            val c = px[i]
            x[i] = (((c shr 16) and 0xFF) / 255f - mean[0]) / std[0]
            x[plane + i] = (((c shr 8) and 0xFF) / 255f - mean[1]) / std[1]
            x[2 * plane + i] = ((c and 0xFF) / 255f - mean[2]) / std[2]
        }
        val (prob, shape) = det.run(x, longArrayOf(1, 3, nh.toLong(), nw.toLong())) ?: return emptyList()
        val ph = shape[2].toInt()
        val pw = shape[3].toInt()
        return DbPost.boxes(
            prob, pw, ph,
            detMeta.optDouble("thresh", 0.3).toFloat(), detMeta.optDouble("box_thresh", 0.6).toFloat(),
            detMeta.optDouble("unclip", 1.5).toFloat(),
            src.width.toFloat() / pw, src.height.toFloat() / ph,
        )
    }

    /** 把一行裁成高 hh（PP-OCR/老挝 48，越南 AsterNet 32）的图（透视拉正；竖排的转 90°），返回像素和宽 */
    private fun crop(src: Bitmap, q: Quad, hh: Int = 48, width: ((Int) -> Int)? = null): Pair<IntArray, Int> {
        val w = max(q.width, Quad.dist(q.pts[3], q.pts[2])).coerceAtLeast(2f)
        val h = max(q.height, Quad.dist(q.pts[1], q.pts[2])).coerceAtLeast(2f)
        val vertical = h / w >= 1.5f
        val nat = if (vertical) max(16, ceil(hh.toFloat() * h / w).toInt()) else max(16, ceil(hh.toFloat() * w / h).toInt())
        val outW = width?.invoke(nat) ?: nat   // VieSVTR 要 4 的倍数、32–1600（按比例拉伸到这个宽）
        val dst = if (!vertical) floatArrayOf(0f, 0f, outW.toFloat(), 0f, outW.toFloat(), hh.toFloat(), 0f, hh.toFloat())
        // 竖排：和 numpy rot90（逆时针）一样，原来的右上角到左上
        else floatArrayOf(0f, hh.toFloat(), 0f, 0f, outW.toFloat(), 0f, outW.toFloat(), hh.toFloat())
        val srcPts = floatArrayOf(q.pts[0].first, q.pts[0].second, q.pts[1].first, q.pts[1].second,
            q.pts[2].first, q.pts[2].second, q.pts[3].first, q.pts[3].second)
        val m = Matrix()
        m.setPolyToPoly(srcPts, 0, dst, 0, 4)
        val out = Bitmap.createBitmap(outW, hh, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        val px = IntArray(outW * hh)
        out.getPixels(px, 0, outW, 0, 0, outW, hh)
        out.recycle()
        return px to outW
    }

    fun recognizeLines(src: Bitmap, quads: List<Quad>, onProgress: ((Int, Int) -> Unit)? = null): List<Pair<String, Float>> {
        val crops48 = lazy { quads.map { crop(src, it) } }
        val a = recWith(main, src, quads, crops48, onProgress)
        val second = alt ?: return a
        // 第一个模型这一行把握够大（≥ [PAIR_SKIP]）就不再让第二个认：电脑 97 页字错率不变，越南每页快 20%、韩文 14%、泰文 3%（D-004P）
        val need = a.indices.filter { a[it].second < PAIR_SKIP }
        if (need.isEmpty()) return a
        val b = recWith(second, src, need.map { quads[it] }, lazy { need.map { crops48.value[it] } }, null)
        val alt2 = HashMap<Int, Pair<String, Float>>(need.size * 2)
        need.forEachIndexed { k, i -> alt2[i] = b[k] }
        // 两个模型每行取平均把握大的（相等取第一个），和 ocr_engine.PairRecognizer 一致
        return a.indices.map { i -> val y = alt2[i]; if (y == null || a[i].second >= y.second) a[i] else y }
    }

    private fun recWith(m: Rec, src: Bitmap, quads: List<Quad>, crops48: Lazy<List<Pair<IntArray, Int>>>,
                        onProgress: ((Int, Int) -> Unit)?): List<Pair<String, Float>> = when (m.kind) {
        "aster" -> recognizeAster(m, src, quads, onProgress)
        "vie" -> recognizeVie(m, src, quads, onProgress)
        "lao" -> recognizeLao(m, crops48.value, onProgress)
        else -> recPp(m, crops48.value, onProgress)
    }

    /** 老挝文 champaai：灰度、高 48、减中位数，一行一行认 */
    private fun recognizeLao(m: Rec, crops: List<Pair<IntArray, Int>>, onProgress: ((Int, Int) -> Unit)?): List<Pair<String, Float>> {
        val res = Array(crops.size) { "" to 0f }
        crops.forEachIndexed { i, (px, w) ->
            val a = FloatArray(48 * w)
            for (k in a.indices) {
                val c = px[k]
                a[k] = (0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)) / 255f
            }
            val med = a.copyOf().also { it.sort() }[(a.size - 1) / 2]
            for (k in a.indices) a[k] = (a[k] - med).coerceIn(-1f, 1f)
            val r = m.model.run(a, longArrayOf(1, 1, 48, w.toLong()))
            if (r != null) res[i] = Ctc.decode(r.first, 0, r.second[1].toInt(), r.second[2].toInt(), m.chars, logits = true)
            onProgress?.invoke(i + 1, crops.size)
        }
        return res.toList()
    }

    /** 越南文 VieSVTR：高 64、宽按比例向上取 4 的倍数（32–1600），(x/255-0.5)/0.5，一行一行认，输出 logits */
    private fun recognizeVie(m: Rec, src: Bitmap, quads: List<Quad>, onProgress: ((Int, Int) -> Unit)?): List<Pair<String, Float>> =
        quads.mapIndexed { i, q ->
            val (px, w) = crop(src, q, 64) { nat -> (((nat + 3) / 4) * 4).coerceIn(32, 1600) }
            val plane = 64 * w
            val x = FloatArray(3 * plane)
            for (k in 0 until plane) {
                val c = px[k]
                x[k] = (((c shr 16) and 0xFF) / 255f - 0.5f) / 0.5f
                x[plane + k] = (((c shr 8) and 0xFF) / 255f - 0.5f) / 0.5f
                x[2 * plane + k] = ((c and 0xFF) / 255f - 0.5f) / 0.5f
            }
            val r = m.model.run(x, longArrayOf(1, 3, 64, w.toLong()))
            onProgress?.invoke(i + 1, quads.size)
            if (r == null) "" to 0f else Ctc.decode(r.first, 0, r.second[1].toInt(), r.second[2].toInt(), m.chars, logits = true)
        }

    /** PP-OCR 格式识别：按宽度排序 8 行一批；flat 时每行先拉平成白底黑字（[Flatten]） */
    private fun recPp(m: Rec, crops0: List<Pair<IntArray, Int>>, onProgress: ((Int, Int) -> Unit)?): List<Pair<String, Float>> {
        val crops = if (!m.flat) crops0 else crops0.map { (px, w) ->
            val f = Flatten.apply(Flatten.gray(px), w, 48)
            IntArray(f.size) { (f[it] shl 16) or (f[it] shl 8) or f[it] } to w
        }
        val res = Array(crops.size) { "" to 0f }
        val order = crops.indices.sortedBy { crops[it].second }
        var done = 0
        for (b in order.indices step BATCH) {
            val idx = order.subList(b, min(order.size, b + BATCH))
            val maxW = max(idx.maxOf { crops[it].second }, m.minW)
            val n = idx.size
            val plane = 48 * maxW
            val x = FloatArray(n * 3 * plane)
            idx.forEachIndexed { k, i ->
                val (px, w) = crops[i]
                val base = k * 3 * plane
                for (yy in 0 until 48) for (xx in 0 until w) {
                    val c = px[yy * w + xx]
                    val o = yy * maxW + xx
                    x[base + o] = (((c shr 16) and 0xFF) / 255f - 0.5f) / 0.5f
                    x[base + plane + o] = (((c shr 8) and 0xFF) / 255f - 0.5f) / 0.5f
                    x[base + 2 * plane + o] = ((c and 0xFF) / 255f - 0.5f) / 0.5f
                }
            }
            val r = m.model.run(x, longArrayOf(n.toLong(), 3, 48, maxW.toLong())) ?: continue
            val t = r.second[1].toInt()
            val c = r.second[2].toInt()
            idx.forEachIndexed { k, i ->
                val d = Ctc.decode(r.first, k * t * c, t, c, m.chars)
                res[i] = if (m.rtl) Rtl.logical(d.first) to d.second else d
            }
            done += n
            onProgress?.invoke(done, crops.size)
        }
        return res.toList()
    }

    /** 越南文 AsterNet：一行一行认（高 32、0..1），深底先反色，超长行切段后用空格接起来 */
    private fun recognizeAster(m: Rec, src: Bitmap, quads: List<Quad>, onProgress: ((Int, Int) -> Unit)?): List<Pair<String, Float>> {
        val hh = AsterPrep.HEIGHT
        return quads.mapIndexed { i, q ->
            val (px, w) = crop(src, q, hh)
            val gray = FloatArray(px.size) { k ->
                val c = px[k]
                (0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)).roundToInt().toFloat()
            }
            val inv = AsterPrep.shouldInvert(gray, w, hh)
            val ink = FloatArray(w)
            for (y in 0 until hh) for (x in 0 until w) ink[x] += 255f - (if (inv) 255f - gray[y * w + x] else gray[y * w + x])
            val texts = ArrayList<String>()
            var scoreSum = 0f
            val parts = AsterPrep.cuts(ink)
            for ((a, b) in parts) {
                val sw = b - a
                val plane = hh * sw
                val x = FloatArray(3 * plane)
                for (y in 0 until hh) for (xx in 0 until sw) {
                    val c = px[y * w + a + xx]
                    var r = ((c shr 16) and 0xFF).toFloat(); var g = ((c shr 8) and 0xFF).toFloat(); var bl = (c and 0xFF).toFloat()
                    if (inv) { r = 255f - r; g = 255f - g; bl = 255f - bl }
                    val o = y * sw + xx
                    x[o] = r / 255f; x[plane + o] = g / 255f; x[2 * plane + o] = bl / 255f
                }
                // 输出 [T, 1, C] 的对数概率：logits=true 做 softmax 正好还原成概率
                val r = m.model.run(x, longArrayOf(1, 3, hh.toLong(), sw.toLong())) ?: continue
                val (t, sc) = Ctc.decode(r.first, 0, r.second[0].toInt(), r.second[2].toInt(), m.chars, logits = true)
                if (t.isNotEmpty()) texts.add(t)
                scoreSum += sc
            }
            onProgress?.invoke(i + 1, quads.size)
            texts.joinToString(" ").replace("  ", " ") to (if (parts.isNotEmpty()) scoreSum / parts.size else 0f)
        }
    }

    override fun close() {
        det.close()
        rec.close()
        alt?.model?.close()
    }

    companion object {
        const val BATCH = 8
        /** 双模型配对：第一个模型平均把握到这个数就跳过第二个（ocr_engine.PairRecognizer skip，ocr_bench PAIR_SKIP） */
        const val PAIR_SKIP = 0.98f
        /** 贴字时行小图的高（像素）：够看清笔画边，又只要零点几毫秒 */
        const val INK_H = 24

        /**
         * 每种文字用哪个识别模型（D-001P 实测选定，见 docs/acceptance/roadmap.md 第六节“拍照翻译”）。
         * 包 id 见 ModelCatalog.OCR_*。
         */
        fun recPackFor(lang: Lang): String = when (lang) {
            Lang.TH -> "ocr-rec-th"
            Lang.KO -> "ocr-rec-ko"
            Lang.HI -> "ocr-rec-hi"
            Lang.LO -> "ocr-rec-lo"
            Lang.VI -> "ocr-rec-vi"  // 越南文：AsterNet（PP-OCRv6 字表缺一半带声调的越南字母）
            // 阿拉伯文：PP-OCRv5 阿拉伯文（多语一体版没有阿拉伯字母；实拍街景 132 张字错 99.5%→7.8%，D-010P）
            Lang.AR -> "ocr-rec-ar"
            // 俄文按语言代码认（俄语线加的 Lang.RU）：PP-OCRv6 西里尔文小号（实拍小票 151 张 87.6%→12.0%，D-010P）
            // 波斯文、乌尔都文也是阿拉伯字母（第一拨扩充语言）；孟加拉文暂无专用模型，先走多语一体版
            else -> when (lang.code) {
                "ru" -> "ocr-rec-ru"
                "fa", "ur" -> "ocr-rec-ar"
                else -> "ocr-rec-v6"   // 中、日、英、马来、土耳其、意大利：PP-OCRv6 多语一体
            }
        }

        /**
         * 第二个识别模型（D-003P，和第一个每行取把握大的；97 页模拟拍照字错率 全部/难拍）：
         * 泰 OpenThai 9.2→5.9% / 22.3→12.4%；韩 Qota 5.3→4.2% / 11.5→10.2%；越 VieSVTR 5.6→3.2% / 15.5→8.6%。
         * 中/日/英/马来/老挝没找到更好的（Qota 中文更差、GlanceOCR 很差）。
         */
        fun altPackFor(lang: Lang): String? = when (lang) {
            Lang.TH -> "ocr-rec-th2"
            Lang.KO -> "ocr-rec-ko2"
            Lang.VI -> "ocr-rec-vi2"
            else -> null
        }
    }
}
