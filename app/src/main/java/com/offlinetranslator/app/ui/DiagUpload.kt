package com.offlinetranslator.app.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.Settings
import com.offlinetranslator.app.diag.DiagJournal
import com.offlinetranslator.app.diag.DiagPackage
import com.offlinetranslator.app.diag.DiagUploader
import com.offlinetranslator.app.diag.HistoryCleaner
import com.offlinetranslator.app.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设置 → 问题反馈：一键上传诊断数据（R71，D-001G）。
 * 点一下 → 可写一句想说明的问题（可不填）→ 上传。传完显示“已上传”；没有上传通道或失败时自动改用系统分享。
 */
@Composable
fun DiagUploadRows(context: Context, s: Settings, controller: ConversationController) {
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var keepAudio by remember { mutableStateOf(s.diagKeepAudio) }
    var screenRec by remember { mutableStateOf(s.diagScreenRecord) }

    fun send(shareOnly: Boolean) {
        busy = true; result = null; failed = false
        val n = note
        scope.launch {
            val built = withContext(Dispatchers.IO) { runCatching { DiagPackage.build(context.applicationContext, n, keepAudio, screenRec) } }
            val pkg = built.getOrNull()
            if (pkg == null) {
                busy = false; failed = true; result = tr("打包失败，请再试一次"); return@launch
            }
            if (shareOnly) {
                busy = false; dialog = false
                runCatching { context.startActivity(DiagUploader.shareIntent(context, pkg)) }
                return@launch
            }
            val r = withContext(Dispatchers.IO) { DiagUploader.upload(pkg) }
            busy = false
            when (r) {
                is DiagUploader.Result.Uploaded -> { dialog = false; note = ""; result = tr("已上传：%s").format(pkg.summary) }
                is DiagUploader.Result.Failed -> { failed = true; result = r.reason }
                DiagUploader.Result.NoChannel -> {
                    dialog = false
                    runCatching { context.startActivity(DiagUploader.shareIntent(context, pkg)) }
                }
            }
        }
    }

    SettingRow(
        title = tr("上传诊断数据"),
        subtitle = result ?: tr("把最近的对话记录、各步耗时、闪退记录、运行日志加密后传给开发者分析，不用截图"),
        icon = Icons.Outlined.CloudUpload,
        onClick = { if (!busy) { result = null; failed = false; dialog = true } },
    ) {
        when {
            busy && !dialog -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            result != null && !failed -> StatusBadge(tr("已上传"), AppColors.Success, Icons.Outlined.Check)
            result != null && failed -> Icon(Icons.Outlined.ErrorOutline, null, tint = AppColors.Danger, modifier = Modifier.size(20.dp))
        }
    }
    RowDivider()
    SwitchRow(
        title = tr("附带最近录音"),
        subtitle = if (keepAudio) tr("本机只留最近 30 句录音，上传时一起带上，方便查听错") else tr("不留录音，上传时只带文字"),
        icon = Icons.Outlined.Mic,
        checked = keepAudio,
        onCheckedChange = {
            keepAudio = it; s.diagKeepAudio = it
            com.offlinetranslator.app.audio.CaptureDiag.rawEnabled = it
            if (!it) Thread({ runCatching {
                DiagJournal.audioDir()?.listFiles()?.forEach { f -> f.delete() }
                com.offlinetranslator.app.diag.RawAudio.dir()?.listFiles()?.forEach { f -> f.delete() }
                com.offlinetranslator.app.diag.AmpAudio.dir()?.listFiles()?.forEach { f -> f.delete() }
            } }, "diag-clear").start()
        },
    )
    RowDivider()
    SwitchRow(
        title = tr("附带对话页录屏"),
        subtitle = if (screenRec) tr("只录本 App 对话页最近约 10 分钟的画面（不录别的软件、通知和系统界面），上传时一起带上，方便查出字和闪烁")
        else tr("不录屏"),
        icon = Icons.Outlined.Videocam,
        checked = screenRec,
        onCheckedChange = {
            screenRec = it; s.diagScreenRecord = it
            if (!it) {
                com.offlinetranslator.app.diag.ScreenRecorder.stop()
                Thread({ runCatching { java.io.File(context.cacheDir, com.offlinetranslator.app.diag.ScreenRecorder.DIR).listFiles()?.forEach { f -> f.delete() } } }, "diag-clear-screen").start()
            }
        },
    )
    RowDivider()
    SettingRow(
        title = tr("分享诊断包"),
        subtitle = tr("上传不了时，用微信、邮件等发给开发者（已加密）"),
        icon = Icons.Outlined.Share,
        onClick = { if (!busy) send(shareOnly = true) },
    )
    RowDivider()
    ClearDataRow(context, controller, enabled = !busy) { result = null; failed = false }

    if (dialog) {
        AlertDialog(
            onDismissRequest = { if (!busy) dialog = false },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.Text,
            title = { Text(tr("上传诊断数据")) },
            text = {
                Column {
                    Text(tr("想说明哪里不对可以写一句（可不填），比如“刚才第三句译错了”"), color = AppColors.TextDim)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = note, onValueChange = { note = it.take(500) },
                        modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5,
                        placeholder = { Text(tr("可不填")) },
                    )
                    if (failed && result != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(result!!, color = AppColors.Danger)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { send(shareOnly = false) }, enabled = !busy) {
                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(tr("上传"))
                }
            },
            dismissButton = {
                if (failed) TextButton(onClick = { send(shareOnly = true) }, enabled = !busy) { FitText(tr("改用分享")) }
                else TextButton(onClick = { dialog = false }, enabled = !busy) { FitText(tr("取消")) }
            },
        )
    }
}

/**
 * “清除历史和诊断数据”（R92）：上传完点一下，下次上传的就只有这之后的内容，一包对应一次使用。
 * 删了找不回来，先弹确认写清删什么、不动什么；清的时候弹窗不能关（要先等手上那句停下）。
 */
@Composable
private fun ClearDataRow(context: Context, controller: ConversationController, enabled: Boolean, onCleared: () -> Unit) {
    val scope = rememberCoroutineScope()
    var ask by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<Boolean?>(null) }
    var sessions by remember { mutableStateOf(0) }
    var stars by remember { mutableStateOf(0) }

    SettingRow(
        title = tr("清除历史和诊断数据"),
        subtitle = when (done) {
            true -> tr("清好了，下次上传只有这之后的内容")
            false -> tr("有些文件没删掉，请再点一次")
            null -> tr("上传完清一下，下次上传的就只有之后的内容，不会混在一起")
        },
        icon = Icons.Outlined.DeleteSweep,
        iconTint = AppColors.Danger,
        enabled = enabled,
        onClick = {
            if (enabled && !clearing) scope.launch {
                sessions = runCatching { controller.historyStore.listSessions().size }.getOrDefault(0)
                stars = runCatching { controller.historyStore.favorites().size }.getOrDefault(0)
                done = null; ask = true
            }
        },
    ) {
        if (done == true) StatusBadge(tr("已清除"), AppColors.Success, Icons.Outlined.Check)
    }

    if (ask) {
        AlertDialog(
            onDismissRequest = { if (!clearing) ask = false },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.Text,
            title = { Text(tr("清除历史和诊断数据？")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(tr("删掉后找不回来。会删除："))
                    Spacer(Modifier.height(6.dp))
                    Text("• " + tr("全部对话记录：{0} 段，其中收藏的 {1} 句也会删掉", sessions, stars))
                    Text("• " + tr("诊断用的录音、录屏、运行记录和闪退记录"))
                    Text("• " + tr("拍照翻译的临时照片"))
                    Spacer(Modifier.height(10.dp))
                    Text(tr("模型、设置、词表和常用句不动，已经上传的诊断包也不受影响。正在听或正在出字幕的会先停下。"), color = AppColors.TextDim)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !clearing,
                    onClick = {
                        clearing = true
                        scope.launch {
                            val ok = runCatching { HistoryCleaner.clear(context, controller) }.getOrDefault(false)
                            clearing = false; ask = false; done = ok
                            onCleared()
                        }
                    },
                ) {
                    if (clearing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text(tr("清除"), color = AppColors.Danger)
                }
            },
            dismissButton = { TextButton(onClick = { ask = false }, enabled = !clearing) { FitText(tr("取消")) } },
        )
    }
}

/**
 * 设置 → 问题反馈：一键真机自测（排查清单第十节 M1）。用内置录音按当前这对语言你一句我一句说约 1 分半，
 * 量这台手机上的速度、发热、耗电；结果显示在这里，可一键上传（只带结果和机型、系统、芯片，不带对话、录音、设置）。
 */
@Composable
fun SelfTestRows(context: Context, s: Settings, controller: ConversationController) {
    val st by com.offlinetranslator.app.diag.SelfTest.state.collectAsState()
    val ok = remember(s.myLang, s.partnerLang) { com.offlinetranslator.app.diag.SelfTest.available(context, s.myLang, s.partnerLang) }
    var ask by remember { mutableStateOf(false) }
    when (val v = st) {
        is com.offlinetranslator.app.diag.SelfTest.State.Running -> SettingRow(
            title = tr("一键自测（进行中）"),
            subtitle = v.text + "  " + (v.frac * 100).toInt() + "%",
            icon = Icons.Outlined.Speed,
            onClick = { com.offlinetranslator.app.diag.SelfTest.cancel() },
        ) { Text(tr("停止"), color = AppColors.Danger) }
        is com.offlinetranslator.app.diag.SelfTest.State.Done -> {
            SettingRow(
                title = tr("一键自测结果"),
                subtitle = com.offlinetranslator.app.diag.SelfTest.summary(v.result).joinToString("\n"),
                icon = Icons.Outlined.Speed,
                onClick = { if (ok) ask = true },
            ) { Text(tr("再测"), color = AppColors.Primary) }
            RowDivider()
            SettingRow(
                title = tr("上传自测结果"),
                subtitle = v.upload ?: tr("只传这次的数字和机型、系统版本，不带对话、录音和设置"),
                icon = Icons.Outlined.CloudUpload,
                onClick = { com.offlinetranslator.app.diag.SelfTest.upload(context) },
            ) {
                if (v.upload != null && !v.uploadFailed && v.upload != tr("正在上传…")) StatusBadge(tr("已上传"), AppColors.Success, Icons.Outlined.Check)
            }
        }
        else -> SettingRow(
            title = tr("一键自测"),
            subtitle = (v as? com.offlinetranslator.app.diag.SelfTest.State.Failed)?.reason
                ?: if (ok) tr("用内置录音模拟对话约 2 分钟，量这台手机上的速度、发热和耗电") else tr("当前这两种语言还没有内置录音"),
            icon = Icons.Outlined.Speed,
            enabled = ok,
            onClick = { ask = true },
        )
    }
    if (ask) {
        AlertDialog(
            onDismissRequest = { ask = false },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.TextDim,
            title = { Text(tr("开始一键自测？")) },
            text = { Text(tr("约 2 分钟。会清空当前对话页（已有记录照常保存），用内置录音你一句我一句地说，测完自动删掉这段测试记录。耗电数字拔掉充电器测才准。"), fontSize = AppType.body) },
            confirmButton = {
                TextButton(onClick = { ask = false; com.offlinetranslator.app.diag.SelfTest.start(context, controller, s) }) { FitText(tr("开始")) }
            },
            dismissButton = { TextButton(onClick = { ask = false }) { FitText(tr("取消")) } },
        )
    }
}
