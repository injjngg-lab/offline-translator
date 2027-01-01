package com.offlinetranslator.app.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.FileProvider
import com.offlinetranslator.app.diag.StorageJanitor
import com.offlinetranslator.app.i18n.tr
import com.offlinetranslator.app.ocr.OcrBlock
import com.offlinetranslator.app.ocr.OcrLayout
import com.offlinetranslator.app.ocr.OcrLine
import java.io.File
import kotlin.math.max

/**
 * 保存/分享翻译后的图片（12-31 用户：“再加个保存翻译后的图片”，确认“和屏幕上看到的一样，也能分享，实时取景也能存当前这一帧”）。
 * 在原图大小上按照片页同样的规则画：转正坐标里画贴字底框（原图底色）和译文，再转回去；乱码块、本来就是中文的块不盖。
 */
internal object TranslatedImage {
    /** 画好译文的图片（原图大小）。[translations]：块下标 → 译文；[skip]：不盖的块 */
    fun render(src: Bitmap, blocks: List<OcrBlock>, lines: List<OcrLine>, translations: Map<Int, String>, skip: Set<Int>,
               measurer: TextMeasurer, dens: Density, style: Int, dropFrags: Boolean = true): Bitmap {
        val w = src.width
        val h = src.height
        val out = ImageBitmap(w, h, ImageBitmapConfig.Argb8888)
        val canvas = androidx.compose.ui.graphics.Canvas(out)
        val angle = OcrLayout.pageAngle(lines.map { it.quad })
        // 照片页不画碎片块；实时取景认字时已经去掉碎片，屏幕上剩下的都画，这里也一样
        val frags = if (dropFrags) OcrLayout.fragments(blocks) else emptySet()
        val boxes = OcrLayout.drawBoxes(OcrLayout.inkBlocks(blocks, lines.map { it.quad }, lines.map { it.ink }), frags + skip)
        val paints = blockPaints(blocks, lines, style)
        // 硬件位图不能画到软件画布上，先拷一份
        val img = (if (src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src).asImageBitmap()
        // 存下来的图常被放大看：最小字号按图宽的 1/70（2000 像素宽的图约 28 像素）
        val minPx = max(10f, w / 70f)
        CanvasDrawScope().draw(dens, LayoutDirection.Ltr, canvas, Size(w.toFloat(), h.toFloat())) {
            drawImage(img, dstOffset = IntOffset.Zero, dstSize = IntSize(w, h))
            rotate((angle * 180.0 / Math.PI).toFloat(), Offset.Zero) {
                val todo = blocks.indices.filter { i -> !blocks[i].price && i !in skip && boxes.getOrNull(i) != null && !translations[i].isNullOrBlank() }
                for (i in todo) {
                    // 描边：按图宽约 1/800（和屏幕上 1dp 看起来差不多）
                    drawBoxBg(boxes[i]!!, paints[i], max(1.5f, w / 800f))
                }
                for (i in todo) {
                    val r = boxes[i]!!
                    val bw = max(4f, r[2] - r[0])
                    val bh = max(4f, r[3] - r[1])
                    val layout = fitText(measurer, translations[i]!!, bw, bh, blocks[i].lines.size, dens.fontScale, dens.density, minPx, paints[i].bold)
                    clipRect(r[0], r[1], r[0] + bw, r[1] + bh) {
                        drawText(layout, color = paints[i].fg, topLeft = Offset(r[0] + textPadX(bh, blocks[i].lines.size, paints[i].bold), r[1] + max(0f, (bh - layout.size.height) / 2)))
                    }
                }
            }
        }
        return out.asAndroidBitmap()
    }

    /** 存进系统相册“图片/OfflineTranslator”（安卓 10 起不用存储权限）；成功返回 true */
    fun saveToGallery(ctx: Context, bmp: Bitmap): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val name = "translated-${System.currentTimeMillis()}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/OfflineTranslator")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val cr = ctx.contentResolver
        val uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        return runCatching {
            cr.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) } ?: error("no stream")
            cr.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            true
        }.getOrElse { runCatching { cr.delete(uri, null, null) }; false }
    }

    /** 分享图片（微信等）：先写到缓存目录 shared/（离开拍照页、下次启动时删，见 StorageJanitor），[text] 一起带上 */
    fun share(ctx: Context, bmp: Bitmap, text: String?) {
        val dir = File(ctx.cacheDir, StorageJanitor.SHARED_DIR).apply { mkdirs() }
        val f = File(dir, "translated-${System.currentTimeMillis()}.jpg")
        runCatching { f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) } }.onFailure { return }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".photos", f)
        val send = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (!text.isNullOrBlank()) send.putExtra(Intent.EXTRA_TEXT, text)
        runCatching { ctx.startActivity(Intent.createChooser(send, tr("分享译文")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
