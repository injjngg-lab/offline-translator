package com.offlinetranslator.app.ui

import com.offlinetranslator.app.model.ModelCatalog
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.LlmProvider
import com.offlinetranslator.app.core.LlmProviders
import com.offlinetranslator.app.core.OnlineVoices
import com.offlinetranslator.app.diag.CrashLog
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    controller: ConversationController,
    onBack: () -> Unit,
    onOpenLicenses: (() -> Unit)? = null,
    onOpenCaptureProbe: (() -> Unit)? = null,
) {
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
    var advanced by remember { mutableStateOf(false) }
    var onlineTts by remember { mutableStateOf(s.onlineTtsEnabled) }
    var mimoKey by remember { mutableStateOf(s.mimoKey) }
    var voiceZh by remember { mutableStateOf(s.mimoVoiceZh) }
    var voiceEn by remember { mutableStateOf(s.mimoVoiceEn) }
    var mimoKeyVisible by remember { mutableStateOf(false) }
    var ttsTestResult by remember { mutableStateOf<String?>(null) }
    var ttsTestOk by remember { mutableStateOf<Boolean?>(null) }
    var ttsTesting by remember { mutableStateOf(false) }
    var voiceMenu by remember { mutableStateOf<String?>(null) } // "zh" / "en"
    var silence by remember { mutableFloatStateOf(s.silenceSeconds) }
    var speed by remember { mutableFloatStateOf(s.ttsSpeed) }
    var speak by remember { mutableStateOf(s.speakEnabled) }
    var autoSwitch by remember { mutableStateOf(s.autoSwitch) }
    var listenWhileSpeaking by remember { mutableStateOf(s.listenWhileSpeaking) }
    var backgroundListen by remember { mutableStateOf(s.backgroundListen) }
    var intimateMode by remember { mutableStateOf(s.intimateMode) }
    var manualStop by remember { mutableStateOf(s.manualStop) }
    var fastShort by remember { mutableStateOf(s.fastShortInHigh) }
    var enAsr by remember { mutableStateOf(s.enAsrMode) }
    var enAsrMenu by remember { mutableStateOf(false) }
    var useContext by remember { mutableStateOf(s.translateWithContext) }
    var showTiming by remember { mutableStateOf(s.showTiming) }
    var continueNotice by remember { mutableStateOf(s.continueNotice) }
    val notifyPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) {}
    val settingsContext = androidx.compose.ui.platform.LocalContext.current
    var earlyAsr by remember { mutableStateOf(s.earlyAsr) }
    var earlyPreview by remember { mutableStateOf(s.earlyPreview) }
    var mirror by remember { mutableStateOf(s.githubMirror) }
    var mtUrl by remember { mutableStateOf(s.mtModelUrl) }
    var threads by remember { mutableFloatStateOf(s.threads.toFloat()) }
    var copied by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testOk by remember { mutableStateOf<Boolean?>(null) }   // null = 测试中
    var testing by remember { mutableStateOf(false) }
    var providerMenu by remember { mutableStateOf(false) }
    var keyVisible by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }

    val cores = remember { Runtime.getRuntime().availableProcessors().coerceAtLeast(1) }
    val maxThreads = cores.coerceIn(2, 8)
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
    }

    fun openUrl(url: String) {
        runCatching {
            context.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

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
        s.onlineTtsEnabled = onlineTts
        s.mimoKey = mimoKey
        s.mimoVoiceZh = voiceZh
        s.mimoVoiceEn = voiceEn
        s.silenceSeconds = silence
        s.ttsSpeed = speed
        s.speakEnabled = speak
        s.autoSwitch = autoSwitch
        s.listenWhileSpeaking = listenWhileSpeaking
        s.backgroundListen = backgroundListen
        s.intimateMode = intimateMode
        s.manualStop = manualStop
        s.fastShortInHigh = fastShort
        s.enAsrMode = enAsr
        s.translateWithContext = useContext
        s.showTiming = showTiming
        s.continueNotice = continueNotice
        s.earlyAsr = earlyAsr
        s.earlyPreview = earlyPreview
        s.githubMirror = mirror
        s.mtModelUrl = mtUrl
        s.threads = threads.toInt()
        controller.onLanguagesChanged()
        onBack()
    }
    // 系统返回键/手势也会保存，不会丢掉改动
    BackHandler { saveAll() }

    Column(Modifier.fillMaxSize().background(AppColors.Background)) {
        ScreenHeader("设置", onBack = { saveAll() }) {
            TextButton(onClick = { saveAll() }) {
                Text("完成", fontSize = AppType.source, fontWeight = FontWeight.SemiBold, color = AppColors.Primary)
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            // ---------- 对话 ----------
            SettingsGroup("对话") {
                SwitchRow(
                    title = "手动结束录音",
                    subtitle = if (manualStop) "短按一下按钮开始录，中间停顿不会断句；再点一下结束，整段一起翻译朗读（按住说话照旧松开就结束）"
                    else "短按一下按钮时自动断句：停顿一下就开始翻译。打开后改为再点一下才结束（按住说话不受影响）",
                    icon = Icons.Outlined.TouchApp,
                    checked = manualStop,
                    onCheckedChange = { manualStop = it },
                )
                RowDivider()
                SwitchRow(
                    title = "自动切换说话方",
                    subtitle = "一方说完并朗读后，自动开始听另一方",
                    icon = Icons.Outlined.SwapHoriz,
                    checked = autoSwitch,
                    onCheckedChange = { autoSwitch = it },
                )
                RowDivider()
                SwitchRow(
                    title = "朗读时继续听",
                    subtitle = if (listenWhileSpeaking) "朗读期间也在听，自动消掉朗读的回声，对方抢着开口也不丢话（系统朗读、自动切换说话方时除外）"
                    else "朗读期间暂停收音，念完才接着听",
                    icon = Icons.Outlined.SwapHoriz,
                    checked = listenWhileSpeaking,
                    onCheckedChange = { listenWhileSpeaking = it },
                )
                RowDivider()
                SwitchRow(
                    title = "切到其他应用时继续听",
                    subtitle = if (backgroundListen) "切到微信、地图等或锁屏后照样听、翻译、朗读，通知栏显示最新一句译文，可在通知栏停止"
                    else "离开对话页就停止收音，回来再点按钮继续",
                    icon = Icons.Outlined.Layers,
                    checked = backgroundListen,
                    onCheckedChange = { backgroundListen = it },
                )
                if (backgroundListen) {
                    RowDivider()
                    SettingRow(
                        title = "后台被系统停掉？",
                        subtitle = "小米、华为、OPPO、vivo 等手机省电会停掉后台应用：点这里进入本应用设置，把“省电策略”设为“无限制”（小米：应用详情 → 省电策略 → 无限制）",
                        icon = Icons.Outlined.BatterySaver,
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                        .setData(android.net.Uri.fromParts("package", context.packageName, null))
                                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                    )
                }
                if (onOpenCaptureProbe != null) {
                    RowDivider()
                    SettingRow(
                        title = "检测其他软件能不能被录",
                        subtitle = "为视频、歌曲、语音消息实时字幕做准备：逐个试抖音、B站、网易云、微信语音等能不能录到声音",
                        icon = Icons.Outlined.Layers,
                        onClick = { saveAll(); onOpenCaptureProbe() },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = AppColors.TextDim)
                    }
                }
                RowDivider()
                SwitchRow(
                    title = "通知栏“继续对话”",
                    subtitle = "停止收音后切到别的应用时（或关了“切到其他应用时继续听”），通知栏留一个入口，点一下回来马上接着听；也能打字翻译、打开常用句",
                    icon = Icons.Outlined.TouchApp,
                    checked = continueNotice,
                    onCheckedChange = { on ->
                        continueNotice = on
                        // 安卓 13 起要先允许通知
                        if (on && android.os.Build.VERSION.SDK_INT >= 33 &&
                            androidx.core.content.ContextCompat.checkSelfPermission(
                                settingsContext, android.Manifest.permission.POST_NOTIFICATIONS,
                            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    },
                )
                RowDivider()
                SwitchRow(
                    title = "亲密模式",
                    subtitle = if (intimateMode) "开：从第一句起，称呼、床上指令、粗口都按母语者的真实口语翻"
                    else "关：普通对话不往成人方向翻；对方明说的成人话照原意翻",
                    icon = Icons.Outlined.FavoriteBorder,
                    checked = intimateMode,
                    onCheckedChange = { intimateMode = it },
                )
                RowDivider()
                SliderRow(
                    title = "停顿多久算说完",
                    subtitle = "太短容易把一句话切断，太长会感觉反应慢",
                    icon = Icons.Outlined.Timer,
                    value = silence,
                    onValueChange = { silence = it },
                    valueRange = 0.3f..2.0f,
                    valueText = "%.1f 秒".format(silence),
                )
            }

            // ---------- 实时字幕（R55 V1）----------
            CaptionSettings(context)

            // ---------- 朗读 ----------
            SettingsGroup("朗读") {
                SwitchRow(
                    title = "朗读译文",
                    subtitle = "翻译完成后用对方的语言念出来",
                    icon = Icons.Outlined.RecordVoiceOver,
                    checked = speak,
                    onCheckedChange = { speak = it },
                )
                RowDivider()
                SliderRow(
                    title = "朗读语速",
                    subtitle = if (speak) "1.0 倍为正常语速" else "开启“朗读译文”后生效",
                    icon = Icons.Outlined.Speed,
                    value = speed,
                    onValueChange = { speed = it },
                    valueRange = 0.6f..1.6f,
                    valueText = "%.1f×".format(speed),
                    enabled = speak,
                )
            }

            // ---------- 联网增强 ----------
            SettingsGroup(
                "联网增强（可选）",
                footer = "以离线为主：开了联网也会同时离线翻译，没网、太慢、出错或对方不肯翻时，自动用离线结果，不用任何操作。" +
                    "开启后，要翻译/朗读的文字会发送到你选的服务商；语音识别始终在本机。密钥用系统加密只保存在本机。",
            ) {
                SwitchRow(
                    title = "联网时用大模型翻译",
                    subtitle = "选服务商 → 申请密钥 → 粘贴，就能用",
                    icon = Icons.Outlined.Cloud,
                    checked = online,
                    onCheckedChange = { online = it },
                )
                AnimatedVisibility(
                    visible = online,
                    enter = expandVertically(tween(AppMotion.ENTER_MS)) + fadeIn(tween(AppMotion.ENTER_MS)),
                    exit = shrinkVertically(tween(AppMotion.EXIT_MS)) + fadeOut(tween(AppMotion.EXIT_MS)),
                ) {
                    Column {
                        RowDivider()
                        val p = LlmProviders.byId(providerId)
                        SettingRow(
                            title = "服务商",
                            subtitle = p.note.ifBlank { p.region },
                            onClick = { providerMenu = true },
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    p.name,
                                    fontSize = AppType.body,
                                    fontWeight = FontWeight.Medium,
                                    color = AppColors.Primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 180.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.Outlined.UnfoldMore, null, tint = AppColors.TextDim, modifier = Modifier.size(18.dp))
                            }
                        }
                        RowDivider(inset = 16.dp)
                        Column(
                            Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (p.keyUrl.isNotBlank()) {
                                OutlinedButton(
                                    onClick = { openUrl(p.keyUrl) },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("去申请免费密钥（${p.name.substringBefore('（')}）")
                                }
                            }
                            OutlinedTextField(
                                apiKey,
                                { v ->
                                    // 傻瓜式：粘贴的密钥能认出是哪家，就自动切到那家（地址、模型都用推荐值）
                                    val d = LlmProviders.detectByKey(v)
                                    if (d != null && d.id != providerId) {
                                        s.setApiKey(d.id, v)
                                        providerId = d.id
                                        testResult = null
                                        testOk = null
                                    } else {
                                        apiKey = v
                                    }
                                },
                                Modifier.fillMaxWidth(),
                                label = { Text("API 密钥（粘贴即可）") }, singleLine = true,
                                shape = FieldShape, colors = appFieldColors(),
                                visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                trailingIcon = {
                                    IconButton(onClick = { keyVisible = !keyVisible }) {
                                        Icon(
                                            if (keyVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                            contentDescription = if (keyVisible) "隐藏密钥" else "显示密钥",
                                            tint = AppColors.TextDim,
                                        )
                                    }
                                },
                            )
                            if (advanced || p.id == "custom") {
                                OutlinedTextField(
                                    baseUrl, { baseUrl = it }, Modifier.fillMaxWidth(),
                                    label = { Text("接口地址") }, singleLine = true,
                                    shape = FieldShape, colors = appFieldColors(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                )
                                OutlinedTextField(
                                    model, { model = it }, Modifier.fillMaxWidth(),
                                    label = { Text("模型名称") }, singleLine = true,
                                    placeholder = { Text("留空使用推荐模型", color = AppColors.TextDim) },
                                    shape = FieldShape, colors = appFieldColors(),
                                )
                            } else {
                                TextButton(onClick = { advanced = true }) {
                                    Text("高级：改接口地址、模型名称（一般不用改）", fontSize = AppType.caption)
                                }
                            }
                        }
                        RowDivider(inset = 16.dp)
                        SliderRow(
                            title = "最长等联网出字",
                            subtitle = "超过这个时间还没出字，就用离线译文（离线一直在同时翻）",
                            value = timeout,
                            onValueChange = { timeout = it },
                            valueRange = 0.8f..5f,
                            valueText = "%.1f 秒".format(timeout),
                        )
                        RowDivider(inset = 16.dp)
                        Column(Modifier.padding(16.dp)) {
                            OutlinedButton(
                                onClick = {
                                    saveProvider()
                                    testing = true
                                    testOk = null
                                    testResult = "测试中…"
                                    scope.launch {
                                        runCatching { controller.testOnline() }
                                            .onSuccess { testOk = true; testResult = "“Hello, nice to meet you.” → $it" }
                                            .onFailure { testOk = false; testResult = it.message ?: "未知错误" }
                                        testing = false
                                    }
                                },
                                enabled = !testing,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                if (testing) {
                                    CircularProgressIndicator(
                                        Modifier.size(16.dp), strokeWidth = 2.dp, color = AppColors.Primary,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("正在测试…")
                                } else {
                                    Icon(Icons.Outlined.NetworkCheck, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("测试连接")
                                }
                            }
                            val result = testResult
                            val ok = testOk
                            AnimatedVisibility(
                                visible = result != null && ok != null && !testing,
                                enter = expandVertically(tween(AppMotion.ENTER_MS)) + fadeIn(tween(AppMotion.ENTER_MS)),
                                exit = shrinkVertically(tween(AppMotion.EXIT_MS)) + fadeOut(tween(AppMotion.EXIT_MS)),
                            ) {
                                TestResultBanner(ok = ok == true, message = result ?: "")
                            }
                        }
                    }
                }
                RowDivider()
                SwitchRow(
                    title = "联网朗读（中文、英文）",
                    subtitle = "小米 MiMo 真人感音色，限时免费；其他语言照旧离线朗读",
                    icon = Icons.Outlined.RecordVoiceOver,
                    checked = onlineTts,
                    onCheckedChange = { onlineTts = it },
                )
                AnimatedVisibility(
                    visible = onlineTts,
                    enter = expandVertically(tween(AppMotion.ENTER_MS)) + fadeIn(tween(AppMotion.ENTER_MS)),
                    exit = shrinkVertically(tween(AppMotion.EXIT_MS)) + fadeOut(tween(AppMotion.EXIT_MS)),
                ) {
                    Column {
                        RowDivider(inset = 16.dp)
                        Column(
                            Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            OutlinedButton(
                                onClick = { openUrl(OnlineVoices.KEY_URL) },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("去申请免费密钥（小米 MiMo）")
                            }
                            OutlinedTextField(
                                mimoKey, { mimoKey = it }, Modifier.fillMaxWidth(),
                                label = { Text("MiMo 密钥（粘贴即可）") }, singleLine = true,
                                shape = FieldShape, colors = appFieldColors(),
                                visualTransformation = if (mimoKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                trailingIcon = {
                                    IconButton(onClick = { mimoKeyVisible = !mimoKeyVisible }) {
                                        Icon(
                                            if (mimoKeyVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                            contentDescription = if (mimoKeyVisible) "隐藏密钥" else "显示密钥",
                                            tint = AppColors.TextDim,
                                        )
                                    }
                                },
                            )
                        }
                        RowDivider(inset = 16.dp)
                        SettingRow(title = "中文音色", onClick = { voiceMenu = "zh" }) {
                            Text(OnlineVoices.ZH.firstOrNull { it.first == voiceZh }?.second ?: voiceZh, color = AppColors.Primary, fontSize = AppType.body)
                        }
                        RowDivider(inset = 16.dp)
                        SettingRow(title = "英文音色", onClick = { voiceMenu = "en" }) {
                            Text(OnlineVoices.EN.firstOrNull { it.first == voiceEn }?.second ?: voiceEn, color = AppColors.Primary, fontSize = AppType.body)
                        }
                        RowDivider(inset = 16.dp)
                        Column(Modifier.padding(16.dp)) {
                            OutlinedButton(
                                onClick = {
                                    saveAll()
                                    ttsTesting = true
                                    ttsTestOk = null
                                    scope.launch {
                                        val err = controller.testOnlineVoice()
                                        ttsTestOk = err == null
                                        ttsTestResult = err ?: "已用联网音色念了一句"
                                        ttsTesting = false
                                    }
                                },
                                enabled = !ttsTesting && mimoKey.isNotBlank(),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                if (ttsTesting) {
                                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = AppColors.Primary)
                                    Spacer(Modifier.width(8.dp))
                                    Text("正在测试…")
                                } else {
                                    Icon(Icons.Outlined.NetworkCheck, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("测试朗读")
                                }
                            }
                            val r = ttsTestResult
                            val ok = ttsTestOk
                            AnimatedVisibility(visible = r != null && ok != null && !ttsTesting) {
                                TestResultBanner(ok = ok == true, message = r ?: "")
                            }
                        }
                    }
                }
            }

            // ---------- 模型下载 ----------
            SettingsGroup(
                "模型下载",
                footer = "国内下载慢时可填加速前缀；离线翻译模型也可以在“模型管理”里从手机本地导入。",
            ) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        mirror, { mirror = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("GitHub 下载加速前缀") },
                        placeholder = { Text("留空直连，例如 https://ghfast.top/", color = AppColors.TextDim) },
                        shape = FieldShape, colors = appFieldColors(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    OutlinedTextField(
                        mtUrl, { mtUrl = it }, Modifier.fillMaxWidth(),
                        label = { Text("离线翻译模型下载地址") },
                        maxLines = 3,
                        shape = FieldShape, colors = appFieldColors(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                }
            }

            // ---------- 性能 ----------
            SettingsGroup("性能") {
                SliderRow(
                    title = "计算线程数",
                    subtitle = "本机 $cores 核；手机发热明显时调低",
                    icon = Icons.Outlined.Memory,
                    value = threads.coerceIn(1f, maxThreads.toFloat()),
                    onValueChange = { threads = it },
                    valueRange = 1f..maxThreads.toFloat(),
                    steps = (maxThreads - 2).coerceAtLeast(0),
                    valueText = "${threads.toInt().coerceIn(1, maxThreads)}",
                )
                RowDivider()
                SettingRow(
                    title = "英语识别（标准档）",
                    subtitle = enAsrSubtitle(enAsr),
                    icon = Icons.Outlined.Speed,
                    onClick = { enAsrMenu = true },
                ) {
                    Text(enAsrLabel(enAsr), color = AppColors.Primary, fontSize = AppType.body)
                }
                RowDivider()
                SwitchRow(
                    title = "高质量档短句用快速模型",
                    subtitle = if (fastShort) "日常短句用标准模型翻，快三四倍；长句和亲密对话仍用高质量模型"
                    else "所有句子都用高质量模型，最准但一句要多等两三秒",
                    icon = Icons.Outlined.Speed,
                    checked = fastShort,
                    onCheckedChange = { fastShort = it },
                )
                RowDivider()
                SwitchRow(
                    title = "翻译时参考前两句",
                    subtitle = if (useContext) "人名、省略的主语和语气更连贯，每句多花约零点几秒"
                    else "每句单独翻译，最快",
                    icon = Icons.Outlined.Speed,
                    checked = useContext,
                    onCheckedChange = { useContext = it },
                )
                RowDivider()
                SwitchRow(
                    title = "停顿时提前识别和翻译",
                    subtitle = if (earlyAsr) "说话停顿到一半就先在后台识别、翻译，说完更快出译文，结果不变；稍微多耗一点电"
                    else "等确认说完才开始识别和翻译",
                    icon = Icons.Outlined.Speed,
                    checked = earlyAsr,
                    onCheckedChange = { earlyAsr = it },
                )
                if (earlyAsr) {
                    RowDivider()
                    SwitchRow(
                        title = "停顿时先显示灰字",
                        subtitle = if (earlyPreview) "后台一识别出字就先用灰字显示原文和译文，接着说会换成整句，确认说完才变正常字并朗读"
                        else "确认说完才显示",
                        icon = Icons.Outlined.Speed,
                        checked = earlyPreview,
                        onCheckedChange = { earlyPreview = it },
                    )
                }
                RowDivider()
                SwitchRow(
                    title = "显示每句耗时",
                    subtitle = "在译文下面显示识别、翻译各用了多久和用的哪个模型",
                    icon = Icons.Outlined.Timer,
                    checked = showTiming,
                    onCheckedChange = { showTiming = it },
                )
            }

            // ---------- 问题反馈 ----------
            SettingsGroup("问题反馈") {
                SettingRow(
                    title = "复制诊断信息",
                    subtitle = "遇到闪退或异常时，复制后发给开发者",
                    icon = Icons.Outlined.BugReport,
                    onClick = {
                        clipboard.setText(AnnotatedString(CrashLog.deviceInfo(context)))
                        copied = true
                    },
                ) {
                    if (copied) {
                        StatusBadge("已复制", AppColors.Success, Icons.Outlined.Check)
                    } else {
                        Icon(Icons.Outlined.ContentCopy, "复制", tint = AppColors.TextDim, modifier = Modifier.size(20.dp))
                    }
                }
            }

            // ---------- 关于 ----------
            SettingsGroup("关于") {
                SettingRow(title = "版本", icon = Icons.Outlined.Info) {
                    Text(version.ifBlank { "—" }, fontSize = AppType.body, color = AppColors.TextDim)
                }
                RowDivider()
                SettingRow(
                    title = "隐私",
                    subtitle = "语音只在本机识别，录音不保存、不上传；对话记录只存在本机",
                    icon = Icons.Outlined.Lock,
                    iconTint = AppColors.Success,
                )
                RowDivider()
                SettingRow(
                    title = "开源许可",
                    icon = Icons.Outlined.Description,
                    onClick = { if (onOpenLicenses != null) onOpenLicenses() else showLicenses = true },
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = AppColors.TextDim)
                }
            }
        }
    }

    // ---------- 服务商选择（底部弹出） ----------
    if (providerMenu) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        fun close() {
            scope.launch { sheetState.hide() }.invokeOnCompletion { providerMenu = false }
        }
        ModalBottomSheet(
            onDismissRequest = { providerMenu = false },
            sheetState = sheetState,
            containerColor = AppColors.Surface,
            contentColor = AppColors.Text,
        ) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                Text(
                    "选择服务商",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
                LlmProviders.all.groupBy { it.region }.forEach { (region, list) ->
                    Text(
                        region,
                        fontSize = AppType.caption,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.TextDim,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp),
                    )
                    list.forEach { p ->
                        ProviderItem(p, selected = p.id == providerId) {
                            if (p.id != providerId) {
                                saveProvider()
                                providerId = p.id
                                testResult = null
                                testOk = null
                            }
                            close()
                        }
                    }
                }
            }
        }
    }

    voiceMenu?.let { which ->
        val list = if (which == "zh") OnlineVoices.ZH else OnlineVoices.EN
        AlertDialog(
            onDismissRequest = { voiceMenu = null },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.Text,
            title = { Text(if (which == "zh") "中文音色" else "英文音色") },
            text = {
                Column {
                    list.forEach { (id, label) ->
                        val sel = id == (if (which == "zh") voiceZh else voiceEn)
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                if (which == "zh") voiceZh = id else voiceEn = id
                                voiceMenu = null
                            }.heightIn(min = 48.dp).padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, Modifier.weight(1f), color = if (sel) AppColors.Primary else AppColors.Text)
                            if (sel) Icon(Icons.Outlined.Check, "已选择", tint = AppColors.Primary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { voiceMenu = null }) { Text("关闭") } },
        )
    }

    if (enAsrMenu) {
        AlertDialog(
            onDismissRequest = { enAsrMenu = false },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.Text,
            title = { Text("英语识别（标准档）") },
            text = {
                Column {
                    ModelCatalog.EnAsrMode.entries.forEach { m ->
                        val sel = m == enAsr
                        Row(
                            Modifier.fillMaxWidth().clickable { enAsr = m; enAsrMenu = false }
                                .heightIn(min = 56.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(enAsrLabel(m), color = if (sel) AppColors.Primary else AppColors.Text)
                                Text(enAsrSubtitle(m), fontSize = AppType.caption, color = AppColors.TextDim)
                            }
                            if (sel) Icon(Icons.Outlined.Check, "已选择", tint = AppColors.Primary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { enAsrMenu = false }) { Text("关闭") } },
        )
    }

    if (showLicenses) LicensesDialog { showLicenses = false }
}

private fun enAsrLabel(m: ModelCatalog.EnAsrMode) = when (m) {
    ModelCatalog.EnAsrMode.AUTO -> "自动"
    ModelCatalog.EnAsrMode.FAST -> "快速模型"
    ModelCatalog.EnAsrMode.SENSEVOICE -> "抗噪模型"
}

private fun enAsrSubtitle(m: ModelCatalog.EnAsrMode) = when (m) {
    ModelCatalog.EnAsrMode.AUTO -> "安静时用快速模型（VoxNexus），很吵时换抗噪模型（Parakeet Unified）"
    ModelCatalog.EnAsrMode.FAST -> "一律用 VoxNexus：最快，安静时够准"
    ModelCatalog.EnAsrMode.SENSEVOICE -> "一律用 Parakeet Unified：外放、嘈杂时更准，慢一些"
}

@Composable
private fun ProviderItem(p: LlmProvider, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                p.name,
                fontSize = AppType.source,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) AppColors.Primary else AppColors.Text,
            )
            val host = p.baseUrl.removePrefix("https://").removePrefix("http://").substringBefore('/')
            Text(
                host.ifBlank { "填写任意 OpenAI 兼容接口" },
                fontSize = AppType.caption,
                color = AppColors.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Icon(Icons.Outlined.Check, "已选择", tint = AppColors.Primary)
        }
    }
}

@Composable
private fun TestResultBanner(ok: Boolean, message: String) {
    val color = if (ok) AppColors.Success else AppColors.Danger
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        shape = RoundedCornerShape(12.dp),
        color = color.copy(alpha = 0.12f),
        contentColor = color,
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(
                if (ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    if (ok) "连接成功" else "连接失败",
                    fontSize = AppType.body,
                    fontWeight = FontWeight.SemiBold,
                )
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        message,
                        fontSize = AppType.caption,
                        lineHeight = 17.sp,
                        color = AppColors.Text.copy(alpha = 0.8f),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private val LICENSES = listOf(
    "sherpa-onnx" to "语音识别与朗读运行库 · Apache-2.0",
    "llama.cpp" to "离线翻译推理 · MIT",
    "Silero VAD" to "说话检测 · MIT",
    "腾讯混元 Hy-MT3" to "离线翻译模型 · Apache-2.0",
    "SenseVoice Small" to "中英日语音识别 · FunASR 模型许可",
    "Zipformer 越南语 / 泰语" to "语音识别 · Apache-2.0",
    "Supertonic" to "英日越朗读 · 代码 MIT，权重 OpenRAIL-M",
    "OkHttp" to "网络下载 · Apache-2.0",
    "Apache Commons Compress" to "模型解压 · Apache-2.0",
    "Jetpack Compose / AndroidX" to "界面框架 · Apache-2.0",
)

@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.Surface,
        titleContentColor = AppColors.Text,
        textContentColor = AppColors.Text,
        icon = { Icon(Icons.Outlined.Description, null, tint = AppColors.Primary) },
        title = { Text("开源许可") },
        text = {
            Column(
                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("本应用使用了以下开源组件和模型，感谢作者们的工作。", fontSize = AppType.body, color = AppColors.TextDim)
                LICENSES.forEach { (name, desc) ->
                    Column {
                        Text(name, fontSize = AppType.body, fontWeight = FontWeight.SemiBold)
                        Text(desc, fontSize = AppType.caption, color = AppColors.TextDim)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("好的") } },
    )
}


/** 实时字幕的个性化（用户 12-21：可个性化但简单、必要时有说明）：字号、背景深浅、要不要显示原文。存在悬浮窗自己的设置里，下次打开字幕生效。 */
@Composable
private fun CaptionSettings(context: android.content.Context) {
    val prefs = remember { context.getSharedPreferences(com.offlinetranslator.app.media.CaptionOverlay.PREFS, android.content.Context.MODE_PRIVATE) }
    var size by remember { mutableStateOf(prefs.getFloat(com.offlinetranslator.app.media.CaptionOverlay.KEY_SIZE, 18f)) }
    var bg by remember { mutableStateOf(prefs.getFloat(com.offlinetranslator.app.media.CaptionOverlay.KEY_BG, 0.6f)) }
    var src by remember { mutableStateOf(prefs.getBoolean(com.offlinetranslator.app.media.CaptionOverlay.KEY_SHOW_SRC, true)) }
    SettingsGroup(
        "视频/歌曲实时字幕",
        footer = "在对话页右上角菜单点“视频/歌曲实时字幕”打开，字幕浮在别的软件上面，可上下拖动、点 × 关掉。改这里下次打开字幕生效。",
    ) {
        SliderRow(
            title = "字号", value = size, valueRange = 14f..26f, steps = 5,
            valueText = when { size < 17f -> "小"; size < 21f -> "中"; else -> "大" },
            onValueChange = { size = it; prefs.edit().putFloat(com.offlinetranslator.app.media.CaptionOverlay.KEY_SIZE, it).apply() },
        )
        RowDivider()
        SliderRow(
            title = "背景深浅", value = bg, valueRange = 0.2f..0.8f, steps = 5,
            valueText = when { bg < 0.4f -> "浅"; bg < 0.65f -> "中"; else -> "深" },
            subtitle = "浅一点能看清后面的画面，深一点字更清楚",
            onValueChange = { bg = it; prefs.edit().putFloat(com.offlinetranslator.app.media.CaptionOverlay.KEY_BG, it).apply() },
        )
        RowDivider()
        SwitchRow(
            title = "同时显示原文", checked = src,
            subtitle = "关掉就只显示翻译后的字幕",
            onCheckedChange = { src = it; prefs.edit().putBoolean(com.offlinetranslator.app.media.CaptionOverlay.KEY_SHOW_SRC, it).apply() },
        )
    }
}
