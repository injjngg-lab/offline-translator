package com.offlinetranslator.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.offlinetranslator.app.i18n.tr
import com.offlinetranslator.app.model.ModelManager
import com.offlinetranslator.app.update.AppUpdater
import com.offlinetranslator.app.update.UpdateRules
import com.offlinetranslator.app.update.UpdateState

/** App 内更新弹窗（R63）：有新版 → 现在更新 → 下载进度 → 系统安装页。一步一个按钮，不用懂技术 */
@Composable
fun UpdateDialog(models: ModelManager, busy: Boolean = false) {
    // 审查 U2：正在听、按着说话、处理或朗读时先不弹（弹出来会盖住对话），停下来再显示
    if (!AppUpdater.dialogVisible || busy) return
    val context = LocalContext.current
    val s = AppUpdater.state
    if (s is UpdateState.Idle || s is UpdateState.Checking) return
    val dismiss = { AppUpdater.dismiss(context) }

    fun openDownloadPage() {
        runCatching {
            context.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(AppUpdater.RELEASE_BASE + "offline-translator.apk"))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    val title: String
    val body: String
    var progress: Float? = null
    var confirm: Pair<String, () -> Unit>? = null
    var dismissText = tr("以后再说")
    when (s) {
        is UpdateState.Available -> {
            title = tr("有新版本")
            val meta = tr("版本 {0} · {1} · {2} MB", s.info.sha, s.info.builtAt, UpdateRules.sizeMb(s.info.size))
            if (s.mismatch) {
                body = meta + "\n\n" + tr("这一次需要先卸载旧版再安装（旧版安装包的签名和新版不同，系统不让直接覆盖）。卸载会删掉已下载的模型，装好后要重新下载；以后的更新都能在 App 里直接装，模型保留。")
                confirm = tr("打开下载页") to { openDownloadPage(); dismiss() }
            } else {
                body = meta + "\n\n" + tr("在 App 里下载后直接安装，已下载的模型和设置都会保留。")
                confirm = tr("现在更新") to { AppUpdater.startUpdate(context, models) }
            }
        }
        is UpdateState.Downloading -> {
            title = tr("正在下载新版本")
            body = s.status ?: tr("已下载 {0}%，下完会自动打开安装页", (s.progress * 100).toInt())
            progress = s.progress
            dismissText = tr("后台下载")
        }
        is UpdateState.Ready -> {
            title = tr("新版本已下载好")
            body = tr("点“安装”，在系统安装页再点一次“安装”即可。装好后重新打开 App。")
            confirm = tr("安装") to { AppUpdater.startUpdate(context, models) }
        }
        is UpdateState.NeedPermission -> {
            title = tr("需要允许安装")
            body = tr("第一次在 App 里更新，要在系统设置里打开“允许来自此来源的应用”，然后返回，会自动接着安装。")
            confirm = tr("去设置") to { AppUpdater.startUpdate(context, models) }
        }
        is UpdateState.UpToDate -> {
            title = tr("已是最新版")
            body = tr("当前版本 {0}", AppUpdater.installedName(context)) +
                (AppUpdater.lastRemote?.let { "\n" + tr("服务器上最新版 {0}（{1}）", it.sha, it.builtAt) } ?: "")
            dismissText = tr("好的")
        }
        is UpdateState.Failed -> {
            title = tr("更新没成功")
            body = s.message
            confirm = tr("打开下载页") to { openDownloadPage(); dismiss() }
            dismissText = tr("关闭")
        }
        else -> return
    }

    AlertDialog(
        onDismissRequest = dismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = AppColors.Surface,
        iconContentColor = AppColors.Primary,
        titleContentColor = AppColors.Text,
        textContentColor = AppColors.TextDim,
        icon = { Icon(Icons.Outlined.SystemUpdate, contentDescription = null, modifier = Modifier.size(32.dp)) },
        title = { Text(title, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(body, fontSize = AppType.body)
                progress?.let { p -> LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth()) }
            }
        },
        confirmButton = { confirm?.let { (label, action) -> Button(onClick = action) { FitText(label) } } },
        dismissButton = { TextButton(onClick = dismiss) { FitText(dismissText) } },
    )
}
