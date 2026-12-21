package com.offlinetranslator.app.ui

import com.offlinetranslator.app.i18n.tr
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinetranslator.app.core.CaptureProbe
import com.offlinetranslator.app.media.CaptureService
import com.offlinetranslator.app.media.PlaybackCapture
import com.offlinetranslator.app.media.ProjectionRequestActivity

/**
 * “检测其他软件能不能被录”（R55 实时字幕，V0）：用户点“开始”同意录制后，逐个选软件 → 切过去放一段 → 回来看结果。
 * 结果存在本机，能一键复制发给我们（决定实时字幕对哪些软件直接可用、哪些要走“外放 + 麦克风”）。
 */
@Composable
fun CaptureProbeScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val st by CaptureService.state.collectAsState()
    var refresh by remember { mutableIntStateOf(0) }
    val results = remember(refresh, st.app, st.active) { CaptureService.results(context).associateBy { it.app } }
    var custom by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf(false) }
    // 回到这一页时结束当前软件的检测并记下结果（用户切去别的软件放完再回来）
    LaunchedEffect(Unit) { CaptureService.finishProbe(); refresh++ }
    fun leave() { CaptureService.finishProbe(); CaptureService.stop(context); onBack() }
    BackHandler { leave() }

    Column(Modifier.fillMaxSize().background(AppColors.Background)) {
        ScreenHeader(tr("检测其他软件能不能被录"), onBack = { leave() })
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(
                tr("实时字幕要录下其他软件放出来的声音。有些软件（比如带版权保护的音乐、影视软件）会禁止被录，录到的只是静音；通话和用听筒放的语音系统也不让录。这里帮你逐个试一下你常用的软件，结果只存在本机。"),
                fontSize = AppType.caption, lineHeight = 18.sp, color = AppColors.TextDim,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            if (!PlaybackCapture.supported) {
                Text(tr("安卓 10 以下不支持录制其他软件的声音。"), fontSize = AppType.body, color = AppColors.Danger)
                return@Column
            }
            SettingsGroup(tr("第一步"), footer = if (Build.VERSION.SDK_INT >= 34) tr("系统会问“共享整个屏幕还是单个应用”，请选“整个屏幕”。只录声音，不录画面。") else null) {
                if (!st.active) {
                    SettingRow(
                        title = tr("开始录制"),
                        subtitle = when {
                            ProjectionRequestActivity.lastDenied -> tr("刚才没有同意，再点一次")
                            st.error != null -> tr("上次停止：{0}", st.error)
                            else -> tr("会弹出系统的“开始录制/投屏”提示，点“立即开始”")
                        },
                        icon = Icons.Outlined.PlayArrow,
                        onClick = { ProjectionRequestActivity.start(context, excludeSelf = true) },
                    )
                } else {
                    SettingRow(
                        title = tr("录制中"),
                        subtitle = tr("当前音量 {0} dB · ", "%.0f".format(st.levelDb)) + (if (st.playing) tr("系统显示有声音在播放") else tr("现在没有声音在播放")),
                        icon = Icons.Outlined.GraphicEq,
                        iconTint = AppColors.Success,
                    ) {
                        TextButton(onClick = { CaptureService.finishProbe(); CaptureService.stop(context) }) {
                            Text(tr("停止"), color = AppColors.Danger)
                        }
                    }
                }
            }
            SettingsGroup(
                tr("第二步：选一个软件，切过去播放 5 秒以上，再回来"),
                footer = tr("听到声音就算“能录”；系统显示在播放、但录到的一直是静音就算“禁止被录”。微信语音消息请分别试外放和听筒（靠近耳朵）两种。"),
            ) {
                val apps = (CaptureProbe.COMMON_APPS + results.keys.filter { it !in CaptureProbe.COMMON_APPS }).distinct()
                apps.forEachIndexed { i, app ->
                    if (i > 0) RowDivider()
                    val testing = st.app == app
                    val r = results[app]
                    val v = if (testing) st.verdict else r?.verdict ?: CaptureProbe.Verdict.UNTESTED
                    SettingRow(
                        title = tr(app),
                        subtitle = if (testing) tr("正在检测：现在切到「{0}」播放，放完回到这里", tr(app)) else tr(v.label),
                        icon = when (v) {
                            CaptureProbe.Verdict.HEARD -> Icons.Outlined.CheckCircle
                            CaptureProbe.Verdict.SILENT -> Icons.Outlined.ErrorOutline
                            else -> Icons.AutoMirrored.Outlined.HelpOutline
                        },
                        iconTint = when (v) {
                            CaptureProbe.Verdict.HEARD -> AppColors.Success
                            CaptureProbe.Verdict.SILENT -> AppColors.Danger
                            else -> AppColors.TextDim
                        },
                        enabled = st.active,
                        onClick = { if (st.active) CaptureService.beginProbe(context, app) },
                    )
                }
                RowDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = custom, onValueChange = { custom = it.take(30) },
                        label = { Text(tr("其他软件名字")) }, singleLine = true,
                        modifier = Modifier.weight(1f), colors = appFieldColors(),
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        enabled = st.active && custom.isNotBlank(),
                        onClick = { CaptureService.beginProbe(context, custom.trim()); custom = "" },
                    ) { Text(tr("检测")) }
                }
            }
            if (results.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        clipboard.setText(AnnotatedString(CaptureProbe.report(results.values, "${Build.MANUFACTURER} ${Build.MODEL} 安卓 ${Build.VERSION.RELEASE}")))  // i18n:skip 报告发给开发看，保持中文
                        copied = true
                    }) {
                        androidx.compose.material3.Icon(Icons.Outlined.ContentCopy, null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (copied) tr("已复制") else tr("复制结果"))
                    }
                    TextButton(onClick = { CaptureService.clearResults(context); refresh++ }) {
                        Text(tr("清空"), color = AppColors.TextDim)
                    }
                }
                Text(
                    tr("复制后发给我们：能录的软件实时字幕直接可用；禁止被录的，字幕会改用“外放 + 麦克风”。"),
                    fontSize = AppType.caption, color = AppColors.TextDim, fontWeight = FontWeight.Normal,
                )
            }
        }
    }
}
