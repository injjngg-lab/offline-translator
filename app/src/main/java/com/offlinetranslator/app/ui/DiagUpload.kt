package com.offlinetranslator.app.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.offlinetranslator.app.core.Settings
import com.offlinetranslator.app.diag.DiagJournal
import com.offlinetranslator.app.diag.DiagPackage
import com.offlinetranslator.app.diag.DiagUploader
import com.offlinetranslator.app.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设置 → 问题反馈：一键上传诊断数据（R71，D-001G）。
 * 点一下 → 可写一句想说明的问题（可不填）→ 上传。传完显示“已上传”；没有上传通道或失败时自动改用系统分享。
 */
@Composable
fun DiagUploadRows(context: Context, s: Settings) {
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
                if (failed) TextButton(onClick = { send(shareOnly = true) }, enabled = !busy) { Text(tr("改用分享")) }
                else TextButton(onClick = { dialog = false }, enabled = !busy) { Text(tr("取消")) }
            },
        )
    }
}
