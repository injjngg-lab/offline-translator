package com.offlinetranslator.app.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.history.HistoryFormat
import com.offlinetranslator.app.history.HistoryStore
import com.offlinetranslator.app.i18n.tr
import com.offlinetranslator.app.refine.ConvAudio
import com.offlinetranslator.app.refine.RecordPlan
import com.offlinetranslator.app.refine.RefineJobs
import com.offlinetranslator.app.refine.RefinePlan
import com.offlinetranslator.app.refine.RefineStore
import com.offlinetranslator.app.refine.RefinedRecord
import com.offlinetranslator.app.refine.RefinedSpeaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 精确记录里一个人显示的名字（界面语言跟设置） */
fun refinedName(s: RefinedSpeaker): String = s.name ?: when (s.role) {
    RefinedSpeaker.Role.ME -> tr("我")
    RefinedSpeaker.Role.OTHER -> tr("对方")
    RefinedSpeaker.Role.NUMBERED -> tr("说话人 {0}", s.number)
}

/**
 * 精确记录页（R110，D-001R）：对话结束后用整段录音重新识别、按声音分人、带上下文重翻的结果。
 * 没生成过时说明一下、点“开始生成”；整理中显示进度（可以离开这一页，整理在后台继续）；生成后按时间逐行显示 谁·几分几秒·原文·译文，
 * 点名字可以改名，点某一行的名字可以改成别人；可复制、分享。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RefineScreen(controller: ConversationController, store: HistoryStore, sessionId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val refined = remember { RefineStore.get(context) }
    val changes by refined.changes.collectAsState()
    val job by RefineJobs.state.collectAsState()
    val session by remember(sessionId) { store.sessionFlow(sessionId) }.collectAsState(initial = store.peekSession(sessionId))
    var record by remember { mutableStateOf<RefinedRecord?>(null) }
    var audioMs by remember { mutableStateOf(-1L) }
    var menu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf<RefinedSpeaker?>(null) }
    var reassign by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(sessionId, changes) { record = withContext(Dispatchers.IO) { refined.load(sessionId) } }
    LaunchedEffect(sessionId, session != null) {
        val s = session ?: return@LaunchedEffect
        audioMs = withContext(Dispatchers.IO) { RecordPlan.durationMs(ConvAudio.chunks(), RefineJobs.span(s)) }
    }
    val mine = job?.takeIf { it.sessionId == sessionId }
    val busyOther = job != null && RefineJobs.running() && job?.sessionId != sessionId
    val now = remember { System.currentTimeMillis() }
    val title = session?.let { it.title ?: "${HistoryFormat.dayLabel(it.startedAt, now)} ${HistoryFormat.time(it.startedAt)}" }.orEmpty()
    fun start() { session?.let { RefineJobs.start(context, controller, it) } }
    fun exportText(r: RefinedRecord) = RefinePlan.export(
        tr("《{0}》精确记录", title), "${r.langA.label} ⇄ ${r.langB.label} · " + tr("录音 {0}", RefinePlan.clock(r.audioMs)),
        r, ::refinedName, tr("（这句没翻译成功）"),
    )
    val exportBuf = remember { arrayOf("") }
    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(exportBuf[0].toByteArray(Charsets.UTF_8)) }
        }.onSuccess { android.widget.Toast.makeText(context, tr("已导出"), android.widget.Toast.LENGTH_SHORT).show() }
            .onFailure { android.widget.Toast.makeText(context, tr("导出失败，换个保存位置再试"), android.widget.Toast.LENGTH_SHORT).show() }
    }
    fun exportAs(text: String, ext: String) {
        exportBuf[0] = text
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date(session?.startedAt ?: now))
        exportLauncher.launch("record-$stamp.$ext")
    }

    Column(Modifier.fillMaxSize().background(AppColors.Background)) {
        ScreenHeader(tr("精确记录"), onBack) {
            val r = record
            if (r != null && mine?.done != false && !RefineJobs.running()) {
                IconButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, tr("《{0}》精确记录", title)).putExtra(Intent.EXTRA_TEXT, exportText(r))
                    context.startActivity(Intent.createChooser(send, tr("分享")))
                }) { Icon(Icons.Filled.Share, tr("分享")) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, tr("更多")) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { FitText(tr("复制全文")) },
                            leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                            onClick = { menu = false; clipboard.setText(AnnotatedString(exportText(r))) },
                        )
                        DropdownMenuItem(
                            text = { FitText(tr("导出表格（Excel 可打开）")) },
                            leadingIcon = { Icon(Icons.Filled.TableChart, null) },
                            onClick = {
                                menu = false
                                exportAs(RefinePlan.toCsv(r, ::refinedName, listOf(tr("开始"), tr("结束"), tr("说话人"), tr("语言"), tr("原文"), tr("译文")), tr("（这句没翻译成功）")), "csv")
                            },
                        )
                        DropdownMenuItem(
                            text = { FitText(tr("导出字幕（SRT）")) },
                            leadingIcon = { Icon(Icons.Filled.Subtitles, null) },
                            onClick = { menu = false; exportAs(RefinePlan.toSrt(r), "srt") },
                        )
                        if (audioMs > 0) DropdownMenuItem(
                            text = { FitText(tr("重新生成")) },
                            leadingIcon = { Icon(Icons.Filled.Refresh, null) },
                            onClick = { menu = false; start() },
                        )
                    }
                }
            }
        }
        if (title.isNotEmpty()) Text(title, fontSize = AppType.caption, color = AppColors.TextDim, modifier = Modifier.padding(horizontal = 16.dp))

        // 整理中 / 出错
        if (mine != null && !mine.done) {
            Column(
                Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AppColors.Surface).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (mine.error != null) {
                    Text(mine.error, fontSize = AppType.body, color = AppColors.Danger)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { start() }, enabled = audioMs > 0) { FitText(tr("再试一次")) }
                        TextButton(onClick = { RefineJobs.dismiss(sessionId) }) { FitText(tr("关闭")) }
                    }
                } else {
                    Text(tr("正在生成精确记录"), fontSize = AppType.source, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
                    Text(mine.phase, fontSize = AppType.caption, color = AppColors.TextDim)
                    LinearProgressIndicator(progress = { mine.fraction }, modifier = Modifier.fillMaxWidth())
                    Text(tr("可以离开这一页，整理在后台继续；别关掉 App"), fontSize = AppType.caption, color = AppColors.TextDim)
                    OutlinedButton(onClick = { RefineJobs.cancel() }) { FitText(tr("停止")) }
                }
            }
        }

        val r = record
        if (r == null) {
            if (mine == null || mine.done) RefineIntro(audioMs, busyOther, controller.hasSpeakerModel()) { start() }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "head") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            tr("录音 {0} · 共 {1} 段 · 整理用时 {2}", RefinePlan.clock(r.audioMs), r.lines.size, RefinePlan.clock(r.tookMs)) +
                                if (r.byVoice) "" else " · " + tr("按语言分我和对方（到“模型管理”下载“区分说话人”可按声音分）"),
                            fontSize = AppType.caption, color = AppColors.TextDim,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            r.speakers.forEach { sp -> SpeakerChip(refinedName(sp), speakerColor(sp)) { rename = sp } }
                        }
                        Text(tr("点名字可以改名；点某一句的名字可以改成别人"), fontSize = 12.sp, color = AppColors.TextDim.copy(alpha = 0.7f))
                    }
                }
                val t0 = r.lines.firstOrNull()?.start ?: 0L
                itemsIndexed(r.lines, key = { i, _ -> i }) { i, l ->
                    val sp = r.speaker(l.speaker)
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AppColors.Surface).padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box {
                                SpeakerChip(sp?.let(::refinedName).orEmpty(), sp?.let { speakerColor(it) } ?: AppColors.TextDim) { reassign = i }
                                DropdownMenu(expanded = reassign == i, onDismissRequest = { reassign = null }) {
                                    r.speakers.filter { it.id != l.speaker }.forEach { o ->
                                        DropdownMenuItem(text = { FitText(tr("改成 {0}", refinedName(o))) }, onClick = {
                                            reassign = null
                                            refined.save(r.copy(lines = r.lines.mapIndexed { k, x -> if (k == i) x.copy(speaker = o.id) else x }))
                                        })
                                    }
                                    DropdownMenuItem(text = { FitText(tr("改成新的说话人")) }, onClick = {
                                        reassign = null
                                        val id = (r.speakers.maxOfOrNull { it.id } ?: -1) + 1
                                        val n = (r.speakers.maxOfOrNull { it.number } ?: 0).coerceAtLeast(r.speakers.size - 1) + 1
                                        refined.save(r.copy(
                                            speakers = r.speakers + RefinedSpeaker(id, RefinedSpeaker.Role.NUMBERED, n),
                                            lines = r.lines.mapIndexed { k, x -> if (k == i) x.copy(speaker = id) else x },
                                        ))
                                    })
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(RefinePlan.clock(l.start - t0) + " · " + l.lang.label, fontSize = AppType.caption, color = AppColors.TextDim)
                        }
                        Text(l.source, fontSize = AppType.body, color = AppColors.TextDim, modifier = Modifier.padding(top = 6.dp))
                        Text(
                            if (l.failed) tr("（这句没翻译成功）") else l.translation,
                            fontSize = 18.sp, lineHeight = 25.sp, color = AppColors.Text, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }

    rename?.let { sp ->
        var text by remember(sp) { mutableStateOf(refinedName(sp)) }
        AlertDialog(
            onDismissRequest = { rename = null },
            title = { Text(tr("改名")) },
            text = { OutlinedTextField(value = text, onValueChange = { text = it.take(20) }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    val r = record
                    if (r != null) refined.save(r.copy(speakers = r.speakers.map { if (it.id == sp.id) it.copy(name = text.trim().ifEmpty { null }) else it }))
                    rename = null
                }) { Text(tr("确定")) }
            },
            dismissButton = { TextButton(onClick = { rename = null }) { FitText(tr("取消")) } },
        )
    }
}

@Composable
private fun RefineIntro(audioMs: Long, busyOther: Boolean, voice: Boolean, onStart: () -> Unit) {
    Column(
        Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AppColors.Surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.AutoAwesome, null, tint = AppColors.Primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(tr("生成精确记录"), fontSize = AppType.source, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
        }
        when {
            audioMs == 0L -> Text(tr("这段对话没有保存录音（可能是设置里关了“保存对话录音”，或录音已经自动清理）。"), fontSize = AppType.body, color = AppColors.TextDim)
            audioMs > 0 -> {
                Text(
                    tr("用这段对话的录音（{0}）从头再过一遍：更准的识别模型重新识别，按声音分出谁说的，带上下文重新翻译，整理成按时间排列的双语记录。", RefinePlan.clock(audioMs)),
                    fontSize = AppType.body, color = AppColors.TextDim,
                )
                Text(tr("在手机上离线整理，大约要录音时长的一半到一倍时间；整理时可以离开这一页。"), fontSize = AppType.caption, color = AppColors.TextDim)
                if (!voice) Text(tr("提示：到“模型管理”下载“区分说话人”，才能按声音分人；现在只按语言分我和对方。"), fontSize = AppType.caption, color = AppColors.TextDim)
                if (busyOther) Text(tr("正在整理另一段对话，等它完成再来"), fontSize = AppType.caption, color = AppColors.Warning)
                Spacer(Modifier.height(4.dp))
                Button(onClick = onStart, enabled = !busyOther) { FitText(tr("开始生成")) }
            }
        }
    }
}

@Composable
private fun SpeakerChip(label: String, color: Color, onClick: () -> Unit) {
    Text(
        label, fontSize = AppType.caption, fontWeight = FontWeight.SemiBold, color = color,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f)).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun speakerColor(s: RefinedSpeaker): Color = when (s.role) {
    RefinedSpeaker.Role.ME -> AppColors.Accent
    RefinedSpeaker.Role.OTHER -> AppColors.Primary
    RefinedSpeaker.Role.NUMBERED -> listOf(AppColors.Primary, AppColors.Success, AppColors.Warning, AppColors.Danger)[(s.number - 1).mod(4)]
}
