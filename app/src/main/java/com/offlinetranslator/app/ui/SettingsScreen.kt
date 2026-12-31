package com.offlinetranslator.app.ui

import com.offlinetranslator.app.i18n.L10n
import com.offlinetranslator.app.i18n.UiLocale
import com.offlinetranslator.app.i18n.tr
import com.offlinetranslator.app.i18n.trKey
import kotlin.math.roundToInt
import com.offlinetranslator.app.model.ModelCatalog
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.SettingsBackupRestore
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Summarize
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.NoiseAware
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
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.offlinetranslator.app.core.ControlRules
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.LlmProvider
import com.offlinetranslator.app.core.LlmProviders
import com.offlinetranslator.app.core.OnlineVoices
import com.offlinetranslator.app.core.PauseDefaults
import com.offlinetranslator.app.diag.CrashLog
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    controller: ConversationController,
    onBack: () -> Unit,
    onOpenLicenses: (() -> Unit)? = null,
    onOpenCaptureProbe: (() -> Unit)? = null,
    initialPage: String = "",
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
    var silenceAuto by remember { mutableStateOf(s.silenceCustom == null) }
    var silence by remember { mutableFloatStateOf(s.silenceFor(listOf(s.myLang, s.partnerLang))) }
    var pttTail by remember { mutableFloatStateOf(s.pttTailSeconds) }
    var headsetKey by remember { mutableStateOf(s.headsetKey) }
    var speed by remember { mutableFloatStateOf(s.ttsSpeed) }
    var readAuto by remember { mutableStateOf(s.readAuto) }
    var speak by remember { mutableStateOf(s.speakEnabled) }
    var autoSwitch by remember { mutableStateOf(s.autoSwitch) }
    var listenWhileSpeaking by remember { mutableStateOf(s.listenWhileSpeaking) }
    var nearTalkHint by remember { mutableStateOf(s.nearTalkHint) }
    var earInterp by remember { mutableStateOf(s.earInterp) }
    var earMic by remember { mutableStateOf(s.earMic) }
    var earSpeed by remember { mutableFloatStateOf(s.earSpeed) }
    var earAuto by remember { mutableStateOf(s.earAuto) }
    var earSpeedMenu by remember { mutableStateOf(false) }
    var backgroundListen by remember { mutableStateOf(s.backgroundListen) }
    var idlePause by remember { mutableStateOf(s.idlePause) }
    var intimateMode by remember { mutableStateOf(s.intimateMode) }
    var intimateKeep by remember { mutableStateOf(s.intimateKeepHistory) }
    // 没单独设过时跟着亲密模式（页面上也跟着变），点过开关才算用户自己选的
    var historyLockOwn by remember { mutableStateOf(if (s.historyLockSet) s.historyLock else null) }
    val historyLock = historyLockOwn ?: intimateMode
    var manualStop by remember { mutableStateOf(s.manualStop) }
    var fastShort by remember { mutableStateOf(s.fastShortInHigh) }
    var enAsr by remember { mutableStateOf(s.enAsrMode) }
    var enAsrMenu by remember { mutableStateOf(false) }
    var noisyMode by remember { mutableStateOf(s.noisyMode) }
    var uiLangMenu by remember { mutableStateOf(false) }
    var ctxTurns by remember { mutableIntStateOf(s.contextTurns) }
    var ctxMenu by remember { mutableStateOf(false) }
    var myGender by remember { mutableStateOf(s.myGender) }
    var partnerGender by remember { mutableStateOf(s.partnerGender) }
    var genderMenu by remember { mutableIntStateOf(0) }   // 1 = 我的性别，2 = 对方性别
    var formality by remember { mutableStateOf(s.formality) }
    var preferFastMt by remember { mutableStateOf(s.preferFastMt) }
    var zhEnFinalHy by remember { mutableStateOf(s.zhEnFinalHy) }
    var showTiming by remember { mutableStateOf(s.showTiming) }
    var showDraftGray by remember { mutableStateOf(s.showDraftGray) }
    var showDraftLiveSource by remember { mutableStateOf(s.showDraftLiveSource) }
    var bubbleView by remember { mutableStateOf(s.bubbleView) }
    var topBar by remember { mutableStateOf(parseBar(s.topBar)) }
    var bubbleMenu by remember { mutableStateOf(false) }
    var photoStyle by remember { mutableIntStateOf(s.photoStyle) }
    var photoStyleMenu by remember { mutableStateOf(false) }
    var bubbleFont by remember { mutableStateOf(s.bubbleFont) }
    var longParas by remember { mutableStateOf(s.longParas) }
    var continueNotice by remember { mutableStateOf(s.continueNotice) }
    // 12-31 功能盘点补的几项：外观、振动、自动朗读念谁的话、对话记录保留多久、“高级”折叠
    var themeMode by remember { mutableIntStateOf(s.themeMode) }
    var hapticsOn by remember { mutableStateOf(s.haptics) }
    var speakWho by remember { mutableIntStateOf(s.speakWho) }
    var historyKeep by remember { mutableIntStateOf(s.historyKeepDays) }
    // 第二批：朗读音量、听筒、朗读声音
    var ttsVolume by remember { mutableStateOf(s.ttsVolume) }
    var ttsEarpiece by remember { mutableStateOf(s.ttsEarpiece) }
    var voiceOut by remember { mutableStateOf(s.ttsVoiceOut) }
    var voiceIn by remember { mutableStateOf(s.ttsVoiceIn) }
    var priceCny by remember { mutableStateOf(s.showPriceCny) }
    var romanize by remember { mutableStateOf(s.showRomanize) }
    var sceneMode by remember { mutableStateOf(s.sceneMode) }
    var choiceMenu by remember { mutableStateOf<String?>(null) }   // "theme" / "speakWho" / "historyKeep"
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var backupHistory by rememberSaveable { mutableStateOf(true) }
    var confirmReset by remember { mutableStateOf(false) }
    var backupBusy by remember { mutableStateOf(false) }
    var backupMsg by remember { mutableStateOf<String?>(null) }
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
    var autoUpdate by remember { mutableStateOf(com.offlinetranslator.app.update.AppUpdater.autoCheckEnabled(context)) }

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

    // 只写和存着的不一样的项（ControlRules.Saver）：没碰过的不写，默认值不会被固化；什么都没改就不重新加载、预热
    fun saveProvider(into: ControlRules.Saver = ControlRules.Saver()) {
        into.put(providerId, s.providerId) { s.providerId = it }
        // 填了密钥就把服务商也记下来：以后默认服务商换了，也不会切到没填密钥的那家
        if (apiKey.isNotBlank()) s.providerId = providerId
        into.put(baseUrl.trim(), s.baseUrl(providerId)) { s.setBaseUrl(providerId, it) }
        into.put(model.trim(), s.model(providerId)) { s.setModel(providerId, it) }
        into.put(apiKey.trim(), s.apiKey(providerId)) { s.setApiKey(providerId, it) }
    }

    // 只写盘、不离开页面（审查 B3：测试朗读、进开源许可、被小组件/通知/分享带离设置页时都要先存，否则改动整页丢）
    val leftBySave = remember { booleanArrayOf(false) }
    // 这次进设置改过东西没有（中途已经写过盘的也算）：离开时据此决定要不要重新加载
    val touched = remember { booleanArrayOf(false) }
    // 全方位再审查 12-27：以前改任何一项离开都停收音、清亲密语境、重新加载预热。现在分三类记：
    // [0] 要换/重载模型或重开录音的（英语识别方式、高质量档短句用快模型、翻译优先速度、自定义翻译模型地址、耳机麦克风收音）；
    // [1] 耳机同传开关（只重来耳机同传，不停收音）；[2] 亲密模式（只清亲密语境）。其余（字号、显示、朗读速度等）随用随读，不打断。
    val heavyTouched = remember { booleanArrayOf(false, false, false) }
    fun persist(stopAndReload: Boolean = true) {
        val w = ControlRules.Saver()
        val reload = ControlRules.Saver()
        val ear = ControlRules.Saver()
        val adult = ControlRules.Saver()
        val wasIntimate = s.intimateMode
        saveProvider(w)
        w.put(online, s.onlineEnabled) { s.onlineEnabled = it }
        w.put((timeout * 1000).roundToInt().toLong(), s.onlineTimeoutMs) { s.onlineTimeoutMs = it }
        w.put(onlineTts, s.onlineTtsEnabled) { s.onlineTtsEnabled = it }
        w.put(mimoKey.trim(), s.mimoKey) { s.mimoKey = it }
        w.put(voiceZh, s.mimoVoiceZh) { s.mimoVoiceZh = it }
        w.put(voiceEn, s.mimoVoiceEn) { s.mimoVoiceEn = it }
        w.put(if (silenceAuto) null else silence, s.silenceCustom) { s.silenceCustom = it }
        w.put(pttTail, s.pttTailSeconds) { s.pttTailSeconds = it }
        w.put(headsetKey, s.headsetKey) { s.headsetKey = it; com.offlinetranslator.app.audio.HeadsetButton.onSettingChanged() }
        w.put(speed, s.ttsSpeed) { s.ttsSpeed = it }
        w.put(readAuto, s.readAuto) { s.readAuto = it }
        // 和对话页的“朗读”一样：打开时先把朗读模型加载好，关掉时停掉正在念的
        w.put(speak, s.speakEnabled) { controller.setSpeakEnabled(it) }
        w.put(autoSwitch, s.autoSwitch) { s.autoSwitch = it }
        w.put(listenWhileSpeaking, s.listenWhileSpeaking) { s.listenWhileSpeaking = it }
        w.put(nearTalkHint, s.nearTalkHint) { s.nearTalkHint = it }
        ear.put(earInterp, s.earInterp) { s.earInterp = it }
        reload.put(earMic, s.earMic) { s.earMic = it }   // 换收音麦克风要重开录音
        w.put(earSpeed, s.earSpeed) { s.earSpeed = it }
        w.put(earAuto, s.earAuto) { s.earAuto = it }
        w.put(backgroundListen, s.backgroundListen) { s.backgroundListen = it }
        historyLockOwn?.let { v -> w.put(v, if (s.historyLockSet) s.historyLock else null) { s.historyLock = it!! } }
        w.put(idlePause, s.idlePause) { s.idlePause = it }
        adult.put(intimateMode, s.intimateMode) { s.intimateMode = it }
        w.put(intimateKeep, s.intimateKeepHistory) { s.intimateKeepHistory = it }
        w.put(manualStop, s.manualStop) { s.manualStop = it }
        reload.put(fastShort, s.fastShortInHigh) { s.fastShortInHigh = it }
        reload.put(enAsr, s.enAsrMode) { s.enAsrMode = it }
        // R125 嘈杂环境（并掉了原来的“吵的时候英语识别”）：和对话页顶栏同一个开关，改了走同一个入口（存设置 + 更新下载清单 + 先加载模型）
        // 不用停收音重载：setNoisyMode 自己更新下载清单并在后台先加载模型，下一句起生效
        w.put(noisyMode, s.noisyMode) { controller.setNoisyMode(it) }
        w.put(ctxTurns, s.contextTurns) { s.contextTurns = it }
        w.put(myGender, s.myGender) { s.myGender = it }
        w.put(partnerGender, s.partnerGender) { s.partnerGender = it }
        w.put(formality, s.formality) { s.formality = it }
        reload.put(preferFastMt, s.preferFastMt) { s.preferFastMt = it }
        w.put(zhEnFinalHy, s.zhEnFinalHy) { s.zhEnFinalHy = it }
        w.put(showTiming, s.showTiming) { s.showTiming = it }
        w.put(photoStyle, s.photoStyle) { s.photoStyle = it }
        w.put(showDraftGray, s.showDraftGray) { s.showDraftGray = it }
        w.put(showDraftLiveSource, s.showDraftLiveSource) { s.showDraftLiveSource = it }
        w.put(bubbleView, s.bubbleView) { s.bubbleView = it }
        w.put(barToString(topBar), barToString(parseBar(s.topBar))) { s.topBar = it }
        topBarState.value = topBar
        bubbleViewState.intValue = bubbleView
        w.put(bubbleFont, s.bubbleFont) { s.bubbleFont = it }
        bubbleFontState.intValue = bubbleFont
        w.put(longParas, s.longParas) { s.longParas = it }
        longParasState.value = longParas
        w.put(continueNotice, s.continueNotice) { s.continueNotice = it }
        w.put(themeMode, s.themeMode) { s.themeMode = it }
        themeModeState.intValue = themeMode
        w.put(hapticsOn, s.haptics) { s.haptics = it }
        w.put(speakWho, s.speakWho) { s.speakWho = it }
        w.put(ttsVolume, s.ttsVolume) { s.ttsVolume = it }
        w.put(ttsEarpiece, s.ttsEarpiece) { s.ttsEarpiece = it }
        com.offlinetranslator.app.tts.PlaybackPrefs.load(ttsVolume, ttsEarpiece)
        w.put(voiceOut, s.ttsVoiceOut) { s.ttsVoiceOut = it }
        w.put(voiceIn, s.ttsVoiceIn) { s.ttsVoiceIn = it }
        w.put(priceCny, s.showPriceCny) { s.showPriceCny = it }
        w.put(romanize, s.showRomanize) { s.showRomanize = it }
        w.put(sceneMode, s.sceneMode) { s.sceneMode = it }
        com.offlinetranslator.app.mt.SceneTerms.forcedContexts = com.offlinetranslator.app.mt.SceneTerms.contextsForScene(sceneMode)
        romanizeState.value = romanize
        com.offlinetranslator.app.core.Romanize.enabled = romanize
        com.offlinetranslator.app.core.FxRates.enabled = priceCny
        w.put(historyKeep, s.historyKeepDays) { s.historyKeepDays = it; (context.applicationContext as? com.offlinetranslator.app.TranslatorApp)?.pruneHistory() }
        w.put(earlyAsr, s.earlyAsr) { s.earlyAsr = it }
        w.put(earlyPreview, s.earlyPreview) { s.earlyPreview = it }
        w.put(mirror, s.githubMirror) { s.githubMirror = it }
        reload.put(mtUrl, s.mtModelUrl) { s.mtModelUrl = it }
        w.put(threads.roundToInt(), s.threads) { s.threads = it; controller.onThreadsChanged() }
        if (reload.changed) heavyTouched[0] = true
        if (ear.changed) heavyTouched[1] = true
        if (adult.changed) heavyTouched[2] = true
        if (w.changed || reload.changed || ear.changed || adult.changed) touched[0] = true
        if (!touched[0]) return
        if (stopAndReload) {
            when {
                heavyTouched[0] -> controller.onLanguagesChanged()
                else -> {
                    if (heavyTouched[1]) controller.refreshEar(rebuild = true)
                    if (heavyTouched[2]) {
                        controller.resetAdultContext()
                        // D-024 提速：刚打开亲密模式，成人句用的翻译小模型（微调版）还没进内存，补热一次，第一句亲密的话不用等它读进来
                        if (s.intimateMode) controller.prewarmTranslator()
                    }
                }
            }
            touched[0] = false; heavyTouched.fill(false)
        } else {
            // 被带离设置页时（旧页面在切页动画后才销毁）对话可能已经开始听了：不停收音；
            // 改了亲密模式或要换模型的项，先把亲密语境清掉（模型下次用到时按新设置加载），耳机同传按新设置重来
            if (adult.changed || reload.changed) controller.resetAdultContext()
            if (ear.changed) controller.refreshEar(rebuild = true)
            if (adult.changed && s.intimateMode && !wasIntimate) controller.prewarmTranslator()
        }
    }

    fun saveAll() {
        persist()
        leftBySave[0] = true
        onBack()
    }

    // 恢复默认、从备份恢复之后：设置已经直接写进存储，页面上的旧值不能再存回去——
    // 把各处共享的显示状态按新设置刷新、重新加载模型，然后不保存直接离开设置页
    fun leaveAfterBulkChange(uiBefore: com.offlinetranslator.app.core.Lang) {
        themeModeState.intValue = s.themeMode
        bubbleFontState.intValue = s.bubbleFont
        bubbleViewState.intValue = s.bubbleView
        longParasState.value = s.longParas
        topBarState.value = parseBar(s.topBar)
        com.offlinetranslator.app.tts.PlaybackPrefs.load(s.ttsVolume, s.ttsEarpiece)
        com.offlinetranslator.app.core.FxRates.enabled = s.showPriceCny
        romanizeState.value = s.showRomanize
        com.offlinetranslator.app.mt.SceneTerms.forcedContexts = com.offlinetranslator.app.mt.SceneTerms.contextsForScene(s.sceneMode)
        com.offlinetranslator.app.core.Romanize.enabled = s.showRomanize
        com.offlinetranslator.app.audio.HeadsetButton.onSettingChanged()
        if (s.uiLang != uiBefore) UiLocale.change(context, s, s.uiLang)
        controller.setSpeakEnabled(s.speakEnabled)
        controller.onLanguagesChanged()
        leftBySave[0] = true
        onBack()
    }
    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        backupBusy = true
        scope.launch {
            val ok = runCatching {
                val text = com.offlinetranslator.app.history.AppBackup.export(context, s, controller.historyStore, backupHistory)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                }
            }.isSuccess
            backupBusy = false
            backupMsg = if (ok) tr("已导出备份") else tr("导出失败，换个保存位置再试")
        }
    }
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        backupBusy = true
        scope.launch {
            val uiBefore = s.uiLang
            val r = runCatching {
                val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                }
                com.offlinetranslator.app.history.AppBackup.import(context, s, controller.historyStore, text)
            }
            backupBusy = false
            val c = r.getOrNull()
            if (c == null) {
                backupMsg = tr("这个文件不是本 App 的备份，或者已经损坏")
            } else {
                android.widget.Toast.makeText(context,
                    tr("已恢复：新增 {0} 个词、{1} 句常用句、{2} 次对话", c.words, c.phrases, c.sessions),
                    android.widget.Toast.LENGTH_LONG).show()
                leaveAfterBulkChange(uiBefore)
            }
        }
    }
    // 没点“完成”就离开了设置页（带动作进来被切走、进开源许可等）：照样保存
    // 必须用最新一次重组的 persist：换服务商后地址、密钥的状态是新建的，旧的 persist 会把上一家的密钥写到新一家名下
    val persistLatest by rememberUpdatedState<() -> Unit> { if (!leftBySave[0]) persist(stopAndReload = false) }
    DisposableEffect(Unit) { onDispose { persistLatest() } }
    // 改完没退出设置就按 Home：先写盘，后台被系统回收也不丢
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { persistLatest() }
    // 分组 + 二级页面（用户 12-23：所有设置堆在一页找不到）。"" = 首页；子页里改的值和首页共用，
    // 回首页不丢；离开设置（完成/返回首页再返回/系统返回）时统一保存。
    var page by rememberSaveable { mutableStateOf(initialPage) }
    val mainScroll = rememberScrollState()
    fun go(p: String) { page = p }
    fun back() { if (page.isNotEmpty()) page = "" else saveAll() }
    // 系统返回键/手势：子页先回首页；首页再返回才保存退出，不会丢掉改动
    BackHandler { back() }

    Column(Modifier.fillMaxSize().background(AppColors.Background)) {
        ScreenHeader(if (page.isEmpty()) tr("设置") else settingsPageTitle(page), onBack = { back() }) {
            TextButton(onClick = { saveAll() }) {
                FitText(tr("完成"), Modifier.widthIn(max = 110.dp), fontSize = AppType.source, fontWeight = FontWeight.SemiBold, color = AppColors.Primary)
            }
        }
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                val forward = targetState.isNotEmpty()
                (slideInHorizontally(tween(AppMotion.ENTER_MS)) { w -> if (forward) w / 3 else -w / 3 } + fadeIn(tween(AppMotion.ENTER_MS))) togetherWith
                    (slideOutHorizontally(tween(AppMotion.EXIT_MS)) { w -> if (forward) -w / 3 else w / 3 } + fadeOut(tween(AppMotion.EXIT_MS)))
            },
            label = "settingsPage",
        ) { p ->
            val subScroll = rememberScrollState()
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(if (p.isEmpty()) mainScroll else subScroll)
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                when (p) {
                    "" -> {
                        // 常用：最常改的几项直接放首页，一点就改（用户 12-23：设置太多堆在一页，找不到）
                        SettingsGroup(tr("常用")) {
                            SettingRow(
                                title = tr("界面语言"),
                                subtitle = tr("设置、按钮、提示等文字用哪种语言显示；不影响翻译的语言"),
                                icon = Icons.Outlined.Language,
                                onClick = { uiLangMenu = true },
                            ) {
                                Text(L10n.lang.nativeName, color = AppColors.Primary, fontSize = AppType.body)
                            }
                            RowDivider()
                            SwitchRow(
                                title = tr("朗读译文"),
                                subtitle = tr("翻译完成后用对方的语言念出来"),
                                icon = Icons.Outlined.RecordVoiceOver,
                                checked = speak,
                                onCheckedChange = { speak = it },
                            )
                            RowDivider()
                            SwitchRow(
                                title = tr("亲密模式"),
                                subtitle = if (intimateMode) tr("开：从第一句起，称呼、床上指令、粗口都按母语者的真实口语翻")
                                else tr("关：普通对话不往成人方向翻；对方明说的成人话照原意翻"),
                                icon = Icons.Outlined.FavoriteBorder,
                                checked = intimateMode,
                                onCheckedChange = { intimateMode = it },
                            )
                            RowDivider()
                            SliderRow(
                                title = tr("对话文字大小"),
                                subtitle = tr("原文、译文和突出的大字一起变；左右拖动调大小"),
                                icon = Icons.Outlined.Speed,
                                value = bubbleFont.toFloat(),
                                valueRange = com.offlinetranslator.app.core.Settings.BUBBLE_FONT_MIN.toFloat()..com.offlinetranslator.app.core.Settings.BUBBLE_FONT_MAX.toFloat(),
                                steps = (com.offlinetranslator.app.core.Settings.BUBBLE_FONT_MAX - com.offlinetranslator.app.core.Settings.BUBBLE_FONT_MIN) / com.offlinetranslator.app.core.Settings.BUBBLE_FONT_STEP - 1,
                                valueText = "${bubbleFont}%",
                                onValueChange = { bubbleFont = Math.round(it); bubbleFontState.intValue = bubbleFont },
                            )
                        }
                        SettingsGroup(tr("全部设置")) {
                            // R114 语言管理：常用语言、各语言模型下载/删除
                            NavRow(tr("语言管理"), tr("常用语言、下载或删除各语言的模型"), Icons.Outlined.Translate, tr("{0} 种", s.commonLangs.size)) { go("languages") }
                            RowDivider()
                            NavRow(tr("对话与录音"), tr("按键方式、停顿多久算说完、切到别的应用时继续听"), Icons.Outlined.TouchApp) { go("talk") }
                            RowDivider()
                            NavRow(tr("显示"), tr("显示原文还是译文、文字大小、长段分段、淡色字"), Icons.Outlined.Visibility) { go("display") }
                            RowDivider()
                            NavRow(tr("朗读"), tr("要不要念出译文、语速"), Icons.Outlined.RecordVoiceOver, if (speak) tr("开") else tr("关")) { go("speak") }
                            RowDivider()
                            NavRow(tr("翻译与词表"), tr("亲密模式、参考上文、我的词表、热词更新"), Icons.Outlined.Description) { go("translate") }
                            RowDivider()
                            NavRow(tr("实时字幕"), tr("看视频、听语音消息时浮在上面的字幕"), Icons.Outlined.Layers) { go("caption") }
                            RowDivider()
                            NavRow(tr("速度与模型"), tr("识别模型、快慢取舍、提前识别、模型下载"), Icons.Outlined.Speed) { go("speed") }
                            RowDivider()
                            NavRow(tr("联网增强"), tr("有网时用在线大模型翻译、朗读（可选）"), Icons.Outlined.Cloud, if (online || onlineTts) tr("开") else tr("关")) { go("online") }
                        }
                        SettingsGroup(null) {
                            NavRow(tr("使用说明"), tr("每个功能在哪、怎么用"), Icons.Outlined.Info) { go("guide") }
                            RowDivider()
                            NavRow(tr("问题反馈"), tr("闪退或翻得不对时，把诊断信息发给开发者"), Icons.Outlined.BugReport) { go("feedback") }
                            RowDivider()
                            NavRow(tr("备份和恢复"), tr("换手机、重装后把设置、词表、常用句、对话记录导回来；恢复默认设置"), Icons.Outlined.SettingsBackupRestore) { go("backup") }
                            RowDivider()
                            NavRow(tr("关于"), tr("版本、检查更新、隐私、开源许可"), Icons.Outlined.Info, version.substringAfterLast('-').ifBlank { null }) { go("about") }
                        }
                    }
                    "talk" -> {
                        // 界面顺序（用户 12-27“顺序调整符合用户使用”）：默认是按住说话，它唯一要调的“松手后多录”放最前；
                        // 连续对话、短按才用得到的停顿和切换放第二组；只调顺序和分组，不改默认值
                        SettingsGroup(tr("按住说话")) {
                            SliderRow(
                                title = tr("松手后多录"),
                                subtitle = tr("按住说话松开后再录一小会儿，防止最后一个字没录上；越长出结果越晚"),
                                icon = Icons.Outlined.Timer,
                                value = pttTail,
                                onValueChange = { pttTail = (it * 10).roundToInt() / 10f },
                                valueRange = 0f..1f,
                                steps = 9,
                                valueText = tr("%.1f 秒").format(pttTail),
                            )
                        }
                        SettingsGroup(tr("连续对话和短按说话")) {
                            SwitchRow(
                                title = tr("停顿时间按语言自动定"),
                                subtitle = if (silenceAuto) tr("按母语者说话的习惯：{0} {1} 秒，{2} {3} 秒",
                                    s.myLang.label, "%.1f".format(PauseDefaults.secondsFor(s.myLang)),
                                    s.partnerLang.label, "%.1f".format(PauseDefaults.secondsFor(s.partnerLang)))
                                else tr("关：用下面自己调的时间"),
                                icon = Icons.Outlined.Timer,
                                checked = silenceAuto,
                                onCheckedChange = { silenceAuto = it },
                            )
                            if (!silenceAuto) {
                                RowDivider()
                                SliderRow(
                                    title = tr("停顿多久算说完"),
                                    subtitle = tr("连续对话、短按时用：太短容易把一句话切断，太长会感觉反应慢"),
                                    icon = Icons.Outlined.Timer,
                                    value = silence,
                                    onValueChange = { silence = it },
                                    valueRange = 0.3f..2.0f,
                                    valueText = tr("%.1f 秒").format(silence),
                                )
                            }
                            RowDivider()
                            SwitchRow(
                                title = tr("朗读时继续听"),
                                subtitle = if (listenWhileSpeaking) tr("朗读期间也在听，自动消掉朗读的回声，对方抢着开口也不丢话（系统朗读、自动切换说话方时除外）")
                                else tr("朗读期间暂停收音，念完才接着听"),
                                icon = Icons.Outlined.SwapHoriz,
                                checked = listenWhileSpeaking,
                                onCheckedChange = { listenWhileSpeaking = it },
                            )
                            RowDivider()
                            SwitchRow(
                                title = tr("吵的时候提示拿近一点说"),
                                subtitle = tr("周围很吵时提示一次把手机拿近，每次使用最多一次；只是提示，不影响识别"),
                                icon = Icons.Outlined.Info,
                                checked = nearTalkHint,
                                onCheckedChange = { nearTalkHint = it },
                            )
                            RowDivider()
                            SwitchRow(
                                title = tr("手动结束录音"),
                                subtitle = if (manualStop) tr("短按一下按钮开始录，中间停顿不会断句；再点一下结束，整段一起翻译朗读（按住说话照旧松开就结束）")
                                else tr("短按一下按钮时自动断句：停顿一下就开始翻译。打开后改为再点一下才结束（按住说话不受影响）"),
                                icon = Icons.Outlined.TouchApp,
                                checked = manualStop,
                                onCheckedChange = { manualStop = it },
                            )
                            RowDivider()
                            SwitchRow(
                                title = tr("自动切换说话方"),
                                subtitle = if (!ControlRules.autoSwitchWorks(speak, manualStop, speakWho)) tr("要先打开“朗读译文”（两边的话都念）、关掉“手动结束录音”才能用")
                                else tr("短按说话时，一方说完并朗读后，自动开始听另一方；按住说话不受影响"),
                                icon = Icons.Outlined.SwapHoriz,
                                checked = autoSwitch && ControlRules.autoSwitchWorks(speak, manualStop, speakWho),
                                enabled = ControlRules.autoSwitchWorks(speak, manualStop, speakWho),
                                onCheckedChange = { autoSwitch = it },
                            )
                            RowDivider()
                            SwitchRow(
                                title = tr("耳机按键开始/停止说话"),
                                subtitle = if (headsetKey) tr("有线耳机中间键、蓝牙耳机播放键按一下开始听，再按一下停止；离开对话页后按键照旧控制音乐")
                                else tr("耳机按键不管收音，只能在手机上点按钮"),
                                icon = Icons.Outlined.Headphones,
                                checked = headsetKey,
                                onCheckedChange = { headsetKey = it },
                            )
                        }
                        SettingsGroup(tr("后台")) {
                            SwitchRow(
                                title = tr("切到其他应用时继续听"),
                                subtitle = if (backgroundListen) tr("切到微信、地图等或锁屏后照样听、翻译、朗读，通知栏显示最新一句译文，可在通知栏停止")
                                else tr("离开对话页就停止收音，回来再点按钮继续"),
                                icon = Icons.Outlined.Layers,
                                checked = backgroundListen,
                                onCheckedChange = { backgroundListen = it },
                            )
                            if (backgroundListen) {
                                RowDivider()
                                SettingRow(
                                    title = tr("后台被系统停掉？"),
                                    subtitle = tr("小米、华为、OPPO、vivo 等手机省电会停掉后台应用：点这里进入本应用设置，把“省电策略”设为“无限制”（小米：应用详情 → 省电策略 → 无限制）"),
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
                            RowDivider()
                            SwitchRow(
                                title = tr("很久没人说话自动暂停"),
                                subtitle = if (idlePause) tr("连续对话 15 分钟没人说话就停下收音（省电），回到对话页点一下继续")
                                else tr("连续对话一直听，直到自己点停止"),
                                icon = Icons.Outlined.BatterySaver,
                                checked = idlePause,
                                onCheckedChange = { idlePause = it },
                            )
                            RowDivider()
                            SwitchRow(
                                title = tr("通知栏“继续对话”"),
                                subtitle = tr("停止收音后切到别的应用时（或关了“切到其他应用时继续听”），通知栏留一个入口，点一下回来马上接着听；也能打字翻译、打开常用句"),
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
                        }
                        SettingsGroup(tr("对话记录")) {
                            SettingRow(
                                title = tr("对话记录保留多久"),
                                subtitle = tr("超过这个时间没再打开的对话自动删掉，收藏过句子的那次对话一直留着"),
                                icon = Icons.Outlined.Timer,
                                onClick = { choiceMenu = "historyKeep" },
                            ) {
                                Text(historyKeepLabel(historyKeep), color = AppColors.Primary, fontSize = AppType.body)
                            }
                        }
                        // R110 保存对话录音（用户 12-27 同意默认存最近几次对话，设置里能关、能一键删）
                        SettingsGroup(tr("对话录音")) {
                            ConvAudioRows(s)
                        }
                    }
                    "display" -> {
                        SettingsGroup(tr("外观")) {
                            SettingRow(
                                title = tr("深色模式"),
                                subtitle = tr("跟随系统时，手机切到深色 App 也跟着变深"),
                                icon = Icons.Outlined.DarkMode,
                                onClick = { choiceMenu = "theme" },
                            ) {
                                Text(themeLabel(themeMode), color = AppColors.Primary, fontSize = AppType.body)
                            }
                            RowDivider()
                            SwitchRow(
                                title = tr("振动反馈"),
                                subtitle = if (hapticsOn) tr("开始听、翻译完成、没听清时轻轻震一下（手机关了触摸振动时不震）")
                                else tr("不振动"),
                                icon = Icons.Outlined.Vibration,
                                checked = hapticsOn,
                                onCheckedChange = { hapticsOn = it },
                            )
                        }
                        SettingsGroup(null) {
                            NavRow(tr("顶栏按钮"), tr("对话页最上面一栏放哪些常用功能、什么顺序"), Icons.Outlined.Tune,
                                tr("{0} 个", topBar.size)) { go("toolbar") }
                        }
                        SettingsGroup(null) {
                            SettingRow(
                                title = tr("对话里显示什么"),
                                subtitle = tr("原文和译文都显示、只显示一种，或者选哪个用大字突出；面对面时大字总是各自看得懂的语言"),
                                icon = Icons.Outlined.Speed,
                                onClick = { bubbleMenu = true },
                            ) {
                                Text(bubbleViewLabel(bubbleView), color = AppColors.Primary, fontSize = AppType.body)
                            }
                            RowDivider()
                            SliderRow(
                                title = tr("对话文字大小"),
                                subtitle = tr("原文、译文和突出的大字一起变；左右拖动调大小"),
                                icon = Icons.Outlined.Speed,
                                value = bubbleFont.toFloat(),
                                valueRange = com.offlinetranslator.app.core.Settings.BUBBLE_FONT_MIN.toFloat()..com.offlinetranslator.app.core.Settings.BUBBLE_FONT_MAX.toFloat(),
                                steps = (com.offlinetranslator.app.core.Settings.BUBBLE_FONT_MAX - com.offlinetranslator.app.core.Settings.BUBBLE_FONT_MIN) / com.offlinetranslator.app.core.Settings.BUBBLE_FONT_STEP - 1,
                                valueText = "${bubbleFont}%",
                                onValueChange = { bubbleFont = Math.round(it); bubbleFontState.intValue = bubbleFont },
                            )
                            RowDivider()
                            SwitchRow(
                                title = tr("长段话整段显示"),
                                subtitle = if (longParas) tr("一长段话的原文和译文各显示成一整段")
                                else tr("一长段话分成短小段，每小段原文下面紧跟它的译文"),
                                icon = Icons.Outlined.Speed,
                                checked = longParas,
                                onCheckedChange = { longParas = it },
                            )
                            RowDivider()
                            SwitchRow(
                                title = tr("译文下面附读音"),
                                subtitle = tr("我说的话译成中文、日文、韩文、泰文、老挝文、俄文、印地文时，下面用拉丁字母写出怎么念，自己也能照着说"),
                                icon = Icons.Outlined.Translate,
                                checked = romanize,
                                onCheckedChange = { romanize = it; romanizeState.value = it; com.offlinetranslator.app.core.Romanize.enabled = it },
                            )
                            RowDivider()
                            // 总开关放在它管的两项前面（用户 12-27 顺序调整）
                            SwitchRow(
                                title = tr("边说边出字"),
                                subtitle = if (earlyPreview) tr("话还没说完就先显示已经听到的原文和译文，说完再换成准确版")
                                else tr("说完一句才显示；下面两项“边说边出”也跟着不起作用"),
                                icon = Icons.Outlined.Speed,
                                checked = earlyPreview,
                                onCheckedChange = { earlyPreview = it },
                            )
                            RowDivider()
                            SwitchRow(
                                title = tr("边说边出：原文显示还会变的字"),
                                subtitle = if (showDraftLiveSource) tr("刚识别出的字马上显示，出字更早，但末尾几个字会跟着改")
                                else tr("只显示已经定下来的原文，不跳不改，稍慢一点"),
                                icon = Icons.Outlined.Speed,
                                checked = showDraftLiveSource,
                                enabled = earlyPreview,
                                onCheckedChange = { showDraftLiveSource = it },
                            )
                            RowDivider()
                            SwitchRow(
                                title = tr("边说边出：译文显示还会变的淡色字"),
                                subtitle = if (showDraftGray) tr("还没说完的半句也先翻出来用淡色字显示，出字更早，但淡色部分会跟着改")
                                else tr("只显示已经定下来的译文，不跳不改，稍慢一点"),
                                icon = Icons.Outlined.Speed,
                                checked = showDraftGray,
                                enabled = earlyPreview,
                                onCheckedChange = { showDraftGray = it },
                            )
                            RowDivider()
                            SwitchRow(
                                title = tr("显示每句耗时"),
                                subtitle = tr("在译文下面显示识别、翻译各用了多久和用的哪个模型"),
                                icon = Icons.Outlined.Timer,
                                checked = showTiming,
                                onCheckedChange = { showTiming = it },
                            )
                        }
                        SettingsGroup(null) {
                            SettingRow(
                                title = tr("拍照译文样式"),
                                subtitle = tr("拍照翻译、实时取景时盖在原图上的译文长什么样"),
                                icon = Icons.Outlined.Visibility,
                                onClick = { photoStyleMenu = true },
                            ) {
                                Text(photoStyleLabel(photoStyle), color = AppColors.Primary, fontSize = AppType.body)
                            }
                        }
                    }
                    "speak" -> {
                        SettingsGroup(null) {
                            SwitchRow(
                                title = tr("朗读译文"),
                                subtitle = tr("翻译完成后用对方的语言念出来"),
                                icon = Icons.Outlined.RecordVoiceOver,
                                checked = speak,
                                onCheckedChange = { speak = it },
                            )
                            RowDivider()
                            SettingRow(
                                title = tr("自动朗读念谁的话"),
                                subtitle = tr("对话时自动念哪一方说的话；自己点的重播、常用句照样念"),
                                icon = Icons.Outlined.RecordVoiceOver,
                                enabled = speak,
                                onClick = { choiceMenu = "speakWho" },
                            ) {
                                Text(speakWhoLabel(speakWho), color = if (speak) AppColors.Primary else AppColors.TextDim, fontSize = AppType.body)
                            }
                            RowDivider()
                            SliderRow(
                                title = tr("朗读语速"),
                                subtitle = tr("1.0 倍为正常语速；重播、常用句、旁听也按这个速度念（耳机同传在下面单独调）"),
                                icon = Icons.Outlined.Speed,
                                value = speed,
                                onValueChange = { speed = it },
                                valueRange = 0.6f..1.6f,
                                valueText = "%.1f×".format(speed),
                            )
                            RowDivider()
                            SliderRow(
                                title = tr("朗读音量"),
                                subtitle = tr("只调翻译念出来的声音，不改手机音量"),
                                icon = Icons.AutoMirrored.Outlined.VolumeUp,
                                value = ttsVolume,
                                onValueChange = { ttsVolume = it; com.offlinetranslator.app.tts.PlaybackPrefs.load(it, ttsEarpiece) },
                                valueRange = 0.2f..1f,
                                steps = 7,
                                valueText = "${(ttsVolume * 100).roundToInt()}%",
                            )
                            RowDivider()
                            SwitchRow(
                                title = tr("用听筒念"),
                                subtitle = if (ttsEarpiece) tr("像打电话一样贴着耳朵听，旁边的人听不见；戴着耳机时照样走耳机")
                                    else tr("用扬声器外放，面对面时对方也能听到"),
                                icon = Icons.Outlined.PhoneInTalk,
                                checked = ttsEarpiece,
                                onCheckedChange = { ttsEarpiece = it; com.offlinetranslator.app.tts.PlaybackPrefs.load(ttsVolume, it) },
                            )
                            RowDivider()
                            SettingRow(
                                title = tr("念给对方听的声音"),
                                subtitle = tr("我说的话译好后念给对方听用的声音；只有一种声音的语言照旧"),
                                icon = Icons.Outlined.RecordVoiceOver,
                                onClick = { choiceMenu = "voiceOut" },
                            ) {
                                Text(voiceLabel(voiceOut, out = true), color = AppColors.Primary, fontSize = AppType.body)
                            }
                            RowDivider()
                            SettingRow(
                                title = tr("念给我听的声音"),
                                subtitle = tr("对方的话译好后念给我听用的声音"),
                                icon = Icons.Outlined.RecordVoiceOver,
                                onClick = { choiceMenu = "voiceIn" },
                            ) {
                                Text(voiceLabel(voiceIn, out = false), color = AppColors.Primary, fontSize = AppType.body)
                            }
                            RowDivider()
                            SwitchRow(
                                title = tr("朗读落后时自动加快"),
                                subtitle = if (readAuto) tr("前面还有没念完的就念快一点，最快 1.5 倍，不删内容；重播、常用句不加速")
                                    else tr("一直按上面的朗读语速念，话多时会越落越多"),
                                icon = Icons.Outlined.Speed,
                                checked = readAuto,
                                onCheckedChange = { readAuto = it },
                            )
                        }
                        // 耳机同传（R89）：旁听时戴耳机，对方一边说、耳机里一边念
                        SettingsGroup(tr("耳机同传（旁听时）")) {
                            SwitchRow(
                                title = tr("耳机同传"),
                                subtitle = tr("旁听时戴上耳机，对方一边说，耳机里一边念译文；每句都念，跟不上时自动念快一点"),
                                icon = Icons.Outlined.Headphones,
                                checked = earInterp,
                                onCheckedChange = { earInterp = it },
                            )
                            RowDivider()
                            SwitchRow(
                                title = tr("用耳机麦克风收音"),
                                subtitle = if (earMic) tr("用耳机上的麦克风听对方（蓝牙耳机会切到通话模式，声音会变闷）")
                                    else tr("用手机麦克风听对方，耳机只放声音（推荐：手机放在你和对方之间）"),
                                icon = Icons.Outlined.Mic,
                                checked = earMic,
                                onCheckedChange = { earMic = it },
                            )
                            RowDivider()
                            SettingRow(
                                title = tr("耳机语速"),
                                subtitle = tr("只管耳机里念的快慢，屏幕照旧；旁听页上也能换"),
                                icon = Icons.Outlined.Speed,
                                onClick = { earSpeedMenu = true },
                            ) {
                                Text(earSpeedName(earSpeed), color = AppColors.Primary, fontSize = AppType.body)
                            }
                            RowDivider()
                            SwitchRow(
                                title = tr("落后时自动加快"),
                                subtitle = if (earAuto) tr("跟不上时自动念快一点，最快 1.5 倍，不删内容")
                                    else tr("一直按选的耳机语速念，跟不上时会越落越多"),
                                icon = Icons.Outlined.Speed,
                                checked = earAuto,
                                onCheckedChange = { earAuto = it },
                            )
                        }
                    }
                    "translate" -> {
                        SettingsGroup(null) {
                            SwitchRow(
                                title = tr("亲密模式"),
                                subtitle = if (intimateMode) tr("开：从第一句起，称呼、床上指令、粗口都按母语者的真实口语翻")
                                else tr("关：普通对话不往成人方向翻；对方明说的成人话照原意翻"),
                                icon = Icons.Outlined.FavoriteBorder,
                                checked = intimateMode,
                                onCheckedChange = { intimateMode = it },
                            )
                            RowDivider()
                            // M6（用户 12-27 同意）：亲密模式的隐私
                            SwitchRow(
                                title = tr("亲密模式下也保存对话记录"),
                                subtitle = if (intimateKeep) tr("开：亲密模式里说的话照常存进对话记录")
                                else tr("关：亲密模式里说的话不存记录、不留录音，也不会进诊断数据；亲密模式时不能截屏"),
                                icon = Icons.Outlined.Lock,
                                checked = intimateKeep,
                                onCheckedChange = { intimateKeep = it },
                            )
                            RowDivider()
                            SwitchRow(
                                title = tr("记录页上锁"),
                                subtitle = tr("打开对话记录前先验证指纹、面容或锁屏密码；手机没设锁屏时不起作用"),
                                icon = Icons.Outlined.Lock,
                                checked = historyLock,
                                onCheckedChange = { historyLockOwn = it },
                            )
                            RowDivider()
                            // C1（用户 12-27：“我的性别”默认不填，不填就和现在一样）
                            SettingRow(
                                title = tr("我的性别"),
                                subtitle = tr("译成泰语、越南语时按性别用礼貌词和称呼；不填就和以前一样"),
                                icon = Icons.Outlined.Person,
                                onClick = { genderMenu = 1 },
                            ) {
                                Text(genderName(myGender), color = AppColors.Primary, fontSize = AppType.body)
                            }
                            RowDivider()
                            SettingRow(
                                title = tr("对方的性别"),
                                subtitle = tr("译成越南语时称呼对方用 anh（男）还是 chị（女）；不填就和以前一样"),
                                icon = Icons.Outlined.Person,
                                onClick = { genderMenu = 2 },
                            ) {
                                Text(genderName(partnerGender), color = AppColors.Primary, fontSize = AppType.body)
                            }
                            RowDivider()
                            SettingRow(
                                title = tr("场景"),
                                subtitle = tr("选了场景，常用句直接打开这个场景，相关说法按这个场景翻（比如交通出行时 gate 译成登机口）；平时选“日常”就行"),
                                icon = Icons.Outlined.Place,
                                onClick = { choiceMenu = "scene" },
                            ) {
                                Text(sceneLabel(sceneMode), color = AppColors.Primary, fontSize = AppType.body)
                            }
                            RowDivider()
                            SwitchRow(
                                title = tr("价格附约合人民币"),
                                subtitle = tr("译文里的价格带上货币名，后面写约多少元人民币；只写数字的价目按当地货币算。汇率内置，联网时每天自动更新"),
                                icon = Icons.Outlined.Payments,
                                checked = priceCny,
                                onCheckedChange = { priceCny = it; com.offlinetranslator.app.core.FxRates.enabled = it },
                            )
                            RowDivider()
                            // E7（用户 12-27：说话口气 礼貌（默认）/ 随意）
                            SettingRow(
                                title = tr("说话口气"),
                                subtitle = if (formality == "casual") tr("随意：译成韩语、日语用平语，像跟朋友说话（快速档正式译文会稍晚）")
                                    else tr("礼貌：译成韩语、日语用敬语，适合跟陌生人、长辈说话"),
                                icon = Icons.Outlined.Person,
                                onClick = { genderMenu = 3 },
                            ) {
                                Text(if (formality == "casual") tr("随意") else tr("礼貌"), color = AppColors.Primary, fontSize = AppType.body)
                            }
                            RowDivider()
                            // 我的词表（R70，用户 12-22“也可以手动添加”）
                            var myWordsOpen by remember { mutableStateOf(false) }
                            var myWordsCount by remember { mutableStateOf(com.offlinetranslator.app.mt.UserWords.all.size) }
                            SettingRow(
                                title = tr("我的词表"),
                                subtitle = tr("新词、人名、行话翻不对或听不对时，自己加上正确译法"),
                                icon = Icons.Outlined.Description,
                                onClick = { myWordsOpen = true },
                            ) {
                                Text(if (myWordsCount > 0) tr("{0} 个", myWordsCount) else tr("添加"), color = AppColors.Primary, fontSize = AppType.body)
                            }
                            if (myWordsOpen) {
                                MyWordsDialog(context, s.myLang, s.partnerLang) {
                                    myWordsOpen = false
                                    myWordsCount = com.offlinetranslator.app.mt.UserWords.all.size
                                }
                            }
                            RowDivider()
                            // 用户 12-26“设置里可选前文几句结合”
                            SettingRow(
                                title = tr("翻译时参考前文"),
                                subtitle = when {
                                    ctxTurns == com.offlinetranslator.app.core.Settings.CONTEXT_AUTO -> tr("按语言和档位用测下来最合适的句数（快速档多为前 2 句，高质量档前 5 句）")
                                    ctxTurns > 0 -> tr("结合刚说过的几句来翻，代词、省略更容易翻对；带得越多每句越慢一点")
                                    else -> tr("每句单独翻译，最快")
                                },
                                icon = Icons.Outlined.Speed,
                                onClick = { ctxMenu = true },
                            ) {
                                Text(ctxTurnsName(ctxTurns), color = AppColors.Primary, fontSize = AppType.body)
                            }
                            RowDivider()
                            // 热词自动更新（R70，用户 12-23：每周查一次、默认关、设置里可开）
                            var wordsAuto by remember { mutableStateOf(com.offlinetranslator.app.mt.NewWordsUpdater.enabled(context)) }
                            SwitchRow(
                                title = tr("热词自动更新"),
                                subtitle = if (wordsAuto) tr("有网时每周查一次新词表，自动去重；只下载，不上传任何内容")
                                else tr("关：只用 App 自带的词表（新版 App 会带上最新词表）"),
                                icon = Icons.Outlined.Description,
                                checked = wordsAuto,
                                onCheckedChange = { wordsAuto = it; com.offlinetranslator.app.mt.NewWordsUpdater.setEnabled(context, it) },
                            )
                        }
                    }
                    "speed" -> {
                        SettingsGroup(tr("速度")) {
                            SwitchRow(
                                title = tr("嘈杂环境"),
                                subtitle = if (noisyMode) tr("开：每句都用更抗噪的识别（英语、韩语、越南语换大号模型），更准，每句稍慢、更费电")
                                else tr("关：按每句吵不吵自动选，安静时更快。对话页底下的小图标也能一点切换"),
                                icon = Icons.Outlined.NoiseAware,
                                checked = noisyMode,
                                onCheckedChange = { noisyMode = it },
                            )
                            RowDivider()
                            // 12-31 用户：“这个定稿改成可选设置”（快速档中译英定稿：小模型默认 / 混元更地道）
                            SwitchRow(
                                title = tr("中译英更地道（标准档）"),
                                subtitle = if (zhEnFinalHy) tr("中译英的定稿用更准的翻译模型，更地道，每句晚约半秒到一秒")
                                else tr("中译英的定稿用小模型，最快；偶尔翻得生硬"),
                                icon = Icons.Outlined.Speed,
                                checked = zhEnFinalHy,
                                onCheckedChange = { zhEnFinalHy = it },
                            )
                            RowDivider()
                            SwitchRow(
                                title = tr("停顿时提前识别和翻译"),
                                subtitle = if (earlyAsr) tr("说话停顿到一半就先在后台识别、翻译，说完更快出译文，结果不变；稍微多耗一点电")
                                else tr("等确认说完才开始识别和翻译"),
                                icon = Icons.Outlined.Speed,
                                checked = earlyAsr,
                                onCheckedChange = { earlyAsr = it },
                            )
                        }

                        // 12-31 “高级”折叠：普通用户用不着、看不懂的技术项默认收起来（项目指令 14 傻瓜式），点开才显示
                        SettingsGroup(null) {
                            SettingRow(
                                title = tr("高级设置"),
                                subtitle = tr("识别模型、线程数、下载地址等，一般不用改"),
                                icon = Icons.Outlined.Tune,
                                onClick = { showAdvanced = !showAdvanced },
                            ) {
                                Icon(if (showAdvanced) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = AppColors.TextDim)
                            }
                        }
                        if (showAdvanced) {
                            SettingsGroup(tr("高级")) {
                                SettingRow(
                                    title = tr("英语识别（标准档）"),
                                    subtitle = enAsrSubtitle(enAsr),
                                    icon = Icons.Outlined.Speed,
                                    onClick = { enAsrMenu = true },
                                ) {
                                    Text(enAsrLabel(enAsr), color = AppColors.Primary, fontSize = AppType.body)
                                }
                                RowDivider()
                                SwitchRow(
                                    title = tr("高质量档短句用快速模型"),
                                    subtitle = if (fastShort) tr("日常短句用标准模型翻，快三四倍；长句和亲密对话仍用高质量模型")
                                    else tr("所有句子都用高质量模型，最准但一句要多等两三秒"),
                                    icon = Icons.Outlined.Speed,
                                    checked = fastShort,
                                    onCheckedChange = { fastShort = it },
                                )
                                RowDivider()
                                SwitchRow(
                                    title = tr("翻译优先速度（快模型）"),
                                    subtitle = if (preferFastMt) tr("中译英的亲密对话也用小模型，每句快约 0.7 秒；但偶尔弄错谁对谁")
                                    else tr("每个方向自动用最准的模型（推荐）"),
                                    icon = Icons.Outlined.Speed,
                                    checked = preferFastMt,
                                    onCheckedChange = { preferFastMt = it },
                                )
                                RowDivider()
                                SliderRow(
                                    title = tr("计算线程数"),
                                    subtitle = tr("本机 {0} 核；手机发热明显时调低", cores),
                                    icon = Icons.Outlined.Memory,
                                    value = threads.coerceIn(1f, maxThreads.toFloat()),
                                    onValueChange = { threads = it },
                                    valueRange = 1f..maxThreads.toFloat(),
                                    steps = (maxThreads - 2).coerceAtLeast(0),
                                    valueText = "${threads.roundToInt().coerceIn(1, maxThreads)}",
                                )
                            }
                            SettingsGroup(
                                tr("模型下载"),
                                footer = tr("国内下载慢时可填加速前缀；离线翻译模型也可以在“模型管理”里从手机本地导入。"),
                            ) {
                                Column(
                                    Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    OutlinedTextField(
                                        mirror, { mirror = it }, Modifier.fillMaxWidth(), singleLine = true,
                                        label = { Text(tr("GitHub 下载加速前缀")) },
                                        placeholder = { Text(tr("留空直连，例如 https://ghfast.top/"), color = AppColors.TextDim) },
                                        shape = FieldShape, colors = appFieldColors(),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                    )
                                    OutlinedTextField(
                                        mtUrl, { mtUrl = it }, Modifier.fillMaxWidth(),
                                        label = { Text(tr("离线翻译模型下载地址")) },
                                        maxLines = 3,
                                        shape = FieldShape, colors = appFieldColors(),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                    )
                                }
                            }
                        }
                    }
                    "caption" -> {
                        CaptionSettings(context)

                        if (onOpenCaptureProbe != null) {
                            SettingsGroup(null) {
                                SettingRow(
                                    title = tr("检测其他软件能不能被录"),
                                    subtitle = tr("为视频、语音消息实时字幕做准备：逐个试抖音、B站、微信语音等能不能录到声音"),
                                    icon = Icons.Outlined.Layers,
                                    onClick = { saveAll(); onOpenCaptureProbe() },
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = AppColors.TextDim)
                                }
                            }
                        }
                    }
                    "online" -> {
                        SettingsGroup(
                            tr("联网增强（可选）"),
                            footer = tr("以离线为主：开了联网也会同时离线翻译，没网、太慢、出错或对方不肯翻时，自动用离线结果，不用任何操作。开启后，要翻译/朗读的文字会发送到你选的服务商；语音识别始终在本机。密钥用系统加密只保存在本机。"),
                        ) {
                            SwitchRow(
                                title = tr("联网时用大模型翻译"),
                                subtitle = tr("选服务商 → 申请密钥 → 粘贴，就能用"),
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
                                        title = tr("服务商"),
                                        subtitle = tr(p.note.ifBlank { p.region }),
                                        onClick = { providerMenu = true },
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                tr(p.name),
                                                fontSize = AppType.body,
                                                fontWeight = FontWeight.Medium,
                                                color = AppColors.Primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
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
                                                Text(tr("去申请免费密钥（{0}）", tr(p.name).substringBefore('（').substringBefore(" (")))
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
                                            label = { Text(tr("API 密钥（粘贴即可）")) }, singleLine = true,
                                            shape = FieldShape, colors = appFieldColors(),
                                            visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                            trailingIcon = {
                                                IconButton(onClick = { keyVisible = !keyVisible }) {
                                                    Icon(
                                                        if (keyVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                        contentDescription = if (keyVisible) tr("隐藏密钥") else tr("显示密钥"),
                                                        tint = AppColors.TextDim,
                                                    )
                                                }
                                            },
                                        )
                                        if (advanced || p.id == "custom") {
                                            OutlinedTextField(
                                                baseUrl, { baseUrl = it }, Modifier.fillMaxWidth(),
                                                label = { Text(tr("接口地址")) }, singleLine = true,
                                                shape = FieldShape, colors = appFieldColors(),
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                            )
                                            OutlinedTextField(
                                                model, { model = it }, Modifier.fillMaxWidth(),
                                                label = { Text(tr("模型名称")) }, singleLine = true,
                                                placeholder = { Text(tr("留空使用推荐模型"), color = AppColors.TextDim) },
                                                shape = FieldShape, colors = appFieldColors(),
                                            )
                                        } else {
                                            TextButton(onClick = { advanced = true }) {
                                                Text(tr("高级：改接口地址、模型名称（一般不用改）"), fontSize = AppType.caption)
                                            }
                                        }
                                    }
                                    RowDivider(inset = 16.dp)
                                    SliderRow(
                                        title = tr("最长等联网出字"),
                                        subtitle = tr("超过这个时间还没出字，就用离线译文（离线一直在同时翻）"),
                                        value = timeout,
                                        onValueChange = { timeout = it },
                                        valueRange = 0.8f..5f,
                                        valueText = tr("%.1f 秒").format(timeout),
                                    )
                                    RowDivider(inset = 16.dp)
                                    Column(Modifier.padding(16.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                saveProvider()
                                                testing = true
                                                testOk = null
                                                testResult = tr("测试中…")
                                                scope.launch {
                                                    runCatching { controller.testOnline() }
                                                        .onSuccess { testOk = true; testResult = "“Hello, nice to meet you.” → $it" }
                                                        .onFailure { testOk = false; testResult = it.message ?: tr("未知错误，请检查网址、模型名和密钥后再试") }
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
                                                Text(tr("正在测试…"))
                                            } else {
                                                Icon(Icons.Outlined.NetworkCheck, null, Modifier.size(18.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text(tr("测试连接"))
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
                                title = tr("联网朗读（中文、英文）"),
                                subtitle = tr("小米 MiMo 真人感音色，限时免费；其他语言照旧离线朗读"),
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
                                            Text(tr("去申请免费密钥（小米 MiMo）"))
                                        }
                                        OutlinedTextField(
                                            mimoKey, { mimoKey = it }, Modifier.fillMaxWidth(),
                                            label = { Text(tr("MiMo 密钥（粘贴即可）")) }, singleLine = true,
                                            shape = FieldShape, colors = appFieldColors(),
                                            visualTransformation = if (mimoKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                            trailingIcon = {
                                                IconButton(onClick = { mimoKeyVisible = !mimoKeyVisible }) {
                                                    Icon(
                                                        if (mimoKeyVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                        contentDescription = if (mimoKeyVisible) tr("隐藏密钥") else tr("显示密钥"),
                                                        tint = AppColors.TextDim,
                                                    )
                                                }
                                            },
                                        )
                                    }
                                    RowDivider(inset = 16.dp)
                                    SettingRow(title = tr("中文音色"), onClick = { voiceMenu = "zh" }) {
                                        Text(OnlineVoices.ZH.firstOrNull { it.first == voiceZh }?.second?.let { tr(it) } ?: voiceZh, color = AppColors.Primary, fontSize = AppType.body)
                                    }
                                    RowDivider(inset = 16.dp)
                                    SettingRow(title = tr("英文音色"), onClick = { voiceMenu = "en" }) {
                                        Text(OnlineVoices.EN.firstOrNull { it.first == voiceEn }?.second?.let { tr(it) } ?: voiceEn, color = AppColors.Primary, fontSize = AppType.body)
                                    }
                                    RowDivider(inset = 16.dp)
                                    Column(Modifier.padding(16.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                persist()
                                                ttsTesting = true
                                                ttsTestOk = null
                                                scope.launch {
                                                    val err = controller.testOnlineVoice()
                                                    ttsTestOk = err == null
                                                    ttsTestResult = err ?: tr("已用联网音色念了一句")
                                                    ttsTesting = false
                                                }
                                            },
                                            enabled = !ttsTesting && mimoKey.isNotBlank(),
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        ) {
                                            if (ttsTesting) {
                                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = AppColors.Primary)
                                                Spacer(Modifier.width(8.dp))
                                                Text(tr("正在测试…"))
                                            } else {
                                                Icon(Icons.Outlined.NetworkCheck, null, Modifier.size(18.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text(tr("测试朗读"))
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
                    }
                    "feedback" -> {
                        SettingsGroup(tr("问题反馈")) {
                            // R71：一键上传诊断数据 / 附带录音 / 分享诊断包
                            DiagUploadRows(context, s, controller)
                            RowDivider()
                            // M1：一键真机自测（速度、发热、耗电）
                            SelfTestRows(context, s, controller)
                            RowDivider()
                            SettingRow(
                                title = tr("复制诊断信息"),
                                subtitle = tr("遇到闪退或异常时，复制后发给开发者"),
                                icon = Icons.Outlined.BugReport,
                                onClick = {
                                    clipboard.setText(AnnotatedString(CrashLog.deviceInfo(context)))
                                    copied = true
                                },
                            ) {
                                if (copied) {
                                    StatusBadge(tr("已复制"), AppColors.Success, Icons.Outlined.Check)
                                } else {
                                    Icon(Icons.Outlined.ContentCopy, tr("复制"), tint = AppColors.TextDim, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                    "guide" -> {
                        // 清单第二轮 E2：使用说明（每个功能一行），可重新看一遍第一次进对话页的 3 步引导
                        SettingsGroup(tr("使用说明")) {
                            guideItems().forEachIndexed { i, (t, d) ->
                                if (i > 0) RowDivider()
                                SettingRow(title = t, subtitle = d)
                            }
                        }
                        SettingsGroup(null) {
                            SettingRow(title = tr("再看一遍入门引导"), subtitle = tr("回到对话页时重新显示 3 步引导"), icon = Icons.Outlined.Info, onClick = {
                                Guide.setTourDone(context, false)
                                android.widget.Toast.makeText(context, tr("回到对话页就能看到"), android.widget.Toast.LENGTH_SHORT).show()
                            })
                        }
                    }
                    "languages" -> LanguageManager(controller)
                    "toolbar" -> {
                        // 用户 12-27：顶栏放哪些常用功能、什么顺序自己定；没放上的都还在“更多”菜单里
                        SettingsGroup(tr("放在顶栏上（从左到右）"),
                            footer = tr("屏幕窄放不下时，排在后面的先收进“更多”。正开着的旁听、面对面总会留在顶栏，方便退出。")) {
                            if (topBar.isEmpty()) SettingRow(title = tr("还没放按钮，从下面点“添加”"))
                            topBar.forEachIndexed { i, item ->
                                if (i > 0) RowDivider()
                                ToolbarRow(item, onUp = if (i > 0) ({ topBar = topBar.toMutableList().apply { add(i - 1, removeAt(i)) } }) else null,
                                    onDown = if (i < topBar.lastIndex) ({ topBar = topBar.toMutableList().apply { add(i + 1, removeAt(i)) } }) else null,
                                    onToggle = { topBar = topBar - item }, added = true)
                            }
                        }
                        val rest = BarItem.entries.filter { it !in topBar }
                        if (rest.isNotEmpty()) {
                            SettingsGroup(tr("可以添加")) {
                                rest.forEachIndexed { i, item ->
                                    if (i > 0) RowDivider()
                                    ToolbarRow(item, null, null, onToggle = { topBar = topBar + item }, added = false)
                                }
                            }
                        }
                        if (topBar != DEFAULT_BAR) {
                            TextButton(onClick = { topBar = DEFAULT_BAR }, modifier = Modifier.padding(horizontal = 8.dp)) {
                                Text(tr("恢复默认"))
                            }
                        }
                    }
                    "backup" -> {
                        SettingsGroup(
                            tr("备份"),
                            footer = tr("备份文件存到你选的位置（比如“下载”文件夹或网盘），换手机、卸载重装后从这里导回来；导回来时和手机上现有的合并，不会删掉现有内容。联网密钥和已下载的模型不在备份里。"),
                        ) {
                            SwitchRow(
                                title = tr("备份里包括对话记录"),
                                subtitle = if (backupHistory) tr("对话记录一起备份，文件会大一些") else tr("只备份设置、词表、常用句"),
                                icon = Icons.Outlined.History,
                                checked = backupHistory,
                                onCheckedChange = { backupHistory = it },
                            )
                            RowDivider()
                            SettingRow(
                                title = tr("导出备份"),
                                subtitle = tr("设置、我的词表、收藏的和自己加的常用句"),
                                icon = Icons.Outlined.FileUpload,
                                enabled = !backupBusy,
                                onClick = {
                                    persist(stopAndReload = false)   // 先把这次在设置页改的存下，备份里才是最新的
                                    val day = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.ROOT).format(java.util.Date())
                                    exportLauncher.launch("offline-translator-backup-$day.json")
                                },
                            )
                            RowDivider()
                            SettingRow(
                                title = tr("从备份恢复"),
                                subtitle = tr("选之前导出的备份文件"),
                                icon = Icons.Outlined.FileDownload,
                                enabled = !backupBusy,
                                onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                            )
                        }
                        SettingsGroup(null) {
                            SettingRow(
                                title = tr("恢复默认设置"),
                                subtitle = tr("所有设置回到刚装好时的样子；语言、对话记录、词表、常用句、已下载的模型和联网密钥都不动"),
                                icon = Icons.Outlined.RestartAlt,
                                iconTint = AppColors.Danger,
                                onClick = { confirmReset = true },
                            )
                        }
                        backupMsg?.let { Text(it, color = AppColors.TextDim, fontSize = AppType.caption, modifier = Modifier.padding(horizontal = 4.dp)) }
                    }
                    "about" -> {
                        SettingsGroup(tr("关于")) {
                            SettingRow(title = tr("版本"), icon = Icons.Outlined.Info) {
                                Text(version.ifBlank { "—" }, fontSize = AppType.body, color = AppColors.TextDim)
                            }
                            RowDivider()
                            // R63：App 里直接检查并安装更新（模型和设置保留）
                            val upd = com.offlinetranslator.app.update.AppUpdater.state
                            SettingRow(
                                title = tr("检查更新"),
                                subtitle = when (upd) {
                                    is com.offlinetranslator.app.update.UpdateState.Checking -> tr("正在检查…")
                                    is com.offlinetranslator.app.update.UpdateState.Available -> tr("有新版本 {0}，点这里更新", upd.info.sha)
                                    is com.offlinetranslator.app.update.UpdateState.Downloading -> tr("正在下载新版本 {0}%", (upd.progress * 100).toInt())
                                    is com.offlinetranslator.app.update.UpdateState.Ready,
                                    is com.offlinetranslator.app.update.UpdateState.NeedPermission -> tr("新版本已下载好，点这里安装")
                                    else -> tr("有新版直接在 App 里下载安装，已下载的模型和设置都保留")
                                },
                                icon = Icons.Outlined.SystemUpdate,
                                onClick = {
                                    when (upd) {
                                        is com.offlinetranslator.app.update.UpdateState.Available,
                                        is com.offlinetranslator.app.update.UpdateState.Downloading,
                                        is com.offlinetranslator.app.update.UpdateState.Ready,
                                        is com.offlinetranslator.app.update.UpdateState.NeedPermission ->
                                            com.offlinetranslator.app.update.AppUpdater.showDialog()
                                        else -> com.offlinetranslator.app.update.AppUpdater.check(context, controller.models, manual = true)
                                    }
                                },
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = AppColors.TextDim)
                            }
                            RowDivider()
                            SwitchRow(
                                title = tr("自动检查更新"),
                                subtitle = tr("打开 App 时看看有没有新版本，有就提示"),
                                icon = Icons.Outlined.Update,
                                checked = autoUpdate,
                                onCheckedChange = { autoUpdate = it; com.offlinetranslator.app.update.AppUpdater.setAutoCheck(context, it) },
                            )
                            RowDivider()
                            SettingRow(
                                title = tr("隐私"),
                                subtitle = tr("语音只在本机识别，不会自动上传；对话记录只存在本机。为了生成精确记录，默认会存最近 10 段对话的整段录音，可在“对话与录音”里关掉或一键删除。为了查问题，默认还会留最近 30 句录音、最近约 30 分钟的连续录音和对话页最近约 10 分钟的录屏，只在你点“上传诊断数据”时才发出，可在“问题反馈”里关掉"),
                                icon = Icons.Outlined.Lock,
                                iconTint = AppColors.Success,
                            )
                            RowDivider()
                            SettingRow(
                                title = tr("开源许可"),
                                icon = Icons.Outlined.Description,
                                onClick = { if (onOpenLicenses != null) { persist(); onOpenLicenses() } else showLicenses = true },
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = AppColors.TextDim)
                            }
                        }
                    }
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
                    tr("选择服务商"),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
                LlmProviders.all.groupBy { it.region }.forEach { (region, list) ->
                    Text(
                        tr(region),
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
            title = { Text(if (which == "zh") tr("中文音色") else tr("英文音色")) },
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
                            Text(tr(label), Modifier.weight(1f), color = if (sel) AppColors.Primary else AppColors.Text)
                            if (sel) Icon(Icons.Outlined.Check, tr("已选择"), tint = AppColors.Primary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { voiceMenu = null }) { FitText(tr("关闭")) } },
        )
    }

    if (uiLangMenu) {
        // 12-31 用户：“这个界面语言不全，而且很丑”→ App 支持的语言全列上；一行一种：
        // 左边用该语言自己的写法（看不懂当前界面的人也找得到），右边小字是当前界面语言里的叫法，
        // 选中的整行浅色高亮 + 对勾；对勾位固定留着，没选中的行文字也对得齐。列表太长就在框里滚动。
        AlertDialog(
            onDismissRequest = { uiLangMenu = false },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.Text,
            title = { Text(tr("界面语言")) },
            text = {
                val listState = androidx.compose.foundation.lazy.rememberLazyListState(
                    initialFirstVisibleItemIndex = (L10n.SUPPORTED.indexOf(L10n.lang) - 3).coerceAtLeast(0),
                )
                androidx.compose.foundation.lazy.LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 440.dp),
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(L10n.SUPPORTED.size) { i ->
                        val l = L10n.SUPPORTED[i]
                        val sel = l == L10n.lang
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (sel) AppColors.Primary.copy(alpha = 0.14f) else Color.Transparent)
                                .clickable {
                                    uiLangMenu = false
                                    if (l != L10n.lang) UiLocale.change(context, s, l)
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FitText(
                                l.nativeName, Modifier.weight(1f),
                                color = if (sel) AppColors.Primary else AppColors.Text,
                                fontSize = AppType.body, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                            )
                            if (l.label != l.nativeName) {
                                Spacer(Modifier.width(8.dp))
                                FitText(
                                    l.label, Modifier.widthIn(max = 120.dp),
                                    color = AppColors.TextDim, fontSize = AppType.caption, textAlign = TextAlign.End,
                                )
                            }
                            Box(Modifier.padding(start = 8.dp).size(22.dp), contentAlignment = Alignment.Center) {
                                if (sel) Icon(Icons.Outlined.Check, tr("已选择"), Modifier.size(20.dp), tint = AppColors.Primary)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { uiLangMenu = false }) { FitText(tr("关闭")) } },
        )
    }

    if (bubbleMenu) {
        AlertDialog(
            onDismissRequest = { bubbleMenu = false },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.Text,
            title = { Text(tr("对话里显示什么")) },
            text = {
                Column {
                    (0..4).forEach { v ->
                        val sel = v == bubbleView
                        Row(
                            Modifier.fillMaxWidth().clickable { bubbleView = v; bubbleMenu = false }
                                .heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(bubbleViewLabel(v), Modifier.weight(1f), color = if (sel) AppColors.Primary else AppColors.Text)
                            if (sel) Icon(Icons.Outlined.Check, tr("已选择"), tint = AppColors.Primary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { bubbleMenu = false }) { FitText(tr("关闭")) } },
        )
    }

    if (photoStyleMenu) {
        AlertDialog(
            onDismissRequest = { photoStyleMenu = false },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.Text,
            title = { Text(tr("拍照译文样式")) },
            text = {
                Column {
                    (0..2).forEach { v ->
                        val sel = v == photoStyle
                        Row(
                            Modifier.fillMaxWidth().clickable { photoStyle = v; photoStyleMenu = false }
                                .heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(photoStyleLabel(v), color = if (sel) AppColors.Primary else AppColors.Text)
                                Text(photoStyleHint(v), color = AppColors.TextDim, fontSize = AppType.caption)
                            }
                            if (sel) Icon(Icons.Outlined.Check, tr("已选择"), tint = AppColors.Primary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { photoStyleMenu = false }) { Text(tr("关闭")) } },
        )
    }

    if (enAsrMenu) {
        AlertDialog(
            onDismissRequest = { enAsrMenu = false },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.Text,
            title = { Text(tr("英语识别（标准档）")) },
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
                            if (sel) Icon(Icons.Outlined.Check, tr("已选择"), tint = AppColors.Primary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { enAsrMenu = false }) { FitText(tr("关闭")) } },
        )
    }

    if (ctxMenu) {
        AlertDialog(
            onDismissRequest = { ctxMenu = false },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.Text,
            title = { Text(tr("翻译时参考前文")) },
            text = {
                Column {
                    com.offlinetranslator.app.core.Settings.CONTEXT_CHOICES.forEach { v ->
                        val sel = v == ctxTurns
                        Row(
                            Modifier.fillMaxWidth().clickable { ctxTurns = v; ctxMenu = false }
                                .heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(ctxTurnsName(v) + if (v == com.offlinetranslator.app.core.Settings.CONTEXT_DEFAULT) tr("（推荐）") else "",
                                Modifier.weight(1f), color = if (sel) AppColors.Primary else AppColors.Text)
                            if (sel) Icon(Icons.Outlined.Check, tr("已选择"), tint = AppColors.Primary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { ctxMenu = false }) { FitText(tr("关闭")) } },
        )
    }

    if (genderMenu == 3) {
        AlertDialog(
            onDismissRequest = { genderMenu = 0 },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.Text,
            title = { Text(tr("说话口气")) },
            text = {
                Column {
                    listOf("polite", "casual").forEach { v ->
                        val sel = v == formality
                        Row(
                            Modifier.fillMaxWidth().clickable { formality = v; genderMenu = 0 }
                                .heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(if (v == "casual") tr("随意") else tr("礼貌") + tr("（推荐）"), Modifier.weight(1f),
                                color = if (sel) AppColors.Primary else AppColors.Text)
                            if (sel) Icon(Icons.Outlined.Check, tr("已选择"), tint = AppColors.Primary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { genderMenu = 0 }) { FitText(tr("关闭")) } },
        )
    }

    if (genderMenu == 1 || genderMenu == 2) {
        val cur = if (genderMenu == 1) myGender else partnerGender
        AlertDialog(
            onDismissRequest = { genderMenu = 0 },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.Text,
            title = { Text(if (genderMenu == 1) tr("我的性别") else tr("对方的性别")) },
            text = {
                Column {
                    listOf("", "m", "f").forEach { v ->
                        val sel = v == cur
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                if (genderMenu == 1) myGender = v else partnerGender = v
                                genderMenu = 0
                            }.heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(genderName(v), Modifier.weight(1f), color = if (sel) AppColors.Primary else AppColors.Text)
                            if (sel) Icon(Icons.Outlined.Check, tr("已选择"), tint = AppColors.Primary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { genderMenu = 0 }) { FitText(tr("关闭")) } },
        )
    }

    if (earSpeedMenu) {
        AlertDialog(
            onDismissRequest = { earSpeedMenu = false },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.Text,
            title = { Text(tr("耳机语速")) },
            text = {
                Column {
                    com.offlinetranslator.app.core.EarPace.SPEEDS.forEach { v ->
                        val sel = kotlin.math.abs(v - earSpeed) < 0.01f
                        Row(
                            Modifier.fillMaxWidth().clickable { earSpeed = v; earSpeedMenu = false }
                                .heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${earSpeedName(v)}（%.1f×）".format(v), Modifier.weight(1f), color = if (sel) AppColors.Primary else AppColors.Text)
                            if (sel) Icon(Icons.Outlined.Check, tr("已选择"), tint = AppColors.Primary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { earSpeedMenu = false }) { FitText(tr("关闭")) } },
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.Text,
            title = { Text(tr("恢复默认设置？")) },
            text = { Text(tr("所有设置回到刚装好时的样子；语言、对话记录、词表、常用句、已下载的模型和联网密钥都不动。")) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    val ui = s.uiLang
                    s.resetToDefaults()
                    leaveAfterBulkChange(ui)
                }) { Text(tr("恢复默认"), color = AppColors.Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(tr("取消")) } },
        )
    }

    choiceMenu?.let { which ->
        val (title, options) = when (which) {
            "theme" -> tr("深色模式") to listOf(
                com.offlinetranslator.app.core.Settings.THEME_SYSTEM, com.offlinetranslator.app.core.Settings.THEME_LIGHT,
                com.offlinetranslator.app.core.Settings.THEME_DARK,
            ).map { it to themeLabel(it) }
            "speakWho" -> tr("自动朗读念谁的话") to listOf(
                com.offlinetranslator.app.core.Settings.SPEAK_BOTH, com.offlinetranslator.app.core.Settings.SPEAK_PARTNER,
                com.offlinetranslator.app.core.Settings.SPEAK_MINE,
            ).map { it to speakWhoLabel(it, long = true) }
            "voiceOut" -> tr("念给对方听的声音") to VOICE_CODES.indices.map { it to voiceLabel(VOICE_CODES[it], out = true) }
            "voiceIn" -> tr("念给我听的声音") to VOICE_CODES.indices.map { it to voiceLabel(VOICE_CODES[it], out = false) }
            "scene" -> tr("场景") to com.offlinetranslator.app.core.Settings.SCENES.indices.map { it to sceneLabel(com.offlinetranslator.app.core.Settings.SCENES[it]) }
            else -> tr("对话记录保留多久") to com.offlinetranslator.app.core.Settings.HISTORY_KEEP_CHOICES.map { it to historyKeepLabel(it) }
        }
        val current = when (which) {
            "theme" -> themeMode; "speakWho" -> speakWho
            "voiceOut" -> VOICE_CODES.indexOf(voiceOut); "voiceIn" -> VOICE_CODES.indexOf(voiceIn)
            "scene" -> com.offlinetranslator.app.core.Settings.SCENES.indexOf(sceneMode)
            else -> historyKeep
        }
        AlertDialog(
            onDismissRequest = { choiceMenu = null },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.Text,
            title = { Text(title) },
            text = {
                Column {
                    options.forEach { (v, label) ->
                        val sel = v == current
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                when (which) {
                                    "theme" -> { themeMode = v; themeModeState.intValue = v }   // 马上看到效果
                                    "speakWho" -> speakWho = v
                                    "voiceOut" -> voiceOut = VOICE_CODES[v]
                                    "voiceIn" -> voiceIn = VOICE_CODES[v]
                                    "scene" -> sceneMode = com.offlinetranslator.app.core.Settings.SCENES[v]
                                    else -> historyKeep = v
                                }
                                choiceMenu = null
                            }.heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, Modifier.weight(1f), color = if (sel) AppColors.Primary else AppColors.Text)
                            if (sel) Icon(Icons.Outlined.Check, tr("已选择"), tint = AppColors.Primary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choiceMenu = null }) { Text(tr("关闭")) } },
        )
    }

    if (showLicenses) LicensesDialog { showLicenses = false }
}

private fun themeLabel(m: Int) = when (m) {
    com.offlinetranslator.app.core.Settings.THEME_LIGHT -> tr("浅色")
    com.offlinetranslator.app.core.Settings.THEME_DARK -> tr("深色")
    else -> tr("跟随系统")
}

private fun speakWhoLabel(m: Int, long: Boolean = false) = when (m) {
    com.offlinetranslator.app.core.Settings.SPEAK_PARTNER -> if (long) tr("只念对方说的（译成我的语言念给我听）") else tr("只念对方的")
    com.offlinetranslator.app.core.Settings.SPEAK_MINE -> if (long) tr("只念我说的（译成对方语言念给对方听）") else tr("只念我的")
    else -> if (long) tr("两边说的都念") else tr("都念")
}

private fun sceneLabel(v: String) = when (v) {
    "food" -> tr("餐厅点菜"); "hotel" -> tr("酒店住宿"); "transit" -> tr("交通出行"); "shop" -> tr("购物付款")
    "medical" -> tr("看病买药"); "work" -> tr("工作商务"); "date" -> tr("约会交友")
    else -> tr("日常")
}

/** 朗读声音选项：""（默认）/ 女 / 男 */
private val VOICE_CODES = listOf("", "f", "m")

private fun voiceLabel(v: String, out: Boolean) = when (v) {
    "f" -> tr("女声")
    "m" -> tr("男声")
    else -> if (out) tr("跟我的性别") else tr("默认")
}

private fun historyKeepLabel(d: Int) = when (d) {
    0 -> tr("一直保留")
    else -> tr("{0} 天", d)
}

private fun photoStyleLabel(v: Int) = when (v) {
    1 -> tr("白底黑字")
    2 -> tr("贴近原图")
    else -> tr("醒目")
}

private fun photoStyleHint(v: Int) = when (v) {
    1 -> tr("白色底框、黑色字，最清楚，但和原图不搭")
    2 -> tr("底色、字色照原图，最自然，花哨的底上不太显眼")
    else -> tr("底色跟原图走但拉开反差，粗体字加细边，一眼看出哪里是译文")
}

private fun bubbleViewLabel(v: Int) = when (v) {
    1 -> tr("都显示，突出原文")
    2 -> tr("都显示，突出译文")
    3 -> tr("只显示译文")
    4 -> tr("只显示原文")
    else -> tr("自动（自己说的突出原文，对方说的突出译文）")
}

/** 设置子页的标题，和首页“全部设置”里的入口名一致 */
private fun settingsPageTitle(p: String) = when (p) {
    "languages" -> tr("语言管理")
    "talk" -> tr("对话与录音")
    "display" -> tr("显示")
    "speak" -> tr("朗读")
    "translate" -> tr("翻译与词表")
    "speed" -> tr("速度与模型")
    "caption" -> tr("实时字幕")
    "online" -> tr("联网增强")
    "feedback" -> tr("问题反馈")
    "about" -> tr("关于")
    "backup" -> tr("备份和恢复")
    "guide" -> tr("使用说明")
    "toolbar" -> tr("顶栏按钮")
    else -> tr("设置")
}

/** 顶栏按钮的名字和说明（设置→显示→顶栏按钮） */
private fun barItemName(i: BarItem) = when (i) {
    BarItem.MODE -> tr("按住说/连续对话")
    BarItem.FLIP -> tr("自己用/面对面")
    BarItem.LISTEN -> tr("旁听")
    BarItem.PHOTO -> tr("拍照翻译")
    BarItem.SPEAK -> tr("朗读开关")
    BarItem.INTIMATE -> tr("亲密模式")
    BarItem.NOISY -> tr("嘈杂环境")
    BarItem.CAPTION -> tr("视频实时字幕")
    BarItem.FILE -> tr("翻译录音/视频")
    BarItem.HISTORY -> tr("对话记录")
    BarItem.SUMMARY -> tr("对话摘要")
    BarItem.PAIR -> tr("扫码双机对话")
    BarItem.SETTINGS -> tr("设置")
}

private fun barItemIcon(i: BarItem): androidx.compose.ui.graphics.vector.ImageVector = when (i) {
    BarItem.MODE -> Icons.Outlined.TouchApp
    BarItem.FLIP -> Icons.Outlined.People
    BarItem.LISTEN -> Icons.Outlined.Hearing
    BarItem.PHOTO -> Icons.Outlined.PhotoCamera
    BarItem.SPEAK -> Icons.Outlined.RecordVoiceOver
    BarItem.INTIMATE -> Icons.Outlined.FavoriteBorder
    BarItem.NOISY -> Icons.Outlined.NoiseAware
    BarItem.CAPTION -> Icons.Outlined.Subtitles
    BarItem.FILE -> Icons.Outlined.AudioFile
    BarItem.HISTORY -> Icons.Outlined.History
    BarItem.SUMMARY -> Icons.Outlined.Summarize
    BarItem.PAIR -> Icons.Outlined.QrCode2
    BarItem.SETTINGS -> Icons.Outlined.Settings
}

/** 顶栏按钮一行：图标 + 名字；已放上的右边有上移/下移/移除，没放上的右边是“添加” */
@Composable
private fun ToolbarRow(item: BarItem, onUp: (() -> Unit)?, onDown: (() -> Unit)?, onToggle: () -> Unit, added: Boolean) {
    SettingRow(title = barItemName(item), icon = barItemIcon(item)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (added) {
                IconButton(onClick = { onUp?.invoke() }, enabled = onUp != null) {
                    Icon(Icons.Filled.KeyboardArrowUp, tr("往前挪"))
                }
                IconButton(onClick = { onDown?.invoke() }, enabled = onDown != null) {
                    Icon(Icons.Filled.KeyboardArrowDown, tr("往后挪"))
                }
                IconButton(onClick = onToggle) { Icon(Icons.Filled.RemoveCircleOutline, tr("从顶栏移除"), tint = AppColors.TextDim) }
            } else {
                TextButton(onClick = onToggle) { FitText(tr("添加")) }
            }
        }
    }
}

/** 首页进子页的入口行：图标 + 名称 + 这页有什么 + 右边当前状态和箭头 */
@Composable
private fun NavRow(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, value: String? = null, onClick: () -> Unit) {
    SettingRow(title = title, subtitle = subtitle, icon = icon, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (value != null) {
                Text(value, color = AppColors.TextDim, fontSize = AppType.body, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(4.dp))
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = AppColors.TextDim)
        }
    }
}

private fun enAsrLabel(m: ModelCatalog.EnAsrMode) = when (m) {
    ModelCatalog.EnAsrMode.AUTO -> tr("自动")
    ModelCatalog.EnAsrMode.FAST -> tr("快速模型")
    ModelCatalog.EnAsrMode.SENSEVOICE -> tr("抗噪模型")
}

private fun enAsrSubtitle(m: ModelCatalog.EnAsrMode) = when (m) {
    ModelCatalog.EnAsrMode.AUTO -> tr("安静时用快速模型（VoxNexus），很吵时换抗噪模型（Cohere）")
    ModelCatalog.EnAsrMode.FAST -> tr("一律用 VoxNexus：最快，安静时够准")
    ModelCatalog.EnAsrMode.SENSEVOICE -> tr("一律用 Cohere 抗噪模型：外放、嘈杂时更准，慢一些")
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
                tr(p.name),
                fontSize = AppType.source,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) AppColors.Primary else AppColors.Text,
            )
            val host = p.baseUrl.removePrefix("https://").removePrefix("http://").substringBefore('/')
            Text(
                host.ifBlank { tr("填写任意 OpenAI 兼容接口") },
                fontSize = AppType.caption,
                color = AppColors.TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Icon(Icons.Outlined.Check, tr("已选择"), tint = AppColors.Primary)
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
                    if (ok) tr("连接成功") else tr("连接失败"),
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
    "sherpa-onnx" to trKey("语音识别与朗读运行库 · Apache-2.0"),
    "llama.cpp" to trKey("离线翻译推理 · MIT"),
    "Silero VAD" to trKey("说话检测 · MIT"),
    trKey("腾讯混元 Hy-MT3") to trKey("离线翻译模型 · Apache-2.0"),
    "SenseVoice Small" to trKey("中英日语音识别 · FunASR 模型许可"),
    trKey("小米 Zipformer 普通话") to trKey("语音识别 · Apache-2.0"),
    trKey("Zipformer 越南语 / 泰语") to trKey("语音识别 · Apache-2.0"),
    "Supertonic" to trKey("英日越朗读 · 代码 MIT，权重 OpenRAIL-M"),
    "OkHttp" to trKey("网络下载 · Apache-2.0"),
    "Apache Commons Compress" to trKey("模型解压 · Apache-2.0"),
    "Jetpack Compose / AndroidX" to trKey("界面框架 · Apache-2.0"),
)

@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.Surface,
        titleContentColor = AppColors.Text,
        textContentColor = AppColors.Text,
        icon = { Icon(Icons.Outlined.Description, null, tint = AppColors.Primary) },
        title = { Text(tr("开源许可")) },
        text = {
            Column(
                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(tr("本应用使用了以下开源组件和模型，感谢作者们的工作。"), fontSize = AppType.body, color = AppColors.TextDim)
                LICENSES.forEach { (name, desc) ->
                    Column {
                        Text(tr(name), fontSize = AppType.body, fontWeight = FontWeight.SemiBold)
                        Text(tr(desc), fontSize = AppType.caption, color = AppColors.TextDim)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { FitText(tr("好的")) } },
    )
}


/** 实时字幕的个性化（用户 12-21：可个性化但简单、必要时有说明）：字号、背景深浅、要不要显示原文。存在悬浮窗自己的设置里，下次打开字幕生效。 */
@Composable
private fun CaptionSettings(context: android.content.Context) {
    val prefs = remember { context.getSharedPreferences(com.offlinetranslator.app.media.CaptionOverlay.PREFS, android.content.Context.MODE_PRIVATE) }
    var size by remember { mutableStateOf(prefs.getFloat(com.offlinetranslator.app.media.CaptionOverlay.KEY_SIZE, 18f)) }
    var rows by remember { mutableStateOf(com.offlinetranslator.app.media.CaptionOverlay.rowsOf(context).toFloat()) }
    var color by remember { mutableStateOf(com.offlinetranslator.app.media.CaptionOverlay.colorOf(context)) }
    var bg by remember { mutableStateOf(prefs.getFloat(com.offlinetranslator.app.media.CaptionOverlay.KEY_BG, 0.6f)) }
    var mode by remember { mutableStateOf(com.offlinetranslator.app.media.CaptionOverlay.modeOf(context)) }
    SettingsGroup(
        tr("视频实时字幕"),
        footer = tr("在对话页右上角菜单点“实时字幕”那一项打开，字幕浮在别的软件上面，可上下拖动、点 × 关掉。"),
    ) {
        // 视频里说的语言：默认自动（对方语言 / 我的语言之间判断），也能直接指定（用户 12-22）
        var srcLang by remember { mutableStateOf(com.offlinetranslator.app.media.CaptionLang.fixed(context)) }
        var langMenu by remember { mutableStateOf(false) }
        SettingRow(
            title = tr("视频里说的语言"),
            subtitle = tr("默认自动：在对方语言和我的语言之间每句判断；看别的语言的视频可直接选。字幕右下角的语言标签也能点着换"),
            onClick = { langMenu = true },
        ) {
            Text(srcLang?.label ?: tr("自动"), color = AppColors.Primary, fontSize = AppType.body)
        }
        if (langMenu) {
            AlertDialog(
                onDismissRequest = { langMenu = false },
                containerColor = AppColors.Surface,
                titleContentColor = AppColors.Text,
                textContentColor = AppColors.Text,
                title = { Text(tr("视频里说的语言")) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        (listOf<com.offlinetranslator.app.core.Lang?>(null) + com.offlinetranslator.app.core.Lang.entries).forEach { l ->
                            val sel = l == srcLang
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    langMenu = false
                                    if (com.offlinetranslator.app.media.CaptionLang.choose(context, l)) srcLang = l
                                }.heightIn(min = 52.dp).padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    l?.label ?: com.offlinetranslator.app.media.CaptionLang.autoLabel(context),
                                    Modifier.weight(1f), color = if (sel) AppColors.Primary else AppColors.Text, fontSize = AppType.source,
                                )
                                if (sel) Icon(Icons.Outlined.Check, tr("已选择"), tint = AppColors.Primary)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { langMenu = false }) { FitText(tr("关闭")) } },
            )
        }
        RowDivider()
        // 字幕翻成哪种语言：默认跟着“我的语言”（用户 12-22：“实时字幕不光是识别，还有对应的翻译字幕呢”）
        var dstLang by remember {
            mutableStateOf(if (com.offlinetranslator.app.media.CaptionLang.targetChosen(context)) com.offlinetranslator.app.media.CaptionLang.target(context) else null)
        }
        var dstMenu by remember { mutableStateOf(false) }
        SettingRow(
            title = tr("字幕翻成"),
            subtitle = tr("默认跟着我的语言；想看别的语言的字幕可以在这里换"),
            onClick = { dstMenu = true },
        ) {
            Text(dstLang?.label ?: com.offlinetranslator.app.media.CaptionLang.target(context).label, color = AppColors.Primary, fontSize = AppType.body)
        }
        if (dstMenu) {
            AlertDialog(
                onDismissRequest = { dstMenu = false },
                containerColor = AppColors.Surface,
                titleContentColor = AppColors.Text,
                textContentColor = AppColors.Text,
                title = { Text(tr("字幕翻成")) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        (listOf<com.offlinetranslator.app.core.Lang?>(null) + com.offlinetranslator.app.core.Lang.entries).forEach { l ->
                            val sel = l == dstLang
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    dstMenu = false
                                    com.offlinetranslator.app.media.CaptionLang.setTarget(context, l); dstLang = l
                                }.heightIn(min = 52.dp).padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    l?.label ?: com.offlinetranslator.app.media.CaptionLang.myLangLabel(context),
                                    Modifier.weight(1f), color = if (sel) AppColors.Primary else AppColors.Text, fontSize = AppType.source,
                                )
                                if (sel) Icon(Icons.Outlined.Check, tr("已选择"), tint = AppColors.Primary)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { dstMenu = false }) { FitText(tr("关闭")) } },
            )
        }
        RowDivider()
        SliderRow(
            title = tr("字号"), value = size, valueRange = 8f..36f, steps = 27,   // 用户 12-27 嫌档位少：两头放宽、每 1 号一档
            valueText = "${Math.round(size)}",
            onValueChange = { size = Math.round(it).toFloat(); prefs.edit().putFloat(com.offlinetranslator.app.media.CaptionOverlay.KEY_SIZE, it).apply() },
        )
        RowDivider()
        SliderRow(
            title = tr("字幕行数"), value = rows, valueRange = 2f..8f, steps = 5,
            valueText = tr("{0} 行", Math.round(rows)),
            subtitle = tr("行数多一点，前面几句会留在上面，修正后的译文也看得到。也可以直接拖字幕框左下角的小把手调宽窄和行数"),
            onValueChange = { rows = it; prefs.edit().putInt(com.offlinetranslator.app.media.CaptionOverlay.KEY_ROWS, Math.round(it)).apply() },
        )
        RowDivider()
        // 字的颜色：现成色块点一下就换（不用调色盘）
        SettingRow(title = tr("文字颜色"), subtitle = tr("点一个颜色，字幕马上换"))
        // 色块单独占一行，每个可点的地方 44dp（以前只有 18–24dp，不好点中）
        Row(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            com.offlinetranslator.app.media.CaptionOverlay.COLORS.forEach { c ->
                val sel = c == color
                androidx.compose.foundation.layout.Box(
                    Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .clickable { color = c; prefs.edit().putInt(com.offlinetranslator.app.media.CaptionOverlay.KEY_COLOR, c).apply() },
                    contentAlignment = Alignment.Center,
                ) { androidx.compose.foundation.layout.Box(
                    Modifier.size(if (sel) 32.dp else 26.dp)
                        .background(if (sel) AppColors.Primary else androidx.compose.ui.graphics.Color.Transparent, androidx.compose.foundation.shape.CircleShape)
                        .padding(3.dp)
                        .background(androidx.compose.ui.graphics.Color(c), androidx.compose.foundation.shape.CircleShape),
                ) }
            }
        }
        RowDivider()
        SliderRow(
            title = tr("背景深浅"), value = bg, valueRange = 0f..0.8f, steps = 7,
            valueText = when { bg < 0.05f -> tr("无"); bg < 0.4f -> tr("浅"); bg < 0.65f -> tr("中"); else -> tr("深") },
            subtitle = tr("浅一点能看清后面的画面，深一点字更清楚"),
            onValueChange = { bg = it; prefs.edit().putFloat(com.offlinetranslator.app.media.CaptionOverlay.KEY_BG, it).apply() },
        )
        RowDivider()
        // 显示什么：只译文（默认）/ 只原文 / 两个一起（用户 12-22）
        val modes = listOf(com.offlinetranslator.app.media.CaptionOverlay.MODE_TR to tr("只显示翻译"), com.offlinetranslator.app.media.CaptionOverlay.MODE_SRC to tr("只显示原文"), com.offlinetranslator.app.media.CaptionOverlay.MODE_BOTH to tr("翻译和原文一起"))
        var modeMenu by remember { mutableStateOf(false) }
        SettingRow(
            title = tr("字幕显示"),
            subtitle = tr("默认只显示翻译；也可以只看原文，或两行一起看"),
            onClick = { modeMenu = true },
        ) {
            Text(modes.first { it.first == mode }.second, color = AppColors.Primary, fontSize = AppType.body)
        }
        if (modeMenu) {
            AlertDialog(
                onDismissRequest = { modeMenu = false },
                containerColor = AppColors.Surface,
                titleContentColor = AppColors.Text,
                textContentColor = AppColors.Text,
                title = { Text(tr("字幕显示")) },
                text = {
                    Column {
                        modes.forEach { (k, name) ->
                            val sel = k == mode
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    modeMenu = false
                                    mode = k
                                    prefs.edit().putString(com.offlinetranslator.app.media.CaptionOverlay.KEY_MODE, k).apply()
                                }.heightIn(min = 52.dp).padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(name, Modifier.weight(1f), color = if (sel) AppColors.Primary else AppColors.Text, fontSize = AppType.source)
                                if (sel) Icon(Icons.Outlined.Check, tr("已选择"), tint = AppColors.Primary)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { modeMenu = false }) { FitText(tr("关闭")) } },
            )
        }
        RowDivider()
        // 译文出字方式：稳定（默认）/ 紧跟（用户 12-22：“可以，做两个模式用户可选择”）
        val CO = com.offlinetranslator.app.media.CaptionOverlay
        val paces = listOf(
            Triple(CO.PACE_STEADY, tr("稳定"), tr("说完半句才出译文，出来的字基本不再改")),
            Triple(CO.PACE_EAGER, tr("紧跟"), tr("刚听到就先翻出来，跟得更紧；最后淡色的几个字会边听边改")),
        )
        var pace by remember { mutableStateOf(if (CO.eagerOf(context)) CO.PACE_EAGER else CO.PACE_STEADY) }
        var paceMenu by remember { mutableStateOf(false) }
        SettingRow(
            title = tr("译文出字方式"),
            subtitle = tr("稳定：字不乱跳；紧跟：更接近同声传译，但淡色部分会变"),
            onClick = { paceMenu = true },
        ) {
            Text(paces.first { it.first == pace }.second, color = AppColors.Primary, fontSize = AppType.body)
        }
        if (paceMenu) {
            AlertDialog(
                onDismissRequest = { paceMenu = false },
                containerColor = AppColors.Surface,
                titleContentColor = AppColors.Text,
                textContentColor = AppColors.Text,
                title = { Text(tr("译文出字方式")) },
                text = {
                    Column {
                        paces.forEach { (k, name, note) ->
                            val sel = k == pace
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    paceMenu = false
                                    pace = k
                                    prefs.edit().putString(com.offlinetranslator.app.media.CaptionOverlay.KEY_PACE, k).apply()
                                }.heightIn(min = 52.dp).padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                    Text(name, color = if (sel) AppColors.Primary else AppColors.Text, fontSize = AppType.source)
                                    Text(note, color = AppColors.TextDim, fontSize = AppType.caption)
                                }
                                if (sel) Icon(Icons.Outlined.Check, tr("已选择"), tint = AppColors.Primary)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { paceMenu = false }) { FitText(tr("关闭")) } },
            )
        }
    }
}

/** 性别设置的显示名 */
private fun genderName(v: String): String = when (v) {
    "m" -> tr("男")
    "f" -> tr("女")
    else -> tr("不填")
}

/** 带前文几句的显示名 */
private fun ctxTurnsName(n: Int): String = when {
    n == com.offlinetranslator.app.core.Settings.CONTEXT_AUTO -> tr("自动")
    n == 0 -> tr("不参考")
    else -> tr("前 {0} 句", n)
}


/** R110：保存对话录音开关 + 删除全部录音（对话记录里的“生成精确记录”用） */
@Composable
private fun ConvAudioRows(s: com.offlinetranslator.app.core.Settings) {
    var save by remember { mutableStateOf(s.saveConvAudio) }
    var bytes by remember { mutableStateOf(-1L) }
    var confirm by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.offlinetranslator.app.refine.ConvAudio.bytes() } }
    SwitchRow(
        title = tr("保存对话录音"),
        subtitle = if (save) tr("对话时把录音存在手机里，用完可在“对话记录”里生成更准、分说话人的精确记录。只留最近 10 段对话，不上传")
        else tr("不保存录音，对话记录只有对话时的文字"),
        icon = Icons.Outlined.Mic,
        checked = save,
        onCheckedChange = { save = it; s.saveConvAudio = it; com.offlinetranslator.app.refine.ConvAudio.enabled = it },
    )
    RowDivider()
    SettingRow(
        title = tr("删除全部对话录音"),
        subtitle = if (bytes > 0) tr("现在占用 {0}；已生成的精确记录保留", formatBytesMb(bytes)) else tr("现在没有保存的录音"),
        icon = Icons.Outlined.Delete,
        iconTint = AppColors.Danger,
        enabled = bytes > 0,
        onClick = { confirm = true },
    )
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(tr("删除全部对话录音？")) },
            text = { Text(tr("删除后这些对话就不能再生成精确记录了，对话文字和已生成的精确记录不受影响。")) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    scope.launch {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.offlinetranslator.app.refine.ConvAudio.clear() }
                        bytes = 0L
                        android.widget.Toast.makeText(ctx, tr("已删除全部对话录音"), android.widget.Toast.LENGTH_SHORT).show()
                    }
                }) { Text(tr("删除"), color = AppColors.Danger) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { FitText(tr("取消")) } },
        )
    }
}

private fun formatBytesMb(bytes: Long): String =
    if (bytes < 1_000_000) "%.1f MB".format(java.util.Locale.ROOT, bytes / 1_000_000.0) else "%d MB".format(java.util.Locale.ROOT, (bytes + 500_000) / 1_000_000)
