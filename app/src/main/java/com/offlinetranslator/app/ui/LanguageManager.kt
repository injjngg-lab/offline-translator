package com.offlinetranslator.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.i18n.tr
import com.offlinetranslator.app.model.DownloadErrors
import com.offlinetranslator.app.model.LanguagePacks
import com.offlinetranslator.app.model.ModelPack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** 一种语言在语言管理里的样子（在后台线程算好：要查文件大小） */
private data class LangRow(
    val lang: Lang,
    val common: Boolean,
    val inUse: Boolean,
    /** 让这种语言完整能用还要下的 */
    val toGet: List<ModelPack>,
    /** 删掉这种语言时能删的、已经装了（或下了一半）的 */
    val removable: List<ModelPack>,
    /** 删掉能腾出多少 MB */
    val freeMb: Long,
    /** “英语（印度）”那一行（R115，[EnVariant]）：模型和英语共用，删只是从常用语言里拿掉 */
    val variant: Boolean = false,
) {
    val name: String get() = if (variant) EnVariant.label() else lang.label
    val native: String get() = if (variant) EnVariant.NATIVE else lang.nativeName
}

/**
 * 设置 → 语言管理（R114，用户 12-27：“设置界面里也加入语言栏，用户点击后可自动下载需要的模型和资源，也可删除”）。
 * 列出全部语言：已下载（占多少）/ 下载中 / 未下载（约多大）；点“下载”加进常用语言、自动下好这门语言要的全部模型；
 * 点删除从常用里拿掉、只删它独用的模型（别的常用语言还要用的共享模型不动）。当前对话用着的两种不能删。
 */
@Composable
fun LanguageManager(controller: ConversationController) {
    val s = controller.settings
    val models = controller.models
    val context = LocalContext.current
    val center = (context.applicationContext as com.offlinetranslator.app.TranslatorApp).downloads
    val scope = rememberCoroutineScope()
    var common by remember { mutableStateOf(s.commonLangs) }
    var localRefresh by remember { mutableIntStateOf(0) }
    val refresh = localRefresh + center.finished.intValue
    var confirmDelete by remember { mutableStateOf<LangRow?>(null) }
    var askMetered by remember { mutableStateOf<LangRow?>(null) }
    var deleting by remember { mutableStateOf<Set<Lang>>(emptySet()) }

    val my = s.myLang
    val partner = s.partnerLang
    // 这页不换语言对；但在这里补下了当前这对缺的模型时，要让对话重新加载（离开设置页不再统一重载，审查线 PR 197）。
    // 只在“这对缺的变少了”时调，别的语言下载/删除不碰正在用的模型，不必重载（重载会清掉亲密语境）
    val pairMissing = remember { intArrayOf(controller.missingPacks().size) }
    androidx.compose.runtime.LaunchedEffect(center.finished.intValue) {
        val now = withContext(Dispatchers.IO) { controller.missingPacks().size }
        if (now < pairMissing[0]) controller.onLanguagesChanged()
        pairMissing[0] = now
    }
    val enListed = EnVariant.listed.value
    val enIndian = EnVariant.indian.value
    val rows by produceState(emptyList<LangRow>(), common, refresh, my, partner, enListed, enIndian) {
        value = withContext(Dispatchers.IO) {
            val tier = s.qualityTier
            val url = s.mtModelUrl
            val diarize = s.listenDiarize
            val installed = models::isInstalled
            val present: (ModelPack) -> Boolean = { models.isInstalled(it) || models.unfinishedMb(it) > 0 }
            Lang.entries.flatMap { l ->
                val anchor = if (l == my) partner else my
                val removable = LanguagePacks.removablePacks(l, common, { t: QualityTier -> s.mtModelUrlFor(t) }, diarize, installed).filter(present)
                val useEn = l == Lang.EN && (my == l || partner == l)
                val row = LangRow(
                    lang = l,
                    common = l in common,
                    inUse = l == my || l == partner,   // 选的是“英语（印度）”时英语的模型也在用，同样不能删
                    toGet = LanguagePacks.toDownload(l, anchor, common, tier, url, diarize, installed),
                    removable = removable,
                    freeMb = removable.sumOf { models.installedSizeMb(it) },
                )
                if (l != Lang.EN) listOf(row)
                else listOf(row, row.copy(common = enListed && l in common, inUse = useEn && enIndian, removable = emptyList(), freeMb = 0, variant = true))
            }
        }
    }

    fun download(row: LangRow) {
        if (row.variant) EnVariant.list(true)
        common = common + row.lang
        s.commonLangs = common
        center.enqueue(row.toGet, auto = false)
        localRefresh++
    }
    fun downloadChecked(row: LangRow) {
        val mb = row.toGet.sumOf { (it.approxMb - models.unfinishedMb(it)).coerceAtLeast(0L) }
        if (mb >= 200 && DownloadErrors.isMetered(context)) askMetered = row else download(row)
    }
    fun remove(row: LangRow) {
        if (row.variant) { EnVariant.list(false); localRefresh++; return }
        // 删英语时“英语（印度）”一起拿掉（模型是同一套）
        if (row.lang == Lang.EN) EnVariant.list(false)
        common = common - row.lang
        s.commonLangs = common
        val ids = row.removable.map { it.id }.toSet()
        center.dequeue(ids)
        ids.forEach { center.pause(it) }
        deleting = deleting + row.lang
        scope.launch {
            withContext(Dispatchers.IO) {
                // 正在下的先停：等下载协程收尾（最多 3 秒）再删目录，免得删完又被写回半个文件
                for (i in 0 until 30) { if (ids.none { center.isActive(it) }) break; delay(100) }
                row.removable.forEach { models.delete(it); center.clear(it.id) }
            }
            deleting = deleting - row.lang
            localRefresh++
        }
    }

    SettingsGroup(
        tr("当前对话"),
        footer = tr("常用语言的模型会在连着 Wi‑Fi 时自动下载；对话页顶部选语言时只列常用语言。"),
    ) {
        SettingRow(title = "${EnVariant.labelOf(my)} ⇄ ${EnVariant.labelOf(partner)}", subtitle = tr("这两种正在使用，不能删；想删先在对话页换成别的语言"))
    }

    val sections = listOf(
        tr("常用语言") to rows.filter { it.common },
        tr("其他语言") to rows.filter { !it.common },
    )
    sections.forEach { (title, list) ->
        if (list.isEmpty()) return@forEach
        SettingsGroup(title) {
            list.forEachIndexed { i, row ->
                if (i > 0) RowDivider(16.dp)
                LangManageRow(
                    row = row,
                    progress = row.toGet.mapNotNull { p -> center.progress[p.id]?.let { p to it } },
                    queued = row.toGet.any { center.isQueued(it.id) },
                    error = row.toGet.firstNotNullOfOrNull { center.errors[it.id] },
                    deleting = row.lang in deleting,
                    onDownload = { downloadChecked(row) },
                    onDelete = { confirmDelete = row },
                )
            }
        }
    }

    askMetered?.let { row ->
        val mb = row.toGet.sumOf { (it.approxMb - models.unfinishedMb(it)).coerceAtLeast(0L) }
        AlertDialog(
            onDismissRequest = { askMetered = null },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.TextDim,
            icon = { Icon(Icons.Outlined.CloudDownload, null, tint = AppColors.Primary) },
            title = { Text(tr("正在用移动数据")) },
            text = { Text(tr("这次要下载约 {0}，会用掉手机流量。连上 Wi‑Fi 再下更省钱。", mbText(mb)), fontSize = AppType.body) },
            confirmButton = {
                TextButton(onClick = { askMetered = null; download(row) }) { FitText(tr("用流量下载"), fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = {
                    askMetered = null
                    // 等 Wi‑Fi：先加进常用语言，连上 Wi‑Fi 后自动下
                    if (row.variant) EnVariant.list(true)
                    common = common + row.lang; s.commonLangs = common
                    center.enqueue(row.toGet, auto = true); localRefresh++
                }) { Text(tr("等连上 Wi‑Fi")) }
            },
        )
    }

    confirmDelete?.let { row ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.TextDim,
            icon = { Icon(Icons.Outlined.DeleteOutline, null, tint = AppColors.Danger) },
            title = { Text(tr("删除{0}？", row.name)) },
            text = {
                Text(
                    if (row.removable.isEmpty()) tr("从常用语言里拿掉。它用的模型别的语言也在用，所以不删文件。")
                    else tr("从常用语言里拿掉，并删除它独用的 {0} 个模型，腾出约 {1}。别的语言也在用的模型不会删。以后可以再下载。", row.removable.size, mbText(row.freeMb)),
                    fontSize = AppType.body,
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmDelete = null; remove(row) }) { FitText(tr("删除"), color = AppColors.Danger, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { FitText(tr("取消")) } },
        )
    }
}

@Composable
private fun LangManageRow(
    row: LangRow,
    progress: List<Pair<ModelPack, Float>>,
    queued: Boolean,
    error: String?,
    deleting: Boolean,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    val active = progress.isNotEmpty() || queued
    val totalMb = row.toGet.sumOf { it.approxMb }.coerceAtLeast(1)
    val pct = progress.sumOf { (p, f) -> (p.approxMb * f).toDouble() } / totalMb
    val status = when {
        deleting -> tr("正在删除…")
        active -> if (progress.isEmpty()) tr("排队等下载") else tr("下载中 {0}%", (pct * 100).toInt().coerceIn(0, 99))
        error != null -> tr("下载没成功：{0}", error)
        row.toGet.isEmpty() && row.common -> if (row.freeMb > 0) tr("已下载 · 独占 {0}", mbText(row.freeMb)) else tr("已下载")
        row.toGet.isEmpty() -> tr("模型都在，点下载加进常用语言")
        row.common -> tr("还差约 {0}", mbText(row.toGet.sumOf { it.approxMb }.toLong()))
        else -> tr("未下载 · 约 {0}", mbText(row.toGet.sumOf { it.approxMb }.toLong()))
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(row.name, fontSize = AppType.source, color = AppColors.Text, fontWeight = if (row.common) FontWeight.SemiBold else FontWeight.Normal)
                    if (row.native != row.name) {
                        Spacer(Modifier.width(8.dp))
                        Text(row.native, fontSize = AppType.caption, color = AppColors.TextDim)
                    }
                    if (row.inUse) {
                        Spacer(Modifier.width(8.dp))
                        Text(tr("正在使用"), fontSize = AppType.caption, color = AppColors.Primary)
                    }
                }
                Spacer(Modifier.size(2.dp))
                Text(status, fontSize = AppType.caption, color = if (error != null && !active) AppColors.Warning else AppColors.TextDim)
            }
            val ready = row.toGet.isEmpty() && row.common
            when {
                deleting || active -> Spacer(Modifier.width(48.dp))
                ready -> Icon(Icons.Outlined.CheckCircle, tr("已下载"), tint = AppColors.Success, modifier = Modifier.padding(12.dp).size(22.dp))
                else -> TextButton(onClick = onDownload) {
                    Text(if (error != null) tr("重试") else tr("下载"), color = AppColors.Primary, fontWeight = FontWeight.SemiBold)
                }
            }
            if (!row.inUse && !deleting && (row.common || row.removable.isNotEmpty())) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.DeleteOutline, tr("删除{0}", row.name), tint = AppColors.TextDim)
                }
            }
        }
        if (progress.isNotEmpty()) {
            LinearProgressIndicator(
                progress = { pct.toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                color = AppColors.Primary,
                trackColor = AppColors.SurfaceHigh,
                strokeCap = StrokeCap.Round,
            )
        }
    }
}

private fun mbText(mb: Long): String =
    if (mb >= 1024) String.format(Locale.US, "%.1f GB", mb / 1024f) else "$mb MB"
