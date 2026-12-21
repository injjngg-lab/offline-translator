package com.offlinetranslator.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.file.AudioFileDecoder
import com.offlinetranslator.app.file.FileExport
import com.offlinetranslator.app.file.FileLine
import com.offlinetranslator.app.file.FilePlan
import com.offlinetranslator.app.file.FileSegmenter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * F6 翻译录音/视频文件（12-20）：选一个文件（或从别的 App 分享进来），整段切句 → 逐句识别 → 翻译，边做边显示；
 * 做完可复制、分享双语文字或 SRT 字幕。复用对话的识别模型、翻译链路（离线为主，联网增强打开时联网优先）。
 * 声音只在本机处理。离开这一页就停。
 */
@Composable
fun FileTranslateScreen(
    controller: ConversationController,
    initialUri: Uri? = null,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val my = controller.settings.myLang
    val partner = controller.settings.partnerLang
    val canAuto = controller.canAutoDetect()
    // 录音里说的语言：默认对方语言（最常见：对方发来的语音、外语视频）；null = 两种都有，自动判断
    var spoken by remember { mutableStateOf<Lang?>(partner) }
    // R60（用户 12-21：这功能更注重准确和上下文，但也不能太慢）：默认准确优先，可切快速
    var accurate by remember { mutableStateOf(true) }
    var uri by remember { mutableStateOf(initialUri) }
    var name by remember { mutableStateOf("") }
    val lines = remember { mutableStateListOf<FileLine>() }
    var phase by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val listState = rememberLazyListState()

    fun start(u: Uri) {
        job?.cancel()
        lines.clear(); error = null; running = true; progress = 0f
        name = displayName(context, u)
        job = scope.launch {
            val t0 = System.currentTimeMillis()
            try {
                val vad = controller.vadModelPath() ?: throw java.io.IOException("请先到“模型管理”下载说话检测模型")
                phase = "正在读取声音…"
                val decoded = withContext(Dispatchers.IO) {
                    AudioFileDecoder.decode(context, u, onProgress = { progress = it * 0.1f }, cancelled = { job?.isActive == false })
                }
                val audioSec = decoded.samples.size / AudioFileDecoder.TARGET_RATE.toDouble()
                phase = "正在切分句子…"
                val pieces = withContext(Dispatchers.Default) { FileSegmenter.segment(vad, decoded.samples) }
                if (pieces.isEmpty()) throw java.io.IOException("文件里没有听到说话声")
                // R60：准确优先时，长录音先用快模型出整篇初稿（几分钟内能看），再逐句用准模型精修、原地替换
                val plan = FilePlan.of(accurate, audioSec, controller.hasAccurateAsr(spoken ?: my) || (spoken == null && controller.hasAccurateAsr(partner)))
                val lineOf = IntArray(pieces.size) { -1 }
                // 用户 12-21“我还是希望可以结合上下文”：初稿也用混元带前几句上文翻（准确优先时），快只快在识别；
                // 精修只换识别模型，识别结果没变的句子不重翻（译文本来就是带上文翻的），变了才带上文重翻
                suspend fun runPiece(i: Int, accAsr: Boolean, accMt: Boolean, refine: Boolean) {
                    val p = pieces[i]
                    val (lang, text) = withContext(Dispatchers.Default) { controller.recognizeClip(spoken, p.samples, accAsr) }
                    if (text.isBlank()) return
                    if (refine && lineOf[i] >= 0 && lines.getOrNull(lineOf[i])?.let { it.source == text && !it.failed } == true) {
                        lines[lineOf[i]] = lines[lineOf[i]].copy(draft = false)
                        return
                    }
                    val to = if (lang == my) partner else my
                    val idx = if (refine && lineOf[i] >= 0) lineOf[i] else lines.size.also { lines.add(FileLine(p.start, p.end, lang, text)); lineOf[i] = it }
                    val history = FilePlan.history(lines.subList(0, idx))
                    val tr = try {
                        // 精修时新译文出来前先留着初稿，不闪成空白
                        controller.translateDetached(text, lang, to, history, accMt) { part ->
                            if (!refine && idx < lines.size) lines[idx] = lines[idx].copy(translation = part)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        null
                    }
                    if (idx >= lines.size) return
                    if (refine) {
                        if (!tr.isNullOrBlank()) lines[idx] = lines[idx].copy(lang = lang, source = text, translation = tr, failed = false, draft = false)
                        else lines[idx] = lines[idx].copy(draft = false)
                    } else {
                        lines[idx] = lines[idx].copy(source = text, translation = tr.orEmpty(), failed = tr.isNullOrBlank(), draft = plan.twoPass)
                    }
                }
                val passLabel = if (plan.twoPass) "快速初稿" else if (accurate) "准确优先" else "快速"
                pieces.indices.forEach { i ->
                    phase = "$passLabel：识别、翻译第 ${i + 1}/${pieces.size} 句"
                    progress = 0.1f + (if (plan.twoPass) 0.3f else 0.9f) * i / pieces.size
                    runPiece(i, accAsr = plan.firstAccurate, accMt = accurate, refine = false)
                }
                if (plan.twoPass) {
                    val draftSec = (System.currentTimeMillis() - t0) / 1000
                    pieces.indices.forEach { i ->
                        if (lineOf[i] < 0) return@forEach
                        phase = "初稿 ${FilePlan.clock(draftSec)} 完成，正在逐句精修 ${i + 1}/${pieces.size}（可先看、先复制）"
                        progress = 0.4f + 0.6f * i / pieces.size
                        runPiece(i, accAsr = true, accMt = true, refine = true)
                    }
                }
                val used = (System.currentTimeMillis() - t0) / 1000
                val head = if (decoded.truncated) "完成（文件太长，只翻了前 ${AudioFileDecoder.MAX_SECONDS / 60} 分钟）" else "完成，共 ${lines.size} 句"
                phase = "$head · 录音 ${FilePlan.clock(audioSec.toLong())}，用时 ${FilePlan.clock(used)}"
                progress = 1f
            } catch (e: CancellationException) {
                phase = "已停止"
            } catch (e: Throwable) {
                error = e.message ?: "处理失败，请换个文件试试"
            } finally {
                running = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) { uri = u; start(u) } }
    LaunchedEffect(initialUri) { initialUri?.let { start(it) } }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }
    LaunchedEffect(lines.size) { if (running && lines.isNotEmpty()) listState.animateScrollToItem(lines.size - 1) }

    Column(Modifier.fillMaxSize().background(AppColors.Background)) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = AppColors.Text) }
            Column(Modifier.weight(1f)) {
                Text("翻译录音/视频", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
                if (name.isNotEmpty()) Text(name, fontSize = AppType.caption, color = AppColors.TextDim, maxLines = 1)
            }
        }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("录音里说的是", fontSize = AppType.caption, color = AppColors.TextDim)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(partner.label, spoken == partner, !running) { spoken = partner }
                Choice(my.label, spoken == my, !running) { spoken = my }
                if (canAuto) Choice("两种都有", spoken == null, !running) { spoken = null }
            }
            Text("翻译方式", fontSize = AppType.caption, color = AppColors.TextDim)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("准确优先", accurate, !running) { accurate = true }
                Choice("快速", !accurate, !running) { accurate = false }
            }
            Text(
                if (accurate) "每句都结合前面的对话翻译；长录音先快速识别出初稿，再换更准的识别模型逐句精修"
                else "不带上下文、用快模型，最快出结果，准确度差一些",
                fontSize = AppType.caption, color = AppColors.TextDim,
            )
            if (accurate && spoken != null && !controller.hasAccurateAsr(spoken!!)) {
                Text("提示：到“模型管理”下载高质量档的${spoken!!.label}识别模型，识别会更准", fontSize = AppType.caption, color = AppColors.TextDim)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { picker.launch(arrayOf("audio/*", "video/*")) }, enabled = !running) {
                    Icon(Icons.Filled.AudioFile, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(if (uri == null) "选择文件" else "换一个文件")
                }
                if (running) OutlinedButton(onClick = { job?.cancel() }) { Text("停止") }
                else if (uri != null) TextButton(onClick = { uri?.let { start(it) } }) { Text("重新翻译") }
            }
            if (phase.isNotEmpty() || running) {
                Text(phase, fontSize = AppType.caption, color = AppColors.TextDim)
                progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
            }
            error?.let { Text(it, fontSize = AppType.body, color = AppColors.Danger) }
        }
        if (lines.isEmpty() && uri == null) {
            Text(
                "支持手机里的录音、音乐和视频文件（mp3、m4a、wav、mp4 等），也可以在别的 App 里把文件“分享”给本 App。\n" +
                    "整段切成一句一句识别再翻译，只在手机上处理，不上传。微信语音条格式系统解不了，暂不支持。",
                fontSize = AppType.body, lineHeight = 21.sp, color = AppColors.TextDim, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(32.dp),
            )
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            items(lines.size) { i ->
                val l = lines[i]
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AppColors.Surface).padding(12.dp)) {
                    Text(FileExport.clock(l.start, false) + " · " + l.lang.label, fontSize = AppType.caption, color = AppColors.TextDim)
                    Text(l.source, fontSize = AppType.body, color = AppColors.TextDim, modifier = Modifier.padding(top = 2.dp))
                    Text(
                        if (l.failed) "（这句没翻译成功）" else l.translation.ifEmpty { "…" },
                        fontSize = 18.sp, lineHeight = 25.sp, color = if (l.draft) AppColors.TextDim else AppColors.Text, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        if (lines.isNotEmpty() && !running) {
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                val title = "《${name.ifEmpty { "录音" }}》翻译"
                TextButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("翻译", FileExport.text(title, lines)))
                }) { Icon(Icons.Filled.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("复制") }
                TextButton(onClick = { share(context, title, FileExport.text(title, lines)) }) {
                    Icon(Icons.Filled.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("分享文字")
                }
                TextButton(onClick = { share(context, "$title（SRT 字幕）", FileExport.srt(lines, bilingual = true)) }) {
                    Icon(Icons.Filled.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("分享字幕")
                }
            }
        }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Text(
        label, fontSize = AppType.body, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) AppColors.Me else AppColors.TextDim,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) AppColors.Me.copy(alpha = 0.14f) else AppColors.Surface)
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

private fun displayName(context: Context, uri: Uri): String = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull() ?: uri.lastPathSegment.orEmpty()

private fun share(context: Context, subject: String, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "分享").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
