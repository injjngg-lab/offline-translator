package com.offlinetranslator.app.ui

import com.offlinetranslator.app.i18n.tr
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinetranslator.app.legal.LicenseEntry
import com.offlinetranslator.app.legal.LicenseIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 卡片统一圆角 */

/** 读取状态：加载中 / 成功 / 失败 */
private sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>
    data class Ready<T>(val value: T) : Loadable<T>
    data class Failed(val message: String) : Loadable<Nothing>
}

/** 从 assets 读取 UTF-8 文本（在 IO 线程调用） */
private fun readAssetText(context: Context, path: String): String =
    context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }

/**
 * 开源许可页：列出 App 使用的开源组件与模型（名称、用途、许可），点开查看许可全文。
 * 数据来自 assets/licenses/licenses.json，全文来自同目录下的 txt 文件。
 *
 * 与其他二级页面一样，调用方负责用 safeDrawingPadding 避开状态栏和导航栏。
 * 查看全文时按系统返回键回到列表；在列表页按返回由调用方处理。
 */
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val index by produceState<Loadable<List<LicenseEntry>>>(Loadable.Loading) {
        value = withContext(Dispatchers.IO) {
            runCatching { LicenseIndex.parse(readAssetText(context, LicenseIndex.INDEX_PATH)) }
                .fold({ Loadable.Ready(it) }, { Loadable.Failed(it.message ?: tr("读取许可列表失败")) })
        }
    }
    // 记住打开的是哪个文件，而不是整个对象，便于跨配置变更保存
    var openedFile by rememberSaveable { mutableStateOf<String?>(null) }
    val opened = (index as? Loadable.Ready)?.value?.firstOrNull { it.file == openedFile }

    BackHandler(enabled = opened != null) { openedFile = null }

    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        if (opened != null) {
            LicenseDetail(opened, onBack = { openedFile = null })
        } else {
            LicenseList(index, onBack = onBack, onOpen = { openedFile = it.file })
        }
    }
}

@Composable
private fun LicenseList(
    index: Loadable<List<LicenseEntry>>,
    onBack: () -> Unit,
    onOpen: (LicenseEntry) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("开源许可"), onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "privacy") { OnDeviceNotice() }
            when (index) {
                is Loadable.Loading -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = AppColors.Primary)
                    }
                }
                is Loadable.Failed -> item(key = "error") {
                    Text(index.message, color = AppColors.Danger, fontSize = 14.sp, modifier = Modifier.padding(vertical = 16.dp))
                }
                is Loadable.Ready -> {
                    item(key = "title") {
                        Text(
                            tr("开源组件与模型（{0}）", index.value.size),
                            color = AppColors.TextDim,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                        )
                    }
                    items(index.value, key = { it.file }) { entry ->
                        LicenseRow(entry, onClick = { onOpen(entry) })
                    }
                    item(key = "footer") {
                        Text(
                            tr("感谢以上项目的作者与贡献者。许可全文以英文原文为准。"),
                            color = AppColors.TextDim,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

/** 顶部说明卡片：强调识别、翻译、朗读均在本机完成 */
@Composable
private fun OnDeviceNotice() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceHigh),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(40.dp).background(AppColors.Accent.copy(alpha = 0.16f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = AppColors.Accent, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    tr("语音识别、翻译、朗读均在本机完成"),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    tr("语音只在本机识别，不会自动上传。为了生成精确记录，默认会存最近 10 段对话的整段录音，可在设置的“对话与录音”里关掉或一键删除。为了查问题，默认还会留最近 30 句录音、最近约 30 分钟的连续录音和对话页最近约 10 分钟的录屏，只在你点“上传诊断数据”时才发出，可在设置的“问题反馈”里关掉。只有在设置里主动开启“联网增强”后，要翻译的文字才会发送到你自己选择的服务商。"),
                    color = AppColors.TextDim,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            }
        }
    }
}

@Composable
private fun LicenseRow(entry: LicenseEntry, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = AppColors.Surface),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    entry.name,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry.usage.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(entry.usage, color = AppColors.TextDim, fontSize = 13.sp, lineHeight = 18.sp)
                }
                Spacer(Modifier.height(8.dp))
                LicenseChip(entry.license)
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = tr("查看许可全文"),
                tint = AppColors.TextDim,
            )
        }
    }
}

/** 许可名称标签 */
@Composable
private fun LicenseChip(license: String) {
    Text(
        license,
        color = AppColors.Accent,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .background(AppColors.Accent.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/** 单个组件的许可全文页 */
@Composable
private fun LicenseDetail(entry: LicenseEntry, onBack: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val text by produceState<Loadable<String>>(Loadable.Loading, entry.file) {
        value = withContext(Dispatchers.IO) {
            runCatching { readAssetText(context, LicenseIndex.assetPath(entry)) }
                .fold({ Loadable.Ready(it) }, { Loadable.Failed(tr("许可全文读取失败：{0}", it.message ?: entry.file)) })
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("许可全文"), onBack = onBack) {
            if (entry.url.isNotBlank()) {
                IconButton(onClick = { runCatching { uriHandler.openUri(entry.url) } }) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = tr("打开项目主页"), tint = AppColors.TextDim)
                }
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = CardShape,
                colors = CardDefaults.cardColors(containerColor = AppColors.SurfaceHigh),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        entry.name,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (entry.usage.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(entry.usage, color = AppColors.TextDim, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    LicenseChip(entry.license)
                    if (entry.url.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(entry.url, color = AppColors.Primary, fontSize = 12.sp)
                    }
                }
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = CardShape,
                colors = CardDefaults.cardColors(containerColor = AppColors.Surface),
            ) {
                Box(Modifier.padding(16.dp)) {
                    when (val t = text) {
                        is Loadable.Loading -> Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = AppColors.Primary)
                        }
                        is Loadable.Failed -> Text(t.message, color = AppColors.Danger, fontSize = 14.sp)
                        is Loadable.Ready -> SelectionContainer {
                            Text(
                                t.value,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}
