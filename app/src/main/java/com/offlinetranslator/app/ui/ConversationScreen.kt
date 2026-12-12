package com.offlinetranslator.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Message
import com.offlinetranslator.app.core.MsgStatus
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.core.UiState
import kotlinx.coroutines.delay

/**
 * 分屏对话：上半屏属于对方（面对面模式下倒过来朝向对方），下半屏属于自己。
 * 每半屏只显示自己那种语言：自己说的看原文，对方说的看译文。
 * 中间工具条：语言、交换、自动/轮流模式、面对面/自己用、更多。
 */
@Composable
fun ConversationScreen(
    controller: ConversationController,
    onOpenModels: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val state by controller.state.collectAsState()
    var myLang by remember { mutableStateOf(controller.settings.myLang) }
    var partnerLang by remember { mutableStateOf(controller.settings.partnerLang) }
    var flip by remember { mutableStateOf(controller.settings.flipPartner) }
    var autoOn by remember { mutableStateOf(controller.autoMode) }
    var toast by remember { mutableStateOf<String?>(null) }
    val missing = remember(myLang, partnerLang) { controller.missingPacks() }

    fun langsChanged() {
        controller.settings.myLang = myLang
        controller.settings.partnerLang = partnerLang
        controller.onLanguagesChanged()
        autoOn = controller.autoMode
    }

    LaunchedEffect(state.notice) {
        if (state.notice != null) { delay(3000); controller.dismissNotice() }
    }
    LaunchedEffect(toast) {
        if (toast != null) { delay(1800); toast = null }
    }

    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        Column(Modifier.fillMaxSize()) {
            // 对方半屏：顶部留出状态栏，内容按需倒转
            Pane(
                modifier = Modifier.weight(1f)
                    .background(AppColors.PartnerPane)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .then(if (flip) Modifier.rotate(180f) else Modifier),
                side = Side.PARTNER, lang = partnerLang, otherLang = myLang,
                auto = autoOn, flipNote = false, state = state, controller = controller,
            )
            ControlBar(
                myLang = myLang, partnerLang = partnerLang, autoOn = autoOn, flip = flip,
                online = controller.settings.onlineEnabled,
                onMyLang = { myLang = it; langsChanged() },
                onPartnerLang = { partnerLang = it; langsChanged() },
                onSwap = { val a = myLang; myLang = partnerLang; partnerLang = a; langsChanged() },
                onAuto = { on ->
                    controller.setAutoMode(on)
                    autoOn = controller.autoMode
                    if (autoOn == on) toast = if (on) "自动模式：点一次，谁说都能自动识别" else "轮流模式：各自点自己的按钮说话"
                },
                onFlip = {
                    flip = !flip; controller.settings.flipPartner = flip
                    toast = if (flip) "面对面模式：上半屏倒过来给对方看" else "自己用模式：上下都正着显示"
                },
                onClear = { controller.clear() },
                onOpenModels = onOpenModels,
                onOpenSettings = onOpenSettings,
            )
            if (missing.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF7A4B00)).clickable { onOpenModels() }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("还缺 ${missing.size} 个模型，点这里去下载", fontSize = 14.sp)
                }
            }
            // 我方半屏：底部留出导航栏
            Pane(
                modifier = Modifier.weight(1f)
                    .background(AppColors.MyPane)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
                side = Side.ME, lang = myLang, otherLang = partnerLang,
                auto = autoOn, flipNote = flip, state = state, controller = controller,
            )
        }
        (state.notice ?: toast)?.let {
            Snackbar(Modifier.align(Alignment.Center).padding(24.dp)) { Text(it) }
        }
    }
}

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
    onAuto: (Boolean) -> Unit,
    onFlip: () -> Unit,
    onClear: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(AppColors.Bar)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LangChip("我说", myLang, onMyLang)
        IconButton(onClick = onSwap, Modifier.size(36.dp)) {
            Icon(Icons.Filled.SwapVert, "交换语言", tint = AppColors.TextDim)
        }
        LangChip("对方说", partnerLang, onPartnerLang)
        Spacer(Modifier.weight(1f))
        // 自动 / 轮流 模式开关
        Pill(
            text = if (autoOn) "自动" else "轮流",
            icon = if (autoOn) Icons.Filled.AutoAwesome else Icons.Filled.TouchApp,
            highlighted = autoOn,
            onClick = { onAuto(!autoOn) },
        )
        Spacer(Modifier.width(6.dp))
        // 面对面 / 自己用
        Pill(
            text = if (flip) "面对面" else "自己用",
            icon = if (flip) Icons.Filled.People else Icons.Filled.Person,
            highlighted = flip,
            onClick = onFlip,
        )
        Box {
            IconButton(onClick = { menu = true }, Modifier.size(40.dp)) { Icon(Icons.Filled.MoreVert, "更多") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(if (online) "翻译方式：联网优先" else "翻译方式：离线", color = AppColors.TextDim, fontSize = 13.sp) },
                    onClick = { menu = false; onOpenSettings() },
                )
                HorizontalDivider()
                DropdownMenuItem(text = { Text("清空对话") }, leadingIcon = { Icon(Icons.Filled.Delete, null) },
                    onClick = { menu = false; onClear() })
                DropdownMenuItem(text = { Text("模型管理") }, leadingIcon = { Icon(Icons.Filled.Download, null) },
                    onClick = { menu = false; onOpenModels() })
                DropdownMenuItem(text = { Text("设置") }, leadingIcon = { Icon(Icons.Filled.Settings, null) },
                    onClick = { menu = false; onOpenSettings() })
            }
        }
    }
}

@Composable
private fun LangChip(caption: String, lang: Lang, onPick: (Lang) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Column(
            Modifier.clip(RoundedCornerShape(10.dp)).background(AppColors.SurfaceHigh)
                .clickable { open = true }.padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(caption, fontSize = 10.sp, color = AppColors.TextDim, lineHeight = 12.sp)
            Text(lang.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Lang.entries.forEach { l ->
                DropdownMenuItem(text = { Text("${l.label}  ${if (l.nativeName != l.label) l.nativeName else ""}") },
                    onClick = { open = false; onPick(l) })
            }
        }
    }
}

@Composable
private fun Pill(text: String, icon: ImageVector, highlighted: Boolean, onClick: () -> Unit) {
    val bg = if (highlighted) AppColors.Primary.copy(alpha = 0.18f) else AppColors.SurfaceHigh
    val fg = if (highlighted) AppColors.Primary else AppColors.TextDim
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(bg).clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(15.dp), tint = fg)
        Spacer(Modifier.width(3.dp))
        Text(text, fontSize = 12.sp, color = fg, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Pane(
    modifier: Modifier,
    side: Side,
    lang: Lang,
    otherLang: Lang,
    auto: Boolean,
    flipNote: Boolean,
    state: UiState,
    controller: ConversationController,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(state.messages.size, state.messages.lastOrNull()?.translation) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.size - 1)
    }
    val listening = if (auto) state.autoListening else state.activeSide == side
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        // 顶部：这半屏的语言（用该语言自己的写法，对方一看就知道这是给他的）
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (side == Side.ME) AppColors.Accent else AppColors.Primary))
            Spacer(Modifier.width(8.dp))
            Text(lang.nativeName, fontSize = 13.sp, color = AppColors.TextDim, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (state.messages.isEmpty()) {
                EmptyHint(lang, auto, flipNote, Modifier.align(Alignment.Center))
            } else {
                LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)) {
                    items(state.messages, key = { it.id }) { m -> Bubble(m, side, controller) }
                }
            }
        }
        // 底部：状态文字 + 音量条 + 大按钮，居中
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            val label = when {
                listening && state.speaking -> lang.speakingLabel
                listening -> lang.listening
                auto -> lang.tapToStartAuto
                else -> lang.tapToSpeak
            }
            Text(label, fontSize = 15.sp, color = if (listening) Color.White else AppColors.TextDim)
            Spacer(Modifier.height(8.dp))
            MicButton(listening = listening, speaking = state.speaking && listening, hearing = state.hearingSpeech,
                level = state.level, auto = auto) { controller.toggle(side) }
        }
    }
}

@Composable
private fun EmptyHint(lang: Lang, auto: Boolean, flipNote: Boolean, modifier: Modifier) {
    Column(modifier.padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(if (auto) Icons.Filled.AutoAwesome else Icons.Filled.Mic, null, Modifier.size(28.dp), tint = AppColors.TextDim.copy(alpha = 0.6f))
        Spacer(Modifier.height(8.dp))
        Text(
            if (auto) lang.emptyHintAuto else lang.emptyHintManual,
            fontSize = 14.sp, color = AppColors.TextDim, textAlign = TextAlign.Center, lineHeight = 20.sp,
        )
        if (flipNote) {
            Spacer(Modifier.height(10.dp))
            Text("↑ " + lang.flipNote, fontSize = 12.sp, color = AppColors.TextDim.copy(alpha = 0.7f), textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun MicButton(listening: Boolean, speaking: Boolean, hearing: Boolean, level: Float, auto: Boolean, onClick: () -> Unit) {
    // 外圈随音量放大，说话时有反馈
    val ring by animateFloatAsState(
        targetValue = if (listening && !speaking) 1f + (level * 10f).coerceIn(0f, 0.35f) else 1f,
        animationSpec = tween(90), label = "ring",
    )
    val color = when {
        speaking -> AppColors.Accent
        listening -> AppColors.Danger
        else -> AppColors.Primary
    }
    Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
        if (listening) {
            Box(
                Modifier.size(72.dp).scale(ring).clip(CircleShape).background(color.copy(alpha = if (hearing) 0.35f else 0.2f))
            )
        }
        Box(
            Modifier.size(68.dp).clip(CircleShape).background(color)
                .border(2.dp, Color.White.copy(alpha = 0.08f), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            val icon = when {
                speaking -> Icons.AutoMirrored.Filled.VolumeUp
                listening -> Icons.Filled.Stop
                auto -> Icons.Filled.AutoAwesome
                else -> Icons.Filled.Mic
            }
            Icon(icon, if (listening) "停止" else "开始说话", Modifier.size(32.dp), tint = Color.White)
        }
    }
}

@Composable
private fun Bubble(m: Message, viewer: Side, controller: ConversationController) {
    // 观看者看到“用自己语言写的那一版”：自己说的看原文，对方说的看译文
    val mine = m.side == viewer
    val main = if (mine) m.source else m.translation
    val sub = if (mine) m.translation else m.source
    val bg = if (mine) AppColors.Primary.copy(alpha = 0.22f) else AppColors.SurfaceHigh
    val shape = if (mine) RoundedCornerShape(16.dp, 4.dp, 16.dp, 16.dp) else RoundedCornerShape(4.dp, 16.dp, 16.dp, 16.dp)
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            Modifier.widthIn(max = 320.dp).clip(shape).background(bg)
                .clickable { controller.replay(m) }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            when (m.status) {
                MsgStatus.RECOGNIZING -> Text("…", fontSize = 22.sp)
                MsgStatus.FAILED -> Text(m.error ?: "处理失败", color = Color(0xFFFF8A80))
                else -> {
                    if (main.isNotBlank()) Text(main, fontSize = if (mine) 17.sp else 22.sp,
                        fontWeight = if (mine) FontWeight.Normal else FontWeight.SemiBold, lineHeight = if (mine) 23.sp else 29.sp)
                    else Text("…", fontSize = 22.sp)
                    if (sub.isNotBlank()) Text(sub, fontSize = 13.sp, color = AppColors.TextDim, lineHeight = 18.sp)
                    if (m.online && !mine) Text("联网翻译", fontSize = 10.sp, color = AppColors.Primary)
                }
            }
        }
    }
}
