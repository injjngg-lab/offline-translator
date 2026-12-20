package com.offlinetranslator.app.ui

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.HearingDisabled
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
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
    onOpenHistory: () -> Unit = {},
) {
    val state by controller.state.collectAsState()
    var myLang by remember { mutableStateOf(controller.settings.myLang) }
    var partnerLang by remember { mutableStateOf(controller.settings.partnerLang) }
    var flip by remember { mutableStateOf(controller.settings.flipPartner) }
    var autoOn by remember { mutableStateOf(controller.autoMode) }
    var listenOn by remember { mutableStateOf(controller.listenMode) }
    var toast by remember { mutableStateOf<String?>(null) }
    var cardFor by remember { mutableStateOf<Message?>(null) }
    var editFor by remember { mutableStateOf<Message?>(null) }
    val missing = remember(myLang, partnerLang) { controller.missingPacks() }
    // 选了高质量档却在用标准翻译模型：挂一条提示，点一下重试
    val mtStatus by com.offlinetranslator.app.mt.MtStatus.state.collectAsState()
    val mtFallback = mtStatus.fallback != null && missing.isEmpty()
    val haptics = rememberHaptics()
    val reduceMotion = rememberReduceMotion()
    val context = LocalContext.current

    fun langsChanged() {
        controller.settings.myLang = myLang
        controller.settings.partnerLang = partnerLang
        controller.onLanguagesChanged()
        autoOn = controller.autoMode
    }

    LaunchedEffect(state.notice) {
        if (state.notice != null) { delay(3000); controller.dismissNotice() }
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

    // ---- 触感：某条消息变为完成一次轻震；出错/没听清双震 ----
    val statusMemo = remember { HashMap<Long, String>().apply { state.messages.forEach { put(it.id, it.status.name) } } }
    LaunchedEffect(state.messages) {
        var done = false
        var failed = false
        for (m in state.messages) {
            val now = m.status.name
            val prev = statusMemo.put(m.id, now)
            if (prev != null && prev != now) when (now) {
                "DONE" -> done = true
                "FAILED", "UNCLEAR" -> failed = true
            }
        }
        if (statusMemo.size > 400) {
            val alive = state.messages.mapTo(HashSet()) { it.id }
            statusMemo.keys.retainAll(alive)
        }
        if (failed) haptics.error() else if (done) haptics.done()
    }

    // ---- 首次进入：一次性提示气泡（自动模式） ----
    val hints = remember { context.getSharedPreferences("ui_hints", Context.MODE_PRIVATE) }
    var coachPending by remember { mutableStateOf(!hints.getBoolean(HINT_AUTO_COACH, false)) }
    val showCoach = coachPending && autoOn && listenKey == null && state.messages.isEmpty()
    LaunchedEffect(showCoach) {
        if (showCoach) {
            hints.edit().putBoolean(HINT_AUTO_COACH, true).apply()
            delay(8000)
            coachPending = false
        }
    }
    LaunchedEffect(listenKey) { if (listenKey != null) coachPending = false }

    val controlBar: @Composable () -> Unit = {
        ControlBar(
            myLang = myLang, partnerLang = partnerLang, autoOn = autoOn, flip = flip,
            online = controller.settings.onlineEnabled,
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
                toast = if (on) "旁听：只听对方说${partnerLang.chineseName}，屏幕上出中文字幕" else "已退出旁听"
            },
            onAuto = { on ->
                controller.setAutoMode(on)
                autoOn = controller.autoMode
                if (autoOn == on) toast = if (on) "自动模式：点一次，谁说都能自动识别" else "轮流模式：各自点自己的按钮说话"
            },
            onFlip = {
                flip = !flip; controller.settings.flipPartner = flip
                toast = if (flip) "面对面模式：上半屏倒过来给对方看" else "自己用模式：对话占满整屏，按钮在底部"
            },
            onClear = { controller.clear() },
            onOpenModels = onOpenModels,
            onOpenSettings = onOpenSettings,
            onOpenHistory = onOpenHistory,
        )
    }

    CompositionLocalProvider(LocalEditSource provides { m: Message -> editFor = m }) {
    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        if (listenOn) {
            ListenLayout(
                controller = controller, state = state, myLang = myLang, partnerLang = partnerLang,
                reduceMotion = reduceMotion, missing = missing.size,
                mtFallback = mtFallback, onRetryMt = { controller.retryHighTier() },
                controlBar = controlBar, onOpenModels = onOpenModels,
                onShowCard = { cardFor = it },
            )
        } else if (!flip) {
            // 自己用：对话记录占满整屏，底部一条操作栏（自动模式一个按钮，轮流模式两个并排按钮）
            SoloLayout(
                state = state, myLang = myLang, partnerLang = partnerLang, auto = autoOn,
                reduceMotion = reduceMotion, missing = missing.size,
                mtFallback = mtFallback, onRetryMt = { controller.retryHighTier() },
                coach = if (showCoach) "点一下开始，谁说话都行" else null,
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
            // 我方半屏：底部留出导航栏
            Pane(
                modifier = Modifier.weight(1f),
                insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                rotated = false,
                side = Side.ME, lang = myLang,
                auto = autoOn, flipNote = flip, state = state, reduceMotion = reduceMotion,
                coach = if (showCoach) "点一下开始，谁说话都行" else null,
                onMic = { coachPending = false; controller.toggle(Side.ME) },
                onReplay = { controller.replay(it) },
                onShowCard = { cardFor = it },
            )
        }

        // 居中的轻提示（不打断对话，自动消失）
        val toastText = state.notice ?: toast
        val lastToast = remember { arrayOf("") }
        if (toastText != null) lastToast[0] = toastText
        AnimatedVisibility(
            visible = toastText != null,
            enter = if (reduceMotion) fadeIn(tween(AppMotion.ENTER_MS))
            else fadeIn(tween(AppMotion.ENTER_MS)) + scaleIn(tween(AppMotion.ENTER_MS), initialScale = 0.92f),
            exit = if (reduceMotion) fadeOut(tween(AppMotion.EXIT_MS))
            else fadeOut(tween(AppMotion.EXIT_MS)) + scaleOut(tween(AppMotion.EXIT_MS), targetScale = 0.96f),
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
        ) {
            Text(
                toastText ?: lastToast[0],
                color = AppColors.Background, fontSize = AppType.body, lineHeight = 20.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.clip(RoundedCornerShape(24.dp)).background(AppColors.Text.copy(alpha = 0.92f))
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }

    cardFor?.let { m ->
        val live = state.messages.firstOrNull { it.id == m.id } ?: m
        ShowCardDialog(
            message = live, flip = flip,
            onReplay = { controller.replay(live) },
            onDismiss = { cardFor = null },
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

/** 气泡长按菜单里“改原文”用（J6）：由对话页顶层提供，打开改字对话框 */
private val LocalEditSource = compositionLocalOf<((Message) -> Unit)?> { null }

/** 旁听“区分说话人”（D-016S）：长按改说话人（消息, 新编号）和可选的人数上限；只在旁听页提供 */
private class SpeakerEdit(val maxSpeakers: Int, val onSet: (Message, Int) -> Unit)
private val LocalSpeakerEdit = compositionLocalOf<SpeakerEdit?> { null }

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
        title = { Text("改原文", fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "把听错的字改对（比如人名、地名），改完马上重新翻译；这次对话后面再听到同样的写法会自动改过来。",
                    fontSize = 14.sp, lineHeight = 21.sp, color = AppColors.TextDim,
                )
                OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text.trim()) },
                enabled = text.isNotBlank() && text.trim() != message.source.trim(),
            ) { Text("重新翻译", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private const val HINT_AUTO_COACH = "conversation_auto_coach_shown"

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
)

private fun paneText(lang: Lang, forUser: Boolean): PaneText = if (forUser) {
    PaneText(
        UiText.tapToSpeak, UiText.listening, UiText.tapToFinish, UiText.tapToFinishShort, UiText.tapToStartAuto,
        UiText.speakingInterrupt, UiText.speakingInterruptShort, UiText.unclearHint, UiText.failedHint,
        UiText.emptyHint(lang, true), UiText.emptyHint(lang, false), UiText.flipNote,
    )
} else {
    PaneText(
        lang.tapToSpeak, lang.listening, lang.tapToFinish, lang.tapToFinishShort, lang.tapToStartAuto,
        lang.speakingInterrupt, lang.speakingInterruptShort, lang.unclearHint, lang.failedHint,
        lang.emptyHintAuto, lang.emptyHintManual, lang.flipNote,
    )
}

// ============================== 工具条 ==============================

@Composable
private fun ControlBar(
    myLang: Lang,
    partnerLang: Lang,
    autoOn: Boolean,
    flip: Boolean,
    online: Boolean,
    onMyLang: (Lang) -> Unit,
    onPartnerLang: (Lang) -> Unit,
    onSwap: () -> Unit,
    listenOn: Boolean = false,
    onListen: (Boolean) -> Unit = {},
    onAuto: (Boolean) -> Unit,
    onFlip: () -> Unit,
    onClear: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    val compact = LocalConfiguration.current.screenWidthDp < 400
    val hairline = AppColors.TextDim.copy(alpha = 0.12f)
    Row(
        Modifier.fillMaxWidth().background(AppColors.Bar)
            .drawBehind {
                val w = 1.dp.toPx()
                drawLine(hairline, Offset(0f, 0f), Offset(size.width, 0f), w)
                drawLine(hairline, Offset(0f, size.height - w), Offset(size.width, size.height - w), w)
            }
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .heightIn(min = 64.dp)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LangCapsule(myLang, partnerLang, onMyLang, onPartnerLang, onSwap)
        Spacer(Modifier.weight(1f).widthIn(min = 8.dp))
        if (!listenOn) {
            ModeToggle(
                text = if (autoOn) "自动" else "轮流",
                icon = if (autoOn) Icons.Filled.AutoAwesome else Icons.Filled.TouchApp,
                highlighted = autoOn, compact = compact,
                description = if (autoOn) "当前自动模式，点按切换到轮流模式" else "当前轮流模式，点按切换到自动模式",
                onClick = { onAuto(!autoOn) },
            )
            Spacer(Modifier.width(8.dp))
            ModeToggle(
                text = if (flip) "面对面" else "自己用",
                icon = if (flip) Icons.Filled.People else Icons.Filled.Person,
                highlighted = flip, compact = compact,
                description = if (flip) "当前面对面模式，点按切换到自己用" else "当前自己用模式，点按切换到面对面",
                onClick = onFlip,
            )
            Spacer(Modifier.width(8.dp))
        }
        // 旁听（D-016S）：只听对方说、出中文字幕
        ModeToggle(
            text = "旁听", icon = Icons.Filled.Hearing,
            highlighted = listenOn, compact = compact && !listenOn,
            description = if (listenOn) "当前旁听模式，点按退出旁听" else "旁听：只听对方说，出中文字幕，点按进入",
            onClick = { onListen(!listenOn) },
        )
        Box {
            IconButton(onClick = { menu = true }, Modifier.size(40.dp)) {
                Icon(Icons.Filled.MoreVert, "更多", tint = AppColors.TextDim)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(if (online) "翻译方式：联网优先" else "翻译方式：离线", color = AppColors.TextDim, fontSize = AppType.body) },
                    leadingIcon = {
                        Icon(if (online) Icons.Filled.Cloud else Icons.Filled.CloudOff, null, tint = AppColors.TextDim)
                    },
                    onClick = { menu = false; onOpenSettings() },
                )
                HorizontalDivider(color = AppColors.SurfaceHigh)
                DropdownMenuItem(text = { Text("清空对话") }, leadingIcon = { Icon(Icons.Filled.Delete, null) },
                    onClick = { menu = false; onClear() })
                DropdownMenuItem(text = { Text("对话记录") }, leadingIcon = { Icon(Icons.Filled.History, null) },
                    onClick = { menu = false; onOpenHistory() })
                DropdownMenuItem(text = { Text("模型管理") }, leadingIcon = { Icon(Icons.Filled.Download, null) },
                    onClick = { menu = false; onOpenModels() })
                DropdownMenuItem(text = { Text("设置") }, leadingIcon = { Icon(Icons.Filled.Settings, null) },
                    onClick = { menu = false; onOpenSettings() })
            }
        }
    }
}

/** 语言胶囊：[我说 中文] ⇄ [对方说 English]，一体的全圆角胶囊 */
@Composable
private fun LangCapsule(
    myLang: Lang,
    partnerLang: Lang,
    onMyLang: (Lang) -> Unit,
    onPartnerLang: (Lang) -> Unit,
    onSwap: () -> Unit,
) {
    var swaps by remember { mutableIntStateOf(0) }
    val spin by animateFloatAsState(swaps * 180f, tween(AppMotion.ENTER_MS), label = "swap")
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(AppColors.SurfaceHigh).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LangHalf("我说", myLang, AppColors.Me, onMyLang)
        IconButton(
            onClick = { swaps++; onSwap() },
            modifier = Modifier.size(32.dp),
        ) {
            Icon(Icons.Filled.SwapHoriz, "交换双方语言", Modifier.size(18.dp).rotate(spin), tint = AppColors.TextDim)
        }
        LangHalf("对方说", partnerLang, AppColors.Partner, onPartnerLang)
    }
}

@Composable
private fun LangHalf(caption: String, lang: Lang, dot: Color, onPick: (Lang) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(50))
                .clickable(onClickLabel = "更换语言") { open = true }
                .semantics(mergeDescendants = true) {
                    contentDescription = "$caption：${lang.label}"
                    role = Role.Button
                }
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(6.dp))
            Column {
                Text(caption, fontSize = 10.sp, color = AppColors.TextDim, lineHeight = 12.sp)
                Text(lang.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp, color = AppColors.Text)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Lang.entries.forEach { l ->
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(l.label, fontWeight = if (l == lang) FontWeight.SemiBold else FontWeight.Normal)
                            if (l.nativeName != l.label) {
                                Spacer(Modifier.width(8.dp))
                                Text(l.nativeName, color = AppColors.TextDim, fontSize = AppType.body)
                            }
                        }
                    },
                    trailingIcon = { if (l == lang) Icon(Icons.Filled.Check, "已选", tint = dot) },
                    onClick = { open = false; if (l != lang) onPick(l) },
                )
            }
        }
    }
}

@Composable
private fun ModeToggle(
    text: String,
    icon: ImageVector,
    highlighted: Boolean,
    compact: Boolean,
    description: String,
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
        Modifier.heightIn(min = 40.dp)
            .then(if (compact) Modifier.widthIn(min = 40.dp) else Modifier)
            .clip(RoundedCornerShape(50)).background(bg)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Button
            }
            .padding(horizontal = if (compact) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = fg)
        if (!compact) {
            Spacer(Modifier.width(4.dp))
            Text(text, fontSize = AppType.caption, color = fg, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun MissingBanner(count: Int, onClick: () -> Unit) =
    WarnBanner("还缺 $count 个模型，点这里去下载", Icons.Filled.Download, "去模型管理下载", onClick)

/** 选了高质量档，但实际在用标准翻译模型（内存不够或加载失败）：一直挂着，点一下马上重试 */
@Composable
private fun FallbackBanner(onClick: () -> Unit) =
    WarnBanner("高质量翻译没启用，正在用标准模型，点这里重试", Icons.Filled.ErrorOutline, "重试高质量翻译模型", onClick)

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
@Composable
private fun ListenLayout(
    controller: ConversationController,
    state: UiState,
    myLang: Lang,
    partnerLang: Lang,
    reduceMotion: Boolean,
    missing: Int,
    mtFallback: Boolean,
    onRetryMt: () -> Unit,
    controlBar: @Composable () -> Unit,
    onOpenModels: () -> Unit,
    onShowCard: (Message) -> Unit,
) {
    val settings = controller.settings
    val context = LocalContext.current
    val center = (context.applicationContext as com.offlinetranslator.app.TranslatorApp).downloads
    val spkPack = com.offlinetranslator.app.model.ModelCatalog.SPEAKER
    var speak by remember { mutableStateOf(settings.listenSpeak) }
    var diarize by remember { mutableStateOf(settings.listenDiarize) }
    var maxSpk by remember { mutableIntStateOf(settings.listenSpeakers) }
    val finished = center.finished.intValue
    val spkProgress = center.progress[spkPack.id]
    val spkError = center.errors[spkPack.id]
    val spkMissing = remember(diarize, finished) { controller.speakerModelMissing() }
    val listening = state.activeSide != null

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
        AnimatedVisibility(visible = diarize && spkMissing) {
            val text = when {
                spkProgress != null -> "正在下载声纹模型 ${(spkProgress * 100).toInt()}%（区分说话人用）"
                spkError != null -> "声纹模型下载失败（$spkError），点这里重试"
                else -> "区分说话人要先下载 ${spkPack.approxMb} MB 声纹模型，点这里下载"
            }
            WarnBanner(text, Icons.Filled.Download, "下载声纹模型") {
                if (spkProgress == null) center.start(spkPack)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            Crossfade(state.shown.isEmpty(), animationSpec = tween(AppMotion.ENTER_MS), label = "listenEmpty") { empty ->
                if (empty) {
                    androidx.compose.foundation.layout.BoxWithConstraints(
                        Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center,
                    ) {
                        ListenEmptyHint(partnerLang, showIcon = maxHeight >= 160.dp)
                    }
                } else {
                    CompositionLocalProvider(
                        LocalSpeakerEdit provides SpeakerEdit(maxSpk) { m, n -> controller.setSpeaker(m.id, n) },
                    ) {
                        ConversationList(
                            messages = state.shown, viewer = Side.ME, lang = myLang, forUser = true,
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
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ModeToggle(
                    text = if (speak) "朗读开" else "不朗读", icon = Icons.AutoMirrored.Filled.VolumeUp,
                    highlighted = speak, compact = false,
                    description = if (speak) "旁听时朗读译文，点按关闭" else "旁听时不朗读译文，点按打开（适合戴耳机）",
                    onClick = {
                        speak = !speak; settings.listenSpeak = speak
                        if (!speak) controller.stopSpeaking()
                    },
                )
                ModeToggle(
                    text = "区分说话人", icon = Icons.Filled.RecordVoiceOver,
                    highlighted = diarize, compact = false,
                    description = if (diarize) "按声音区分说话人，点按关闭" else "不区分说话人，点按打开",
                    onClick = { diarize = !diarize; settings.listenDiarize = diarize },
                )
                if (diarize) ModeToggle(
                    text = "最多${maxSpk}人", icon = Icons.Filled.People,
                    highlighted = false, compact = false,
                    description = "区分说话人时最多分几个人，现在 $maxSpk 人，点按换",
                    onClick = {
                        maxSpk = if (maxSpk >= 5) 2 else maxSpk + 1
                        settings.listenSpeakers = maxSpk
                        controller.onListenSpeakersChanged()
                    },
                )
            }
            val micState = when {
                state.speaking -> MicState.SPEAKING
                listening -> MicState.LISTENING
                else -> MicState.IDLE
            }
            val label = when (micState) {
                MicState.SPEAKING -> "正在朗读，点按钮接着听"
                MicState.LISTENING -> "正在旁听 · 对方说${partnerLang.chineseName}"
                MicState.IDLE -> "点一下开始旁听"
            }
            Crossfade(label, animationSpec = tween(AppMotion.EXIT_MS), label = "listenLabel") { l ->
                Text(
                    l, fontSize = AppType.body, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2,
                    color = if (micState == MicState.IDLE) AppColors.TextDim else AppColors.Partner,
                )
            }
            MicButton(
                state = micState, hearing = state.hearingSpeech, level = state.level,
                accent = AppColors.Partner, reduceMotion = reduceMotion,
                description = when (micState) {
                    MicState.SPEAKING -> "停止朗读并接着旁听"
                    MicState.LISTENING -> "停止旁听"
                    MicState.IDLE -> "开始旁听"
                },
                onClick = { controller.toggle(Side.PARTNER) },
            )
        }
    }
}

@Composable
private fun ListenEmptyHint(partnerLang: Lang, showIcon: Boolean) {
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
            "旁听：只听对方说${partnerLang.chineseName}\n屏幕上实时出中文字幕，适合听导游讲解、广播、别人聊天",
            fontSize = AppType.body, color = AppColors.TextDim, textAlign = TextAlign.Center, lineHeight = 21.sp,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "离手机近、声音大的人识别更准；两个人同时说会不准",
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
    onRetryMt: () -> Unit,
    coach: String?,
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
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            Crossfade(state.shown.isEmpty(), animationSpec = tween(AppMotion.ENTER_MS), label = "soloEmpty") { empty ->
                if (empty) {
                    androidx.compose.foundation.layout.BoxWithConstraints(
                        Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center,
                    ) {
                        EmptyHint(
                            t, auto, flipNote = false,
                            accent = if (auto) AppColors.Me else AppColors.TextDim,
                            showIcon = maxHeight >= 140.dp, compact = maxHeight < 90.dp,
                        )
                    }
                } else {
                    ConversationList(
                        messages = state.shown, viewer = Side.ME, lang = myLang, forUser = true,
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
                MicButton(
                    state = micState, hearing = state.hearingSpeech, level = state.level,
                    accent = AppColors.Me, reduceMotion = reduceMotion,
                    description = when (micState) {
                        MicState.SPEAKING -> "停止朗读并开始说话"
                        MicState.LISTENING -> "停止聆听"
                        MicState.IDLE -> "开始自动翻译"
                    },
                    onClick = { onMic(Side.ME) },
                )
                AnimatedVisibility(visible = micState == MicState.SPEAKING) {
                    Text(
                        "只停止朗读", fontSize = AppType.caption, color = AppColors.TextDim,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .clickable(onClickLabel = "停止朗读", role = Role.Button, onClick = onStopSpeaking)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            } else {
                // 朗读中：明确告诉用户可以直接点按钮打断接着说，也可以只停掉朗读
                AnimatedVisibility(
                    visible = state.speaking,
                    enter = fadeIn(tween(AppMotion.ENTER_MS)),
                    exit = fadeOut(tween(AppMotion.EXIT_MS)),
                ) { SpeakingBar(onStop = onStopSpeaking) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SideMicPill(
                        Modifier.weight(1f), side = Side.PARTNER, lang = partnerLang, state = state,
                        reduceMotion = reduceMotion, onClick = { onMic(Side.PARTNER) },
                    )
                    SideMicPill(
                        Modifier.weight(1f), side = Side.ME, lang = myLang, state = state,
                        reduceMotion = reduceMotion, onClick = { onMic(Side.ME) },
                    )
                }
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
        Text(
            "正在朗读，点任一按钮可打断并开始说", fontSize = AppType.caption, color = AppColors.TextDim,
            maxLines = 1, modifier = Modifier.weight(1f),
        )
        Text(
            "停止", fontSize = AppType.caption, fontWeight = FontWeight.SemiBold, color = AppColors.Me,
            modifier = Modifier.clip(RoundedCornerShape(50))
                .clickable(onClickLabel = "停止朗读", role = Role.Button, onClick = onStop)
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
) {
    val t = remember(lang) { paneText(lang, forUser = true) }
    val accent = if (side == Side.ME) AppColors.Me else AppColors.Partner
    val listening = state.activeSide == side
    val speaking = state.speaking && state.activeSide == side
    val amp = if (listening && !speaking) ((sqrt(state.level.coerceAtLeast(0f)) - 0.05f) * 2.6f).coerceIn(0f, 1f) else 0f
    val ampSmooth by animateFloatAsState(amp, tween(110, easing = LinearEasing), label = "pillAmp")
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
        listening -> if (state.manualRecording) t.tapToFinishShort else t.listening
        else -> t.tapToSpeak
    }
    Box(
        modifier.height(72.dp)
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .drawBehind {
                if (active && !reduceMotion) {
                    val grow = 6.dp.toPx() * ampSmooth
                    drawRoundRect(
                        accent.copy(alpha = 0.25f * ampSmooth),
                        topLeft = Offset(-grow, -grow),
                        size = androidx.compose.ui.geometry.Size(size.width + 2 * grow, size.height + 2 * grow),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(36.dp.toPx() + grow),
                    )
                }
            }
            .clip(RoundedCornerShape(36.dp)).background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics {
                contentDescription = "${lang.nativeName}：" + if (listening) "停止聆听" else "开始说话"
                role = Role.Button
                stateDescription = when { speaking -> "正在朗读"; listening -> "正在听"; else -> "待命" }
            }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(if (active) Color.White.copy(alpha = 0.22f) else accent),
                contentAlignment = Alignment.Center,
            ) {
                Crossfade(icon, animationSpec = tween(AppMotion.EXIT_MS), label = "pillIcon") { ic ->
                    Icon(ic, null, Modifier.size(22.dp), tint = Color.White)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(lang.nativeName, fontSize = AppType.body, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1)
                Text(caption, fontSize = AppType.caption, color = fg.copy(alpha = 0.75f), maxLines = 1)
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
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
            // 顶部：这半屏的语言（用该语言自己的写法，对方一看就知道这是给他的）
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
                Spacer(Modifier.width(8.dp))
                Text(lang.nativeName, fontSize = AppType.body, color = AppColors.TextDim, fontWeight = FontWeight.Medium)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Crossfade(state.shown.isEmpty(), animationSpec = tween(AppMotion.ENTER_MS), label = "empty") { empty ->
                    if (empty) {
                        // 小屏或半屏很矮时逐级精简说明，绝不和下方按钮文字重叠
                        androidx.compose.foundation.layout.BoxWithConstraints(
                            Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center,
                        ) {
                            val h = maxHeight
                            EmptyHint(
                                t, auto, flipNote = flipNote && h >= 170.dp, accent,
                                showIcon = h >= 140.dp, compact = h < 90.dp,
                            )
                        }
                    } else {
                        ConversationList(
                            messages = state.shown, viewer = side, lang = lang, forUser = side == Side.ME,
                            reduceMotion = reduceMotion, listenKey = listenKey, verticalPadding = 8.dp,
                            onReplay = onReplay, onShowCard = onShowCard, modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            // 底部：一次性提示 + 状态文字 + 大按钮，居中，在拇指自然落点
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                AnimatedVisibility(
                    visible = coach != null,
                    enter = fadeIn(tween(AppMotion.ENTER_MS)) +
                        (if (reduceMotion) fadeIn(tween(0)) else scaleIn(tween(AppMotion.ENTER_MS), initialScale = 0.9f)),
                    exit = fadeOut(tween(AppMotion.EXIT_MS)),
                ) {
                    CoachBubble(coach ?: "", accent)
                }
                val label = when (micState) {
                    MicState.SPEAKING -> t.speaking
                    MicState.LISTENING -> if (state.manualRecording) t.tapToFinish else t.listening
                    MicState.IDLE -> if (auto) t.tapToStartAuto else t.tapToSpeak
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
                MicButton(
                    state = micState, hearing = state.hearingSpeech, level = state.level,
                    accent = accent, reduceMotion = reduceMotion,
                    description = when (micState) {
                        MicState.SPEAKING -> "停止朗读并开始说话"
                        MicState.LISTENING -> "停止聆听"
                        MicState.IDLE -> if (auto) "开始自动翻译" else "开始说话"
                    },
                    onClick = onMic,
                )
            }
        }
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

// ============================== 主按钮 ==============================

private enum class MicState { IDLE, LISTENING, SPEAKING }

@Composable
private fun MicButton(
    state: MicState,
    hearing: Boolean,
    level: Float,
    accent: Color,
    reduceMotion: Boolean,
    description: String,
    onClick: () -> Unit,
) {
    // 音量（RMS，约 0~0.3）映射到 0~1，开根号让小声也有反馈
    val amp = if (state == MicState.LISTENING) ((sqrt(level.coerceAtLeast(0f)) - 0.05f) * 2.6f).coerceIn(0f, 1f) else 0f
    val ampSmooth by animateFloatAsState(amp, tween(110, easing = LinearEasing), label = "amp")

    // 待命呼吸 / 朗读脉动 共用一个无限动画；减少动态效果时不动
    val phase: State<Float> = if (reduceMotion || state == MicState.LISTENING) {
        remember { mutableStateOf(0f) }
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
    val ampState = rememberUpdatedState(ampSmooth)

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed && !reduceMotion) 0.94f else 1f, tween(120), label = "press")

    val buttonSize: Dp = 72.dp
    Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(120.dp)) {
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
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .semantics {
                    contentDescription = description
                    role = Role.Button
                    stateDescription = when (state) {
                        MicState.IDLE -> "待命"
                        MicState.LISTENING -> "正在听"
                        MicState.SPEAKING -> "正在朗读"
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
                Icon(icon, null, Modifier.size(32.dp), tint = Color.White)
            }
        }
    }
}

// ============================== 气泡 ==============================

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
) {
    // 观看者看到“用自己语言写的那一版”：自己说的看原文，对方说的看大字译文
    val mine = m.side == viewer
    val status = m.status.name
    // 灰字（停顿时先显示、还没确认说完，见 Message.draft）：变淡、不能点；转正式时同一个气泡慢慢加深，不换气泡、不闪
    val provisional = m.draft && (status == "TRANSLATING" || status == "RECOGNIZING")
    val drawAlpha by androidx.compose.animation.core.animateFloatAsState(
        if (provisional) PROVISIONAL_ALPHA else 1f,
        animationSpec = tween(if (reduceMotion) 0 else PROVISIONAL_FADE_MS), label = "draftAlpha",
    )
    val dark = LocalPalette.current.dark
    val speakerColor = if (m.side == Side.ME) AppColors.Me else m.speaker?.let { speakerColor(it) } ?: AppColors.Partner
    val problem = status == "FAILED" || status == "UNCLEAR"
    val bg = if (problem) AppColors.Surface
    else speakerColor.copy(alpha = if (dark) 0.20f else 0.10f).compositeOver(AppColors.Surface)
    val shape = if (mine) RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp) else RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)
    val canReplay = m.translation.isNotBlank() && !problem
    val canShow = status == "DONE" && m.translation.isNotBlank()
    var menu by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val haptics = rememberHaptics()
    // 长文字稍微缩小字号、放宽行距，一屏能看完整句，不用来回滑
    // 按原文长度判断（翻译开始前就知道），不会在译文逐字出来的途中突然换字号
    val cjk = m.fromLang == Lang.ZH || m.fromLang == Lang.JA || m.fromLang == Lang.KO
    val long = m.source.length > (if (cjk) 30 else 80)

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
                .combinedClickable(
                    enabled = !provisional && !problem && (canReplay || m.source.isNotBlank()),
                    onClickLabel = "重播",
                    onLongClickLabel = if (m.speaker != null) "复制、重播、全屏显示、改原文、改说话人" else "复制、重播、全屏显示、改原文",
                    onLongClick = { haptics.listenStart(); menu = true },
                    onClick = { if (canReplay) onReplay(m) },
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // 旁听区分说话人：气泡顶上一行“说话人 N”
            val who = m.speaker
            if (who != null && !mine && !problem) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(speakerColor))
                    Spacer(Modifier.width(6.dp))
                    Text("说话人 ${who + 1}", fontSize = AppType.caption, color = speakerColor, fontWeight = FontWeight.SemiBold)
                }
            }
            when {
                status == "RECOGNIZING" -> TypingDots(speakerColor, reduceMotion)
                status == "UNCLEAR" -> ProblemLine(Icons.Filled.HearingDisabled, t.unclear)
                status == "FAILED" -> ProblemLine(Icons.Filled.ErrorOutline, t.failed)
                mine -> {
                    // 自己说的：原文为主，译文作为小字参考
                    if (m.source.isNotBlank()) Text(
                        m.source, fontSize = AppType.source, lineHeight = 23.sp,
                        fontWeight = FontWeight.Medium, color = AppColors.Text,
                    )
                    if (m.translation.isNotBlank()) {
                        StreamingText(m.translation, AppType.body, 20.sp, FontWeight.Normal, AppColors.TextDim, !reduceMotion)
                    } else if (status == "TRANSLATING") {
                        TypingDots(AppColors.TextDim, reduceMotion, small = true)
                    }
                }
                else -> {
                    // 对方说的：大字粗体译文
                    if (m.translation.isNotBlank()) {
                        StreamingText(
                            m.translation, if (long) 22.sp else AppType.translation, if (long) 30.sp else 36.sp,
                            FontWeight.Bold, AppColors.Text, !reduceMotion,
                        )
                    } else {
                        TypingDots(speakerColor, reduceMotion)
                    }
                    if (m.source.isNotBlank()) Text(
                        m.source, fontSize = AppType.source, lineHeight = 22.sp, color = AppColors.TextDim,
                    )
                }
            }
            if (m.online && viewer == Side.ME && status == "DONE") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Cloud, null, Modifier.size(12.dp), tint = AppColors.TextDim)
                    Spacer(Modifier.width(4.dp))
                    Text("联网翻译", fontSize = AppType.caption, color = AppColors.TextDim)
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
                text = { Text("复制译文") }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                onClick = { menu = false; clipboard.setText(AnnotatedString(m.translation)) },
            )
            if (m.source.isNotBlank() && !problem) DropdownMenuItem(
                text = { Text("复制原文") }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                onClick = { menu = false; clipboard.setText(AnnotatedString(m.source)) },
            )
            if (canReplay) DropdownMenuItem(
                text = { Text("重播译文") }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.VolumeUp, null) },
                onClick = { menu = false; onReplay(m) },
            )
            if (canShow) DropdownMenuItem(
                text = { Text("全屏给对方看") }, leadingIcon = { Icon(Icons.Filled.Fullscreen, null) },
                onClick = { menu = false; onShowCard(m) },
            )
            val onEdit = LocalEditSource.current
            if (onEdit != null && status == "DONE" && m.source.isNotBlank()) DropdownMenuItem(
                text = { Text("改原文（人名等）") }, leadingIcon = { Icon(Icons.Filled.Edit, null) },
                onClick = { menu = false; onEdit(m) },
            )
            // 旁听区分说话人分错了：改成别的说话人（后面的话按改过的声音来分）
            val spk = LocalSpeakerEdit.current
            val cur = m.speaker
            if (spk != null && cur != null && !problem) {
                for (n in 0 until spk.maxSpeakers) if (n != cur) DropdownMenuItem(
                    text = { Text("改成说话人 ${n + 1}") },
                    leadingIcon = { Icon(Icons.Filled.RecordVoiceOver, null, tint = speakerColor(n)) },
                    onClick = { menu = false; spk.onSet(m, n) },
                )
            }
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
) {
    val t = remember(lang, forUser) { paneText(lang, forUser) }
    val listState = rememberLazyListState()
    val follow = rememberFollowLatest(listState, messages.lastOrNull()?.id, messages.size, listenKey)
    // 记住已经出现过的消息：只有新气泡才播放入场动效（滚回来不重播）
    val seen = remember { HashSet<Long>().apply { messages.forEach { add(it.id) } } }
    val newestFirst = remember(messages) { messages.asReversed() }
    Box(modifier) {
        LazyColumn(
            Modifier.fillMaxSize().testTag(TAG_LIST), state = listState,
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
                )
            }
        }
        JumpToLatest(visible = follow.away, onClick = follow.jump, modifier = Modifier.align(Alignment.BottomCenter))
    }
}

internal const val TAG_LIST = "conversation-list"
/** 灰字气泡（停顿时先显示、还没确认说完）的不透明度 */
internal const val PROVISIONAL_ALPHA = 0.5f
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
    val away = !follow && listState.canScrollBackward
    return FollowLatest(away) {
        follow = true
        scope.launch { if (count > 0) listState.animateScrollToItem(0) }
    }
}

@Composable
private fun JumpToLatest(visible: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(AppMotion.ENTER_MS)),
        exit = fadeOut(tween(AppMotion.EXIT_MS)),
        modifier = modifier.padding(bottom = 8.dp),
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape)
                .background(AppColors.Surface)
                .border(1.dp, AppColors.TextDim.copy(alpha = 0.25f), CircleShape)
                .clickable(onClickLabel = "回到最新", role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.KeyboardArrowDown, "回到最新", Modifier.size(24.dp), tint = AppColors.Text)
        }
    }
}

/**
 * 流式文字：译文一段段出来时直接显示，不做逐字淡入。
 * 以前新字先按旧的透明度画出一帧、下一帧再被设成透明后淡入，结果每出一个字就“闪”一下；
 * 逐字出现本身已经是动效，不需要再叠加淡入。
 */
@Suppress("UNUSED_PARAMETER")
@Composable
private fun StreamingText(
    text: String,
    size: TextUnit,
    lineHeight: TextUnit,
    weight: FontWeight,
    color: Color,
    animate: Boolean,
) {
    Text(text, fontSize = size, lineHeight = lineHeight, fontWeight = weight, color = color)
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
            .semantics { contentDescription = "正在处理" },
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
