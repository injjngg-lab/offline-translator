package com.offlinetranslator.app.ui

import com.offlinetranslator.app.i18n.tr
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelPack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun ModelsScreen(controller: ConversationController, onBack: () -> Unit) {
    val settings = controller.settings
    val context = androidx.compose.ui.platform.LocalContext.current
    val models = controller.models
    val scope = rememberCoroutineScope()
    // 下载由全 App 共用的 DownloadCenter 管理：离开本页、切后台、锁屏都继续下载（通知栏显示进度）
    val center = (context.applicationContext as com.offlinetranslator.app.TranslatorApp).downloads
    val progress = center.progress
    val errors = center.errors
    /** 用户点了“暂停”的模型，记住暂停时的进度；再点下载会断点续传 */
    val paused = center.paused
    val statusText = center.status
    /** 导入翻译模型仍在本页进行 */
    val importJobs = remember { HashMap<String, Job>() }
    var localRefresh by remember { mutableIntStateOf(0) }
    val refresh = localRefresh + center.finished.intValue
    // Android 13+ 需要通知权限才能在通知栏显示下载进度（拒绝也不影响下载）
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun askNotificationOnce() {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            val prefs = context.getSharedPreferences("ui_hints", android.content.Context.MODE_PRIVATE)
            if (!prefs.getBoolean("asked_notif", false)) {
                prefs.edit().putBoolean("asked_notif", true).apply()
                notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    var tier by remember { mutableStateOf(settings.qualityTier) }
    val mtStatus by com.offlinetranslator.app.mt.MtStatus.state.collectAsState()
    val recommended = remember { com.offlinetranslator.app.core.recommendedTier(context) }
    var importing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<ModelPack?>(null) }
    var confirmCleanup by remember { mutableStateOf(false) }

    val needed = remember(refresh) {
        val pair = listOf(settings.myLang, settings.partnerLang)
        ModelCatalog.packsFor(pair, settings.mtModelUrl, settings.qualityTier).map { it.id }.toSet() -
            ModelCatalog.upgradesFor(pair, settings.qualityTier, models::isInstalled).map { it.id }.toSet()
    }
    /** 默认一起下的（旁听/耳机同传用）：算进“全部下载”，但没有它也能对话；用户自己删过就不再算 */
    val photoPacks = remember(refresh) { ModelCatalog.photoPacksFor(listOf(settings.myLang, settings.partnerLang)) }
    val extras = remember(refresh) {
        // 拍照认字的包也是自动下的（MainActivity onPairReady），以前模型页没列出来，看不到也删不了（审查遗留）
        (controller.defaultExtras() + photoPacks).map { it.id }.toSet() - center.removed
    }
    // 当前档位的全部模型，加上另一档位已下载、或下了一半的模型（方便删除腾空间）
    val all = remember(refresh) {
        val tier = settings.qualityTier
        val current = ModelCatalog.allPacks(settings.mtModelUrl, tier) + photoPacks
        val others = QualityTier.entries.filter { it != tier }
            .flatMap { ModelCatalog.allAsrPacks(it) + ModelCatalog.asrExtrasFor(com.offlinetranslator.app.core.Lang.entries, it) + ModelCatalog.mtPackFor(it, settings.mtModelUrlFor(it)) }
            .plus(ModelCatalog.REPLACED_PACKS)
            .plus(ModelCatalog.OCR_REC_PACKS)   // 换过语言后，别的语言的认字包下过的也列出来，方便删
            .filter { p -> current.none { it.id == p.id } && (models.isInstalled(p) || models.unfinishedMb(p) > 0) }
        (current + others).distinctBy { it.id }
    }
    val mtPack = all.first { ModelCatalog.isMtPack(it) }
    val installedIds = remember(refresh) { all.filter { models.isInstalled(it) }.map { it.id }.toSet() }
    val neededPacks = all.filter { it.id in needed || it.id in extras }
    val optionalPacks = all.filter { it.id !in needed && it.id !in extras }

    fun start(pack: ModelPack) {
        askNotificationOnce()
        center.start(pack)
    }
    // 用移动数据手动下大文件前先问一句（审查遗留；自动补下本来就不走移动数据）
    var askMetered by remember { mutableStateOf<List<ModelPack>?>(null) }
    fun startChecked(packs: List<ModelPack>) {
        val mb = packs.sumOf { (it.approxMb - models.unfinishedMb(it)).coerceAtLeast(0L) }
        if (mb >= METERED_ASK_MB && com.offlinetranslator.app.model.DownloadErrors.isMetered(context)) askMetered = packs
        else packs.forEach { start(it) }
    }
    fun pause(id: String) {
        importJobs[id]?.takeIf { it.isActive }?.cancel() ?: center.pause(id)
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            errors.remove(mtPack.id)
            paused.remove(mtPack.id)
            progress[mtPack.id] = 0f
            importing = true
            importJobs[mtPack.id] = scope.launch {
                try {
                    models.importMtModel(uri, mtPack) { p -> progress[mtPack.id] = p }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors[mtPack.id] = e.message ?: tr("导入失败")
                } finally {
                    importing = false
                    progress.remove(mtPack.id); localRefresh++
                }
            }
        }
    }

    val missingNeeded = neededPacks.filter { it.id !in installedIds }
    // M9：换语言后用不到的模型，一键清理（不在下载中的才算）
    val unused = remember(refresh) {
        ModelCatalog.unusedInstalled(optionalPacks, listOf(settings.myLang, settings.partnerLang), settings::mtModelUrlFor, models::isInstalled)
    }.filter { !progress.containsKey(it.id) }
    val unusedMb = remember(unused.map { it.id }, refresh) { unused.sumOf { models.installedSizeMb(it) } }
    // E9：先下能开始对话的最小一套，抗噪识别、成人微调翻译、朗读这些大件等它们下完再下（一起下会互相抢网速，能用的时间被拖后）
    val laterIds = remember(refresh) { ModelCatalog.laterPacksFor(listOf(settings.myLang, settings.partnerLang), settings.qualityTier).map { it.id }.toSet() }
    val firstBatch = missingNeeded.filter { it.id !in laterIds }
    val downloadingNeeded = missingNeeded.filter { progress.containsKey(it.id) }

    Column(Modifier.fillMaxSize().background(AppColors.Background)) {
        ScreenHeader(tr("模型管理"), onBack = onBack)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "overview") {
                OverviewCard(
                    pair = "${settings.myLang.label} ⇄ ${settings.partnerLang.label}",
                    total = neededPacks.size,
                    ready = neededPacks.size - missingNeeded.size,
                    totalMb = neededPacks.sumOf { it.approxMb.toLong() },
                    remainingMb = missingNeeded.sumOf { it.approxMb.toLong() },
                    inFlight = downloadingNeeded.sumOf { (progress[it.id] ?: 0f).toDouble() }.toFloat(),
                    downloading = downloadingNeeded.isNotEmpty(),
                    onDownloadAll = { startChecked(firstBatch.ifEmpty { missingNeeded }) },
                    onPauseAll = { downloadingNeeded.forEach { pause(it.id) } },
                    onDone = onBack,
                )
            }

            if (unused.isNotEmpty()) {
                item(key = "cleanup") {
                    CleanupCard(count = unused.size, mb = unusedMb, onClean = { confirmCleanup = true })
                }
            }

            item(key = "tier") {
                TierPicker(
                    current = tier,
                    recommended = recommended,
                    status = mtStatus,
                    onRetry = { controller.retryHighTier() },
                    onPick = { t ->
                        if (t != tier) {
                            settings.qualityTier = t
                            tier = t
                            controller.onQualityTierChanged()
                            localRefresh++
                        }
                    },
                )
            }

            item(key = "h-needed") { ListHeader(tr("当前语言需要")) }
            items(neededPacks, key = { it.id }) { pack ->
                ModelCard(
                    pack = pack,
                    needed = pack.id in needed,
                    installed = pack.id in installedIds,
                    installedMb = if (pack.id in installedIds) remember(refresh) { models.installedSizeMb(pack) } else 0L,
                    progress = progress[pack.id],
                    pausedAt = paused[pack.id],
                    error = errors[pack.id],
                    statusText = statusText[pack.id],
                    importing = importing && pack.id == mtPack.id,
                    unfinishedMb = remember(refresh) { models.unfinishedMb(pack) },
                    onDownload = { startChecked(listOf(pack)) },
                    onPause = { pause(pack.id) },
                    onDelete = { confirmDelete = pack },
                    onImport = { importer.launch(arrayOf("*/*")) },
                )
            }

            if (optionalPacks.isNotEmpty()) {
                item(key = "h-optional") { ListHeader(tr("其他语言（可选）")) }
                items(optionalPacks, key = { it.id }) { pack ->
                    ModelCard(
                        pack = pack,
                        needed = false,
                        installed = pack.id in installedIds,
                        installedMb = if (pack.id in installedIds) remember(refresh) { models.installedSizeMb(pack) } else 0L,
                        progress = progress[pack.id],
                        pausedAt = paused[pack.id],
                        error = errors[pack.id],
                    statusText = statusText[pack.id],
                        importing = importing && pack.id == mtPack.id,
                    unfinishedMb = remember(refresh) { models.unfinishedMb(pack) },
                        onDownload = { startChecked(listOf(pack)) },
                        onPause = { pause(pack.id) },
                        onDelete = { confirmDelete = pack },
                        onImport = { importer.launch(arrayOf("*/*")) },
                    )
                }
            }

            item(key = "thai-tip") {
                InfoNote(
                    tr("泰语朗读使用手机系统自带的朗读引擎。如果泰语念不出来，请在手机设置里搜索“文字转语音”，下载泰语语音包。"),
                )
            }
        }
    }

    askMetered?.let { packs ->
        val mb = packs.sumOf { (it.approxMb - models.unfinishedMb(it)).coerceAtLeast(0L) }
        AlertDialog(
            onDismissRequest = { askMetered = null },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.TextDim,
            icon = { Icon(Icons.Outlined.CloudDownload, null, tint = AppColors.Primary) },
            title = { Text(tr("正在用移动数据")) },
            text = { Text(tr("这次要下载约 {0}，会用掉手机流量。连上 Wi‑Fi 再下更省钱。", formatMb(mb)), fontSize = AppType.body) },
            confirmButton = {
                TextButton(onClick = { askMetered = null; packs.forEach { start(it) } }) { Text(tr("用流量下载"), fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { askMetered = null }) { Text(tr("等连上 Wi‑Fi")) } },
        )
    }

    if (confirmCleanup) {
        AlertDialog(
            onDismissRequest = { confirmCleanup = false },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.TextDim,
            icon = { Icon(Icons.Outlined.DeleteOutline, null, tint = AppColors.Danger) },
            title = { Text(tr("清理用不到的模型？")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("当前语言对用不到下面这些，删掉可腾出约 {0}。以后换回那些语言要重新下载。", formatMb(unusedMb)), fontSize = AppType.body)
                    unused.forEach { Text("· " + it.title, fontSize = AppType.body, color = AppColors.Text) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    // 不记成“用户删掉的”：换回那些语言时照常提示下载、默认一起下的照常后台补下
                    unused.forEach { models.delete(it) }
                    confirmCleanup = false
                    localRefresh++
                }) { Text(tr("全部清理"), color = AppColors.Danger, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { confirmCleanup = false }) { Text(tr("取消")) } },
        )
    }

    confirmDelete?.let { pack ->
        val sizeMb = remember(pack.id, refresh) { models.installedSizeMb(pack) }
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.TextDim,
            icon = { Icon(Icons.Outlined.DeleteOutline, null, tint = AppColors.Danger) },
            title = { Text(if (pack.id in installedIds) tr("删除这个模型？") else tr("清除没下完的文件？")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(pack.title, fontWeight = FontWeight.SemiBold, color = AppColors.Text, fontSize = AppType.body)
                    Text(
                        if (pack.id in installedIds) tr("将释放约 {0} 空间，之后需要重新下载才能使用。", formatMb(sizeMb))
                        else tr("将释放约 {0} 空间，下次要从头开始下载。", formatMb(sizeMb)),
                        fontSize = AppType.body,
                    )
                    if (pack.id in needed && pack.id in installedIds) {
                        Text(
                            tr("当前语言对需要它，删除后将无法离线对话。"),
                            fontSize = AppType.body,
                            color = AppColors.Danger,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    models.delete(pack)
                    center.markRemoved(pack.id)
                    confirmDelete = null
                    localRefresh++
                }) { Text(if (pack.id in installedIds) tr("删除") else tr("清除"), color = AppColors.Danger, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(tr("取消")) } },
        )
    }
}

@Composable
private fun OverviewCard(
    pair: String,
    total: Int,
    ready: Int,
    totalMb: Long,
    remainingMb: Long,
    inFlight: Float,
    downloading: Boolean,
    onDownloadAll: () -> Unit,
    onPauseAll: () -> Unit,
    onDone: () -> Unit,
) {
    val allReady = total > 0 && ready >= total
    val accent = if (allReady) AppColors.Success else AppColors.Primary
    AppCard(Modifier.animateContentSize(tween(AppMotion.ENTER_MS))) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(accent.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (allReady) Icons.Outlined.CheckCircle else Icons.Outlined.CloudDownload,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(pair, fontSize = AppType.caption, fontWeight = FontWeight.SemiBold, color = AppColors.TextDim)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        when {
                            allReady -> tr("全部就绪")
                            downloading -> tr("正在下载")
                            else -> tr("还需下载 {0}", formatMb(remainingMb))
                        },
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.Text,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            val fraction = if (total == 0) 1f else ((ready + inFlight) / total).coerceIn(0f, 1f)
            val animated by animateFloatAsState(fraction, tween(300), label = "overall")
            LinearProgressIndicator(
                progress = { animated },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)),
                color = accent,
                trackColor = AppColors.SurfaceHigh,
                strokeCap = StrokeCap.Round,
            )
            Spacer(Modifier.height(8.dp))
            Row {
                Text(
                    tr("已就绪 {0} / {1}", ready, total),
                    fontSize = AppType.caption,
                    color = AppColors.TextDim,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (downloading) "${(fraction * 100).toInt()}%" else tr("共约 {0}", formatMb(totalMb)),
                    fontSize = AppType.caption,
                    color = AppColors.TextDim,
                )
            }

            Spacer(Modifier.height(16.dp))
            Text(
                if (allReady) tr("已可完全离线对话，语音只在本机处理。")
                else tr("建议连接 Wi-Fi。离开本页也会在后台继续下载，中断了可从断点继续。"),
                fontSize = AppType.body,
                lineHeight = 20.sp,
                color = AppColors.TextDim,
            )
            Spacer(Modifier.height(16.dp))
            when {
                allReady -> Button(
                    onClick = onDone,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.Success, contentColor = Color.White),
                ) { Text(tr("开始对话"), fontSize = AppType.source, fontWeight = FontWeight.SemiBold) }

                downloading -> OutlinedButton(
                    onClick = onPauseAll,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                ) {
                    Icon(Icons.Outlined.Pause, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("全部暂停"), fontSize = AppType.source)
                }

                else -> Button(
                    onClick = onDownloadAll,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary, contentColor = Color.White),
                ) {
                    Icon(Icons.Outlined.Download, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("一键下载所需模型"), fontSize = AppType.source, fontWeight = FontWeight.SemiBold)
                }
            }
            if (!allReady) {
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Wifi, null, tint = AppColors.TextDim, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr("支持断点续传"), fontSize = AppType.caption, color = AppColors.TextDim)
                }
            }
        }
    }
}

@Composable
private fun ListHeader(text: String) {
    Text(
        text,
        fontSize = AppType.caption,
        fontWeight = FontWeight.SemiBold,
        color = AppColors.TextDim,
        letterSpacing = 0.4.sp,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp),
    )
}

/** 移动数据下手动点的下载超过这么多 MB 才问（小文件不打扰） */
private const val METERED_ASK_MB = 200L

private fun iconFor(pack: ModelPack): ImageVector = when {
    pack.id == "vad" -> Icons.Outlined.GraphicEq
    pack.id.startsWith("asr") -> Icons.Outlined.Mic
    ModelCatalog.isMtPack(pack) -> Icons.Outlined.Translate
    pack.id.startsWith("tts") -> Icons.Outlined.RecordVoiceOver
    pack.id.startsWith("ocr") -> Icons.Outlined.PhotoCamera
    ModelCatalog.INTIMACY_PACKS.any { it.id == pack.id } -> Icons.Outlined.Forum
    else -> Icons.Outlined.Download
}

@Composable
private fun ModelCard(
    pack: ModelPack,
    needed: Boolean,
    installed: Boolean,
    installedMb: Long,
    progress: Float?,
    pausedAt: Float?,
    error: String?,
    statusText: String? = null,
    importing: Boolean,
    unfinishedMb: Long,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onDelete: () -> Unit,
    onImport: () -> Unit,
) {
    val active = progress != null
    AppCard(Modifier.animateContentSize(tween(AppMotion.ENTER_MS))) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                IconTile(iconFor(pack), if (installed) AppColors.Success else AppColors.Primary)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        pack.title,
                        fontSize = AppType.source,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.Text,
                        lineHeight = 22.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        when {
                            installed -> tr("已安装 · {0}", formatMb(installedMb))
                            importing -> tr("正在从手机导入")
                            else -> tr("约 {0}", formatMb(pack.approxMb.toLong()))
                        },
                        fontSize = AppType.caption,
                        color = AppColors.TextDim,
                    )
                }
                Spacer(Modifier.width(8.dp))
                when {
                    installed -> StatusBadge(tr("已就绪"), AppColors.Success, Icons.Outlined.CheckCircle)
                    needed -> StatusBadge(tr("需要"), AppColors.Warning)
                    else -> StatusBadge(tr("可选"), AppColors.TextDim)
                }
            }

            if (pack.note.isNotBlank() && !installed) {
                Spacer(Modifier.height(8.dp))
                Text(
                    pack.note,
                    fontSize = AppType.caption,
                    lineHeight = 17.sp,
                    color = AppColors.TextDim,
                    modifier = Modifier.padding(start = 48.dp),
                )
            }

            // 进度（下载中或已暂停）
            val shown = progress ?: pausedAt
            AnimatedVisibility(
                visible = shown != null && !installed,
                enter = expandVertically(tween(AppMotion.ENTER_MS)) + fadeIn(tween(AppMotion.ENTER_MS)),
                exit = shrinkVertically(tween(AppMotion.EXIT_MS)) + fadeOut(tween(AppMotion.EXIT_MS)),
            ) {
                val p = (shown ?: 0f).coerceIn(0f, 1f)
                val animated by animateFloatAsState(p, tween(300), label = "pack")
                Column(Modifier.padding(start = 48.dp, top = 12.dp)) {
                    LinearProgressIndicator(
                        progress = { animated },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                        color = if (active) AppColors.Primary else AppColors.TextDim,
                        trackColor = AppColors.SurfaceHigh,
                        strokeCap = StrokeCap.Round,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row {
                        Text(
                            if (active && statusText != null) statusText
                            else (if (active) (if (importing) tr("导入中 ") else tr("下载中 ")) else tr("已暂停 ")) + "${(p * 100).toInt()}%",
                            fontSize = AppType.caption,
                            fontWeight = FontWeight.Medium,
                            color = when {
                                active && statusText != null -> AppColors.Warning
                                active -> AppColors.Primary
                                else -> AppColors.TextDim
                            },
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "${(p * pack.approxMb).toInt()} / ${pack.approxMb} MB",
                            fontSize = AppType.caption,
                            color = AppColors.TextDim,
                        )
                    }
                }
            }

            // 错误
            AnimatedVisibility(
                visible = error != null && !active,
                enter = expandVertically(tween(AppMotion.ENTER_MS)) + fadeIn(tween(AppMotion.ENTER_MS)),
                exit = shrinkVertically(tween(AppMotion.EXIT_MS)) + fadeOut(tween(AppMotion.EXIT_MS)),
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(start = 48.dp, top = 12.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = AppColors.Danger.copy(alpha = 0.10f),
                    contentColor = AppColors.Danger,
                ) {
                    Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            error ?: "",
                            fontSize = AppType.caption,
                            lineHeight = 17.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDownload) {
                            Icon(Icons.Outlined.Refresh, null, Modifier.size(16.dp), tint = AppColors.Danger)
                            Spacer(Modifier.width(4.dp))
                            Text(tr("重试"), color = AppColors.Danger, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // 没下完的文件也占空间：给个清除入口（原来只有装好的才能删）
            if (unfinishedMb > 0 && !installed && !active) {
                TextButton(onClick = onDelete, modifier = Modifier.padding(start = 36.dp, top = 4.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(16.dp), tint = AppColors.TextDim)
                    Spacer(Modifier.width(4.dp))
                    Text(tr("清除没下完的文件（{0}）", formatMb(unfinishedMb)), fontSize = AppType.caption, color = AppColors.TextDim)
                }
            }

            // 操作
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (ModelCatalog.isMtPack(pack) && !active && !installed) {
                    OutlinedButton(onClick = onImport, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                        Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("从手机导入"))
                    }
                }
                when {
                    active -> OutlinedButton(onClick = onPause, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                        Icon(Icons.Outlined.Pause, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (importing) tr("取消") else tr("暂停"))
                    }

                    !installed -> FilledTonalButton(
                        onClick = onDownload,
                        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = AppColors.Primary.copy(alpha = 0.12f),
                            contentColor = AppColors.Primary,
                        ),
                    ) {
                        Icon(Icons.Outlined.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (pausedAt != null) tr("继续下载") else tr("下载"))
                    }

                    else -> TextButton(onClick = onDelete) {
                        Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(18.dp), tint = AppColors.Danger)
                        Spacer(Modifier.width(4.dp))
                        Text(tr("删除"), color = AppColors.Danger)
                    }
                }
            }
        }
    }
}

/** M9：换语言后用不到的模型，一键清理 */
@Composable
private fun CleanupCard(count: Int, mb: Long, onClean: () -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = CardShape, color = AppColors.Surface, contentColor = AppColors.Text) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(20.dp), tint = AppColors.TextDim)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(tr("有 {0} 个模型当前语言用不到", count), fontSize = AppType.body, fontWeight = FontWeight.SemiBold)
                Text(tr("清理后可腾出约 {0}", formatMb(mb)), fontSize = AppType.caption, color = AppColors.TextDim)
            }
            TextButton(onClick = onClean) { Text(tr("一键清理"), fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun InfoNote(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        shape = CardShape,
        color = AppColors.SurfaceHigh.copy(alpha = 0.6f),
        contentColor = AppColors.TextDim,
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.Info, null, Modifier.size(18.dp))
            Spacer(Modifier.width(12.dp))
            Text(text, fontSize = AppType.caption, lineHeight = 18.sp)
        }
    }
}


/** 离线模型档位选择：标准（小而快）/ 高质量（更大更准） */
@Composable
private fun TierPicker(
    current: QualityTier,
    recommended: QualityTier,
    status: com.offlinetranslator.app.mt.MtStatus.State,
    onRetry: () -> Unit,
    onPick: (QualityTier) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ListHeader(tr("模型档位"))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TierOption(
                Modifier.weight(1f), tr("标准"), tr("体积小、速度快\n翻译约 1.5GB"),
                selected = current == QualityTier.STANDARD,
                recommended = recommended == QualityTier.STANDARD,
            ) { onPick(QualityTier.STANDARD) }
            TierOption(
                Modifier.weight(1f), tr("高质量"), tr("识别、翻译更准\n翻译约 4.6GB，需 12GB 内存"),
                selected = current == QualityTier.HIGH,
                recommended = recommended == QualityTier.HIGH,
            ) { onPick(QualityTier.HIGH) }
        }
        // 正在使用的模型：固定显示在档位下面。高质量档可能因为内存不够退回标准翻译模型、
        // 专用识别模型出错会退回 SenseVoice，这里说清楚；这次打开后还没用过时显示上一次的
        val asr by com.offlinetranslator.app.asr.AsrStatus.state.collectAsState()
        val lastMt = remember(status) { com.offlinetranslator.app.diag.LastUsed.get(com.offlinetranslator.app.diag.LastUsed.MT) }
        val lastAsr = remember(asr) { com.offlinetranslator.app.diag.LastUsed.get(com.offlinetranslator.app.diag.LastUsed.ASR) }
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(tr("正在使用的模型"), style = MaterialTheme.typography.labelLarge)
                val name = status.model
                val fallback = status.fallback
                when {
                    name != null && fallback != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            tr("翻译：{0}。高质量翻译没启用：{1}", name, fallback),
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.Warning,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onRetry) { Text(tr("重试")) }
                    }
                    name != null -> StatusLine(tr("翻译：{0}", name))
                    else -> StatusLine(
                        tr("翻译：这次打开后还没翻译过") +
                            (lastMt?.let { (t, at) -> tr("；上次（{0}）用的是 {1}", at, t) } ?: tr("，翻译第一句时加载")),
                    )
                }
                val m = asr.model
                if (m != null) {
                    Text(
                        tr("识别（{0}）：{1}", asr.lang, m) + (asr.fallback?.let { tr("。专用模型未启用：{0}", it) } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (asr.fallback != null) AppColors.Warning else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    StatusLine(
                        tr("识别：这次打开后还没识别过") + (lastAsr?.let { (t, at) -> tr("；上次（{0}）{1}", at, t) } ?: ""),
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TierOption(
    modifier: Modifier,
    title: String,
    desc: String,
    selected: Boolean,
    recommended: Boolean,
    onClick: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) accent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) accent else MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // 外语界面标题长，徽标放不下就换到下一行，不挤成一个字一行
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                if (recommended) {
                    Text(
                        tr("推荐"),
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        modifier = Modifier
                            .background(accent.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
