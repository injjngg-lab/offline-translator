package com.offlinetranslator.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import com.offlinetranslator.app.diag.CrashLog
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.LlmProviders
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(controller: ConversationController, onBack: () -> Unit) {
    val s = controller.settings
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var online by remember { mutableStateOf(s.onlineEnabled) }
    var providerId by remember { mutableStateOf(s.providerId) }
    var baseUrl by remember(providerId) { mutableStateOf(s.baseUrl(providerId)) }
    var model by remember(providerId) { mutableStateOf(s.model(providerId)) }
    var apiKey by remember(providerId) { mutableStateOf(s.apiKey(providerId)) }
    var timeout by remember { mutableFloatStateOf(s.onlineTimeoutMs / 1000f) }
    var silence by remember { mutableFloatStateOf(s.silenceSeconds) }
    var speed by remember { mutableFloatStateOf(s.ttsSpeed) }
    var speak by remember { mutableStateOf(s.speakEnabled) }
    var autoSwitch by remember { mutableStateOf(s.autoSwitch) }
    var mirror by remember { mutableStateOf(s.githubMirror) }
    var mtUrl by remember { mutableStateOf(s.mtModelUrl) }
    var threads by remember { mutableFloatStateOf(s.threads.toFloat()) }
    var copied by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var providerMenu by remember { mutableStateOf(false) }

    fun saveProvider() {
        s.providerId = providerId
        s.setBaseUrl(providerId, baseUrl)
        s.setModel(providerId, model)
        s.setApiKey(providerId, apiKey)
    }

    fun saveAll() {
        saveProvider()
        s.onlineEnabled = online
        s.onlineTimeoutMs = (timeout * 1000).toLong()
        s.silenceSeconds = silence
        s.ttsSpeed = speed
        s.speakEnabled = speak
        s.autoSwitch = autoSwitch
        s.githubMirror = mirror
        s.mtModelUrl = mtUrl
        s.threads = threads.toInt()
        controller.onLanguagesChanged()
        onBack()
    }
    // 系统返回键/手势也会保存，不会丢掉改动
    BackHandler { saveAll() }

    Column(Modifier.fillMaxSize()) {
    ScreenHeader("设置", onBack = { saveAll() }) {
        TextButton(onClick = { saveAll() }) { Text("完成") }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
        Section("对话")
        Toggle("朗读译文", speak) { speak = it }
        Toggle("一方说完后自动切换到另一方", autoSwitch) { autoSwitch = it }
        Text("停顿多久算一句话说完：%.1f 秒".format(silence))
        Text("太短容易把一句话切断，太长会感觉反应慢", fontSize = 12.sp, color = Color.Gray)
        Slider(value = silence, onValueChange = { silence = it }, valueRange = 0.3f..2.0f)
        Text("朗读语速：%.1f 倍".format(speed))
        Slider(value = speed, onValueChange = { speed = it }, valueRange = 0.6f..1.6f)

        Section("联网大模型（可选）")
        Toggle("联网时用大模型翻译（失败自动退回离线）", online) { online = it }
        Box0 {
            OutlinedButton(onClick = { providerMenu = true }) {
                val p = LlmProviders.byId(providerId)
                Text("${p.region} · ${p.name}")
            }
            DropdownMenu(expanded = providerMenu, onDismissRequest = { providerMenu = false }) {
                LlmProviders.all.forEach { p ->
                    DropdownMenuItem(text = { Text("${p.region} · ${p.name}") }, onClick = {
                        saveProvider(); providerId = p.id; providerMenu = false
                    })
                }
            }
        }
        OutlinedTextField(baseUrl, { baseUrl = it }, Modifier.fillMaxWidth(), label = { Text("接口地址") }, singleLine = true)
        OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), label = { Text("模型名称") }, singleLine = true)
        OutlinedTextField(
            apiKey, { apiKey = it }, Modifier.fillMaxWidth(), label = { Text("API 密钥（只加密保存在本机）") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        Text("等待联网结果最多 %.1f 秒".format(timeout))
        Slider(value = timeout, onValueChange = { timeout = it }, valueRange = 1f..6f)
        Button(onClick = {
            saveProvider()
            testResult = "测试中…"
            scope.launch {
                testResult = runCatching { "成功：" + controller.testOnline() }.getOrElse { "失败：" + (it.message ?: "未知错误") }
            }
        }) { Text("测试连接") }
        testResult?.let { Text(it, fontSize = 13.sp) }

        Section("模型下载")
        OutlinedTextField(
            mirror, { mirror = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("GitHub 下载加速前缀（国内可选，留空直连）") },
        )
        OutlinedTextField(mtUrl, { mtUrl = it }, Modifier.fillMaxWidth(), label = { Text("离线翻译模型下载地址") })

        Section("性能")
        Text("计算线程数：${threads.toInt()}（发热明显时调低）")
        Slider(value = threads, onValueChange = { threads = it }, valueRange = 1f..8f, steps = 6)

        Section("问题反馈")
        Text("遇到闪退或异常时，复制诊断信息发给开发者", fontSize = 12.sp, color = Color.Gray)
        OutlinedButton(onClick = {
            clipboard.setText(AnnotatedString(CrashLog.deviceInfo(context)))
            copied = true
        }) { Text(if (copied) "已复制" else "复制诊断信息") }
    }
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(20.dp))
    Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange)
    }
}

@Composable
private fun Box0(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box { content() }
}
