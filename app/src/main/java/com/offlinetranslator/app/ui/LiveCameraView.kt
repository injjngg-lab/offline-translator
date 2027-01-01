package com.offlinetranslator.app.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Size as ASize
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.offlinetranslator.app.i18n.tr
import com.offlinetranslator.app.ocr.LiveGate
import com.offlinetranslator.app.ocr.LiveSession
import com.offlinetranslator.app.ocr.OcrLayout
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * 实时取景翻译画面（E10）：相机取景 + 译文叠在字的位置上。
 * 取景和分析都用 4:3（分析帧约 1280×960），预览按“铺满居中”显示，叠字按同样的缩放和裁切换算，所以框和字对得上。
 * [onCapture]：“拍下来细看”——把最近认字那一帧交给照片模式（已翻过的直接出）。
 */
@Composable
fun LiveCameraView(live: LiveSession, style: Int = PhotoStyle.BOLD, onClose: () -> Unit, onCapture: (Bitmap) -> Unit, onSave: () -> Unit = {}, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(context)
        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "live-ocr-frames") }
        var disposed = false
        future.addListener({
            val provider = runCatching { future.get() }.getOrNull() ?: return@addListener
            val ratio = AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
            val preview = Preview.Builder()
                .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(ratio).build())
                .build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            // 分析帧约 1280×960 就够（认字检测本来就缩到 1280 边长），只留最新一帧，认字慢时自动丢帧
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(ratio)
                    .setResolutionStrategy(ResolutionStrategy(ASize(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(executor) { img ->
                try {
                    val rot = img.imageInfo.rotationDegrees
                    val plane = img.planes[0]
                    val buf = plane.buffer
                    // 只看取景框里显示的那部分（cropRect，绑定时设了和预览同一个 ViewPort）：画面外的字不认，叠字和预览一一对应（12-31“对不齐”）
                    val crop = img.cropRect.takeIf { it.width() > 0 && it.height() > 0 } ?: android.graphics.Rect(0, 0, img.width, img.height)
                    live.onThumb(
                        { LiveGate.thumbFromY({ buf.get(it).toInt() }, crop.width(), crop.height(), plane.rowStride, plane.pixelStride, rot, crop.left, crop.top) },
                        SystemClock.uptimeMillis(),
                    ) { runCatching { upright(cropTo(img.toBitmap(), crop, img.width, img.height), rot) }.getOrNull() }
                } finally {
                    img.close()
                }
            }
            fun bind() = runCatching {
                if (disposed) return@runCatching
                provider.unbindAll()
                // 预览和分析用同一个 ViewPort：分析帧的 cropRect 正好是屏幕上看到的那块（CameraX 官方对齐做法）
                val vp = previewView.viewPort
                if (vp != null) {
                    val group = androidx.camera.core.UseCaseGroup.Builder().addUseCase(preview).addUseCase(analysis).setViewPort(vp).build()
                    provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, group)
                } else provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }.onFailure { live.photo.lastNotice = tr("打不开相机，请从相册选图") ; onClose() }
            // 预览控件量好尺寸以后才有 ViewPort
            if (previewView.width > 0) bind() else previewView.post { bind() }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            disposed = true
            runCatching { future.get().unbindAll() }
            executor.shutdown()
        }
    }

    Column(modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView({ previewView }, Modifier.fillMaxSize())
            LiveOverlay(live, style)
            // 状态提示：在晃 / 正在找字 / 没模型 / 发热放慢
            val hint = when {
                live.noModel -> tr("识别{0}文字需要先下载模型", live.photo.from.label)
                live.frozen -> tr("已定住，可以慢慢看；点“继续”接着取景")
                live.moving -> tr("拿稳一点…")
                live.blocks.isEmpty() -> tr("对准菜单、路牌上的文字，停稳就会翻译")
                live.hot > 1 -> tr("手机有点热，翻译放慢了")
                else -> null
            }
            hint?.let {
                Text(it, fontSize = AppType.body, color = Color.White,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
                        .background(Color(0x99000000), RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 6.dp))
            }
        }
        Row(
            Modifier.fillMaxWidth().background(AppColors.Bar).padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            BarAction(Icons.Filled.Close, tr("关闭取景")) { onClose() }
            if (live.frozen) BarAction(Icons.Filled.PlayArrow, tr("继续")) { live.unfreeze() }
            else BarAction(Icons.Filled.Pause, tr("定住")) { if (live.frame != null) live.frozen = true }
            BarAction(Icons.Filled.PhotoCamera, tr("拍下来细看")) { live.frame?.let(onCapture) }
            BarAction(Icons.Filled.Download, tr("保存图片")) { if (live.frame != null) onSave() }
        }
    }
}

/** 相机帧裁到取景框显示的那块（toBitmap 给的是整帧时才裁） */
private fun cropTo(b: Bitmap, crop: android.graphics.Rect, fullW: Int, fullH: Int): Bitmap {
    if (b.width != fullW || b.height != fullH) return b
    if (crop.left == 0 && crop.top == 0 && crop.width() == fullW && crop.height() == fullH) return b
    val l = crop.left.coerceIn(0, fullW - 1)
    val t = crop.top.coerceIn(0, fullH - 1)
    return Bitmap.createBitmap(b, l, t, crop.width().coerceAtMost(fullW - l), crop.height().coerceAtMost(fullH - t)).also { if (it !== b) b.recycle() }
}

/** 相机帧顺时针转 [rot] 度成正的方向 */
private fun upright(b: Bitmap, rot: Int): Bitmap {
    if (rot % 360 == 0) return b
    val m = Matrix().apply { postRotate(rot.toFloat()) }
    return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true).also { if (it !== b) b.recycle() }
}

/**
 * 叠字：框和字画在认字那一帧的坐标里，按预览“铺满居中”换算到屏幕；画面平移时整体跟着挪（[LiveSession.shiftX]）。
 * 定住时直接画那一帧（字和框完全对齐）。和照片模式一样：转正坐标里画白底、相邻框从中间切开、缩字放不下截断。
 */
@Composable
private fun LiveOverlay(live: LiveSession, style: Int) {
    val f = live.frame ?: return
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val blocks = live.blocks
    val angle = remember(blocks) { OcrLayout.pageAngle(live.lines.map { it.quad }) }
    val boxes = remember(blocks) { OcrLayout.drawBoxes(OcrLayout.inkBlocks(blocks, live.lines.map { it.quad }, live.lines.map { it.ink })) }
    val paints = remember(blocks, style) { blockPaints(blocks, live.lines, style) }
    val img = remember(f, live.frozen) { if (live.frozen) f.asImageBitmap() else null }
    val cache = remember(blocks) { HashMap<String, TextLayoutResult>() }
    // 译文跟着画面挪：平移每秒算 10 次，中间用 90 毫秒补齐，不一格一格跳；换了新的一帧直接到位（12-31“晃动乱跳”）
    val ax = remember { Animatable(0f) }
    val ay = remember { Animatable(0f) }
    val shown = remember { arrayOfNulls<Bitmap>(1) }
    LaunchedEffect(f, live.shiftX, live.shiftY) {
        if (shown[0] !== f) {
            shown[0] = f
            ax.snapTo(live.shiftX); ay.snapTo(live.shiftY)
        } else {
            launch { ax.animateTo(live.shiftX, tween(90, easing = LinearEasing)) }
            ay.animateTo(live.shiftY, tween(90, easing = LinearEasing))
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val s = max(size.width / f.width, size.height / f.height)
        val ox = (size.width - f.width * s) / 2
        val oy = (size.height - f.height * s) / 2
        withTransform({
            translate(ox, oy)
            scale(s, s, Offset.Zero)
        }) {
            if (img != null) drawImage(img, dstOffset = IntOffset.Zero, dstSize = IntSize(f.width, f.height))
            if (!live.overlayVisible && !live.frozen) return@withTransform
            withTransform({
                if (!live.frozen) translate(ax.value, ay.value)
                rotate((angle * 180.0 / Math.PI).toFloat(), Offset.Zero)
            }) {
                val todo = blocks.indices.filter { i ->
                    (!blocks[i].price || live.translations[i] != blocks[i].text) && boxes.getOrNull(i) != null && !live.translations[i].isNullOrBlank()
                }
                for (i in todo) {
                    drawBoxBg(boxes[i]!!, paints[i], density.density / s)
                }
                for (i in todo) {
                    val r = boxes[i]!!
                    val t = live.translations[i]!!
                    val w = max(4f, r[2] - r[0])
                    val h = max(4f, r[3] - r[1])
                    val minPx = 9f * density.density * density.fontScale / s
                    val key = "$i\u0000$t\u0000${w.toInt()}x${h.toInt()}\u0000${paints[i].bold}"
                    val layout = cache.getOrPut(key) { fitText(measurer, t, w, h, blocks[i].lines.size, density.fontScale, density.density, minPx, paints[i].bold) }
                    clipRect(r[0], r[1], r[0] + w, r[1] + h) {
                        drawText(layout, color = paints[i].fg, topLeft = Offset(r[0] + textPadX(h, blocks[i].lines.size, paints[i].bold), r[1] + max(0f, (h - layout.size.height) / 2)))
                    }
                }
            }
        }
    }
}
