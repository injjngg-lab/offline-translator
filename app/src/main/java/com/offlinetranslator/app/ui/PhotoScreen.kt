package com.offlinetranslator.app.ui

import com.offlinetranslator.app.i18n.tr
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.model.DownloadCenter
import com.offlinetranslator.app.model.ModelManager
import com.offlinetranslator.app.ocr.InkFit
import com.offlinetranslator.app.ocr.OcrLayout
import com.offlinetranslator.app.ocr.PhotoSession
import java.io.File
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/**
 * 拍照翻译页（D-001P）：拍照或从相册选（可连拍多页）→ 离线识别文字 → 按语言方向翻译 →
 * 原图上就地盖上译文（点“看原图”切回），或切到“对照列表”逐条看原文和译文。菜单的价格原样保留，挂在菜名后面。
 */
@Composable
fun PhotoScreen(controller: ConversationController, models: ModelManager, downloads: DownloadCenter, onBack: () -> Unit) {
    val context = LocalContext.current
    val session = remember { PhotoSession(context.applicationContext, controller, models) }
    // 实时取景（E10）：另加的入口，借用本页的识别引擎和翻译缓存；照片模式不变
    val live = remember { com.offlinetranslator.app.ocr.LiveSession(context.applicationContext, session,
        translateMany = { texts, menu, cb -> session.translateLiveBatch(texts, menu, cb) }) }
    var liveMode by remember { mutableStateOf(false) }
    // 译文样式（设置→显示→拍照译文样式；进页时读一次）
    val photoStyle = remember { controller.settings.photoStyle }
    // 保存/分享翻译后的图片（12-31）：在后台按原图大小画好译文
    val exportMeasurer = rememberTextMeasurer()
    val exportDensity = LocalDensity.current
    val uiScope = androidx.compose.runtime.rememberCoroutineScope()
    fun exportImage(src: android.graphics.Bitmap, blocks: List<com.offlinetranslator.app.ocr.OcrBlock>, lines: List<com.offlinetranslator.app.ocr.OcrLine>,
                    translations: Map<Int, String>, skip: Set<Int>, share: Boolean, text: String?, live: Boolean = false) {
        val ctx = context.applicationContext
        uiScope.launch {
            val bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                runCatching { TranslatedImage.render(src, blocks, lines, translations, skip, exportMeasurer, exportDensity, photoStyle, dropFrags = !live) }.getOrNull()
            }
            if (bmp == null) { session.lastNotice = tr("图片生成失败，请重试"); return@launch }
            if (share) TranslatedImage.share(context, bmp, text)
            else {
                val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { TranslatedImage.saveToGallery(ctx, bmp) }
                session.lastNotice = if (ok) tr("已保存到相册（图片/OfflineTranslator）") else tr("保存失败，可以点“分享”发给自己保存")
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            live.close()
            session.close()
            // 离开拍照翻译页：这一页用相机拍的照片（每张几 MB）都不再用了，删掉
            Thread({ com.offlinetranslator.app.diag.StorageJanitor.clearPhotos(context.applicationContext) }, "cleanup-photos").start()
        }
    }
    // 一进页面、换源语言、模型刚下载好时：后台先把识别模型加载好、翻译模型预热（第一张不用等加载）
    LaunchedEffect(session.from, session.to, downloads.finished.intValue) { session.prepare() }
    var current by remember { mutableIntStateOf(0) }
    var listMode by remember { mutableStateOf(false) }
    var showOriginal by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    // 拍照：系统相机拍好存到本 App 缓存目录。
    // 实时取景要相机权限；App 声明了相机权限以后，系统规定叫系统相机拍照也要先有这个权限，所以“拍照”没权限时也先请求（E10）
    // rememberSaveable：拍照时本 App 进程被系统回收，回来仍能接住这张照片（审查 B1）
    var pending by rememberSaveable { mutableStateOf<Uri?>(null) }
    var pendingFile by rememberSaveable { mutableStateOf<File?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = pending
        if (ok && u != null) {
            session.addImage(u)
            current = session.pages.size
        } else {
            // 没拍（点了返回）：相机可能已经建了空文件，删掉
            pendingFile?.delete()
        }
        pendingFile = null
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        if (uris.isNotEmpty()) current = session.pages.size
        uris.forEach { session.addImage(it) }
    }
    fun launchShoot() {
        val dir = File(context.cacheDir, "photos").apply { mkdirs() }
        val f = File(dir, "photo-${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, context.packageName + ".photos", f)
        pending = uri
        pendingFile = f
        runCatching { takePicture.launch(uri) }.onFailure { session.lastNotice = tr("打不开相机，请从相册选图") }
    }
    var afterGrant by remember { mutableStateOf("") }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        when {
            !ok -> session.lastNotice = if (afterGrant == "live") tr("没有相机权限，开不了实时取景") else tr("没有相机权限，请从相册选图")
            afterGrant == "live" -> liveMode = true
            else -> launchShoot()
        }
    }
    fun hasCamera() = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
    fun shoot() {
        if (hasCamera()) launchShoot() else { afterGrant = "shoot"; askCamera.launch(android.Manifest.permission.CAMERA) }
    }
    fun startLive() {
        if (hasCamera()) liveMode = true else { afterGrant = "live"; askCamera.launch(android.Manifest.permission.CAMERA) }
    }
    fun fromAlbum() = pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    BackHandler(onBack = onBack)
    BackHandler(enabled = liveMode) { liveMode = false }

    Column(Modifier.fillMaxSize().background(AppColors.Background)) {
        // 顶栏：返回、标题、语言方向
        Row(
            Modifier.fillMaxWidth().background(AppColors.Bar).padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("返回"), tint = AppColors.Text) }
            // 标题让位给语言选择：放不下先缩小字，和中文一样一行（12-31 外语界面排版检查：英文以前折成两行挤在一起）
            FitText(tr("拍照翻译"), Modifier.weight(1f).padding(end = 4.dp), fontSize = AppType.body, fontWeight = FontWeight.SemiBold,
                color = AppColors.Text, minScale = 0.7f, maxLines = 1)
            LangPicker(session.from, tr("原文")) { if (it != session.from) { session.from = it; if (it == session.to) session.to = if (it == Lang.ZH) Lang.EN else Lang.ZH; session.redoAll(); live.clearResults() } }
            IconButton(onClick = {
                val f = session.from
                session.from = session.to
                session.to = f
                session.redoAll()
                live.clearResults()
            }, Modifier.size(36.dp)) { Icon(Icons.Filled.SwapHoriz, tr("交换原文和译文语言"), tint = AppColors.TextDim) }
            LangPicker(session.to, tr("译成")) { if (it != session.to) { session.to = it; if (it == session.from) session.from = if (it == Lang.ZH) Lang.EN else Lang.ZH; session.redoAll(); live.clearResults() } }
            Spacer(Modifier.width(4.dp))
        }
        FirstUseTip("photo", tr("拍菜单、文件、路牌都行：对准文字拍一张，离线认字并翻译；上方箭头可以换翻译方向"))

        // 模型没下载：提示下载（找文字 + 认这种字两个包，合计几十 MB）
        val missing = session.missingPacks().filter { downloads.finished.intValue >= 0 }
        if (missing.isNotEmpty()) {
            val active = missing.any { downloads.isActive(it.id) }
            val prog = missing.mapNotNull { downloads.progress[it.id] }.average().takeIf { !it.isNaN() } ?: 0.0
            val err = missing.firstNotNullOfOrNull { downloads.errors[it.id] }
            AppCard(Modifier.padding(12.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text(tr("识别{0}文字需要先下载模型（约 {1} MB，下载一次以后离线可用）", session.from.label, missing.sumOf { it.approxMb }),
                        fontSize = AppType.body, color = AppColors.Text)
                    Spacer(Modifier.height(10.dp))
                    if (active) {
                        LinearProgressIndicator(progress = { prog.toFloat() }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        Text(tr("正在下载 {0}%", (prog * 100).toInt()), fontSize = AppType.caption, color = AppColors.TextDim)
                    } else {
                        Button(onClick = { missing.forEach { downloads.start(it) } }) {
                            Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (err != null) tr("重新下载") else tr("下载"))
                        }
                        err?.let { Text(it, fontSize = AppType.caption, color = AppColors.Danger, modifier = Modifier.padding(top = 6.dp)) }
                    }
                }
            }
        }
        // 下载完成后把之前因为没模型失败的页重新处理。要放在上面那张卡片外面：下完卡片就没了，放里面轮不到它跑
        var wasMissing by remember { mutableStateOf(false) }
        LaunchedEffect(missing.isNotEmpty()) {
            if (missing.isNotEmpty()) wasMissing = true
            else if (wasMissing) {
                wasMissing = false
                session.pages.filter { it.stage == PhotoSession.Stage.FAILED }.forEach { session.retranslate(it) }
            }
        }

        val pages = session.pages
        if (liveMode) {
            com.offlinetranslator.app.ui.LiveCameraView(live, style = photoStyle, onClose = { liveMode = false; live.unfreeze() }, onCapture = { bmp ->
                // 拍下来细看：最近认字那一帧交给照片模式（取景时翻过的直接出），回到照片模式
                session.addBitmap(bmp)
                current = session.pages.size - 1
                liveMode = false
                live.unfreeze()
            }, onSave = {
                // 实时取景存当前这一帧（盖好译文的样子）
                live.frame?.let { f -> exportImage(f, live.blocks, live.lines, live.translations.toMap(), emptySet(), share = false, text = null, live = true) }
            }, modifier = Modifier.weight(1f))
        } else if (pages.isEmpty()) {
            EmptyPhotoState(onShoot = ::shoot, onAlbum = ::fromAlbum, onLive = ::startLive, modifier = Modifier.weight(1f))
        } else {
            val idx = current.coerceIn(0, pages.size - 1)
            val page = pages[idx]
            // 状态行
            PageStatus(page, controller.settings.showTiming, onRetry = { session.retranslate(page) })
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (listMode) {
                    BlockList(page)
                } else {
                    OverlayView(page, showOriginal, photoStyle)
                }
            }
            // 多页缩略图
            if (pages.size > 1) {
                LazyRow(
                    Modifier.fillMaxWidth().background(AppColors.Bar).padding(vertical = 6.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(pages, key = { _, p -> p.id }) { i, p ->
                        val thumb = remember(p.id) { p.bitmap.asImageBitmap() }
                        Box {
                            Image(
                                thumb, tr("第 {0} 页", i + 1), contentScale = ContentScale.Crop,
                                modifier = Modifier.size(52.dp).clip(RoundedCornerShape(6.dp))
                                    .border(if (i == idx) 2.dp else 0.dp, if (i == idx) AppColors.Primary else Color.Transparent, RoundedCornerShape(6.dp))
                                    .clickable(onClickLabel = tr("看第 {0} 页", i + 1)) { current = i },
                            )
                            Icon(Icons.Filled.Close, tr("删掉这一页"), tint = Color.White,
                                modifier = Modifier.align(Alignment.TopEnd).size(18.dp).background(Color(0x99000000), RoundedCornerShape(9.dp))
                                    .clickable { session.remove(p); current = (current - 1).coerceAtLeast(0) })
                        }
                    }
                }
            }
            // 底部操作栏
            // 按钮多了（加了保存图片），窄屏放不下时可以左右滑
            Row(
                Modifier.fillMaxWidth().background(AppColors.Bar).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BarAction(Icons.Filled.PhotoCamera, tr("再拍一页")) { shoot() }
                BarAction(Icons.Filled.PhotoLibrary, tr("从相册加")) { fromAlbum() }
                BarAction(Icons.Filled.CenterFocusStrong, tr("实时取景")) { startLive() }
                BarAction(if (listMode) Icons.Filled.Image else Icons.Filled.ViewList, if (listMode) tr("原图上看") else tr("对照列表")) { listMode = !listMode }
                if (!listMode) BarAction(if (showOriginal) Icons.Filled.Translate else Icons.Filled.Image, if (showOriginal) tr("看译文") else tr("看原图")) { showOriginal = !showOriginal }
                BarAction(if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy, if (copied) tr("已复制") else tr("复制全部")) {
                    clipboard.setText(AnnotatedString(session.exportText()))
                    copied = true
                }
                BarAction(Icons.Filled.Download, tr("保存图片")) {
                    exportImage(page.bitmap, page.blocks, page.lines, page.translations.toMap(), page.skip, share = false, text = null)
                }
                BarAction(Icons.Filled.Share, tr("分享")) {
                    // 分享盖好译文的这一页图片，原文→译文的文字一起带上（只收文字的 App 照样能用）
                    if (page.blocks.isNotEmpty()) exportImage(page.bitmap, page.blocks, page.lines, page.translations.toMap(), page.skip, share = true, text = session.exportText())
                    else {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, session.exportText())
                        runCatching { context.startActivity(Intent.createChooser(send, tr("分享译文"))) }
                    }
                }
            }
            LaunchedEffect(copied) { if (copied) { kotlinx.coroutines.delay(1500); copied = false } }
        }
        session.lastNotice?.let { msg ->
            LaunchedEffect(msg) { kotlinx.coroutines.delay(2500); session.lastNotice = null }
            Text(msg, fontSize = AppType.body, color = AppColors.Text, modifier = Modifier.fillMaxWidth().background(AppColors.SurfaceHigh).padding(12.dp))
        }
    }
}

@Composable
private fun LangPicker(lang: Lang, label: String, onPick: (Lang) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(16.dp)).background(AppColors.Surface)
                .clickable(onClickLabel = tr("选择{0} 语言", label)) { open = true }.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(shortLangName(lang.label), fontSize = AppType.body, color = AppColors.Text, fontWeight = FontWeight.Medium)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Lang.entries.forEach { l ->
                DropdownMenuItem(
                    text = { FitText(l.label) },
                    onClick = { open = false; onPick(l) },
                    trailingIcon = { if (l == lang) Icon(Icons.Filled.Check, tr("已选"), tint = AppColors.Primary) },
                )
            }
        }
    }
}

@Composable
private fun EmptyPhotoState(onShoot: () -> Unit, onAlbum: () -> Unit, onLive: () -> Unit, modifier: Modifier) {
    // 分屏、大字体时放不下就能往下滑，不把“从相册选”压扁
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Filled.PhotoCamera, null, Modifier.size(56.dp), tint = AppColors.Primary)
        Spacer(Modifier.height(12.dp))
        Text(tr("拍菜单、文档、合同，离线翻译"), fontSize = AppType.source, color = AppColors.Text, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(tr("拍正、拍清楚、光线亮一些效果最好；多页文档可以连拍或一次选多张"), fontSize = AppType.body, color = AppColors.TextDim, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onShoot, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Icon(Icons.Filled.PhotoCamera, null)
            Spacer(Modifier.width(8.dp))
            Text(tr("拍照"))
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onAlbum, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Icon(Icons.Filled.PhotoLibrary, null)
            Spacer(Modifier.width(8.dp))
            Text(tr("从相册选"))
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onLive, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Icon(Icons.Filled.CenterFocusStrong, null)
            Spacer(Modifier.width(8.dp))
            Text(tr("实时取景（对着看，不用拍）"))
        }
    }
}

@Composable
internal fun BarAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = label, onClick = onClick).padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = AppColors.Text)
        Text(label, fontSize = AppType.caption, color = AppColors.TextDim)
    }
}

@Composable
private fun PageStatus(page: PhotoSession.Page, showTiming: Boolean, onRetry: () -> Unit) {
    val text = when (page.stage) {
        PhotoSession.Stage.LOADING -> tr("正在打开图片…")
        PhotoSession.Stage.RECOGNIZING -> tr("正在识别文字…")
        PhotoSession.Stage.TRANSLATING -> tr("正在翻译 {0}/{1}", page.translated, page.toTranslate)
        PhotoSession.Stage.REFINING -> tr("已可查看，正在用高质量模型润色 {0}/{1}", page.refined, page.refineTotal)
        PhotoSession.Stage.DONE -> tr("已翻译 {0} 处文字", page.toTranslate)
        PhotoSession.Stage.FAILED -> page.error ?: tr("出错了，点“重试”；还不行就重拍一张")
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        when (page.stage) {
            PhotoSession.Stage.FAILED -> Icon(Icons.Filled.ErrorOutline, null, Modifier.size(16.dp), tint = AppColors.Danger)
            PhotoSession.Stage.DONE -> Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = AppColors.Success)
            else -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
        }
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = AppType.caption, color = AppColors.TextDim, modifier = Modifier.weight(1f))
        if (page.stage == PhotoSession.Stage.FAILED) TextButton(onClick = onRetry) { FitText(tr("重试"), fontSize = AppType.caption) }
        if (page.online) {
            Icon(Icons.Filled.Cloud, null, Modifier.size(12.dp), tint = AppColors.TextDim)
            Text(tr(" 联网翻译"), fontSize = AppType.caption, color = AppColors.TextDim)
        }
        if (showTiming && page.stage == PhotoSession.Stage.DONE) {
            Text(tr("  找字 {0} ms · 认字 {1} ms · 首条译文 {2} ms · 翻译 {3} 秒", page.detMs, page.recMs, page.firstMs, page.mtMs / 1000.0) +
                (if (page.refineTotal > 0) tr(" · 润色 {0} 段 {1} 秒", page.refineTotal, page.refineMs / 1000.0) else ""),
                fontSize = AppType.caption, color = AppColors.TextDim)
        }
    }
}

/** 对照列表：原文小字、译文大字；价格挂在菜名后面 */
@Composable
private fun BlockList(page: PhotoSession.Page) {
    val blocks = page.blocks
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(blocks) { i, b ->
            if (b.price && b.labelOf != null) return@itemsIndexed
            // 认得没把握的乱码不列（原文本来就是中文的那种照原文列出，见 PhotoSession.Page.skip）
            if (i in page.skip && page.translations[i] == null) return@itemsIndexed
            val price = blocks.withIndex().filter { it.value.price && it.value.labelOf == i }.joinToString("  ") { page.translations[it.index] ?: it.value.text }
            AppCard {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(b.text, fontSize = AppType.body, color = AppColors.TextDim, modifier = Modifier.weight(1f))
                        if (price.isNotEmpty()) Text(price, fontSize = AppType.body, color = AppColors.Text, fontWeight = FontWeight.SemiBold)
                    }
                    if (!b.price) {
                        Spacer(Modifier.height(4.dp))
                        Text(page.translations[i] ?: "…", fontSize = AppType.source, color = AppColors.Text, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/**
 * 原图上盖译文：每块在原位置画白底，把译文缩到放得下；双指缩放、拖动。
 * 白框画在“转正”的坐标里（跟着照片倾斜一起转），相邻框重叠的部分从中间切开，碎片小块不画（12-21 真机“段落重叠”）。
 * 放不下时缩到最小字号再截断加省略号；点任何一块弹出原文和完整译文（合同不丢内容），也可切“对照列表”。
 */
@Composable
private fun OverlayView(page: PhotoSession.Page, showOriginal: Boolean, style: Int) {
    val img = remember(page.id) { page.bitmap.asImageBitmap() }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    var scale by remember(page.id) { mutableFloatStateOf(1f) }
    var offset by remember(page.id) { mutableStateOf(Offset.Zero) }
    var tapped by remember(page.id) { mutableStateOf<Int?>(null) }
    // 页面倾斜角（弧度）和每块要画的框（转正坐标，原图像素）
    val angle = remember(page.blocks, page.lines) { OcrLayout.pageAngle(page.lines.map { it.quad }) }
    val frags = remember(page.blocks) { OcrLayout.fragments(page.blocks) }
    // 底框贴着笔画画（不是检测外扩的大框），颜色取原图背景色（12-31 用户“白色底不合适，有点偏大会覆盖”）
    val boxes = remember(page.blocks) { OcrLayout.drawBoxes(OcrLayout.inkBlocks(page.blocks, page.lines.map { it.quad }, page.lines.map { it.ink }), frags + page.skip) }
    val paints = remember(page.blocks, style) { blockPaints(page.blocks, page.lines, style) }
    val layoutCache = remember(page.id) { HashMap<String, TextLayoutResult>() }
    Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.Canvas(
            Modifier.fillMaxSize().background(Color(0xFF202020))
                .pointerInput(page.id) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        // 屏幕坐标 = offset + scale × 内容坐标：以两指中点为中心缩放，再加上拖动
                        val ns = (scale * zoom).coerceIn(1f, 6f)
                        offset = centroid - (centroid - offset) * (ns / scale) + pan
                        scale = ns
                        if (scale <= 1f) offset = Offset.Zero
                    }
                }
                .pointerInput(page.id, boxes, showOriginal) {
                    detectTapGestures { p ->
                        if (showOriginal) return@detectTapGestures
                        // 屏幕 → 内容 → 原图像素 → 转正坐标，再看落在哪块里
                        val fit = min(size.width.toFloat() / img.width, size.height.toFloat() / img.height)
                        val dx = (size.width - img.width * fit) / 2
                        val dy = (size.height - img.height * fit) / 2
                        val cx = ((p.x - offset.x) / scale - dx) / fit
                        val cy = ((p.y - offset.y) / scale - dy) / fit
                        val c = kotlin.math.cos(-angle)
                        val s = kotlin.math.sin(-angle)
                        val x = (cx * c - cy * s).toFloat()
                        val y = (cx * s + cy * c).toFloat()
                        tapped = page.blocks.indices.firstOrNull { i ->
                            val r = boxes.getOrNull(i) ?: return@firstOrNull false
                            !page.blocks[i].price && x >= r[0] - 4 && x <= r[2] + 4 && y >= r[1] - 4 && y <= r[3] + 4
                        }
                    }
                }
        ) {
            val fit = min(size.width / img.width, size.height / img.height)
            val dx = (size.width - img.width * fit) / 2
            val dy = (size.height - img.height * fit) / 2
            withTransform({
                translate(offset.x, offset.y)
                scale(scale, scale, Offset.Zero)
                translate(dx, dy)
                scale(fit, fit, Offset.Zero)
            }) {
                drawImage(img, dstOffset = IntOffset.Zero, dstSize = IntSize(img.width, img.height))
                if (!showOriginal) withTransform({ rotate((angle * 180.0 / Math.PI).toFloat(), Offset.Zero) }) {
                    val todo = page.blocks.indices.filter { i ->
                        // 价格块原样时不盖（原图上就是），带上货币名/约合人民币后才盖（12-31）
                        (!page.blocks[i].price || page.translations[i] != page.blocks[i].text) && i !in page.skip && boxes.getOrNull(i) != null && !page.translations[i].isNullOrBlank()
                    }
                    // 先画全部白底，再画字：字永远不会被别的白底盖住
                    for (i in todo) {
                        val r = boxes[i]!!
                        // 描边屏幕上约 1dp
                        drawBoxBg(r, paints[i], density.density / (fit * scale))
                    }
                    for (i in todo) {
                        val r = boxes[i]!!
                        val tr = page.translations[i]!!
                        val w = max(4f, r[2] - r[0])
                        val h = max(4f, r[3] - r[1])
                        // 最小字号：屏幕上约 7sp（按当前缩放换算回原图像素），再小就看不清了
                        val minPx = 7f * density.density * density.fontScale / (fit * scale)
                        val key = "$i\u0000$tr\u0000${w.toInt()}x${h.toInt()}\u0000${minPx.toInt()}\u0000${paints[i].bold}"
                        val layout = layoutCache.getOrPut(key) { fitText(measurer, tr, w, h, page.blocks[i].lines.size, density.fontScale, density.density, minPx, paints[i].bold) }
                        clipRect(r[0], r[1], r[0] + w, r[1] + h) {
                            drawText(layout, color = paints[i].fg, topLeft = Offset(r[0] + textPadX(h, page.blocks[i].lines.size, paints[i].bold), r[1] + max(0f, (h - layout.size.height) / 2)))
                        }
                    }
                }
            }
        }
        // 点开的块：原文 + 完整译文，可复制
        val t = tapped
        if (t != null && t < page.blocks.size) {
            val b = page.blocks[t]
            val clipboard = LocalClipboardManager.current
            Box(Modifier.fillMaxSize().clickable { tapped = null }, contentAlignment = Alignment.BottomCenter) {
                AppCard(Modifier.fillMaxWidth().padding(12.dp).pointerInput(t) { detectTapGestures { } }) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(b.text, fontSize = AppType.body, color = AppColors.TextDim)
                        Spacer(Modifier.height(6.dp))
                        Text(page.translations[t] ?: tr("翻译中…"), fontSize = AppType.source, color = AppColors.Text, fontWeight = FontWeight.Medium)
                        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                            IconButton(onClick = { page.translations[t]?.let { clipboard.setText(AnnotatedString(it)) } }) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = tr("复制译文"), tint = AppColors.TextDim)
                            }
                            IconButton(onClick = { tapped = null }) {
                                Icon(Icons.Filled.Close, contentDescription = tr("关闭"), tint = AppColors.TextDim)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 找一个字号让译文在 w×h 的框里放得下（像素单位；从“每行一样高”开始往小缩，最小到 minPx）。
 * 到最小还放不下就按框高截断、末尾加省略号（完整译文点框看，或切“对照列表”）。
 */
internal fun fitText(measurer: androidx.compose.ui.text.TextMeasurer, text: String, w: Float, h: Float, lines: Int, fontScale: Float, density: Float, minPx: Float, bold: Boolean = false): TextLayoutResult {
    // 醒目样式字稍大（0.78），左右也留边，不贴框（12-31 用户“字体可以稍稍小一点点，别太贴着边框”，原来 0.86）
    var px = (h / max(1, lines)) * (if (bold) 0.78f else 0.72f)
    val pad = textPadX(h, lines, bold)
    val floor = min(minPx, px)
    while (true) {
        val sp = px / density / fontScale
        val maxLines = max(1, (h / (px * 1.15f)).toInt())
        val layout = measurer.measure(
            AnnotatedString(text),
            style = TextStyle(fontWeight = if (bold) androidx.compose.ui.text.font.FontWeight.Bold else null, fontSize = androidx.compose.ui.unit.TextUnit(sp, androidx.compose.ui.unit.TextUnitType.Sp), lineHeight = androidx.compose.ui.unit.TextUnit(sp * 1.15f, androidx.compose.ui.unit.TextUnitType.Sp)),
            constraints = Constraints(maxWidth = max(1, (w - 2 * pad).toInt())),
            overflow = TextOverflow.Ellipsis,
            maxLines = maxLines,
        )
        if (!layout.hasVisualOverflow || px <= floor) return layout
        px = max(floor, px * 0.9f)
    }
}

/** 译文离框左右两边的距离（像素）：醒目样式留约 0.15 行高，其他 1 像素 */
internal fun textPadX(h: Float, lines: Int, bold: Boolean): Float = if (bold) max(1f, h / max(1, lines) * 0.15f) else 1f

/** 盖在原图上的译文样式（[com.offlinetranslator.app.core.Settings.photoStyle]） */
internal object PhotoStyle {
    const val BOLD = 0
    const val WHITE = 1
    const val NATIVE = 2
}

/** 一块译文怎么画：底色、字色、描边（null 不描）、是否粗体 */
internal class BoxPaint(val bg: Color, val fg: Color, val edge: Color?, val bold: Boolean)

/**
 * 每块译文的底框、字色、描边：先取各行原图背景色、字色（[com.offlinetranslator.app.ocr.OcrLine.bg]/fg，各通道中位）。
 * - 醒目（默认）：[InkFit.boldColors]——底色往和字相反的方向推开、纯白/纯黑粗体字、半透明细边（12-31 用户“感觉译文不够明显”）；
 * - 白底黑字：原来的样子，但框贴着字；
 * - 贴近原图：原图底色、字色按 [InkFit.textColor]（对比 ≥4.5:1）。
 * 底框都不透明：95% 时深底上的白字原文会透出来。
 */
internal fun blockPaints(blocks: List<com.offlinetranslator.app.ocr.OcrBlock>, lines: List<com.offlinetranslator.app.ocr.OcrLine>, style: Int): List<BoxPaint> =
    blocks.map { b ->
        val ls = b.lines.mapNotNull { lines.getOrNull(it) }
        fun med(sel: (com.offlinetranslator.app.ocr.OcrLine) -> Int, sh: Int) = ls.map { (sel(it) shr sh) and 0xFF }.sorted().let { if (it.isEmpty()) 0xFF else it[it.size / 2] }
        val bg = if (ls.isEmpty()) InkFit.WHITE else (0xFF shl 24) or (med({ it.bg }, 16) shl 16) or (med({ it.bg }, 8) shl 8) or med({ it.bg }, 0)
        val fg = if (ls.isEmpty()) InkFit.BLACK else (0xFF shl 24) or (med({ it.fg }, 16) shl 16) or (med({ it.fg }, 8) shl 8) or med({ it.fg }, 0)
        when (style) {
            PhotoStyle.WHITE -> BoxPaint(Color.White, Color(InkFit.BLACK), Color(0x553366CC), false)
            PhotoStyle.NATIVE -> BoxPaint(Color(bg), Color(InkFit.textColor(bg, fg)), null, false)
            else -> InkFit.boldColors(bg, fg).let { BoxPaint(Color(it[0]), Color(it[1]), Color(it[2]), true) }
        }
    }

/** 画一块译文的底框（和描边）；[edgePx] 是描边粗细（画布坐标） */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawBoxBg(r: FloatArray, p: BoxPaint, edgePx: Float) {
    val tl = Offset(r[0], r[1])
    val sz = Size(max(4f, r[2] - r[0]), max(4f, r[3] - r[1]))
    drawRoundRect(p.bg, tl, sz, CornerRadius(3f, 3f))
    // 描边往里收半个线宽，整条边都画在自己框里：相邻框切开后正好挨着，描边也不会压到隔壁（12-31 用户“注意译文相互别覆盖”）
    if (p.edge != null && sz.width > 2 * edgePx && sz.height > 2 * edgePx) {
        val h = edgePx / 2
        drawRoundRect(p.edge, Offset(tl.x + h, tl.y + h), Size(sz.width - edgePx, sz.height - edgePx), CornerRadius(3f, 3f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(edgePx))
    }
}
