package com.offlinetranslator.app.ui

import com.offlinetranslator.app.i18n.tr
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import kotlinx.coroutines.channels.trySendBlocking

/** 文件翻译边解码边识别时，切好还没识别的句子最多攒几句（每句最长 12 秒，几十句也就几十 MB 以内） */
private const val PIECE_QUEUE = 24

/**
 * F6 翻译录音/视频文件（12-20）：选一个文件（或从别的 App 分享进来），整段切句 → 逐句识别 → 翻译，边做边显示；
 * 做完可复制、分享双语文字或 SRT 字幕。复用对话的识别模型、翻译链路（离线为主，联网增强打开时联网优先）。
 * 声音只在本机处理。离开这一页就停。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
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
    // R60（用户 12-21：更注重准确和上下文；“做成两个选项好了”）：默认准确，可切快速
    var accurate by remember { mutableStateOf(true) }
    var uri by remember { mutableStateOf(initialUri) }
    var name by remember { mutableStateOf("") }
    val lines = remember { mutableStateListOf<FileLine>() }
    var phase by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }
    // 正在识别翻译时屏幕不灭（长录音要十几分钟；App 不再全程常亮，见 MainActivity）
    val hostView = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(running) {
        hostView.keepScreenOn = running
        onDispose { hostView.keepScreenOn = false }
    }
    var job by remember { mutableStateOf<Job?>(null) }
    val listState = rememberLazyListState()

    fun start(u: Uri) {
        job?.cancel()
        lines.clear(); error = null; running = true; progress = 0f
        name = displayName(context, u)
        job = scope.launch {
            // 审查 A8：取消要看这个任务自己（原来读的是外面的 job，再分享一个文件进来时指向新任务，旧任务的解码停不下来）
            val me = coroutineContext[Job]
            val t0 = System.currentTimeMillis()
            try {
                if (controller.vadModelPath() == null) throw java.io.IOException(tr("请先到“模型管理”下载说话检测模型"))
                // 没有翻译模型、也没开联网：先说清楚，别等每句都“没翻译成功”
                if (!controller.canTranslateOffline() && !controller.settings.onlineEnabled) {
                    throw java.io.IOException(tr("还没下载离线翻译模型，请先打开 App 到“模型管理”下载"))
                }
                phase = tr("正在读取声音…")
                // 审查遗留 C8：边解码边切句边识别翻译——解出一块就喂说话检测，切出一句就交给后面识别翻译，
                // 整段声音不落在内存里（以前 1–2 小时的录音要先整段解完，占几百 MB，解完才开始出字）。
                // 排队最多攒 [PIECE_QUEUE] 句，识别翻译跟不上时解码自己停下来等。
                val pieceQueue = kotlinx.coroutines.channels.Channel<FileSegmenter.Piece>(PIECE_QUEUE)
                var streamed: AudioFileDecoder.Streamed? = null
                // 进度：文件读到哪了（0..1）、已经解出多少秒，用来估录音总长（解完前不知道总共几句）
                var readFrac = 0f
                var readSec = 0.0
                val producer = launch(Dispatchers.IO) {
                    try {
                        FileSegmenter.Streaming(controller.newVad()).use { seg ->
                            streamed = AudioFileDecoder.stream(context, u, onProgress = { f -> readFrac = f },
                                cancelled = { me?.isActive == false }) { chunk ->
                                readSec += chunk.size / AudioFileDecoder.TARGET_RATE.toDouble()
                                // 排队满了就在这里等（解码跟着停）；任务取消时队列被取消，这里马上返回
                                for (piece in seg.accept(chunk)) pieceQueue.trySendBlocking(piece)
                            }
                            for (piece in seg.finish()) pieceQueue.send(piece)
                        }
                        pieceQueue.close()
                    } catch (e: Throwable) {
                        pieceQueue.close(e)
                    }
                }
                // R60（用户 12-21“做成两个选项好了”）：准确 = 高质量识别 + 混元带前几句上文；快速 = 当前档位的快识别和翻译（能带上文的模型照样带）。
                // 不做“初稿 + 后台精修”两遍
                val label = if (accurate) tr("准确") else tr("快速")
                var n = 0
                // C7 第 2 项（12-27）：识别跑在翻译前面，最多先认好 3 句（识别和翻译各用各的核，录音越长省得越多）；
                // 翻译仍一句接一句、带前几句上文，结果和原来一样。句子从边解码边切的队列里来（C8）
                val heard = kotlinx.coroutines.channels.Channel<Triple<FileSegmenter.Piece, Lang, String>>(3)
                try { kotlinx.coroutines.coroutineScope {
                  launch(Dispatchers.Default) {
                    try {
                        for (p in pieceQueue) {
                            val (l, t) = controller.recognizeClip(spoken, p.samples, accurate)
                            heard.send(Triple(p, l, t))
                        }
                    } finally { heard.close() }
                  }
                  for ((p, lang, text) in heard) {
                    n++
                    phase = tr("{0}：识别、翻译第 {1} 句（录音第 {2}）", label, n, FilePlan.clock(p.start.toLong()))
                    val total = streamed?.sourceSeconds ?: if (readFrac > 0.01f) readSec / readFrac else 0.0
                    if (total > 0) progress = (p.start / total).toFloat().coerceIn(0f, 0.99f)
                    if (text.isBlank()) continue
                    val to = if (lang == my) partner else my
                    val idx = lines.size
                    val history = FilePlan.history(lines)
                    lines.add(FileLine(p.start, p.end, lang, text))
                    val tr = try {
                        controller.translateDetached(text, lang, to, history, accurate) { part ->
                            if (idx < lines.size) lines[idx] = lines[idx].copy(translation = part)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        null
                    }
                    if (idx < lines.size) lines[idx] = lines[idx].copy(translation = tr.orEmpty(), failed = tr.isNullOrBlank())
                  }
                } } finally {
                    // 停止、出错时让解码那边别再往队列里塞、马上收尾
                    pieceQueue.cancel()
                }
                producer.join()
                if (n == 0) throw java.io.IOException(tr("文件里没有听到说话声"))
                val audioSec = streamed?.decodedSeconds ?: 0.0
                val truncated = streamed?.truncated == true
                val used = (System.currentTimeMillis() - t0) / 1000
                val head = if (truncated) tr("完成（文件太长，只翻了前 {0} 分钟）", AudioFileDecoder.STREAM_MAX_SECONDS / 60) else tr("完成，共 {0} 句", lines.size)
                phase = tr("{0} · 录音 {1}，用时 {2}", head, FilePlan.clock(audioSec.toLong()), FilePlan.clock(used))
                progress = 1f
            } catch (e: CancellationException) {
                // 又选了一个新文件时旧任务才收尾：界面已经归新任务管，旧任务不再改状态
                if (job === me) phase = tr("已停止")
            } catch (e: OutOfMemoryError) {
                if (job === me) error = tr("文件太长，手机内存不够，请剪短一些再试")
            } catch (e: Throwable) {
                if (job === me) error = e.message?.takeIf { com.offlinetranslator.app.i18n.L10n.looksFriendly(it) } ?: tr("处理失败，请换个文件试试")
            } finally {
                if (job === me) running = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) { uri = u; start(u) } }
    LaunchedEffect(initialUri) { initialUri?.let { uri = it; start(it) } }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }
    LaunchedEffect(lines.size) { if (running && lines.isNotEmpty()) listState.animateScrollToItem(lines.size - 1) }

    Column(Modifier.fillMaxSize().background(AppColors.Background)) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("返回"), tint = AppColors.Text) }
            Column(Modifier.weight(1f)) {
                Text(tr("翻译录音/视频"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
                if (name.isNotEmpty()) Text(name, fontSize = AppType.caption, color = AppColors.TextDim, maxLines = 1)
            }
        }
        FirstUseTip("file", tr("选一个录音或视频文件，离线整段翻译出来，带上下文更准"))
        // 分屏、大字体时这一块自己能滚动（以前“选择文件”按钮被压扁）；有结果后最多占不到一半，留给译文
        val half = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.45f).dp
        Column(
            (if (lines.isEmpty()) Modifier.weight(1f) else Modifier.heightIn(max = half))
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(tr("录音里说的是"), fontSize = AppType.caption, color = AppColors.TextDim)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(partner.label, spoken == partner, !running) { spoken = partner }
                Choice(my.label, spoken == my, !running) { spoken = my }
                if (canAuto) Choice(tr("两种都有"), spoken == null, !running) { spoken = null }
            }
            Text(tr("翻译方式"), fontSize = AppType.caption, color = AppColors.TextDim)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(tr("准确"), accurate, !running) { accurate = true }
                Choice(tr("快速"), !accurate, !running) { accurate = false }
            }
            Text(
                if (accurate) tr("用更准的识别和翻译模型，慢一些")
                else tr("用快模型，几分钟出结果，准确度差一些"),
                fontSize = AppType.caption, color = AppColors.TextDim,
            )
            if (accurate && spoken != null && !controller.hasAccurateAsr(spoken!!)) {
                Text(tr("提示：到“模型管理”下载高质量档的{0}识别模型，识别会更准", spoken!!.label), fontSize = AppType.caption, color = AppColors.TextDim)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { picker.launch(arrayOf("audio/*", "video/*")) }, enabled = !running) {
                    Icon(Icons.Filled.AudioFile, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(if (uri == null) tr("选择文件") else tr("换一个文件"))
                }
                if (running) OutlinedButton(onClick = { job?.cancel() }) { FitText(tr("停止")) }
                else if (uri != null) TextButton(onClick = { uri?.let { start(it) } }) { FitText(tr("重新翻译")) }
            }
            if (lines.isEmpty() && uri == null) {
                Text(
                    tr("支持手机里的录音、音乐和视频文件（mp3、m4a、wav、mp4 等），也可以在别的 App 里把文件“分享”给本 App。\n整段切成一句一句识别再翻译，只在手机上处理，不上传。微信语音条格式系统解不了，暂不支持。"),
                    fontSize = AppType.body, lineHeight = 21.sp, color = AppColors.TextDim, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
        }
        // 进度和出错提示放在滚动区外面，一直看得见
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (phase.isNotEmpty() || running) {
                Text(phase, fontSize = AppType.caption, color = AppColors.TextDim)
                progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
            }
            error?.let { Text(it, fontSize = AppType.body, color = AppColors.Danger) }
        }
        if (lines.isNotEmpty()) LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            items(lines.size) { i ->
                val l = lines[i]
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AppColors.Surface).padding(12.dp)) {
                    Text(FileExport.clock(l.start, false) + " · " + l.lang.label, fontSize = AppType.caption, color = AppColors.TextDim)
                    Text(l.source, fontSize = AppType.body, color = AppColors.TextDim, modifier = Modifier.padding(top = 2.dp))
                    Text(
                        if (l.failed) tr("（这句没翻译成功）") else l.translation.ifEmpty { "…" },
                        fontSize = 18.sp, lineHeight = 25.sp, color = AppColors.Text, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        if (lines.isNotEmpty() && !running) {
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                val title = tr("《{0}》翻译", name.ifEmpty { tr("录音") })
                TextButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText(tr("翻译"), FileExport.text(title, lines)))
                }) { Icon(Icons.Filled.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(tr("复制")) }
                TextButton(onClick = { share(context, title, FileExport.text(title, lines)) }) {
                    Icon(Icons.Filled.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(tr("分享文字"))
                }
                TextButton(onClick = { share(context, tr("{0}（SRT 字幕）", title), FileExport.srt(lines, bilingual = true)) }) {
                    Icon(Icons.Filled.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(tr("分享字幕"))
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
    context.startActivity(Intent.createChooser(send, tr("分享")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
