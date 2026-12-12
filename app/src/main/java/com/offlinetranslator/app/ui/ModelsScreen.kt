package com.offlinetranslator.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.model.ModelCatalog
import com.offlinetranslator.app.model.ModelPack
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun ModelsScreen(controller: ConversationController, onBack: () -> Unit) {
    val settings = controller.settings
    val models = controller.models
    val scope = rememberCoroutineScope()
    val progress = remember { mutableStateMapOf<String, Float>() }
    val errors = remember { mutableStateMapOf<String, String>() }
    val jobs = remember { HashMap<String, Job>() }
    var refresh by remember { mutableStateOf(0) }

    val needed = remember(refresh) {
        ModelCatalog.packsFor(listOf(settings.myLang, settings.partnerLang), settings.mtModelUrl).map { it.id }.toSet()
    }
    val all = remember(refresh) { ModelCatalog.allPacks(settings.mtModelUrl) }
    val mtPack = all.first { it.id == "mt" }

    fun start(pack: ModelPack) {
        if (jobs[pack.id]?.isActive == true) return
        errors.remove(pack.id)
        progress[pack.id] = 0f
        jobs[pack.id] = scope.launch {
            try {
                models.install(pack) { p -> progress[pack.id] = p }
            } catch (e: Exception) {
                errors[pack.id] = e.message ?: "下载失败"
            } finally {
                progress.remove(pack.id)
                refresh++
            }
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            progress[mtPack.id] = 0f
            jobs[mtPack.id] = scope.launch {
                try {
                    models.importMtModel(uri, mtPack) { p -> progress[mtPack.id] = p }
                } catch (e: Exception) {
                    errors[mtPack.id] = e.message ?: "导入失败"
                } finally {
                    progress.remove(mtPack.id); refresh++
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
    ScreenHeader("模型管理", onBack = onBack) {
        TextButton(onClick = onBack) { Text("返回对话") }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text(
            "当前语言：我说${settings.myLang.label}，对方说${settings.partnerLang.label}。标“需要”的模型都装好后即可完全离线使用。建议连 Wi-Fi 下载。",
            fontSize = 13.sp, color = Color.LightGray,
        )
        Row(Modifier.padding(vertical = 8.dp)) {
            Button(onClick = { all.filter { it.id in needed && !models.isInstalled(it) }.forEach { start(it) } }) {
                Text("一键下载所需模型")
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(all, key = { it.id }) { pack ->
                val installed = remember(refresh) { models.isInstalled(pack) }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(pack.title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            if (installed) Text("✓ 已就绪", color = Color(0xFF4ADE80), fontSize = 12.sp)
                            else if (pack.id in needed) Text("需要", color = Color(0xFFFFB74D), fontSize = 12.sp)
                        }
                        Text(
                            if (installed) "已安装（约 ${models.installedSizeMb(pack)} MB）" else "未安装，约 ${pack.approxMb} MB",
                            fontSize = 12.sp, color = Color.LightGray,
                        )
                        if (pack.note.isNotBlank()) Text(pack.note, fontSize = 12.sp, color = Color.Gray)
                        progress[pack.id]?.let {
                            LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                        }
                        errors[pack.id]?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 12.sp) }
                        Row {
                            if (progress.containsKey(pack.id)) {
                                OutlinedButton(onClick = { jobs[pack.id]?.cancel() }) { Text("暂停") }
                            } else if (!installed) {
                                Button(onClick = { start(pack) }) { Text("下载") }
                            } else {
                                OutlinedButton(onClick = { models.delete(pack); refresh++ }) { Text("删除") }
                            }
                            if (pack.id == "mt" && !progress.containsKey(pack.id)) {
                                Spacer(Modifier.width(8.dp))
                                OutlinedButton(onClick = { importer.launch(arrayOf("*/*")) }) { Text("从手机导入") }
                            }
                        }
                    }
                }
            }
            item {
                Text(
                    "泰语朗读使用手机系统自带的朗读引擎。如果泰语念不出来，请在手机设置里搜索“文字转语音”，下载泰语语音包。",
                    fontSize = 12.sp, color = Color.Gray, modifier = Modifier.padding(vertical = 12.dp),
                )
            }
        }
    }
}
}
