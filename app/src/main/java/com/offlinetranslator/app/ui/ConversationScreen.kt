package com.offlinetranslator.app.ui

import com.offlinetranslator.app.i18n.tr
import com.offlinetranslator.app.pair.PairHub
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.NoiseAware
import androidx.compose.material.icons.filled.NoiseControlOff
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HearingDisabled
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onClick
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Message
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.core.UiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 分屏对话：上半屏属于对方（面对面模式下倒过来朝向对方），下半屏属于自己。
 * 每半屏只显示自己那种语言：自己说的看原文，对方说的看大字译文。
 * 中间工具条：语言胶囊、自动/轮流、面对面/自己用、更多。
 *
 * 六个状态的反馈：待命（按钮呼吸光）、聆听（声波环随音量跳动 + 说话方一侧高亮 + 轻震）、
 * 识别中（三点跳动）、翻译中（译文逐字淡入）、朗读中（喇叭 + 柔和脉动）、出错/没听清（卡片内温和提示 + 双震）。
 */
@Composable
fun ConversationScreen(
    controller: ConversationController,
    onOpenModels: () -> Unit,
    onOpenSettings: () -> Unit,
    /** 设置里的“联网增强”那一页 */
    onOpenOnline: () -> Unit = onOpenSettings,
    onOpenHistory: () -> Unit = {},
    onOpenPhoto: () -> Unit = {},
    launch: com.offlinetranslator.app.launch.LaunchAction? = null,
    onLaunchConsumed: () -> Unit = {},
    onOpenFile: () -> Unit = {},
    onOpenCaption: () -> Unit = {},
    /** 设置里的“语言管理”那一页（R114） */
    onOpenLanguages: () -> Unit = onOpenSettings,
    /** 这对语言的对话模型都装好了（进页面、换语言时各调一次）：后台顺带把拍照翻译的认字模型、旁听/耳机同传的声纹模型装上 */
    onPairReady: (Lang, Lang) -> Unit = { _, _ -> },
) {
    // 整页只看“不含气泡”的那部分状态（R66 第二轮）：逐字译文每 50 ms 更新一次气泡列表，
    // 以前整页都跟着重组；现在气泡只在列表里读（LiveConversationList），整页只在按钮/提示等变化时重组
    val state by remember(controller) {
        controller.state.map { it.chrome() }.distinctUntilChanged()
    }.collectAsState(controller.state.value.chrome())
    val noMessages by remember(controller) {
        controller.state.map { it.messages.isEmpty() }.distinctUntilChanged()
    }.collectAsState(controller.state.value.messages.isEmpty())
    // 整页根部每次重组记一次（R66 流畅度回归测试 SmoothnessTest 用：音量变化不许让整页重组）
    SideEffect { RecomposeProbe.conversationRoot++ }
    // R71 第二批：开发测试阶段录下对话页画面（只录本 App 窗口，离开对话页/切到后台就停），上传诊断数据时一起带上
    val diagActivity = LocalContext.current as? android.app.Activity
    val diagLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(diagActivity, diagLifecycle) {
        val act = diagActivity
        val isActive = {
            val st = controller.state.value
            st.activeSide != null || st.autoListening || st.holding || st.busy || st.speaking || st.manualRecording
        }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME ->
                    if (act != null && controller.settings.diagScreenRecord) com.offlinetranslator.app.diag.ScreenRecorder.start(act, isActive)
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> com.offlinetranslator.app.diag.ScreenRecorder.stop()
                else -> {}
            }
        }
        diagLifecycle.lifecycle.addObserver(observer)
        onDispose {
            diagLifecycle.lifecycle.removeObserver(observer)
            com.offlinetranslator.app.diag.ScreenRecorder.stop()
        }
    }
    var myLang by remember { mutableStateOf(controller.settings.myLang) }
    var partnerLang by remember { mutableStateOf(controller.settings.partnerLang) }
    var flip by remember { mutableStateOf(controller.settings.flipPartner) }
    LaunchedEffect(Unit) {
        bubbleViewState.intValue = controller.settings.bubbleView
        bubbleFontState.intValue = controller.settings.bubbleFont
        longParasState.value = controller.settings.longParas
        romanizeState.value = controller.settings.showRomanize
        com.offlinetranslator.app.core.Romanize.enabled = romanizeState.value
        topBarState.value = parseBar(controller.settings.topBar)
    }
    // 日文读音词典：开着附读音、两种语言里有日语才在后台加载，关掉或换走日语就放掉（12-31）
    LaunchedEffect(romanizeState.value, myLang, partnerLang) {
        com.offlinetranslator.app.core.Romanize.enabled = romanizeState.value
        com.offlinetranslator.app.core.Romanize.prepareFor(listOf(myLang.code, partnerLang.code))
    }
    var intimateOn by remember { mutableStateOf(controller.settings.intimateMode) }
    var noisyOn by remember { mutableStateOf(controller.settings.noisyMode) }
    var autoOn by remember { mutableStateOf(controller.autoMode) }
    var listenOn by remember { mutableStateOf(controller.listenMode) }
    var toast by remember { mutableStateOf<String?>(null) }
    var cardFor by remember { mutableStateOf<Message?>(null) }
    var editFor by remember { mutableStateOf<Message?>(null) }
    // F1 打字翻译 / F3 常用句（null = 没打开；打字框的字符串是预填内容）
    var typeWith by remember { mutableStateOf<String?>(null) }
    var phrasesOpen by remember { mutableStateOf(false) }
    var summaryOpen by remember { mutableStateOf(false) }
    // 双机对话（R105）：扫码给对方看
    var pairOpen by rememberSaveable { mutableStateOf(false) }
    // 后台下完模型后也要重算（审查 B5：黄条不消失、一键开始仍判缺模型）
    val downloadsDone = (androidx.compose.ui.platform.LocalContext.current.applicationContext as? com.offlinetranslator.app.TranslatorApp)?.downloads?.finished?.intValue ?: 0
    val missing = remember(myLang, partnerLang, downloadsDone) { controller.missingPacks() }
    // 用户 12-22“默认安好”：拍照认字模型（含泰/韩/越增强包）跟着语言对自动装，不等第一次拍照再提示
    // 嘈杂开关打开后也再走一次：开关要用的抗噪模型（大号 Cohere）按同样的 Wi‑Fi 规则自动补下（R125）
    LaunchedEffect(myLang, partnerLang, missing.isEmpty(), noisyOn) { if (missing.isEmpty()) onPairReady(myLang, partnerLang) }
    // 选了高质量档却在用标准翻译模型：挂一条提示，点一下重试
    val mtStatus by com.offlinetranslator.app.mt.MtStatus.state.collectAsState()
    val mtFallback = mtStatus.fallback != null && missing.isEmpty()
    // H2（D-008J）：朗读开着、这对语言里有要靠手机系统朗读却没装语音的（泰语没下可选 MMS 时最常见）→ 挂一条提示
    val noSystemVoice by controller.speaker.missingSystemVoices.collectAsState()
    val haptics = rememberHaptics()
    val reduceMotion = rememberReduceMotion()
    val context = LocalContext.current

    // R54 朗读开关、按住说话
    var speakOn by remember { mutableStateOf(controller.settings.speakEnabled) }
    val voiceMissing: Lang? = if (speakOn && missing.isEmpty() && !mtFallback) listOf(partnerLang, myLang).firstOrNull { it in noSystemVoice } else null
    val onSpeakToggle: () -> Unit = {
        speakOn = !speakOn
        controller.setSpeakEnabled(speakOn)
        toast = if (speakOn) tr("朗读已打开：译文会念出来") else tr("朗读已关闭：只显示文字")
    }
    // R125 嘈杂环境开关：对话页底下和“打字翻译、常用句、朗读”排在一起（用户 12-30），设置里也有
    val onNoisyToggle: () -> Unit = {
        noisyOn = !noisyOn
        val ready = controller.setNoisyMode(noisyOn)
        toast = when {
            !noisyOn -> tr("嘈杂环境已关闭：按每句吵不吵自动选，更快")
            ready -> tr("嘈杂环境已打开：用更抗噪的识别，更准，每句稍慢")
            else -> tr("嘈杂环境已打开：抗噪模型下载好后生效（连 Wi‑Fi 自动下载）")
        }
    }
    val pressStart: (Side) -> Boolean = { side -> controller.pressStart(side) }
    val pressEnd: (Side, Long) -> Unit = { side, ms -> controller.pressEnd(side, ms) }

    // 双机对话（R105）：扫码连到别人手机时，两边语言照对方定，这里跟着刷新
    val pairLangsRev by remember { PairHub.state.map { it.langsRev }.distinctUntilChanged() }.collectAsState(0)
    LaunchedEffect(pairLangsRev) {
        if (pairLangsRev > 0) { myLang = controller.settings.myLang; partnerLang = controller.settings.partnerLang }
    }
    fun langsChanged() {
        controller.settings.myLang = myLang
        controller.settings.partnerLang = partnerLang
        controller.onLanguagesChanged()
        autoOn = controller.autoMode
    }

    // F4 一键开始：桌面小组件、快捷开关、长按图标、通知栏带进来的动作（App 已在前台，可以直接开麦）
    LaunchedEffect(launch) {
        val a = launch ?: return@LaunchedEffect
        onLaunchConsumed()
        when (a) {
            com.offlinetranslator.app.launch.LaunchAction.LISTEN -> {
                val listening = state.autoListening || state.activeSide != null
                if (!listening) {
                    // 一键开始（小组件、快捷开关）是“不用按”的场景：停在旁听就接着旁听，否则语言组合支持就进连续对话，再不行听我这方
                    if (missing.isNotEmpty()) onOpenModels()
                    else if (controller.quickStart()) autoOn = true
                }
            }
            com.offlinetranslator.app.launch.LaunchAction.TYPE -> typeWith = ""
            com.offlinetranslator.app.launch.LaunchAction.PHRASES -> phrasesOpen = true
            com.offlinetranslator.app.launch.LaunchAction.OPEN -> {}
        }
    }

    LaunchedEffect(state.notice) {
        // “周围有点吵”带“不再提示”按钮，多留几秒让人点得到（用户 12-29）
        if (state.notice != null) { delay(if (controller.isNearTalkNotice(state.notice)) 6000 else 3000); controller.dismissNotice() }
    }
    // 旁听（D-016S）：正在听时屏幕常亮，一直看字幕不用碰手机
    val view = androidx.compose.ui.platform.LocalView.current
    val listeningNow = listenOn && state.activeSide != null
    DisposableEffect(listeningNow) {
        view.keepScreenOn = listeningNow
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(toast) {
        if (toast != null) { delay(1800); toast = null }
    }

    // ---- 触感：开始聆听一次轻震 ----
    val listenKey: String? = when {
        state.autoListening -> "auto"
        state.activeSide != null -> state.activeSide!!.name
        else -> null
    }
    val lastListenKey = remember { arrayOfNulls<String>(1).also { it[0] = listenKey } }
    LaunchedEffect(listenKey) {
        if (listenKey != null && listenKey != lastListenKey[0]) haptics.listenStart()
        lastListenKey[0] = listenKey
    }

    // ---- 触感：某条消息变为完成一次轻震；出错/没听清双震（在协程里看状态，不让整页跟着重组） ----
    LaunchedEffect(controller) {
        val statusMemo = HashMap<Long, String>().apply { controller.state.value.messages.forEach { put(it.id, it.status.name) } }
        controller.state.map { it.messages }.distinctUntilChanged().collect { messages ->
            var done = false
            var failed = false
            for (m in messages) {
                val now = m.status.name
                val prev = statusMemo.put(m.id, now)
                if (prev != null && prev != now) when (now) {
                    "DONE" -> done = true
                    "FAILED", "UNCLEAR" -> failed = true
                }
            }
            if (statusMemo.size > 400) {
                val alive = messages.mapTo(HashSet()) { it.id }
                statusMemo.keys.retainAll(alive)
            }
            if (failed) haptics.error() else if (done) haptics.done()
        }
    }

    // ---- 首次进入：一次性提示气泡（自动模式） ----
    val hints = remember { context.getSharedPreferences("ui_hints", Context.MODE_PRIVATE) }
    var coachPending by remember { mutableStateOf(!hints.getBoolean(HINT_AUTO_COACH, false)) }
    val showCoach = coachPending && autoOn && listenKey == null && noMessages
    LaunchedEffect(showCoach) {
        if (showCoach) {
            hints.edit().putBoolean(HINT_AUTO_COACH, true).apply()
            delay(8000)
            coachPending = false
        }
    }
    LaunchedEffect(listenKey) { if (listenKey != null) coachPending = false }
    // R54 + 第 14 条（用户不懂技术，必要时给说明）：第一次用按住说话时提示一次怎么用，按过一次就不再出现
    var holdCoachPending by remember { mutableStateOf(!hints.getBoolean(HINT_HOLD_COACH, false)) }
    val showHoldCoach = holdCoachPending && !autoOn && listenKey == null && noMessages
    LaunchedEffect(listenKey) {
        if (listenKey != null && holdCoachPending) {
            holdCoachPending = false
            hints.edit().putBoolean(HINT_HOLD_COACH, true).apply()
        }
    }
    val holdCoach = tr("按住自己语言的按钮说，松开就翻译")


    val controlBar: @Composable () -> Unit = {
        Column {
        ControlBar(
            myLang = myLang, partnerLang = partnerLang, autoOn = autoOn, flip = flip,
            online = { controller.onlineAvailable() },
            onMyLang = {
                if (it == partnerLang) { partnerLang = myLang }
                myLang = it; langsChanged()
            },
            onPartnerLang = {
                if (it == myLang) { myLang = partnerLang }
                partnerLang = it; langsChanged()
            },
            onSwap = { val a = myLang; myLang = partnerLang; partnerLang = a; langsChanged() },
            listenOn = listenOn,
            onListen = { on ->
                controller.setListenMode(on)
                listenOn = controller.listenMode
                toast = if (on) tr("旁听：只听对方说{0}，屏幕上出译文字幕", partnerLang.label) else tr("已退出旁听")
            },
            onAuto = { on ->
                controller.setContinuous(on)
                autoOn = controller.autoMode
                if (autoOn == on) toast = if (on) tr("连续对话：不用按，自动听、自动翻译，再点一下“连续对话”回到按住说话")
                else tr("按住说话：按住自己语言的按钮说，松开就翻译")
            },
            onFlip = {
                flip = !flip; controller.settings.flipPartner = flip
                toast = if (flip) tr("面对面模式：上半屏倒过来给对方看") else tr("自己用模式：对话占满整屏，按钮在底部")
            },
            onClear = { controller.clear() },
            onOpenFile = onOpenFile,
            onSummary = { summaryOpen = true },
            onOpenModels = onOpenModels,
            onOpenSettings = onOpenSettings, onOpenOnline = onOpenOnline,
            onOpenHistory = onOpenHistory,
            onOpenPhoto = onOpenPhoto,
            onOpenCaption = onOpenCaption,
            onPair = { pairOpen = true },
            commonLangs = controller.settings.commonLangs,
            onManageLangs = onOpenLanguages,
            speakOn = speakOn, onSpeakToggle = onSpeakToggle,
            noisyOn = noisyOn,
            onNoisy = onNoisyToggle,
            intimateOn = intimateOn,
            onIntimate = {
                intimateOn = !intimateOn; controller.settings.intimateMode = intimateOn
                // 和在设置里改一样：清掉之前的亲密语境；刚打开时先把成人句用的翻译小模型热起来（D-024）
                controller.resetAdultContext()
                if (intimateOn) controller.prewarmTranslator()
                toast = if (intimateOn) tr("亲密模式已打开：从第一句起按亲密对话翻") else tr("亲密模式已关闭：按普通对话翻")
            },
        )
        PairBanner(onClick = { pairOpen = true })
        ListenStateBanner(
            micInterrupted = state.micInterrupted && (state.activeSide != null || state.autoListening),
            idlePaused = state.idlePaused,
            onResume = { controller.resumeAfterIdle() },
            onDismiss = { controller.dismissIdlePause() },
        )
        }
    }

    val quickTools = remember { QuickTools(onType = { typeWith = "" }, onPhrases = { phrasesOpen = true }) }
    CompositionLocalProvider(
        LocalEditSource provides { m: Message -> editFor = m }, LocalRetranslate provides { m: Message -> controller.retranslate(m.id) },
        LocalBackTranslate provides { m: Message, part: String? -> controller.backTranslate(m.id, part) },
        LocalWordLookup provides WordLookupFns({ w, f, t -> controller.lookupWord(w, f, t) }, { w, l -> controller.replayText(w, l, Side.PARTNER) }),
        LocalReportBad provides { m: Message -> controller.reportBadTranslation(m.id) }, LocalQuickTools provides quickTools,
        LocalMicLevel provides controller.level, LocalUiFlow provides controller.state,
    ) {
    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        if (listenOn) {
            ListenLayout(
                controller = controller, state = state, myLang = myLang, partnerLang = partnerLang,
                reduceMotion = reduceMotion, missing = missing.size,
                mtFallback = mtFallback, onRetryMt = { controller.retryHighTier() }, voiceMissing = voiceMissing,
                controlBar = controlBar, onOpenModels = onOpenModels,
                onShowCard = { cardFor = it },
                noisyOn = noisyOn, onNoisyToggle = onNoisyToggle,
            )
        } else if (!flip) {
            // 自己用：对话记录占满整屏，底部一条操作栏（自动模式一个按钮，轮流模式两个并排按钮）
            SoloLayout(
                state = state, myLang = myLang, partnerLang = partnerLang, auto = autoOn,
                reduceMotion = reduceMotion, missing = missing.size,
                mtFallback = mtFallback, onRetryMt = { controller.retryHighTier() }, voiceMissing = voiceMissing,
                coach = if (showCoach) tr("点一下开始，谁说话都行") else if (showHoldCoach) holdCoach else null,
                speakOn = speakOn, onSpeakToggle = onSpeakToggle,
                noisyOn = noisyOn, onNoisyToggle = onNoisyToggle,
                onPressStart = pressStart, onPressEnd = pressEnd,
                controlBar = controlBar,
                onOpenModels = onOpenModels,
                onMic = { side -> coachPending = false; controller.toggle(side) },
                onReplay = { controller.replay(it) },
                onShowCard = { cardFor = it },
                onStopSpeaking = { controller.stopSpeaking() },
            )
        } else
        Column(Modifier.fillMaxSize()) {
            // 对方半屏：顶部留出状态栏，内容按需倒转
            Pane(
                modifier = Modifier.weight(1f),
                insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                rotated = flip,
                side = Side.PARTNER, lang = partnerLang,
                auto = autoOn, flipNote = false, state = state, reduceMotion = reduceMotion,
                coach = null,
                onMic = { controller.toggle(Side.PARTNER) },
                onPressStart = { pressStart(Side.PARTNER) }, onPressEnd = { ms -> pressEnd(Side.PARTNER, ms) },
                onReplay = { controller.replay(it) },
                onShowCard = { cardFor = it },
            )
            controlBar()
            AnimatedVisibility(visible = missing.isNotEmpty()) {
                MissingBanner(count = missing.size, onClick = onOpenModels)
            }
            AnimatedVisibility(visible = mtFallback) {
                FallbackBanner(onClick = { controller.retryHighTier() })
            }
            VoiceMissingBanner(voiceMissing)
            // 我方半屏：底部留出导航栏
            Pane(
                modifier = Modifier.weight(1f),
                insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                rotated = false,
                side = Side.ME, lang = myLang,
                auto = autoOn, flipNote = flip, state = state, reduceMotion = reduceMotion,
                coach = if (showCoach) tr("点一下开始，谁说话都行") else if (showHoldCoach) holdCoach else null,
                onMic = { coachPending = false; controller.toggle(Side.ME) },
                onPressStart = { pressStart(Side.ME) }, onPressEnd = { ms -> pressEnd(Side.ME, ms) },
                speakOn = speakOn, onSpeakToggle = onSpeakToggle,
                noisyOn = noisyOn, onNoisyToggle = onNoisyToggle,
                onReplay = { controller.replay(it) },
                onShowCard = { cardFor = it },
            )
        }

        // 轻提示（不打断对话，自动消失）
        val toastText = state.notice ?: toast
        val lastToast = remember { arrayOf("") }
        if (toastText != null) lastToast[0] = toastText
        AnimatedVisibility(
            visible = toastText != null,
            enter = if (reduceMotion) fadeIn(tween(AppMotion.ENTER_MS))
            else fadeIn(tween(AppMotion.ENTER_MS)) + scaleIn(tween(AppMotion.ENTER_MS), initialScale = 0.92f),
            exit = if (reduceMotion) fadeOut(tween(AppMotion.EXIT_MS))
            else fadeOut(tween(AppMotion.EXIT_MS)) + scaleOut(tween(AppMotion.EXIT_MS), targetScale = 0.96f),
            // 放在偏上的位置（D-031L）：原来在正中间，会盖住正在出字的最新几行
            modifier = Modifier.align(androidx.compose.ui.BiasAlignment(0f, -0.6f)).padding(horizontal = 32.dp),
        ) {
            val shownText = toastText ?: lastToast[0]
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clip(RoundedCornerShape(24.dp)).background(AppColors.Text.copy(alpha = 0.92f))
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text(
                    shownText,
                    color = AppColors.Background, fontSize = AppType.body, lineHeight = 20.sp,
                    textAlign = TextAlign.Center,
                )
                // 用户 12-29：“周围有点吵”一次使用只弹一次，并可以不再提示（设置→对话与录音里能再打开）
                if (controller.isNearTalkNotice(shownText)) {
                    androidx.compose.material3.TextButton(onClick = { controller.muteNearTalk() }) {
                        Text(tr("不再提示"), color = AppColors.Primary, fontSize = AppType.body, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        // 清单第二轮 E2：第一次进对话页的 3 步引导（设置 → 使用说明里可以再看一遍）
        var tourOpen by remember { mutableStateOf(!Guide.tourDone(context)) }
        if (tourOpen && noMessages && listenKey == null) FirstTour(onDone = { tourOpen = false; Guide.setTourDone(context, true) })
    }

    cardFor?.let { m -> LiveShowCard(controller, m, flip, onDismiss = { cardFor = null }) }
    typeWith?.let { initial ->
        LaunchedEffect(Unit) { controller.prepareTyping() }
        TextInputDialog(
            myLang = myLang, partnerLang = partnerLang, initial = initial,
            onSend = { side, text -> typeWith = null; controller.submitText(side, text) },
            onDismiss = { typeWith = null },
        )
    }
    if (pairOpen) {
        PairDialog(controller, onDismiss = { pairOpen = false })
    }
    PairJoinConfirm(controller, onJoined = { pairOpen = true })
    if (summaryOpen) {
        SummaryDialog(controller, onDismiss = { summaryOpen = false })
    }
    if (phrasesOpen) {
        PhrasebookDialog(
            myLang = myLang, partnerLang = partnerLang, history = controller.historyStore,
            onPick = { src, dst -> phrasesOpen = false; controller.addPhrase(Side.ME, src, dst) },
            onReplayHistory = { text, lang -> controller.replayText(text, lang, Side.ME) },
            onDismiss = { phrasesOpen = false },
            onTranslate = { text, from, to -> controller.translateDetached(text, from, to) {} },
            intimate = intimateOn,
            female = controller.settings.myGender == "f",
        )
    }
    editFor?.let { m ->
        EditSourceDialog(
            message = m,
            onConfirm = { text -> editFor = null; controller.editSource(m.id, text) },
            onDismiss = { editFor = null },
        )
    }
    }
}

/**
 * 麦克风音量（R66 流畅度）：由对话页顶层提供，只给按钮光圈在绘制阶段读。
 * 以前音量放在整页共用的 UiState 里，正在听时整页每秒重组约 30 次。
 */
internal val LocalMicLevel = staticCompositionLocalOf<StateFlow<Float>> { MutableStateFlow(0f) }

/** 对话状态整条流（R66）：只给气泡列表、全屏卡片等真正要看气泡的地方读 */
internal val LocalUiFlow = staticCompositionLocalOf<StateFlow<UiState>> { MutableStateFlow(UiState()) }

/** 整页看的状态：去掉气泡（气泡逐字更新时整页不用跟着重组） */
internal fun UiState.chrome(): UiState = if (messages.isEmpty() && preview == null) this else copy(messages = emptyList(), preview = null)

/** 有没有要画的气泡（只在有无变化时重组，不随逐字更新） */
@Composable
private fun rememberHasShown(): Boolean {
    val flow = LocalUiFlow.current
    val has by remember(flow) { flow.map { it.shown.isNotEmpty() }.distinctUntilChanged() }
        .collectAsState(flow.value.shown.isNotEmpty())
    return has
}

/** 自己看气泡的对话列表：逐字更新只重组这里（和变了的那个气泡），不重组整页 */
@Composable
private fun LiveConversationList(
    viewer: Side,
    lang: Lang,
    forUser: Boolean,
    reduceMotion: Boolean,
    listenKey: Any?,
    verticalPadding: androidx.compose.ui.unit.Dp,
    onReplay: (Message) -> Unit,
    onShowCard: (Message) -> Unit,
    modifier: Modifier = Modifier,
    faceToFace: Boolean = false,
) {
    val ui by LocalUiFlow.current.collectAsState()
    ConversationList(
        messages = ui.shown, viewer = viewer, lang = lang, forUser = forUser,
        reduceMotion = reduceMotion, listenKey = listenKey, verticalPadding = verticalPadding,
        onReplay = onReplay, onShowCard = onShowCard, modifier = modifier, faceToFace = faceToFace,
    )
}

/** 全屏给对方看：跟着这条消息的最新内容（译文还在出时也跟着变） */
@Composable
private fun LiveShowCard(controller: ConversationController, m: Message, flip: Boolean, onDismiss: () -> Unit) {
    val ui by controller.state.collectAsState()
    val live = ui.messages.firstOrNull { it.id == m.id } ?: m
    ShowCardDialog(message = live, flip = flip, onReplay = { controller.replay(live) }, onDismiss = onDismiss)
}

/** 重组计数（只给测试看；一次自增，没有额外开销） */
internal object RecomposeProbe {
    @Volatile var conversationRoot = 0
    /** 气泡重组次数（D-004S：长对话里一条气泡逐字更新，别的气泡不该跟着重组） */
    @Volatile var bubbles = 0
}

/** 音量（RMS，约 0~0.3）映射到 0~1，开根号让小声也有反馈 */
internal fun micAmp(level: Float): Float = ((sqrt(level.coerceAtLeast(0f)) - 0.05f) * 2.6f).coerceIn(0f, 1f)

/**
 * 跟着音量平滑变化的 0~1 幅度（110 ms 线性过渡，同原来的 animateFloatAsState）。
 * 返回的 State 只应在绘制阶段（drawBehind / Canvas）读：音量变化只重画光圈，不重组任何界面。
 */
@Composable
internal fun rememberMicAmp(active: Boolean): State<Float> {
    val flow = LocalMicLevel.current
    val anim = remember { Animatable(0f) }
    LaunchedEffect(flow, active) {
        if (!active) {
            anim.animateTo(0f, tween(110, easing = LinearEasing))
        } else {
            flow.collectLatest { lv ->
                // 没声音时音量一直在 0 附近抖、光圈看不出变化：不再每 32 毫秒起一次过渡动画（每次都要连画 110 毫秒的帧，D-005S 耗电）
                val target = micAmp(lv)
                if (!anim.isRunning && kotlin.math.abs(target - anim.value) < 0.01f) return@collectLatest
                anim.animateTo(target, tween(110, easing = LinearEasing))
            }
        }
    }
    return anim.asState()
}

/** 气泡长按菜单里“改原文”用（J6）：由对话页顶层提供，打开改字对话框 */
private val LocalEditSource = compositionLocalOf<((Message) -> Unit)?> { null }

/** 气泡长按菜单里“换个译法”用（D-003N）：由对话页顶层提供 */
private val LocalRetranslate = compositionLocalOf<((Message) -> Unit)?> { null }
/** 点词查义（12-31）：查一个词、念一个词 */
internal class WordLookupFns(val lookup: suspend (String, Lang, Lang) -> String, val speak: (String, Lang) -> Unit)
private val LocalWordLookup = compositionLocalOf<WordLookupFns?> { null }
/** 翻回去看看（E1）：把气泡的译文（第二个参数给了就只翻这一小段）翻回说话人的语言，返回空表示没翻出来 */
private val LocalBackTranslate = compositionLocalOf<(suspend (Message, String?) -> String)?> { null }

/** 气泡长按菜单“这句有问题…”里的“翻译错了”用（第二轮排查 E4；R115 起和另外三类并进一个小菜单）：由对话页顶层提供，记进诊断数据 */
private val LocalReportBad = compositionLocalOf<((Message) -> Unit)?> { null }

/** 旁听“区分说话人”（D-016S）：长按改说话人（消息, 新编号）和可选的人数上限；只在旁听页提供 */
private class SpeakerEdit(val maxSpeakers: Int, val onSet: (Message, Int) -> Unit)
private val LocalSpeakerEdit = compositionLocalOf<SpeakerEdit?> { null }

/** 气泡顶上显示的“说话人 N”（编号从 0 起，显示从 1 起） */
private fun speakerName(label: Int): String = tr("说话人 {0}", label + 1)

/** 说话人颜色：说话人 1 用对方的主色，其余用几种亮暗主题下都看得清的颜色 */
@Composable
internal fun speakerColor(label: Int): Color = when (label) {
    0 -> AppColors.Partner
    else -> SPEAKER_COLORS[(label - 1) % SPEAKER_COLORS.size]
}
private val SPEAKER_COLORS = listOf(Color(0xFFE08A1E), Color(0xFF2E9E8F), Color(0xFF8E6BD8), Color(0xFFD45A8A), Color(0xFF5B8DEF))

/**
 * 改原文（J6）：识别错的字（多半是人名地名）改掉后马上重新翻译；这次对话后面再听到同样（中文还包括同音）的写法自动换成改过的。
 */
@Composable
private fun EditSourceDialog(message: Message, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember(message.id) { mutableStateOf(message.source) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.SurfaceHigh,
        shape = RoundedCornerShape(24.dp),
        title = { Text(tr("改原文"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    tr("把听错的字改对（比如人名、地名），改完马上重新翻译；这次对话后面再听到同样的写法会自动改过来。"),
                    fontSize = 14.sp, lineHeight = 21.sp, color = AppColors.TextDim,
                )
                OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text.trim()) },
                enabled = text.isNotBlank() && text.trim() != message.source.trim(),
            ) { Text(tr("重新翻译"), fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { FitText(tr("取消")) } },
    )
}

private const val HINT_AUTO_COACH = "conversation_auto_coach_shown"
private const val HINT_HOLD_COACH = "conversation_hold_coach_shown"

// ============================== 界面文字 ==============================

/**
 * 一块区域里显示的提示文字。给使用者自己看的地方（自己用模式、面对面的下半屏）固定用界面语言（中文），
 * 不随“我说”的语种变；只有面对面模式倒过来给对方看的上半屏用对方的语言。
 */
private class PaneText(
    val tapToSpeak: String,
    val listening: String,
    val tapToFinish: String,
    val tapToFinishShort: String,
    val tapToStartAuto: String,
    val speaking: String,
    val speakingShort: String,
    val unclear: String,
    val failed: String,
    val emptyAuto: String,
    val emptyManual: String,
    val flipNote: String,
    val holdToSpeak: String,
    val releaseToFinish: String,
)

private fun paneText(lang: Lang, forUser: Boolean): PaneText = if (forUser) {
    PaneText(
        UiText.tapToSpeak, UiText.listening, UiText.tapToFinish, UiText.tapToFinishShort, UiText.tapToStartAuto,
        UiText.speakingInterrupt, UiText.speakingInterruptShort, UiText.unclearHint, UiText.failedHint,
        UiText.emptyHint(lang, true), UiText.emptyHint(lang, false), UiText.flipNote,
        UiText.holdToSpeak, UiText.releaseToFinish,
    )
} else {
    PaneText(
        lang.tapToSpeak, lang.listening, lang.tapToFinish, lang.tapToFinishShort, lang.tapToStartAuto,
        lang.speakingInterrupt, lang.speakingInterruptShort, lang.unclearHint, lang.failedHint,
        lang.emptyHintAuto, lang.emptyHintManual, lang.flipNote,
        lang.holdToSpeak, lang.releaseToFinish,
    )
}

// ============================== 工具条 ==============================

@Composable
private fun ControlBar(
    myLang: Lang,
    partnerLang: Lang,
    autoOn: Boolean,
    flip: Boolean,
    online: () -> Boolean,
    onMyLang: (Lang) -> Unit,
    onPartnerLang: (Lang) -> Unit,
    onSwap: () -> Unit,
    listenOn: Boolean = false,
    onListen: (Boolean) -> Unit = {},
    onAuto: (Boolean) -> Unit,
    onFlip: () -> Unit,
    onClear: () -> Unit,
    onOpenFile: () -> Unit = {},
    onSummary: () -> Unit = {},
    onOpenModels: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenOnline: () -> Unit = onOpenSettings,
    onOpenHistory: () -> Unit = {},
    onOpenPhoto: () -> Unit = {},
    onOpenCaption: () -> Unit = {},
    onPair: () -> Unit = {},
    commonLangs: Set<Lang> = Lang.entries.toSet(),
    onManageLangs: (() -> Unit)? = null,
    speakOn: Boolean = false,
    onSpeakToggle: () -> Unit = {},
    intimateOn: Boolean = false,
    onIntimate: () -> Unit = {},
    noisyOn: Boolean = false,
    onNoisy: () -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    val hairline = AppColors.TextDim.copy(alpha = 0.12f)
    // 顶栏里的字最多跟着系统字体放大到 1.3 倍：再大就把右边的按钮挤没了（12-25 真机截图）；菜单里的字照系统大小
    val sys = LocalDensity.current
    val barDensity = remember(sys) { androidx.compose.ui.unit.Density(sys.density, sys.fontScale.coerceAtMost(BAR_MAX_FONT)) }
    CompositionLocalProvider(LocalDensity provides barDensity) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(AppColors.Bar)
            .drawBehind {
                val w = 1.dp.toPx()
                drawLine(hairline, Offset(0f, 0f), Offset(size.width, 0f), w)
                drawLine(hairline, Offset(0f, size.height - w), Offset(size.width, size.height - w), w)
            }
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .heightIn(min = 64.dp)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val capsuleMax = maxWidth - BAR_GAP - barButtonsWidth(2)
        // R126：右边放几个按钮按“中文界面下胶囊多宽”算，换任何界面语言都和中文一样多（12-31 用户截图：英文界面胶囊变宽，顶栏少了一个按钮）。
        // 胶囊可以用到按钮以外剩下的全部宽度，外语名字再长就在胶囊里自动缩小。
        val zhHalves = capsuleHalves(myLang, partnerLang, zh = true)
        val ownHalves = capsuleHalves(myLang, partnerLang, zh = false)
        val zhRight = maxWidth - BAR_GAP - minOf(capsuleMax, zhHalves.first + zhHalves.second + CAPSULE_SWAP)
        val slots = barSlots(zhRight)
        val capsuleLimit = minOf(capsuleMax, maxWidth - BAR_GAP - barButtonsWidth(slots + 1))
        // 界面语言里的语言名太长（俄语“Китайский / Английский”要缩到七成以下还放不下、会被截断）时，
        // 胶囊里改用这门语言自己的写法（中文 / English），通常短得多，和界面语言选择框一样
        val nativeHalves = capsuleHalves(myLang, partnerLang, zh = false, native = true)
        val pad = CAPSULE_HALF_PAD * 2
        val room = capsuleLimit - CAPSULE_SWAP - pad
        val ownText = ownHalves.first + ownHalves.second - pad
        val nativeText = nativeHalves.first + nativeHalves.second - pad
        val useNative = room < ownText * 0.7f && nativeText < ownText
        val halves = if (useNative) nativeHalves else ownHalves
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 至少给右边留出两个按钮；还不够就把语言名缩小/省略，绝不挤扁按钮
            LangCapsule(myLang, partnerLang, onMyLang, onPartnerLang, onSwap, Modifier.widthIn(max = capsuleLimit), commonLangs, onManageLangs,
                weights = halves.first.value to halves.second.value, nativeNames = useNative)
            Spacer(Modifier.width(BAR_GAP))
            BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                // 按实际剩下的宽度算放得下几个按钮（每个都是完整大小），放不下的收进“更多”菜单
                val shown = barItems(slots, listenOn, flip, topBarState.value)
                val labels = zhRight >= BAR_LABEL_WIDTH * barDensity.fontScale
                Row(
                    horizontalArrangement = Arrangement.spacedBy(BAR_BUTTON_GAP),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 按用户在设置里排的顺序放（12-27 顶栏自定义）；放不下的收进“更多”
                    for (item in shown) when (item) {
                        // R54：默认按住说话（两个按钮各管一种语言）；“连续”打开后不用按，自动听、自动判断是哪种语言
                        BarItem.MODE -> ModeToggle(
                            text = if (autoOn) tr("连续对话") else tr("按住说"),
                            icon = if (autoOn) Icons.Filled.AutoAwesome else Icons.Filled.TouchApp,
                            highlighted = autoOn && !listenOn, compact = !labels,
                            description = if (listenOn) tr("当前旁听模式，点按退出旁听") else if (autoOn) tr("当前连续对话模式，点按回到按住说话") else tr("当前按住说话模式，点按打开连续对话"),
                            // 旁听时这个按钮照样在原位（各模式顶栏一致），点它退出旁听回到对话
                            onClick = { if (listenOn) onListen(false) else onAuto(!autoOn) },
                        )
                        BarItem.FLIP -> ModeToggle(
                            text = if (flip) tr("面对面") else tr("自己用"),
                            icon = if (flip) Icons.Filled.People else Icons.Filled.Person,
                            highlighted = flip && !listenOn, compact = !labels,
                            description = if (listenOn) tr("当前旁听模式，点按退出旁听") else if (flip) tr("当前面对面模式，点按切换到自己用") else tr("当前自己用模式，点按切换到面对面"),
                            onClick = { if (listenOn) onListen(false) else onFlip() },
                        )
                        // 旁听（D-016S）：只听对方说、出中文字幕
                        BarItem.LISTEN -> ModeToggle(
                            text = tr("旁听"), icon = Icons.Filled.Hearing,
                            highlighted = listenOn, compact = !labels,
                            description = if (listenOn) tr("当前旁听模式，点按退出旁听") else tr("旁听：只听对方说，出译文字幕，点按进入"),
                            onClick = { onListen(!listenOn) },
                        )
                        // 拍照翻译（D-001P）：菜单、文档、合同
                        BarItem.PHOTO -> ModeToggle(
                            text = tr("拍照翻译"), icon = Icons.Filled.PhotoCamera,
                            highlighted = false, compact = true, description = tr("拍照翻译"), onClick = onOpenPhoto,
                        )
                        BarItem.SPEAK -> ModeToggle(
                            text = tr("朗读"), icon = if (speakOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            highlighted = speakOn, compact = !labels,
                            description = if (speakOn) tr("朗读已打开，点按关闭") else tr("朗读已关闭，点按打开"),
                            onClick = onSpeakToggle,
                        )
                        BarItem.INTIMATE -> ModeToggle(
                            text = tr("亲密模式"), icon = if (intimateOn) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            highlighted = intimateOn, compact = !labels,
                            description = if (intimateOn) tr("亲密模式已打开，点按关闭") else tr("亲密模式已关闭，点按打开"),
                            onClick = onIntimate,
                        )
                        // R125 嘈杂环境：开着时正式识别用更抗噪的模型
                        BarItem.NOISY -> ModeToggle(
                            text = tr("嘈杂环境"), icon = if (noisyOn) Icons.Filled.NoiseAware else Icons.Filled.NoiseControlOff,
                            highlighted = noisyOn, compact = !labels,
                            description = if (noisyOn) tr("嘈杂环境已打开，点按关闭") else tr("嘈杂环境已关闭，点按打开"),
                            onClick = onNoisy,
                        )
                        BarItem.CAPTION -> ModeToggle(
                            text = tr("视频实时字幕"), icon = Icons.Filled.Subtitles,
                            highlighted = false, compact = true, description = tr("视频实时字幕"), onClick = onOpenCaption,
                        )
                        BarItem.FILE -> ModeToggle(
                            text = tr("翻译录音/视频"), icon = Icons.Filled.AudioFile,
                            highlighted = false, compact = true, description = tr("翻译录音/视频"), onClick = onOpenFile,
                        )
                        BarItem.HISTORY -> ModeToggle(
                            text = tr("对话记录"), icon = Icons.Filled.History,
                            highlighted = false, compact = true, description = tr("对话记录"), onClick = onOpenHistory,
                        )
                        BarItem.SUMMARY -> ModeToggle(
                            text = tr("对话摘要"), icon = Icons.Filled.Summarize,
                            highlighted = false, compact = true, description = tr("对话摘要"), onClick = onSummary,
                        )
                        BarItem.PAIR -> ModeToggle(
                            text = tr("扫码双机对话"), icon = Icons.Filled.QrCode2,
                            highlighted = false, compact = true, description = tr("扫码双机对话"), onClick = onPair,
                        )
                        BarItem.SETTINGS -> ModeToggle(
                            text = tr("设置"), icon = Icons.Filled.Settings,
                            highlighted = false, compact = true, description = tr("设置"), onClick = onOpenSettings,
                        )
                    }
                    Box {
                        ModeToggle(
                            text = tr("更多"), icon = Icons.Filled.MoreVert, highlighted = false, compact = true,
                            description = tr("更多"), onClick = { menu = true },
                        )
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            // 顺序（用户 12-31“把功能放到前面，先放面对面，然后是扫码双机对话”，翻译录音/视频、视频实时字幕接着，对话记录、摘要挪到它们后面）：
                            // 顶栏放不下的场景功能（面对面、扫码双机、录音翻译、实时字幕、旁听、拍照） → 说话方式 → 对话记录、摘要 → 清空（不可撤销，前后用线隔开防误点）→ 模型管理、翻译方式 → 设置（最后）。
                            // 已经在顶栏上的项菜单里不再重复；嘈杂环境不进菜单（底部已有开关）
                            if (BarItem.FLIP !in shown) DropdownMenuItem(
                                text = { FitText(if (flip) tr("自己用") else tr("面对面")) },
                                leadingIcon = { Icon(if (flip) Icons.Filled.Person else Icons.Filled.People, null) },
                                onClick = { menu = false; if (listenOn) onListen(false); onFlip() })
                            if (BarItem.PAIR !in shown) DropdownMenuItem(text = { FitText(tr("扫码双机对话")) }, leadingIcon = { Icon(Icons.Filled.QrCode2, null) },
                                onClick = { menu = false; onPair() })
                            if (BarItem.FILE !in shown) DropdownMenuItem(text = { FitText(tr("翻译录音/视频")) }, leadingIcon = { Icon(Icons.Filled.AudioFile, null) },
                                onClick = { menu = false; onOpenFile() })
                            if (BarItem.CAPTION !in shown) DropdownMenuItem(text = { FitText(tr("视频实时字幕")) }, leadingIcon = { Icon(Icons.Filled.Subtitles, null) },
                                onClick = { menu = false; onOpenCaption() })
                            if (BarItem.LISTEN !in shown) DropdownMenuItem(
                                text = { FitText(tr("旁听")) }, leadingIcon = { Icon(Icons.Filled.Hearing, null) },
                                onClick = { menu = false; onListen(!listenOn) })
                            if (BarItem.PHOTO !in shown) DropdownMenuItem(text = { FitText(tr("拍照翻译")) }, leadingIcon = { Icon(Icons.Filled.PhotoCamera, null) },
                                onClick = { menu = false; onOpenPhoto() })
                            if (BarItem.MODE !in shown) DropdownMenuItem(
                                text = { FitText(if (autoOn) tr("按住说话") else tr("连续对话")) },
                                leadingIcon = { Icon(if (autoOn) Icons.Filled.TouchApp else Icons.Filled.AutoAwesome, null) },
                                onClick = { menu = false; if (listenOn) onListen(false); onAuto(!autoOn) })
                            if (BarItem.HISTORY !in shown) DropdownMenuItem(text = { FitText(tr("对话记录")) }, leadingIcon = { Icon(Icons.Filled.History, null) },
                                onClick = { menu = false; onOpenHistory() })
                            if (BarItem.SUMMARY !in shown) DropdownMenuItem(text = { FitText(tr("对话摘要")) }, leadingIcon = { Icon(Icons.Filled.Summarize, null) },
                                onClick = { menu = false; onSummary() })
                            HorizontalDivider(color = AppColors.SurfaceHigh)
                            DropdownMenuItem(text = { FitText(tr("清空对话")) }, leadingIcon = { Icon(Icons.Filled.Delete, null) },
                                onClick = { menu = false; onClear() })
                            HorizontalDivider(color = AppColors.SurfaceHigh)
                            DropdownMenuItem(text = { FitText(tr("模型管理")) }, leadingIcon = { Icon(Icons.Filled.Download, null) },
                                onClick = { menu = false; onOpenModels() })
                            // 当前翻译方式（只是提示）；按现在实际走哪条路显示：开关开着但没填密钥、没网时其实是离线；点它直接到“联网增强”
                            val onlineNow = remember { online() }
                            DropdownMenuItem(
                                text = { FitText(if (onlineNow) tr("翻译方式：联网优先") else tr("翻译方式：离线"), color = AppColors.TextDim, fontSize = AppType.body) },
                                leadingIcon = {
                                    Icon(if (onlineNow) Icons.Filled.Cloud else Icons.Filled.CloudOff, null, tint = AppColors.TextDim)
                                },
                                onClick = { menu = false; onOpenOnline() },
                            )
                            // 用户 12-28：设置放最后一项；“自定义顶栏按钮”只留在设置→显示里，菜单里不再放
                            if (BarItem.SETTINGS !in shown) DropdownMenuItem(text = { FitText(tr("设置")) }, leadingIcon = { Icon(Icons.Filled.Settings, null) },
                                onClick = { menu = false; onOpenSettings() })
                        }
                    }
                }
            }
        }
    }
    }
}

private val CAPSULE_SWAP = 32.dp
/** 胶囊半边除字以外占的宽：内边距 12+6、圆点 6、间隔 6，再多留 2 免得中文自己被缩小 */
private val CAPSULE_HALF_PAD = 32.dp

/**
 * 胶囊左右两半各要多宽（按两行字里较宽的那行量）。zh=true 量中文界面下的宽度：顶栏放几个按钮按它算，各界面语言一样；
 * zh=false 量当前界面语言的，用来按比例分左右两半，字太长时两边一起缩。
 */
@Composable
private fun capsuleHalves(my: Lang, partner: Lang, zh: Boolean, native: Boolean = false): Pair<androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp> {
    val m = androidx.compose.ui.text.rememberTextMeasurer()
    val d = LocalDensity.current
    val base = androidx.compose.material3.LocalTextStyle.current
    val indian = EnVariant.indian.value
    val ui = com.offlinetranslator.app.i18n.L10n.lang
    return remember(my, partner, d, base, indian, zh, native, ui) {
        fun w(t: String, size: androidx.compose.ui.unit.TextUnit, weight: FontWeight?) =
            m.measure(t, base.copy(fontSize = size, fontWeight = weight), maxLines = 1).size.width
        fun name(l: Lang) = when {
            zh -> if (l == Lang.EN && indian) "英语（印度）" else l.zhLabel  // i18n:skip 故意量中文界面的宽度
            native -> capsuleName(l, true)
            else -> capsuleName(l, false)
        }
        fun half(cap: String, l: Lang) = with(d) { maxOf(w(cap, 10.sp, null), w(name(l), 15.sp, FontWeight.SemiBold)).toDp() } + CAPSULE_HALF_PAD
        half(if (zh) "我说" else tr("我说"), my) to half(if (zh) "对方说" else tr("对方说"), partner)  // i18n:skip 故意量中文界面的宽度
    }
}

/** 胶囊里显示的语言名：界面语言里的叫法，或这门语言自己的写法（native） */
private fun capsuleName(l: Lang, native: Boolean): String = if (native) shortLangName(l.nativeName) else shortLangName(EnVariant.labelOf(l))

/** 语言胶囊：[我说 中文] ⇄ [对方说 English]，一体的全圆角胶囊 */
@Composable
private fun LangCapsule(
    myLang: Lang,
    partnerLang: Lang,
    onMyLang: (Lang) -> Unit,
    onPartnerLang: (Lang) -> Unit,
    onSwap: () -> Unit,
    modifier: Modifier = Modifier,
    commonLangs: Set<Lang> = Lang.entries.toSet(),
    onManageLangs: (() -> Unit)? = null,
    weights: Pair<Float, Float> = 1f to 1f,
    nativeNames: Boolean = false,
) {
    var swaps by remember { mutableIntStateOf(0) }
    val spin by animateFloatAsState(swaps * 180f, tween(AppMotion.ENTER_MS), label = "swap")
    Row(
        modifier.clip(RoundedCornerShape(50)).background(AppColors.SurfaceHigh).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LangHalf(tr("我说"), myLang, AppColors.Me, onMyLang, Modifier.weight(weights.first, fill = false), PaddingValues(start = 12.dp, end = 6.dp), commonLangs, onManageLangs, nativeNames)
        IconButton(
            onClick = { swaps++; onSwap() },
            modifier = Modifier.size(32.dp),
        ) {
            Icon(Icons.Filled.SwapHoriz, tr("交换双方语言"), Modifier.size(18.dp).rotate(spin), tint = AppColors.TextDim)
        }
        LangHalf(tr("对方说"), partnerLang, AppColors.Partner, onPartnerLang, Modifier.weight(weights.second, fill = false), PaddingValues(start = 6.dp, end = 12.dp), commonLangs, onManageLangs, nativeNames)
    }
}

@Composable
private fun LangHalf(
    caption: String, lang: Lang, dot: Color, onPick: (Lang) -> Unit, modifier: Modifier = Modifier, inner: PaddingValues = PaddingValues(horizontal = 12.dp),
    commonLangs: Set<Lang> = Lang.entries.toSet(),
    onManageLangs: (() -> Unit)? = null,
    nativeName: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.clip(RoundedCornerShape(50))
                .clickable(onClickLabel = tr("更换语言")) { open = true }
                .semantics(mergeDescendants = true) {
                    contentDescription = "$caption：${EnVariant.labelOf(lang)}"
                    role = Role.Button
                }
                .padding(inner).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(6.dp))
            Column {
                // 胶囊高度固定两行字（小字说明 + 语言名），不折行，只缩小（12-31 截图：英文“They / speak”折成两行、俄文语言名被拆开）
                FitText(caption, fontSize = 10.sp, color = AppColors.TextDim, lineHeight = 12.sp, minScale = 0.6f, wrapLines = 1)
                FitText(capsuleName(lang, nativeName), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp,
                    color = AppColors.Text, minScale = 0.55f, wrapLines = 1)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // R114：先列常用语言（模型已下或在下）；用户 12-28：再补几种最常用的（可能还没下模型，标“需下载”），全部的去“管理语言”
            // R115：“英语（印度）”和“英语”并排当两种语言选（EnVariant），底下都是英语，识别按口音选模型
            val indian = EnVariant.indian.value
            @Composable
            fun item(name: String, native: String, sel: Boolean, mine: Boolean, pick: () -> Unit) = DropdownMenuItem(
                text = {
                    // “需下载”放在语言名下面一行：放同一行时窄屏、大字号、英泰老挝日文界面下被挤成竖排（逐页截图检查）
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                            if (native != name) {
                                Spacer(Modifier.width(8.dp))
                                Text(native, color = AppColors.TextDim, fontSize = AppType.body)
                            }
                        }
                        if (!mine) Text(tr("需下载"), color = AppColors.TextDim, fontSize = AppType.caption)
                    }
                },
                trailingIcon = { if (sel) Icon(Icons.Filled.Check, tr("已选"), tint = dot) },
                onClick = { open = false; if (!sel) pick() },
            )
            val list = dropdownLangs(commonLangs, lang)
            list.forEachIndexed { i, (l, mine) ->
                if (i > 0 && !mine && list[i - 1].second) androidx.compose.material3.HorizontalDivider(color = AppColors.SurfaceHigh)
                if (l != Lang.EN) {
                    item(l.label, l.nativeName, l == lang, mine) { onPick(l) }
                    return@forEachIndexed
                }
                item(l.label, l.nativeName, lang == Lang.EN && !indian, mine) { EnVariant.pick(false); if (lang != Lang.EN) onPick(l) }
                if (EnVariant.listed.value || (lang == Lang.EN && indian))
                    item(EnVariant.label(), EnVariant.NATIVE, lang == Lang.EN && indian, mine) { EnVariant.pick(true); if (lang != Lang.EN) onPick(l) }
            }
            if (onManageLangs != null) {
                androidx.compose.material3.HorizontalDivider(color = AppColors.SurfaceHigh)
                DropdownMenuItem(
                    text = { FitText(tr("管理语言…"), color = AppColors.Primary) },
                    leadingIcon = { Icon(Icons.Filled.Add, null, tint = AppColors.Primary) },
                    onClick = { open = false; onManageLangs() },
                )
            }
        }
    }
}

/** 耳机语速四档的名字 */
internal fun earSpeedName(v: Float): String = when {
    v < 0.9f -> tr("慢")
    v < 1.1f -> tr("正常")
    v < 1.3f -> tr("稍快")
    else -> tr("快")
}

@Composable
private fun ModeToggle(
    text: String,
    icon: ImageVector,
    highlighted: Boolean,
    compact: Boolean,
    description: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        if (highlighted) AppColors.Me.copy(alpha = 0.14f) else AppColors.SurfaceHigh,
        tween(AppMotion.ENTER_MS), label = "toggleBg",
    )
    val fg by animateColorAsState(
        if (highlighted) AppColors.Me else AppColors.TextDim,
        tween(AppMotion.ENTER_MS), label = "toggleFg",
    )
    Row(
        modifier.heightIn(min = 40.dp)
            .then(if (compact) Modifier.widthIn(min = 40.dp) else Modifier)
            .clip(RoundedCornerShape(50)).background(bg)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Button
            }
            .padding(horizontal = if (compact) 11.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = fg)
        if (!compact) {
            Spacer(Modifier.width(4.dp))
            // 整排共用字号时不再各自缩小，放不下就折行（12-31）
            val shared = LocalChipSize.current
            FitText(text, fontSize = shared ?: AppType.caption, color = fg, fontWeight = FontWeight.SemiBold, minScale = if (shared != null) 0.99f else 0.65f)
        }
    }
}

/** 一排开关胶囊共用的字号（旁听页那排），没给就用默认小字 */
private val LocalChipSize = androidx.compose.runtime.compositionLocalOf<androidx.compose.ui.unit.TextUnit?> { null }

@Composable
private fun MissingBanner(count: Int, onClick: () -> Unit) =
    WarnBanner(tr("还缺 {0} 个模型，点这里去下载", count), Icons.Filled.Download, tr("去模型管理下载"), onClick)

/**
 * 手机没有某语言的系统朗读语音（泰语默认靠系统朗读）：点一下打开系统“文字转语音”设置去下载；
 * 泰语另提一句可以在模型页下可选的离线泰语朗读模型。只在朗读开着时出现。
 */
@Composable
private fun VoiceMissingBanner(lang: Lang?) {
    val context = LocalContext.current
    // 不做展开收起动画：系统朗读引擎在后台初始化完才知道缺哪种语音，提示会在页面已显示后才出现，
    // 动画叠在用户滑动/测试手势上容易出问题（逐页截图检查两次在这时报 Compose 多线程访问）
    val l = lang ?: return
    val text = if (l == Lang.TH) tr("手机没有泰语朗读语音，泰语念不出来。点这里去系统“文字转语音”下载泰语语音包；也可以在模型页下载可选的离线泰语朗读模型")
    else tr("手机没有{0}朗读语音，{0}念不出来。点这里去系统“文字转语音”下载{0}语音包", l.label)
    WarnBanner(text, Icons.Filled.ErrorOutline, tr("打开文字转语音设置")) {
        runCatching {
            context.startActivity(android.content.Intent("com.android.settings.TTS_SETTINGS").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}

/** 选了高质量档，但实际在用标准翻译模型（内存不够或加载失败）：一直挂着，点一下马上重试 */
@Composable
private fun FallbackBanner(onClick: () -> Unit) =
    WarnBanner(tr("高质量翻译没启用，正在用标准模型，点这里重试"), Icons.Filled.ErrorOutline, tr("重试高质量翻译模型"), onClick)

@Composable
private fun WarnBanner(text: String, icon: ImageVector, clickLabel: String, onClick: () -> Unit) {
    val dark = LocalPalette.current.dark
    val bg = AppColors.Warning.copy(alpha = if (dark) 0.16f else 0.14f).compositeOver(AppColors.Background)
    Row(
        Modifier.fillMaxWidth().background(bg)
            .clickable(onClickLabel = clickLabel, onClick = onClick)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = AppColors.Warning)
        Spacer(Modifier.width(8.dp))
        Text(
            text, fontSize = AppType.body, color = AppColors.Text,
            fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f),
        )
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp), tint = AppColors.TextDim)
    }
}

// ============================== 旁听：只听对方说 ==============================

/**
 * 旁听模式（D-016S，用户 12-20：“只是想知道对方外国人在说什么，自己并不说话”）：
 * 整屏字幕（对方的话大字中文译文 + 小字原文），只按对方语言听；底部一个大按钮开始/停止，
 * 上面三个小开关：朗读（默认关）、区分说话人（默认开，要 28 MB 声纹模型，没下载时顶上一条一键下载）、最多几个人。
 * 正在听时屏幕常亮（见 ConversationScreen）。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ListenLayout(
    controller: ConversationController,
    state: UiState,
    myLang: Lang,
    partnerLang: Lang,
    reduceMotion: Boolean,
    missing: Int,
    mtFallback: Boolean,
    voiceMissing: Lang? = null,
    onRetryMt: () -> Unit,
    controlBar: @Composable () -> Unit,
    onOpenModels: () -> Unit,
    onShowCard: (Message) -> Unit,
    noisyOn: Boolean = false,
    onNoisyToggle: () -> Unit = {},
) {
    val settings = controller.settings
    val context = LocalContext.current
    val center = (context.applicationContext as com.offlinetranslator.app.TranslatorApp).downloads
    val spkPack = com.offlinetranslator.app.model.ModelCatalog.SPEAKER
    var speak by remember { mutableStateOf(settings.listenSpeak) }
    // 耳机同传（R89）：开关开着、戴着耳机才生效（state.earInterp）
    var earSet by remember { mutableStateOf(settings.earInterp) }
    // 耳机语速（D-005J）：慢/正常/稍快/快，点一下换一档，马上生效（排着没念的也按新的念）
    var earSpeed by remember { mutableFloatStateOf(settings.earSpeed) }
    var earAuto by remember { mutableStateOf(settings.earAuto) }
    var diarize by remember { mutableStateOf(settings.listenDiarize) }
    var maxSpk by remember { mutableIntStateOf(settings.listenSpeakers) }
    val finished = center.finished.intValue
    val spkProgress = center.progress[spkPack.id]
    val spkError = center.errors[spkPack.id]
    val spkMissing = remember(diarize, finished) { controller.speakerModelMissing() }
    val listening = state.activeSide != null
    // 进旁听/耳机同传、或刚打开“区分说话人”时声纹模型还没有：能自动下就直接下（R97），不用再点提示
    LaunchedEffect(spkMissing, missing == 0) { if (spkMissing && missing == 0) center.autoStart(listOf(spkPack)) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
    val short = listenShort(maxHeight, LocalDensity.current.fontScale)
    Column(
        Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        Box(Modifier.fillMaxWidth().background(AppColors.PartnerPane)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))) {
            controlBar()
        }
        AnimatedVisibility(visible = missing > 0) {
            MissingBanner(count = missing, onClick = onOpenModels)
        }
        AnimatedVisibility(visible = mtFallback) {
            FallbackBanner(onClick = onRetryMt)
        }
        VoiceMissingBanner(voiceMissing)
        // 很矮的时候一次只提示一件事，先下主要模型
        AnimatedVisibility(visible = diarize && spkMissing && !(short && missing > 0)) {
            val text = when {
                spkProgress != null -> tr("正在下载声纹模型 {0}%（区分说话人用）", (spkProgress * 100).toInt())
                spkError != null -> tr("声纹模型下载失败（{0}），点这里重试", spkError)
                else -> tr("区分说话人要先下载 {0} MB 声纹模型，点这里下载", spkPack.approxMb)
            }
            WarnBanner(text, Icons.Filled.Download, tr("下载声纹模型")) {
                if (spkProgress == null) center.start(spkPack)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            // [state] 是去掉了气泡的整页状态（见 [chrome]），有没有气泡、气泡内容都要从整条流里读：
            // 0.1.0-b62bc61 这里读 state.shown，永远是空的，旁听字幕整场不显示
            Crossfade(!rememberHasShown(), animationSpec = tween(AppMotion.ENTER_MS), label = "listenEmpty") { empty ->
                if (empty) {
                    Box(
                        Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center,
                    ) {
                        // 从全到简，哪个放得下显示哪个，不出现切一半的字
                        FirstThatFits(
                            { ListenEmptyHint(partnerLang, showIcon = true, ear = earSet, earActive = state.earInterp) },
                            { ListenEmptyHint(partnerLang, showIcon = false, ear = earSet, earActive = state.earInterp) },
                            { ListenEmptyHint(partnerLang, showIcon = false, ear = earSet, earActive = state.earInterp, tip = false) },
                            { ListenEmptyHint(partnerLang, showIcon = false, tip = false) },
                        )
                    }
                } else {
                    CompositionLocalProvider(
                        LocalSpeakerEdit provides SpeakerEdit(maxSpk) { m, n -> controller.setSpeaker(m.id, n) },
                    ) {
                        LiveConversationList(
                            viewer = Side.ME, lang = myLang, forUser = true,
                            reduceMotion = reduceMotion, listenKey = state.activeSide, verticalPadding = 12.dp,
                            onReplay = { controller.replay(it) }, onShowCard = onShowCard, modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        // 底部：三个小开关 + 一个大按钮
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(AppColors.MyPane)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val toggles: @Composable (Modifier) -> Unit = { m ->
                ModeToggle(
                    text = tr("耳机同传"), icon = Icons.Filled.Headphones,
                    highlighted = earSet, compact = false, modifier = m,
                    description = when {
                        earSet && state.earInterp -> tr("耳机同传开：对方一边说，耳机里一边念译文，点按关闭")
                        earSet -> tr("耳机同传开：戴上耳机后自动边听边念，点按关闭")
                        else -> tr("耳机同传关，点按打开")
                    },
                    onClick = {
                        earSet = !earSet; settings.earInterp = earSet
                        val wasOn = state.earInterp
                        controller.refreshEar()
                        if (!earSet && wasOn) controller.stopSpeaking()
                    },
                )
                // 耳机同传生效时：耳机语速、落后时自动加快（只管耳机里的声音，屏幕照旧）
                if (state.earInterp) {
                    val speedName = earSpeedName(earSpeed)
                    ModeToggle(
                        text = speedName, icon = Icons.Filled.Speed,
                        highlighted = earSpeed != 1.0f, compact = false, modifier = m,
                        description = tr("耳机语速：{0}，点按换一档（慢、正常、稍快、快）", speedName),
                        onClick = {
                            val all = com.offlinetranslator.app.core.EarPace.SPEEDS
                            val i = all.indexOfFirst { kotlin.math.abs(it - earSpeed) < 0.01f }
                            earSpeed = all[(i + 1) % all.size]
                            controller.setEarSpeed(earSpeed)
                        },
                    )
                    ModeToggle(
                        text = tr("自动加快"), icon = Icons.Filled.FastForward,
                        highlighted = earAuto, compact = false, modifier = m,
                        description = if (earAuto) tr("落后时自动念快一点（最快 1.5 倍，不删内容），点按关闭") else tr("一直按选的语速念，点按打开落后时自动加快"),
                        onClick = { earAuto = !earAuto; controller.setEarAuto(earAuto) },
                    )
                }
                // 耳机同传生效时一直念，用不着“朗读开/不朗读”
                if (!state.earInterp) ModeToggle(
                    text = if (speak) tr("朗读开") else tr("不朗读"), icon = Icons.AutoMirrored.Filled.VolumeUp,
                    highlighted = speak, compact = false, modifier = m,
                    description = if (speak) tr("旁听时朗读译文，点按关闭") else tr("旁听时不朗读译文，点按打开（适合戴耳机）"),
                    onClick = {
                        speak = !speak; controller.setListenSpeak(speak)
                    },
                )
                ModeToggle(
                    text = tr("区分说话人"), icon = Icons.Filled.RecordVoiceOver,
                    highlighted = diarize, compact = false, modifier = m,
                    description = if (diarize) tr("按声音区分说话人，点按关闭") else tr("不区分说话人，点按打开"),
                    onClick = { diarize = !diarize; settings.listenDiarize = diarize },
                )
                if (diarize) ModeToggle(
                    text = tr("最多{0}人", maxSpk), icon = Icons.Filled.People,
                    highlighted = false, compact = false, modifier = m,
                    description = tr("区分说话人时最多分几个人，现在 {0} 人，点按换", maxSpk),
                    onClick = {
                        maxSpk = if (maxSpk >= 5) 2 else maxSpk + 1
                        settings.listenSpeakers = maxSpk
                        controller.onListenSpeakersChanged()
                    },
                )
                // 旁听页没有底部那排小开关，嘈杂环境放这里（菜单里已去掉，12-31）
                ModeToggle(
                    text = tr("嘈杂环境"), icon = if (noisyOn) Icons.Filled.NoiseAware else Icons.Filled.NoiseControlOff,
                    highlighted = noisyOn, compact = false, modifier = m,
                    description = if (noisyOn) tr("嘈杂环境已打开，点按关闭") else tr("嘈杂环境已关闭，点按打开"),
                    onClick = onNoisyToggle,
                )
            }
            if (short) Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) { toggles(Modifier) }
            // 每行固定最多三个（12-31 用户：外语界面排版和中文不一致——以前英文一行两个、中文一行三个）；
            // 字长了胶囊里的字自动缩小，不改变分行
            // 每个最多占三分之一宽（减去间隔），三个一定排得下；放不下的字在胶囊里缩小
            else BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                val third = (maxWidth - 20.dp) / 3  // 两个间隔 16，多留 4 防取整后差一点排不下
                androidx.compose.foundation.layout.FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = 3,
                ) {
                    // 这排胶囊用同一个字号（12-31：英/俄等语言各缩各的，大小不一）
                    val labels = buildList {
                        add(tr("耳机同传"))
                        if (state.earInterp) { add(earSpeedName(earSpeed)); add(tr("自动加快")) } else add(if (speak) tr("朗读开") else tr("不朗读"))
                        add(tr("区分说话人")); if (diarize) add(tr("最多{0}人", maxSpk)); add(tr("嘈杂环境"))
                    }
                    val avail = with(LocalDensity.current) { (third - 24.dp - 18.dp - 4.dp).toPx() }
                    val scale = rememberSharedScale(labels, AppType.caption, FontWeight.SemiBold, avail, 0.65f)
                    androidx.compose.runtime.CompositionLocalProvider(LocalChipSize provides AppType.caption * scale) {
                        toggles(Modifier.widthIn(max = third))
                    }
                }
            }
            val micState = when {
                state.speaking -> MicState.SPEAKING
                listening -> MicState.LISTENING
                else -> MicState.IDLE
            }
            val label = when (micState) {
                MicState.SPEAKING -> tr("正在朗读，点按钮接着听")
                MicState.LISTENING -> if (state.earInterp) tr("耳机同传中 · 对方说{0}", partnerLang.label) else tr("正在旁听 · 对方说{0}", partnerLang.label)
                MicState.IDLE -> tr("点一下开始旁听")
            }
            val status: @Composable () -> Unit = {
                Crossfade(label, animationSpec = tween(AppMotion.EXIT_MS), label = "listenLabel") { l ->
                    Text(
                        l, fontSize = AppType.body, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2,
                        color = if (micState == MicState.IDLE) AppColors.TextDim else AppColors.Partner,
                    )
                }
            }
            val mic: @Composable () -> Unit = {
                MicButton(
                    state = micState, hearing = state.hearingSpeech,
                    accent = AppColors.Partner, reduceMotion = reduceMotion,
                    description = when (micState) {
                        MicState.SPEAKING -> tr("停止朗读并接着旁听")
                        MicState.LISTENING -> tr("停止旁听")
                        MicState.IDLE -> tr("开始旁听")
                    },
                    onClick = { controller.toggle(Side.PARTNER) }, small = short,
                )
            }
            if (short) Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f, fill = false)) { status() }
                Spacer(Modifier.width(12.dp))
                mic()
            } else { status(); mic() }
        }
    }
    }
}

@Composable
private fun ListenEmptyHint(partnerLang: Lang, showIcon: Boolean, ear: Boolean = false, earActive: Boolean = false, tip: Boolean = true) {
    Column(
        Modifier.widthIn(max = 320.dp).padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (showIcon) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(AppColors.Partner.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Hearing, null, Modifier.size(24.dp), tint = AppColors.Partner)
            }
            Spacer(Modifier.height(16.dp))
        }
        Text(
            tr("旁听：只听对方说{0}\n屏幕上实时出译文字幕，适合听导游讲解、广播、别人聊天", partnerLang.label),
            fontSize = AppType.body, color = AppColors.TextDim, textAlign = TextAlign.Center, lineHeight = 21.sp,
        )
        Spacer(Modifier.height(8.dp))
        if (ear) {
            Text(
                if (earActive) tr("耳机已连上：对方一边说，耳机里一边念译文，每句都念")
                else tr("戴上耳机就能同声传译：对方一边说，耳机里一边念译文"),
                fontSize = AppType.caption, lineHeight = 17.sp,
                color = AppColors.Partner, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
        }
        if (tip) Text(
            tr("离手机近、声音大的人识别更准；两个人同时说会不准"),
            fontSize = AppType.caption, lineHeight = 17.sp,
            color = AppColors.TextDim.copy(alpha = 0.75f), textAlign = TextAlign.Center,
        )
    }
}

// ============================== 自己用：整屏对话 ==============================

/**
 * 自己用模式：不需要倒转，所以不分上下半屏。
 * 顶部工具条，中间整块是对话记录（按我的语言显示：我说的看原文，对方说的看大字译文），
 * 底部操作栏：自动模式一个大按钮；轮流模式两个并排按钮，各自标明语种（对方按钮用对方语言写）。
 */
@Composable
private fun SoloLayout(
    state: UiState,
    myLang: Lang,
    partnerLang: Lang,
    auto: Boolean,
    reduceMotion: Boolean,
    missing: Int,
    mtFallback: Boolean,
    voiceMissing: Lang? = null,
    onRetryMt: () -> Unit,
    coach: String?,
    speakOn: Boolean = true,
    onSpeakToggle: () -> Unit = {},
    noisyOn: Boolean = false,
    onNoisyToggle: () -> Unit = {},
    onPressStart: (Side) -> Boolean = { false },
    onPressEnd: (Side, Long) -> Unit = { _, _ -> },
    controlBar: @Composable () -> Unit,
    onOpenModels: () -> Unit,
    onMic: (Side) -> Unit,
    onReplay: (Message) -> Unit,
    onShowCard: (Message) -> Unit,
    onStopSpeaking: () -> Unit = {},
) {
    val t = remember(myLang) { paneText(myLang, forUser = true) }
    val listenKey: Any? = if (state.autoListening) "auto" else state.activeSide

    Column(
        Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        Box(Modifier.fillMaxWidth().background(AppColors.PartnerPane)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))) {
            controlBar()
        }
        AnimatedVisibility(visible = missing > 0) {
            MissingBanner(count = missing, onClick = onOpenModels)
        }
        AnimatedVisibility(visible = mtFallback) {
            FallbackBanner(onClick = onRetryMt)
        }
        VoiceMissingBanner(voiceMissing)
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            Crossfade(!rememberHasShown(), animationSpec = tween(AppMotion.ENTER_MS), label = "soloEmpty") { empty ->
                if (empty) {
                    Box(
                        Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center,
                    ) {
                        val accent = if (auto) AppColors.Me else AppColors.TextDim
                        FirstThatFits(
                            { EmptyHint(t, auto, flipNote = false, accent) },
                            { EmptyHint(t, auto, flipNote = false, accent, showIcon = false) },
                            { EmptyHint(t, auto, flipNote = false, accent, showIcon = false, compact = true) },
                        )
                    }
                } else {
                    LiveConversationList(
                        viewer = Side.ME, lang = myLang, forUser = true,
                        reduceMotion = reduceMotion, listenKey = listenKey, verticalPadding = 12.dp,
                        onReplay = onReplay, onShowCard = onShowCard, modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        // 底部操作栏
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(AppColors.MyPane)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (auto) {
                AnimatedVisibility(
                    visible = coach != null,
                    enter = fadeIn(tween(AppMotion.ENTER_MS)),
                    exit = fadeOut(tween(AppMotion.EXIT_MS)),
                ) { CoachBubble(coach ?: "", AppColors.Me) }
                val listening = state.autoListening
                val micState = when {
                    state.speaking -> MicState.SPEAKING
                    listening -> MicState.LISTENING
                    else -> MicState.IDLE
                }
                val label = when (micState) {
                    MicState.SPEAKING -> t.speaking
                    MicState.LISTENING -> if (state.manualRecording) t.tapToFinish else t.listening
                    MicState.IDLE -> t.tapToStartAuto
                }
                Crossfade(label, animationSpec = tween(AppMotion.EXIT_MS), label = "soloLabel") { l ->
                    Text(
                        l, fontSize = AppType.body, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2,
                        color = if (micState == MicState.IDLE) AppColors.TextDim else AppColors.Me,
                    )
                }
                MicWithTools(show = true) {
                    MicButton(
                        state = micState, hearing = state.hearingSpeech,
                        accent = AppColors.Me, reduceMotion = reduceMotion,
                        description = when (micState) {
                            MicState.SPEAKING -> tr("停止朗读并开始说话")
                            MicState.LISTENING -> tr("停止聆听")
                            MicState.IDLE -> tr("开始自动翻译")
                        },
                        onClick = { onMic(Side.ME) },
                    )
                }
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    BottomToggles(speakOn, onSpeakToggle, noisyOn, onNoisyToggle)
                    AnimatedVisibility(visible = micState == MicState.SPEAKING) {
                        Text(
                            tr("只停止朗读"), fontSize = AppType.caption, color = AppColors.TextDim,
                            modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50))
                                .clickable(onClickLabel = tr("停止朗读"), role = Role.Button, onClick = onStopSpeaking)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            } else {
                // 朗读中：明确告诉用户可以直接点按钮打断接着说，也可以只停掉朗读
                AnimatedVisibility(
                    visible = state.speaking,
                    enter = fadeIn(tween(AppMotion.ENTER_MS)),
                    exit = fadeOut(tween(AppMotion.EXIT_MS)),
                ) { SpeakingBar(onStop = onStopSpeaking) }
                AnimatedVisibility(
                    visible = coach != null && !state.speaking,
                    enter = fadeIn(tween(AppMotion.ENTER_MS)),
                    exit = fadeOut(tween(AppMotion.EXIT_MS)),
                ) { CoachBubble(coach ?: "", AppColors.Me) }
                Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SideMicPill(
                        Modifier.weight(1f), side = Side.PARTNER, lang = partnerLang, state = state,
                        reduceMotion = reduceMotion, onClick = { onMic(Side.PARTNER) },
                        onPressStart = { onPressStart(Side.PARTNER) }, onPressEnd = { ms -> onPressEnd(Side.PARTNER, ms) },
                    )
                    SideMicPill(
                        Modifier.weight(1f), side = Side.ME, lang = myLang, state = state,
                        reduceMotion = reduceMotion, onClick = { onMic(Side.ME) },
                        onPressStart = { onPressStart(Side.ME) }, onPressEnd = { ms -> onPressEnd(Side.ME, ms) },
                    )
                }
                ToolRow { SpeakIconToggle(speakOn, onSpeakToggle); NoisyIconToggle(noisyOn, onNoisyToggle) }
            }
        }
    }
}

/** 朗读中的提示条：说明点按钮可以直接打断接着说；右边“停止”只停朗读 */
@Composable
private fun SpeakingBar(onStop: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.AutoMirrored.Filled.VolumeUp, null, Modifier.size(16.dp), tint = AppColors.Me)
        Spacer(Modifier.width(6.dp))
        // 两行放不下先缩小（印尼/菲律宾/葡萄牙语以前被截断），再不行折第三行
        FitText(
            tr("正在朗读，按任一按钮可打断并开始说"), Modifier.weight(1f), fontSize = AppType.caption, color = AppColors.TextDim,
            maxLines = 2, minScale = 0.85f,
        )
        Text(
            tr("停止"), fontSize = AppType.caption, fontWeight = FontWeight.SemiBold, color = AppColors.Me,
            modifier = Modifier.clip(RoundedCornerShape(50))
                .clickable(onClickLabel = tr("停止朗读"), role = Role.Button, onClick = onStop)
                .background(AppColors.Me.copy(alpha = 0.12f))
                .padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

/** 轮流模式的并排按钮：语言名 + 状态，正在听时整块染成本方颜色，边缘随音量发光 */
@Composable
private fun SideMicPill(
    modifier: Modifier,
    side: Side,
    lang: Lang,
    state: UiState,
    reduceMotion: Boolean,
    onClick: () -> Unit,
    onPressStart: (() -> Boolean)? = null,
    onPressEnd: ((Long) -> Unit)? = null,
) {
    val t = remember(lang) { paneText(lang, forUser = true) }
    val accent = if (side == Side.ME) AppColors.Me else AppColors.Partner
    val listening = state.activeSide == side
    val speaking = state.speaking && state.activeSide == side
    // 只在绘制阶段读（R66）：音量变化只重画发光边，不重组按钮
    val ampSmooth = rememberMicAmp(listening && !speaking)
    val active = listening || speaking
    val bg by animateColorAsState(if (active) accent else accent.copy(alpha = 0.12f).compositeOver(AppColors.Surface),
        tween(AppMotion.ENTER_MS), label = "pillBg")
    val fg = if (active) Color.White else AppColors.Text
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed && !reduceMotion) 0.96f else 1f, tween(120), label = "pillPress")
    val icon = when {
        speaking -> Icons.AutoMirrored.Filled.VolumeUp
        listening -> Icons.Filled.Stop
        else -> Icons.Filled.Mic
    }
    val caption = when {
        speaking -> t.speakingShort
        listening && state.holding -> t.releaseToFinish
        listening -> if (state.manualRecording) t.tapToFinishShort else t.listening
        onPressStart != null -> t.holdToSpeak
        else -> t.tapToSpeak
    }
    Box(
        modifier.heightIn(min = 72.dp).fillMaxHeight()
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .drawBehind {
                if (active && !reduceMotion) {
                    val a = ampSmooth.value
                    val grow = 6.dp.toPx() * a
                    drawRoundRect(
                        accent.copy(alpha = 0.25f * a),
                        topLeft = Offset(-grow, -grow),
                        size = androidx.compose.ui.geometry.Size(size.width + 2 * grow, size.height + 2 * grow),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(36.dp.toPx() + grow),
                    )
                }
            }
            .clip(RoundedCornerShape(36.dp)).background(bg)
            .talkButton(interaction, onClick, onPressStart, onPressEnd)
            .semantics {
                contentDescription = "${lang.nativeName}：" + if (listening) tr("停止聆听") else tr("开始说话")
                role = Role.Button
                stateDescription = when { speaking -> tr("正在朗读"); listening -> tr("正在听"); else -> tr("待命") }
            }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        // 按钮里的字最多跟着系统放大到 1.5 倍：再大语言名就放不下了
        val sys = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides androidx.compose.ui.unit.Density(sys.density, sys.fontScale.coerceAtMost(1.5f))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(if (active) Color.White.copy(alpha = 0.22f) else accent),
                contentAlignment = Alignment.Center,
            ) {
                Crossfade(icon, animationSpec = tween(AppMotion.EXIT_MS), label = "pillIcon") { ic ->
                    Icon(ic, null, Modifier.size(22.dp), tint = Color.White)
                }
            }
            Spacer(Modifier.width(10.dp))
            Column {
                // 放不下先省掉“……语”那个词，而不是省掉真正的语言名
                var short by remember(lang) { mutableStateOf(false) }
                Text(if (short) shortLangName(lang.nativeName) else lang.nativeName, fontSize = AppType.body, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    onTextLayout = { if (!short && it.isLineEllipsized(0)) short = true })
                // 和中文一样一行（12-31 用户：外语界面排版和中文不一致——越/日/德等以前折成两行，按钮变高）；放不下先缩小，
                // 俄语这种缩到 0.65 倍还放不下的才折成两行，不截成“Удерживайте и г…”
                FitText(caption, fontSize = AppType.caption, color = fg.copy(alpha = 0.75f), lineHeight = 15.sp, minScale = 0.65f, wrapLines = 2)
            }
        }
        }
    }
}

// ============================== 半屏 ==============================

@Composable
private fun Pane(
    modifier: Modifier,
    insets: WindowInsets,
    rotated: Boolean,
    side: Side,
    lang: Lang,
    auto: Boolean,
    flipNote: Boolean,
    state: UiState,
    reduceMotion: Boolean,
    coach: String?,
    onMic: () -> Unit,
    onPressStart: (() -> Boolean)? = null,
    onPressEnd: ((Long) -> Unit)? = null,
    speakOn: Boolean? = null,
    onSpeakToggle: () -> Unit = {},
    noisyOn: Boolean = false,
    onNoisyToggle: () -> Unit = {},
    onReplay: (Message) -> Unit,
    onShowCard: (Message) -> Unit,
) {
    val accent = if (side == Side.ME) AppColors.Me else AppColors.Partner
    val base = if (side == Side.ME) AppColors.MyPane else AppColors.PartnerPane
    val listening = if (auto) state.autoListening else state.activeSide == side
    val speakingHere = state.speaking && (auto || state.activeSide == null || state.activeSide == side)
    val micState = when {
        speakingHere -> MicState.SPEAKING
        listening -> MicState.LISTENING
        else -> MicState.IDLE
    }

    // 说话方一侧高亮：底色微微染上本方颜色，按钮周围有柔光
    val glowTarget = when {
        listening && state.hearingSpeech -> 1f
        listening -> 0.6f
        else -> 0f
    }
    val glow by animateFloatAsState(glowTarget, tween(AppMotion.ENTER_MS), label = "glow")
    val paneColor = lerp(base, accent, 0.05f * glow)
    // 下半屏是使用者自己看的，提示固定用界面语言；倒过来的上半屏给对方看，用对方的语言
    val t = remember(lang, side) { paneText(lang, forUser = side == Side.ME) }

    val listenKey: Any? = if (state.autoListening) "auto" else state.activeSide

    Box(
        modifier.fillMaxWidth()
            .background(paneColor)
            .windowInsetsPadding(insets)
            .then(if (rotated) Modifier.rotate(180f) else Modifier)
            .drawBehind {
                if (glow > 0f) {
                    drawRect(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, accent.copy(alpha = 0.14f * glow)),
                            startY = size.height * 0.45f, endY = size.height,
                        ),
                    )
                }
            },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val coachW = with(LocalDensity.current) { (maxWidth - 32.dp).roundToPx() }.coerceAtLeast(1)
        val coachLines = if (coach == null) 1 else remember(coach, coachW, LocalDensity.current.fontScale) {
            measurer.measure(
                coach, androidx.compose.ui.text.TextStyle(fontSize = AppType.body, fontWeight = FontWeight.SemiBold),
                constraints = androidx.compose.ui.unit.Constraints(maxWidth = coachW),
            ).lineCount
        }
        val fit = paneFit(
            maxHeight, LocalDensity.current.fontScale, tools = side == Side.ME && !rotated,
            chip = speakOn != null && !rotated, coachLines = coachLines,
        )
        Column(Modifier.fillMaxSize()) {
            // 顶部：这半屏的语言（用该语言自己的写法，对方一看就知道这是给他的）
            if (fit.header) Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
                Spacer(Modifier.width(8.dp))
                Text(lang.nativeName, fontSize = AppType.body, color = AppColors.TextDim, fontWeight = FontWeight.Medium)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Crossfade(!rememberHasShown(), animationSpec = tween(AppMotion.ENTER_MS), label = "empty") { empty ->
                    if (empty) {
                        // 小屏或半屏很矮时逐级精简说明，不切字，也不和下方按钮文字重叠
                        Box(
                            Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center,
                        ) {
                            FirstThatFits(
                                { EmptyHint(t, auto, flipNote, accent) },
                                { EmptyHint(t, auto, flipNote = false, accent, showIcon = false) },
                                { EmptyHint(t, auto, flipNote = false, accent, showIcon = false, compact = true) },
                            )
                        }
                    } else {
                        LiveConversationList(
                            viewer = side, lang = lang, forUser = side == Side.ME,
                            reduceMotion = reduceMotion, listenKey = listenKey, verticalPadding = 8.dp,
                            onReplay = onReplay, onShowCard = onShowCard, modifier = Modifier.fillMaxSize(),
                            faceToFace = true,
                        )
                    }
                }
            }
            // 底部：一次性提示 + 状态文字 + 大按钮，居中，在拇指自然落点
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                AnimatedVisibility(
                    visible = coach != null && fit.coach,
                    enter = fadeIn(tween(AppMotion.ENTER_MS)) +
                        (if (reduceMotion) fadeIn(tween(0)) else scaleIn(tween(AppMotion.ENTER_MS), initialScale = 0.9f)),
                    exit = fadeOut(tween(AppMotion.EXIT_MS)),
                ) {
                    CoachBubble(coach ?: "", accent)
                }
                val label = when (micState) {
                    MicState.SPEAKING -> t.speaking
                    MicState.LISTENING -> when {
                        state.holding -> t.releaseToFinish
                        state.manualRecording -> t.tapToFinish
                        else -> t.listening
                    }
                    MicState.IDLE -> if (auto) t.tapToStartAuto else t.holdToSpeak
                }
                val labelColor by animateColorAsState(
                    if (micState == MicState.IDLE) AppColors.TextDim else accent,
                    tween(AppMotion.ENTER_MS), label = "labelColor",
                )
                Crossfade(label, animationSpec = tween(AppMotion.EXIT_MS), label = "label") { l ->
                    Text(
                        l, fontSize = AppType.body, color = labelColor, fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center, maxLines = 2,
                    )
                }
                // 我这半屏的大按钮两边是“打字”“常用句”；倒过来给对方看的那半屏不放
                MicWithTools(show = side == Side.ME && !rotated) {
                    MicButton(
                        state = micState, hearing = state.hearingSpeech,
                        accent = accent, reduceMotion = reduceMotion,
                        description = when (micState) {
                            MicState.SPEAKING -> tr("停止朗读并开始说话")
                            MicState.LISTENING -> tr("停止聆听")
                            MicState.IDLE -> if (auto) tr("开始连续对话") else tr("按住说话")
                        },
                        onClick = onMic,
                        // 按住说话只在默认的双按钮模式；连续对话模式这个按钮是开始/暂停
                        onPressStart = if (auto) null else onPressStart,
                        onPressEnd = if (auto) null else onPressEnd,
                        small = !fit.bigMic,
                    )
                }
                if (speakOn != null && !rotated && fit.chip) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    BottomToggles(speakOn, onSpeakToggle, noisyOn, onNoisyToggle)
                }
            }
        }
        }
    }
}

/** 依次试排 [options]，显示第一个整个放得下的；都放不下就不显示（小半屏里宁可没有说明，也不出现切一半的字） */
@Composable
private fun FirstThatFits(vararg options: @Composable () -> Unit) {
    androidx.compose.ui.layout.SubcomposeLayout { c ->
        val loose = c.copy(minWidth = 0, minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity)
        for ((i, o) in options.withIndex()) {
            val p = subcompose(i, o).map { it.measure(loose) }
            val h = p.maxOfOrNull { it.height } ?: 0
            if (h <= c.maxHeight) return@SubcomposeLayout layout(p.maxOfOrNull { it.width } ?: 0, h) { p.forEach { it.place(0, 0) } }
        }
        layout(0, 0) {}
    }
}

@Composable
private fun EmptyHint(
    t: PaneText, auto: Boolean, flipNote: Boolean, accent: Color,
    showIcon: Boolean = true, compact: Boolean = false,
) {
    Column(
        Modifier.widthIn(max = 300.dp).padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (showIcon) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(accent.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (auto) Icons.Filled.AutoAwesome else Icons.Filled.Mic, null, Modifier.size(24.dp), tint = accent)
            }
            Spacer(Modifier.height(16.dp))
        }
        val full = if (auto) t.emptyAuto else t.emptyManual
        Text(
            if (compact) full.substringBefore('\n') else full,
            fontSize = AppType.body, color = AppColors.TextDim, textAlign = TextAlign.Center, lineHeight = 21.sp,
        )
        if (flipNote) {
            Spacer(Modifier.height(8.dp))
            Text(
                "↑ " + t.flipNote, fontSize = AppType.caption, lineHeight = 17.sp,
                color = AppColors.TextDim.copy(alpha = 0.75f), textAlign = TextAlign.Center,
            )
        }
    }
}

/** 一次性提示气泡，带一个指向按钮的小尖角 */
@Composable
private fun CoachBubble(text: String, accent: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 8.dp)) {
        Text(
            text, color = Color.White, fontSize = AppType.body, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,   // 外语提示折成两行时也和中文一样居中，不变成一整块靠左的字
            modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(accent)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Box(
            Modifier.offset(y = (-1).dp).size(width = 14.dp, height = 7.dp)
                .clip(GenericShape { s, _ -> moveTo(0f, 0f); lineTo(s.width, 0f); lineTo(s.width / 2f, s.height); close() })
                .background(accent),
        )
    }
}

// ============================== 按住说话 ==============================

/**
 * 说话按钮的手势（R54）：给了 [onPressStart] 就是“按住说话”——按下立即开始听（朗读中按下也是立即打断），
 * 松开时把按了多久交给 [onPressEnd]（短按由控制器当“点一下”处理）。没给就是普通点击。
 * 读屏（TalkBack）双击走 [onTap]（点一下开始/结束），按住手势对读屏用户不友好。
 */
private fun Modifier.talkButton(
    interaction: MutableInteractionSource,
    onTap: () -> Unit,
    onPressStart: (() -> Boolean)?,
    onPressEnd: ((Long) -> Unit)?,
): Modifier = if (onPressStart == null) {
    clickable(interactionSource = interaction, indication = null, onClick = onTap)
} else composed {
    val start by rememberUpdatedState(onPressStart)
    val end by rememberUpdatedState(onPressEnd)
    val click by rememberUpdatedState(onTap)
    this.semantics { onClick(label = tr("按住说话")) { click(); true } }
        .pointerInput(interaction) {
            detectTapGestures(onPress = { pos ->
                val press = PressInteraction.Press(pos)
                interaction.tryEmit(press)
                val t0 = android.os.SystemClock.uptimeMillis()
                val started = start()
                val released = tryAwaitRelease()
                interaction.tryEmit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
                // 手指滑出、被系统打断也当松开：不能一直开着麦克风
                if (started) end?.invoke(android.os.SystemClock.uptimeMillis() - t0)
            })
        }
}

/**
 * 大按钮下面那排的两个开关：朗读（R54，关掉只显示文字）和嘈杂环境（R125）。只放小圆图标、开着时高亮：
 * 用户 12-30 嫌文字小胶囊排两行太丑，在四种放法的截图里挑了“底下一行，朗读和嘈杂只放图标”。
 */
@Composable
private fun BottomToggles(speakOn: Boolean, onSpeak: () -> Unit, noisyOn: Boolean, onNoisy: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { SpeakIconToggle(speakOn, onSpeak); NoisyIconToggle(noisyOn, onNoisy) }
}

@Composable
private fun IconToggle(on: Boolean, onToggle: () -> Unit, icon: ImageVector, action: String, stateText: String) {
    val fg = if (on) AppColors.Me else AppColors.TextDim
    Box(
        Modifier.size(40.dp).clip(CircleShape)
            .background(if (on) AppColors.Me.copy(alpha = 0.16f) else AppColors.SurfaceHigh)
            .clickable(onClickLabel = action, role = Role.Switch, onClick = onToggle)
            .semantics { stateDescription = stateText; contentDescription = action },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(20.dp), tint = fg) }
}

@Composable
private fun SpeakIconToggle(on: Boolean, onToggle: () -> Unit) = IconToggle(on, onToggle,
    if (on) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
    if (on) tr("关闭朗读") else tr("打开朗读"), if (on) tr("朗读已打开") else tr("朗读已关闭"))

@Composable
private fun NoisyIconToggle(on: Boolean, onToggle: () -> Unit) = IconToggle(on, onToggle,
    if (on) Icons.Filled.NoiseAware else Icons.Filled.NoiseControlOff,
    if (on) tr("关闭嘈杂环境") else tr("打开嘈杂环境"), if (on) tr("嘈杂环境已打开") else tr("嘈杂环境已关闭"))

// ============================== 主按钮 ==============================

internal enum class MicState { IDLE, LISTENING, SPEAKING }

/** 待命时按钮呼吸几下（每下 5.2 秒）就停，省电 */
private const val IDLE_BREATHS = 2

@Composable
internal fun MicButton(
    state: MicState,
    hearing: Boolean,
    accent: Color,
    reduceMotion: Boolean,
    description: String,
    onClick: () -> Unit,
    onPressStart: (() -> Boolean)? = null,
    onPressEnd: ((Long) -> Unit)? = null,
    small: Boolean = false,
) {
    // 音量只在下面 Canvas 的绘制阶段读（R66）：声波环跟着变，按钮本身不重组
    val ampState = rememberMicAmp(state == MicState.LISTENING)

    // 待命呼吸 / 朗读脉动 共用一个相位；减少动态效果时不动
    val phase: State<Float> = if (reduceMotion || state == MicState.LISTENING) {
        remember { mutableStateOf(0f) }
    } else if (state == MicState.IDLE) {
        // 待命时只呼吸几下就停（D-005S 耗电）：以前一直无限呼吸，对话页开着不说话时屏幕每秒重画几十帧、处理器和显示一直不歇
        val a = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            repeat(IDLE_BREATHS) {
                a.animateTo(1f, tween(2600, easing = LinearEasing))
                a.animateTo(0f, tween(2600, easing = LinearEasing))
            }
        }
        a.asState()
    } else {
        val tr = rememberInfiniteTransition(label = "mic")
        tr.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(if (state == MicState.SPEAKING) 1200 else 2600, easing = LinearEasing),
                repeatMode = if (state == MicState.SPEAKING) RepeatMode.Restart else RepeatMode.Reverse,
            ),
            label = "phase",
        )
    }
    val hearingState = rememberUpdatedState(hearing)

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed && !reduceMotion) 0.94f else 1f, tween(120), label = "press")

    val buttonSize: Dp = if (small) 56.dp else 72.dp
    val boxSize = if (small) MIC_BOX_SMALL else MIC_BOX
    Box(Modifier.size(boxSize), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(boxSize)) {
            val r = buttonSize.toPx() / 2f
            val maxExtra = size.minDimension / 2f - r
            when (state) {
                MicState.IDLE -> {
                    // 轻微呼吸光
                    val p = phase.value
                    drawCircle(accent.copy(alpha = 0.10f + 0.08f * p), radius = r + maxExtra * (0.18f + 0.22f * p))
                }
                MicState.LISTENING -> {
                    // 三道随音量跳动的声波环；减少动态效果时只改变透明度
                    val a = ampState.value
                    val boost = if (hearingState.value) 1f else 0.6f
                    for (i in 2 downTo 0) {
                        val reach = if (reduceMotion) 0.35f + 0.25f * i
                        else (0.22f + 0.26f * i) * (0.35f + 0.65f * a)
                        val alpha = (0.26f - 0.07f * i) * (0.45f + 0.55f * a) * boost
                        drawCircle(accent.copy(alpha = alpha), radius = r + maxExtra * reach.coerceAtMost(1f))
                    }
                }
                MicState.SPEAKING -> {
                    // 柔和脉动：一圈从按钮向外扩散并淡出
                    val p = phase.value
                    if (reduceMotion) {
                        drawCircle(accent.copy(alpha = 0.18f), radius = r + maxExtra * 0.35f)
                    } else {
                        drawCircle(accent.copy(alpha = 0.16f), radius = r + maxExtra * 0.22f)
                        drawCircle(accent.copy(alpha = 0.28f * (1f - p)), radius = r + maxExtra * (0.15f + 0.8f * p))
                    }
                }
            }
        }
        Box(
            Modifier.size(buttonSize)
                .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                .clip(CircleShape).background(accent)
                .talkButton(interaction, onClick, onPressStart, onPressEnd)
                .semantics {
                    contentDescription = description
                    role = Role.Button
                    stateDescription = when (state) {
                        MicState.IDLE -> tr("待命")
                        MicState.LISTENING -> tr("正在听")
                        MicState.SPEAKING -> tr("正在朗读")
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(state, animationSpec = tween(AppMotion.EXIT_MS), label = "micIcon") { s ->
                val icon = when (s) {
                    MicState.SPEAKING -> Icons.AutoMirrored.Filled.VolumeUp
                    MicState.LISTENING -> Icons.Filled.Stop
                    MicState.IDLE -> Icons.Filled.Mic
                }
                Icon(icon, null, Modifier.size(if (small) 26.dp else 32.dp), tint = Color.White)
            }
        }
    }
}

// ============================== 气泡 ==============================

/** 气泡里显示什么（Settings.bubbleView）；放在这里，设置页一改对话页马上跟着变 */
internal val bubbleViewState = mutableIntStateOf(2)
/** 对话文字大小（Settings.bubbleFont）和长段要不要整段显示（Settings.longParas） */
internal val bubbleFontState = mutableIntStateOf(com.offlinetranslator.app.core.Settings.BUBBLE_FONT_MIN)
internal val longParasState = mutableStateOf(false)
/** 译文下面附读音（12-31，设置→显示，默认关） */
internal val romanizeState = mutableStateOf(false)
/** 顶栏放哪些按钮（Settings.topBar），设置里改完回来马上生效 */
internal val topBarState = mutableStateOf(DEFAULT_BAR)
/** [v] 是百分比（Settings.bubbleFont） */
internal fun bubbleFontScale(v: Int) = v.coerceIn(com.offlinetranslator.app.core.Settings.BUBBLE_FONT_MIN, com.offlinetranslator.app.core.Settings.BUBBLE_FONT_MAX) / 100f

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(
    m: Message,
    viewer: Side,
    t: PaneText,
    animateIn: Boolean,
    reduceMotion: Boolean,
    onReplay: (Message) -> Unit,
    onShowCard: (Message) -> Unit,
    modifier: Modifier = Modifier,
    faceToFace: Boolean = false,
) {
    SideEffect { RecomposeProbe.bubbles++ }
    // 观看者看到“用自己语言写的那一版”：自己说的看原文，对方说的看大字译文
    val mine = m.side == viewer
    val view = bubbleViewState.intValue
    val srcMain = com.offlinetranslator.app.core.ControlRules.sourceMain(view, mine, faceToFace)
    val showSrc = view != 3
    val showTr = view != 4
    val status = m.status.name
    // 灰字（停顿时先显示、还没确认说完，见 Message.draft）：变淡、不能点；转正式时同一个气泡慢慢加深，不换气泡、不闪
    val provisional = m.draft && (status == "TRANSLATING" || status == "RECOGNIZING")
    val drawAlpha by androidx.compose.animation.core.animateFloatAsState(
        if (provisional) PROVISIONAL_ALPHA else 1f,
        animationSpec = tween(if (reduceMotion) 0 else PROVISIONAL_FADE_MS), label = "draftAlpha",
    )
    val dark = LocalPalette.current.dark
    val speakerColor = if (m.side == Side.ME) AppColors.Me else m.speaker?.let { speakerColor(it) } ?: AppColors.Partner
    // 还在说的最新一段（R77）：正常颜色，气泡加一圈说话人颜色的描边、最新的小段左边加一道竖条，和前面的对话区分开；
    // 说完（准确版换上）后描边慢慢褪掉，不占位置、不引起排版变化
    val live = provisional || m.tailSource.isNotEmpty() || m.tailTranslation.isNotEmpty()
    val liveColor by animateColorAsState(
        if (live) speakerColor else speakerColor.copy(alpha = 0f),
        animationSpec = tween(if (reduceMotion) 0 else PROVISIONAL_FADE_MS), label = "liveMark",
    )
    val problem = status == "FAILED" || status == "UNCLEAR"
    val bg = if (problem) AppColors.Surface
    else speakerColor.copy(alpha = if (dark) 0.20f else 0.10f).compositeOver(AppColors.Surface)
    val shape = if (mine) RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp) else RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)
    // 译文里没翻的外语词后面加（词义）：只改显示（D-006H，见 ForeignGloss）
    val glossVersion by com.offlinetranslator.app.core.ForeignGloss.version.collectAsState()
    // 正文 + 还在说的草稿（R68）
    val source = m.fullSource
    val translation = m.fullTranslation
    // 价格后附约合人民币（12-31，只改显示，见 PriceNote）
    val shownTranslation = remember(translation, source, m.fromLang, m.toLang, glossVersion) {
        com.offlinetranslator.app.core.PriceNote.apply(source,
            com.offlinetranslator.app.core.ForeignGloss.apply(translation, m.fromLang, m.toLang), m.fromLang.code, m.toLang.code)
    }
    // 长段话分成几小段，每段原文挨着自己的译文（R69）；只有一段时照旧
    val paras = remember(m) { m.shownParas() }
    val longParas = longParasState.value
    val shownParas = remember(paras, m.fromLang, m.toLang, glossVersion, longParas) {
        if (paras.size < 2 || longParas) emptyList()
        else paras.map {
            it.copy(translation = com.offlinetranslator.app.core.PriceNote.apply(it.source,
                com.offlinetranslator.app.core.ForeignGloss.apply(it.translation, m.fromLang, m.toLang), m.fromLang.code, m.toLang.code))
        }
    }
    val canReplay = m.translation.isNotBlank() && !problem
    // 翻回去看看（E1）：只在自己这半屏（单屏就是整屏）出，说完、显示译文时才有
    val onBack = LocalBackTranslate.current
    val backOk = onBack != null && viewer == Side.ME && status == "DONE" && !live && showTr
    val canShow = status == "DONE" && m.translation.isNotBlank()
    var menu by remember { mutableStateOf(false) }
    var flagMenu by remember { mutableStateOf(false) }
    val wordFns = LocalWordLookup.current
    var wordLookup by remember { mutableStateOf(false) }
    if (wordLookup && wordFns != null) WordLookupDialog(
        m.source, m.fromLang, m.translation, m.toLang, wordFns.lookup, wordFns.speak, onDismiss = { wordLookup = false },
    )
    val clipboard = LocalClipboardManager.current
    val haptics = rememberHaptics()
    // 长文字稍微缩小字号、放宽行距，一屏能看完整句，不用来回滑
    // 按原文长度判断（翻译开始前就知道），不会在译文逐字出来的途中突然换字号
    val cjk = m.fromLang == Lang.ZH || m.fromLang == Lang.JA || m.fromLang == Lang.KO
    // 边说边出的气泡从一开始就用小一号的字，说完也不变回去（D-031L）：真机录屏里一句话说到第 80 个字符时译文字号 28→22 突然一缩，整泡重排
    val wasLive = remember(m.id) { booleanArrayOf(false) }
    if (live) wasLive[0] = true
    val long = wasLive[0] || source.length > (if (cjk) 30 else 80)

    // 新气泡轻微弹性出现
    val scale = remember { androidx.compose.animation.core.Animatable(if (animateIn) 0.92f else 1f) }
    LaunchedEffect(Unit) {
        if (scale.value != 1f) scale.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium))
    }

    Box(
        modifier.fillMaxWidth(),
        contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Column(
            Modifier.widthIn(max = 360.dp)
                .graphicsLayer {
                    scaleX = scale.value; scaleY = scale.value
                    alpha = drawAlpha
                    transformOrigin = TransformOrigin(if (mine) 1f else 0f, 1f)
                }
                .clip(shape).background(bg)
                .border(2.dp, liveColor, shape)
                .combinedClickable(
                    enabled = !provisional && !problem && (canReplay || m.source.isNotBlank()),
                    onClickLabel = tr("重播"),
                    onLongClickLabel = if (m.speaker != null) tr("复制、重播、全屏显示、换个译法、标记译错、改原文、改说话人") else tr("复制、重播、全屏显示、换个译法、标记译错、改原文"),
                    onLongClick = { haptics.listenStart(); menu = true },
                    onClick = { if (canReplay) onReplay(m) },
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          // 对话文字大小（R75）：气泡里的字一起按设置放大缩小，突出的大字也跟着变
          val base = androidx.compose.ui.platform.LocalDensity.current
          val scaled = remember(base, bubbleFontState.intValue) {
              androidx.compose.ui.unit.Density(base.density, base.fontScale * bubbleFontScale(bubbleFontState.intValue))
          }
          CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides scaled) {
            // 旁听区分说话人：气泡顶上一行“说话人 N”
            val who = m.speaker
            if (who != null && !mine && !problem) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(speakerColor))
                    Spacer(Modifier.width(6.dp))
                    Text(speakerName(who), fontSize = AppType.caption, color = speakerColor, fontWeight = FontWeight.SemiBold)
                }
            }
            when {
                status == "RECOGNIZING" -> TypingDots(speakerColor, reduceMotion)
                status == "UNCLEAR" -> ProblemLine(Icons.Filled.HearingDisabled, t.unclear)
                status == "FAILED" -> ProblemLine(Icons.Filled.ErrorOutline, t.failed)
                shownParas.isNotEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    shownParas.forEachIndexed { i, p ->
                        val newest = i == shownParas.lastIndex
                        val faint = if (newest) m.faint else 0
                        Column(
                            // 最新的小段左边一道竖条（画在气泡的留白里，不占位置）
                            if (newest) Modifier.drawBehind {
                                drawRect(liveColor, Offset(-10.dp.toPx(), 2.dp.toPx()), Size(3.dp.toPx(), size.height - 4.dp.toPx()))
                            } else Modifier,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            if (srcMain) {
                                FreshText(p.source, AppType.source, 23.sp, FontWeight.Medium, AppColors.Text, live && newest && !reduceMotion)
                                if (!showTr) {
                                } else if (p.translation.isNotBlank()) {
                                    StreamingText(p.translation, AppType.body, 20.sp, FontWeight.Normal, AppColors.TextDim, !reduceMotion, faint)
                                } else if (i == shownParas.lastIndex) {
                                    TypingDots(AppColors.TextDim, reduceMotion, small = true)
                                }
                            } else {
                                if (p.translation.isNotBlank()) {
                                    StreamingText(p.translation, 22.sp, 30.sp, FontWeight.Bold, AppColors.Text, !reduceMotion, faint)
                                } else if (i == shownParas.lastIndex) {
                                    TypingDots(speakerColor, reduceMotion, small = true)
                                }
                                if (showSrc) FreshText(p.source, AppType.source, 22.sp, FontWeight.Normal, AppColors.TextDim, live && newest && !reduceMotion)
                            }
                            // 每一小段各自一个“翻回去看看”，点哪段只翻那段、紧挨着它显示（用户 12-28：一大段翻回去在手机上对不上）
                            val raw = paras.getOrNull(i)?.translation.orEmpty()
                            if (backOk && onBack != null && raw.isNotBlank()) BackTranslateLine(m, raw, onBack, reduceMotion)
                        }
                    }
                }
                srcMain -> {
                    // 自己说的（或设置成突出原文）：原文为主，译文作为小字参考
                    if (source.isNotBlank()) FreshText(source, AppType.source, 23.sp, FontWeight.Medium, AppColors.Text, live && !reduceMotion)
                    if (!showTr) {
                    } else if (translation.isNotBlank()) {
                        StreamingText(shownTranslation, AppType.body, 20.sp, FontWeight.Normal, AppColors.TextDim, !reduceMotion, m.faint)
                    } else if (status == "TRANSLATING") {
                        TypingDots(AppColors.TextDim, reduceMotion, small = true)
                    }
                }
                else -> {
                    // 对方说的：大字粗体译文
                    if (translation.isNotBlank()) {
                        StreamingText(
                            shownTranslation, if (long) 22.sp else AppType.translation, if (long) 30.sp else 36.sp,
                            FontWeight.Bold, AppColors.Text, !reduceMotion, m.faint,
                        )
                    } else {
                        TypingDots(speakerColor, reduceMotion)
                    }
                    if (showSrc && source.isNotBlank()) FreshText(source, AppType.source, 22.sp, FontWeight.Normal, AppColors.TextDim, live && !reduceMotion)
                }
            }
            // 译文下面附读音（12-31）：我说的话译成对方语言后，在我这半屏用拉丁字母写出怎么念；后台算，不卡界面
            if (romanizeState.value && viewer == Side.ME && m.side == Side.ME && showTr && status == "DONE" &&
                m.toLang.code in com.offlinetranslator.app.core.Romanize.SUPPORTED && m.translation.isNotBlank()) {
                val reading by produceState<String?>(null, m.translation, m.toLang) {
                    value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        runCatching { com.offlinetranslator.app.core.Romanize.of(m.translation, m.toLang.code) }.getOrNull()
                    }
                }
                reading?.let { Text(it, fontSize = AppType.caption, lineHeight = 16.sp, color = AppColors.TextDim, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic) }
            }
            // 翻回去看看（E1）：默认只有一行小字，点了才翻；分了小段的在每段下面各有一个（上面），没分段的整句一个
            if (backOk && onBack != null && shownParas.isEmpty() && m.translation.isNotBlank()) {
                BackTranslateLine(m, null, onBack, reduceMotion)
            }
          }
            if (m.online && viewer == Side.ME && status == "DONE") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Cloud, null, Modifier.size(12.dp), tint = AppColors.TextDim)
                    Spacer(Modifier.width(4.dp))
                    Text(tr("联网翻译"), fontSize = AppType.caption, color = AppColors.TextDim)
                }
            }
            // 设置里打开“显示每句耗时”时：识别、翻译各用了多久、用的哪个模型
            val timing = m.timing
            if (timing != null && viewer == Side.ME && status == "DONE") {
                Text(timing, fontSize = AppType.caption, color = AppColors.TextDim)
            }
        }
        // 长按菜单：复制译文 / 复制原文 / 重播 / 全屏给对方看
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (m.translation.isNotBlank() && !problem) DropdownMenuItem(
                text = { FitText(tr("复制译文")) }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                onClick = { menu = false; clipboard.setText(AnnotatedString(shownTranslation)) },
            )
            if (m.source.isNotBlank() && !problem) DropdownMenuItem(
                text = { FitText(tr("复制原文")) }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                onClick = { menu = false; clipboard.setText(AnnotatedString(m.source)) },
            )
            if (canReplay) DropdownMenuItem(
                text = { FitText(tr("重播译文")) }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.VolumeUp, null) },
                onClick = { menu = false; onReplay(m) },
            )
            if (canShow) DropdownMenuItem(
                text = { FitText(tr("全屏给对方看")) }, leadingIcon = { Icon(Icons.Filled.Fullscreen, null) },
                onClick = { menu = false; onShowCard(m) },
            )
            if (wordFns != null && status == "DONE" && m.translation.isNotBlank() && !problem) DropdownMenuItem(
                text = { FitText(tr("查词义")) }, leadingIcon = { Icon(Icons.Filled.Search, null) },
                onClick = { menu = false; wordLookup = true },
            )
            val onRetranslate = LocalRetranslate.current
            if (onRetranslate != null && status == "DONE" && m.source.isNotBlank() && m.translation.isNotBlank()) DropdownMenuItem(
                text = { FitText(tr("换个译法")) }, leadingIcon = { Icon(Icons.Filled.Refresh, null) },
                onClick = { menu = false; onRetranslate(m) },
            )
            val onEdit = LocalEditSource.current
            if (onEdit != null && status == "DONE" && m.source.isNotBlank()) DropdownMenuItem(
                text = { FitText(tr("改原文（人名等）")) }, leadingIcon = { Icon(Icons.Filled.Edit, null) },
                onClick = { menu = false; onEdit(m) },
            )
            // 旁听区分说话人分错了：改成别的说话人（后面的话按改过的声音来分）
            val spk = LocalSpeakerEdit.current
            val cur = m.speaker
            if (spk != null && cur != null && !problem) {
                for (n in 0 until spk.maxSpeakers) if (n != cur) DropdownMenuItem(
                    text = { FitText(tr("改成说话人 {0}", n + 1)) },
                    leadingIcon = { Icon(Icons.Filled.RecordVoiceOver, null, tint = speakerColor(n)) },
                    onClick = { menu = false; spk.onSet(m, n) },
                )
            }
            // 诊断（R115）：标一下这句哪里不对，上传诊断数据时带上，分析时能对上是哪一句
            if (status == "DONE" && !problem) DropdownMenuItem(
                text = { FitText(tr("这句有问题…")) }, leadingIcon = { Icon(Icons.Filled.Flag, null) },
                onClick = { menu = false; flagMenu = true },
            )
        }
        DropdownMenu(expanded = flagMenu, onDismissRequest = { flagMenu = false }) {
            val ctx = LocalContext.current
            val noted = tr("记下了，上传诊断数据时会一起带上")
            val onReportBad = LocalReportBad.current
            for ((type, label) in listOf("asr" to tr("识别错了"), "mt" to tr("翻译错了"), "missed" to tr("漏了话"), "slow" to tr("太慢了"))) DropdownMenuItem(
                text = { FitText(label) },
                onClick = {
                    flagMenu = false
                    // “翻译错了”走原来“这句译错了”那条记录（第二轮排查 E4：带当时用的模型，可直接转回归用例，自己会提示）；其余三类记 flag 行
                    if (type == "mt" && onReportBad != null && m.translation.isNotBlank()) onReportBad(m)
                    else {
                        com.offlinetranslator.app.diag.DiagFlag.mark(m.id, type, m.fromLang.code, m.toLang.code, m.source, m.translation)
                        android.widget.Toast.makeText(ctx, noted, android.widget.Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
    }
}

/**
 * 翻回去看看（E1，用户 12-27 同意“翻回中文看看”）：译文下面一行小字，默认收起；点了用快速档小模型把译文翻回说话人的语言，
 * 显示在下面，让看不懂泰语、越南语等译文的人确认整句意思对不对。结果只在这里显示：不改气泡、不进对话记录、不朗读。
 */
@Composable
private fun BackTranslateLine(m: Message, part: String?, onBack: suspend (Message, String?) -> String, reduceMotion: Boolean) {
    // 译文换了（换个译法、改原文）就收起重来；[part] = 只翻这一小段（null = 整句）
    var open by remember(m.id, m.translation, part) { mutableStateOf(false) }
    var back by remember(m.id, m.translation, part) { mutableStateOf<String?>(null) }
    var failed by remember(m.id, m.translation, part) { mutableStateOf(false) }
    var busy by remember(m.id, m.translation, part) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Text(
        if (open) tr("收起翻回的意思") else tr("翻回去看看"),
        fontSize = AppType.caption, color = AppColors.TextDim, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(6.dp))
            .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                open = !open
                if (open && back == null && !busy) {
                    busy = true
                    failed = false
                    scope.launch {
                        val r = try { onBack(m, part) } finally { busy = false }
                        if (r.isBlank()) failed = true else back = r
                    }
                }
            }
            // 能点的东西至少 32dp 高、48dp 宽（逐页截图检查“挤扁”：原来只有 21–25dp）
            .heightIn(min = 32.dp).widthIn(min = 48.dp)
            .padding(horizontal = 4.dp, vertical = 7.dp),
    )
    if (open) {
        val b = back
        when {
            b != null -> Text(b, fontSize = AppType.body, lineHeight = 22.sp, color = AppColors.TextDim)
            failed -> Text(tr("没翻出来，请再点一次"), fontSize = AppType.caption, color = AppColors.Warning)
            else -> TypingDots(AppColors.TextDim, reduceMotion, small = true)
        }
    }
}

@Composable
private fun ProblemLine(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = AppColors.Warning)
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = AppType.source, lineHeight = 22.sp, color = AppColors.Text)
    }
}

// ============================== 对话列表：跟着最新内容走 ==============================

/**
 * 对话列表。用“倒序布局”（最新一条排在第 0 位、贴在底部）：
 * 最后一条译文一个字一个字变长时，列表在同一次排版里就把它往上长，底部始终贴住最新的字，
 * 完全不需要每出一个字再滚动一次。以前是先排版、下一帧再滚到底，每次换行都会先错位一帧再跳回来，看起来就是闪。
 * 回归测试：androidTest/StreamingFlickerTest（逐帧截图，检查文字不会少一帧、不会掉出屏幕）。
 */
@Composable
internal fun ConversationList(
    messages: List<Message>,
    viewer: Side,
    lang: Lang,
    forUser: Boolean,
    reduceMotion: Boolean,
    listenKey: Any?,
    verticalPadding: Dp,
    onReplay: (Message) -> Unit,
    onShowCard: (Message) -> Unit,
    modifier: Modifier = Modifier,
    faceToFace: Boolean = false,
) {
    val t = remember(lang, forUser) { paneText(lang, forUser) }
    // 扫码双机里这台是“对方”（用 App 加入别人的双机对话）：大字一律用看的人自己的语言，和面对面一个规则
    //（用户 12-30“双方的原文和译文不是同一个语言”）。按 joined 不按 joinedUp，断线重连时排版不来回变
    val pairGuest by remember { PairHub.state.map { it.joined }.distinctUntilChanged() }.collectAsState(PairHub.state.value.joined)
    val ownLangBig = faceToFace || pairGuest
    val listState = rememberLazyListState()
    val follow = rememberFollowLatest(listState, messages.lastOrNull()?.id, messages.size, listenKey)
    // 记住已经出现过的消息：只有新气泡才播放入场动效（滚回来不重播）
    val seen = remember { HashSet<Long>().apply { messages.forEach { add(it.id) } } }
    val newestFirst = remember(messages) { messages.asReversed() }
    Column(modifier) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().testTag(TAG_LIST), state = listState,
            reverseLayout = true,
            contentPadding = PaddingValues(vertical = verticalPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
        ) {
            items(newestFirst, key = { it.id }) { m ->
                val isNew = remember(m.id) { seen.add(m.id) }
                Bubble(
                    m = m, viewer = viewer, t = t,
                    animateIn = isNew && !reduceMotion, reduceMotion = reduceMotion,
                    onReplay = onReplay, onShowCard = onShowCard,
                    modifier = Modifier.animateItem(
                        fadeInSpec = tween(AppMotion.ENTER_MS),
                        // 不做位置动画：最后一条逐字变高时，上面的气泡每次都会被弹簧动画拖着走
                        placementSpec = null,
                        fadeOutSpec = tween(AppMotion.EXIT_MS),
                    ).testTag(bubbleTag(m.id)),
                    faceToFace = ownLangBig,
                )
            }
        }
        JumpToLatest(visible = follow.away, onClick = follow.jump, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

internal const val TAG_LIST = "conversation-list"
internal const val TAG_JUMP = "jump-to-latest"
/**
 * 还在说的最新一段（以前叫灰字气泡）的不透明度。原来是 0.5（半透明），用户 12-23 真机：“最新的边听边译段是灰色的…
 * 用户使用时往往是希望看到对方说的最新的话”“希望最新这段直接用正常颜色显示（哪怕之后还会改几个字），甚至要跟前面对话更区分一点”
 * → 正常颜色（R77），另加描边和小竖条把它和前面的对话区分开（见 Bubble 的 live）。
 */
internal const val PROVISIONAL_ALPHA = 1f
/** 新出来的字从这个不透明度渐显到正常（见 [FreshText]） */
private const val FRESH_ALPHA = 0.35f
private const val FRESH_MS = 180
/** 译文末尾还会变的那截（边说边出的草稿）的不透明度 */
private const val FAINT_ALPHA = 0.6f
/** 灰字变正式时加深用多久（毫秒）：够慢才不像闪了一下，又不拖沓 */
internal const val PROVISIONAL_FADE_MS = 280
internal fun bubbleTag(id: Long) = "bubble-$id"

private class FollowLatest(val away: Boolean, val jump: () -> Unit)

/**
 * 跟着最新内容走，但不和用户的手指抢（倒序布局下第 0 位就是最新一条，“在底部”= 不能再往第 0 位方向滚）：
 * - 逐字变长：什么都不用做，倒序布局自己贴住底部；
 * - 来了新气泡：正在跟随就在这一次排版里直接定位到它（不等下一帧）；用户正往回翻时不拽走，只亮出“回到最新”；
 * - 用户点麦克风开始说：回到最新。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberFollowLatest(
    listState: androidx.compose.foundation.lazy.LazyListState,
    newestId: Long?,
    count: Int,
    listenKey: Any?,
): FollowLatest {
    var follow by remember { mutableStateOf(true) }
    var userScroll by remember { mutableStateOf(false) }
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(dragged) {
        if (dragged) { userScroll = true; follow = false }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { moving ->
            if (!moving && userScroll) {
                userScroll = false
                follow = !listState.canScrollBackward
            }
        }
    }
    // 最新一条换了（新气泡、或合并时删掉了一条）：在组合阶段请求定位，这一帧的排版就生效，不会先错位一帧
    val lastNewest = remember { arrayOf(newestId) }
    if (newestId != lastNewest[0]) {
        lastNewest[0] = newestId
        if (follow && count > 0) listState.requestScrollToItem(0)
    }
    LaunchedEffect(listenKey) {
        if (listenKey != null && count > 0) {
            follow = true
            listState.scrollToItem(0)
        }
    }
    // 用户 12-28 真机：对方还在说时往上翻看前面，最新那条一边长、一边把看着的内容顶上去。倒序布局以最新一条的底边为基准，
    // 用户往上翻了但最新那条还露着一截（长段话一个气泡就有一屏多，很常见）时，它每长一截，上面的内容就被推上去一截。
    // 没在跟随时：盯住屏幕上最上面那条（用户正在看的那几句里最靠上的，不是还在长的最新那条），它被挤动多少就把滚动位置反着挪回多少。
    // 第一版盯最新那条的高度变化：最新那条变长时管用，但来新气泡、同时定稿把长草稿译文换成短的正式译文时，最新那条变矮到比藏在下面的那截还短，
    // 第一个可见项直接换了，补不回来（ScrollHoldTest 第二步被顶走 537 像素）。盯最上面那条就不管下面怎么变。
    // 跟随时、手指在拖时不动（倒序布局自己贴底，StreamingFlickerTest 管不闪）。
    LaunchedEffect(listState) {
        // 上一帧（或挪回去要回到的）各条的位置：key → 位置数字
        var seen: Map<Any, Int> = emptyMap()
        snapshotFlow {
            val vis = listState.layoutInfo.visibleItemsInfo
            if (vis.size < 2) null else {
                // 位置数字的方向：编号大的（更早的）在上面；看它比编号小的数大还是小，就知道往上是加还是减
                val up = if (vis.maxBy { it.index }.offset > vis.minBy { it.index }.offset) 1 else -1
                vis.sortedByDescending { it.index }.map { it.key to it.offset } to up
            }
        }.collect { p ->
            if (p == null) { seen = emptyMap(); return@collect }
            val (now, up) = p
            if (!follow && !listState.isScrollInProgress) {
                // 两帧都在屏幕上的、最靠上的那条：它往上被挤了多少（像素）
                val ref = now.firstOrNull { it.first in seen }
                val moved = ref?.let { (it.second - seen.getValue(it.first)) * up } ?: 0
                if (moved != 0) {
                    // 可以是负数：往回挪超过第一个可见项藏着的那截时，列表自己往前补
                    listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset + moved)
                    return@collect   // 记的位置不变：挪回去后下一帧应当回到原处
                }
            }
            seen = now.toMap()
        }
    }
    val away = !follow && !dragged && listState.canScrollBackward
    return FollowLatest(away) {
        follow = true
        scope.launch { if (count > 0) listState.animateScrollToItem(0) }
    }
}

/**
 * “回到最新”：在列表下面单独占一条，不浮在气泡上（12-25 真机截图：圆按钮盖住最后几行原文）。
 * 等手指松开、滚动停下再出来，免得正在拖的内容跟着挪。
 */
@Composable
private fun JumpToLatest(visible: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(AppMotion.ENTER_MS)) + expandVertically(tween(AppMotion.ENTER_MS)),
        exit = fadeOut(tween(AppMotion.EXIT_MS)) + shrinkVertically(tween(AppMotion.EXIT_MS)),
        modifier = modifier,
    ) {
        Row(
            Modifier.padding(vertical = 4.dp).heightIn(min = 40.dp).clip(RoundedCornerShape(50))
                .background(AppColors.SurfaceHigh)
                .clickable(role = Role.Button, onClick = onClick).testTag(TAG_JUMP)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(20.dp), tint = AppColors.Text)
            Spacer(Modifier.width(4.dp))
            Text(tr("回到最新"), fontSize = AppType.caption, color = AppColors.Text)
        }
    }
}

/**
 * 流式文字：译文一段段出来时，新出来的字从淡到正常渐显（[FreshText]）。
 * ★教训（12-13 用户“每出一个字闪一下”）：以前新字先按正常颜色画出一帧、下一帧才被设成透明再淡入，就是闪。
 * 现在新字的淡色在组合阶段就定好（第一帧就是淡的），之后只会越来越深，已经显示的字不动；StreamingFlickerTest 逐帧核对。
 */
@Composable
private fun StreamingText(
    text: String,
    size: TextUnit,
    lineHeight: TextUnit,
    weight: FontWeight,
    color: Color,
    animate: Boolean,
    /** 末尾多少个字符还会变（边说边出的草稿）：淡一些 */
    faint: Int = 0,
) {
    if (faint > 0 && text.isNotEmpty()) {
        val cut = (text.length - faint).coerceAtLeast(0)
        Text(
            androidx.compose.ui.text.buildAnnotatedString {
                append(text)
                addStyle(androidx.compose.ui.text.SpanStyle(color = color.copy(alpha = color.alpha * FAINT_ALPHA)), cut, text.length)
            },
            fontSize = size, lineHeight = lineHeight, fontWeight = weight, color = color,
        )
        return
    }
    FreshText(text, size, lineHeight, weight, color, animate)
}

/** [FreshText] 记着的：上次显示的字、从第几个字起是新出来的、渐显到哪了（0～1） */
private class FreshState {
    var text = ""
    var from = 0
    var to = 0
    var gen = 0
    val progress = androidx.compose.runtime.mutableFloatStateOf(1f)
}

/**
 * 字一截一截出来时，新出来的那截从淡（[FRESH_ALPHA]）渐显到正常（[FRESH_MS] 毫秒），前面已经显示的字不动（用户 12-23：
 * “出字动画，过度啥的很僵硬，割裂感”）。中间改了几个字时，只有改掉的那几个字渐显。[animate] 为假时就是普通文字。
 */
@Composable
private fun FreshText(text: String, size: TextUnit, lineHeight: TextUnit, weight: FontWeight, color: Color, animate: Boolean) {
    val st = remember { FreshState() }
    if (st.text != text) {
        // 在组合阶段就定好哪些字是新的、从多淡开始：新字第一帧就是淡的，不会先全亮一帧再变淡
        // 只让真正变了的那截渐显：末尾新长出来的，或中间改掉的几个字。改的地方后面没变的字不跟着再淡入一遍
        //（真机录屏：前面改一个词，后面五行一起变淡再亮，看着像闪）
        val keep = st.text.commonPrefixWith(text).length
        val same = minOf(st.text.commonSuffixWith(text).length, st.text.length - keep, text.length - keep)
        val first = st.text.isEmpty()
        st.text = text
        st.from = keep
        st.to = text.length - same
        if (animate && !first && st.from < st.to) {
            st.gen++
            st.progress.floatValue = 0f
        } else {
            st.progress.floatValue = 1f
        }
    }
    val gen = st.gen
    LaunchedEffect(gen) {
        if (st.progress.floatValue >= 1f) return@LaunchedEffect
        val t0 = androidx.compose.runtime.withFrameNanos { it }
        while (st.gen == gen) {
            val p = (androidx.compose.runtime.withFrameNanos { it } - t0) / (FRESH_MS * 1_000_000f)
            if (p >= 1f) { st.progress.floatValue = 1f; break }
            st.progress.floatValue = p
        }
    }
    val p = st.progress.floatValue
    if (p >= 1f || st.from >= st.to) {
        Text(text, fontSize = size, lineHeight = lineHeight, fontWeight = weight, color = color)
        return
    }
    val a = FRESH_ALPHA + (1f - FRESH_ALPHA) * p
    Text(
        androidx.compose.ui.text.buildAnnotatedString {
            append(text)
            addStyle(androidx.compose.ui.text.SpanStyle(color = color.copy(alpha = color.alpha * a)), st.from, st.to)
        },
        fontSize = size, lineHeight = lineHeight, fontWeight = weight, color = color,
    )
}

/** 识别中：三点依次跳动 */
@Composable
private fun TypingDots(color: Color, reduceMotion: Boolean, small: Boolean = false) {
    val t: State<Float> = if (reduceMotion) {
        remember { mutableStateOf(0.5f) }
    } else {
        rememberInfiniteTransition(label = "dots").animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing)),
            label = "dotsT",
        )
    }
    val dot = if (small) 5.dp else 8.dp
    Row(
        Modifier.padding(vertical = if (small) 4.dp else 8.dp)
            .semantics { contentDescription = tr("正在处理") },
        horizontalArrangement = Arrangement.spacedBy(if (small) 4.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { i ->
            Box(
                Modifier.size(dot)
                    .graphicsLayer {
                        val p = ((t.value - i * 0.18f) % 1f + 1f) % 1f
                        val k = if (reduceMotion) 0.5f else (1f - abs(p * 2f - 1f))
                        alpha = 0.35f + 0.65f * k
                        translationY = -k * (if (small) 2.dp else 4.dp).toPx()
                    }
                    .clip(CircleShape).background(color),
            )
        }
    }
}

/**
 * 排查清单第十节：收音状态提示条。
 * - M2：麦克风被来电或别的软件占用时，按钮虽然还在“听”的状态，其实听不到——这里明说，放开后自动接着听；
 * - M8：连续对话很久没人说话自动暂停了，点这条接着听。
 */
@Composable
private fun ListenStateBanner(micInterrupted: Boolean, idlePaused: Boolean, onResume: () -> Unit, onDismiss: () -> Unit) {
    if (!micInterrupted && !idlePaused) return
    Row(
        Modifier.fillMaxWidth().background(AppColors.SurfaceHigh)
            .then(if (idlePaused) Modifier.clickable(onClickLabel = tr("继续"), onClick = onResume) else Modifier)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (micInterrupted) Icons.Filled.MicOff else Icons.Filled.PauseCircle, null, Modifier.size(16.dp),
            tint = if (micInterrupted) AppColors.Warning else AppColors.TextDim)
        Spacer(Modifier.width(8.dp))
        Text(
            if (micInterrupted) tr("麦克风被来电或其他应用占用，暂时听不到 · 放开后自动接着听")
            else tr("15 分钟没人说话，已暂停收音 · 点这里继续"),
            fontSize = AppType.caption, color = AppColors.Text, modifier = Modifier.weight(1f),
        )
        if (idlePaused && !micInterrupted) {
            Icon(Icons.Filled.Close, contentDescription = tr("关闭"), modifier = Modifier.size(28.dp).clickable(onClick = onDismiss).padding(6.dp), tint = AppColors.TextDim)
        }
    }
}
