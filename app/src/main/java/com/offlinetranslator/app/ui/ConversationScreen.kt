package com.offlinetranslator.app.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
 * 分屏对话：上半屏倒过来朝向对方，显示对方的语言；下半屏朝向自己，显示自己的语言。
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
    val missing = remember(myLang, partnerLang) { controller.missingPacks() }

    LaunchedEffect(state.notice) {
        if (state.notice != null) { delay(3000); controller.dismissNotice() }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // 对方半屏（旋转 180 度）
            Pane(
                modifier = Modifier.weight(1f).rotate(180f),
                side = Side.PARTNER, lang = partnerLang, state = state, controller = controller,
                color = Color(0xFF1E2A38),
            )
            // 中间工具条
            Row(
                Modifier.fillMaxWidth().background(Color(0xFF111111)).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LangPicker("我说", myLang) {
                    myLang = it; controller.settings.myLang = it; controller.onLanguagesChanged()
                }
                IconButton(onClick = {
                    val a = myLang; myLang = partnerLang; partnerLang = a
                    controller.settings.myLang = myLang; controller.settings.partnerLang = partnerLang
                    controller.onLanguagesChanged()
                }) { Icon(Icons.Filled.SwapVert, "交换语言") }
                LangPicker("对方说", partnerLang) {
                    partnerLang = it; controller.settings.partnerLang = it; controller.onLanguagesChanged()
                }
                Spacer(Modifier.weight(1f))
                Text(if (controller.settings.onlineEnabled) "联网" else "离线", fontSize = 12.sp, color = Color.LightGray)
                IconButton(onClick = { controller.clear() }) { Icon(Icons.Filled.Delete, "清空") }
                IconButton(onClick = onOpenModels) { Icon(Icons.Filled.Download, "模型管理") }
                IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, "设置") }
            }
            if (missing.isNotEmpty()) {
                Text(
                    "还缺 ${missing.size} 个模型，点这里去下载",
                    Modifier.fillMaxWidth().background(Color(0xFF7A4B00)).clickable { onOpenModels() }.padding(8.dp),
                )
            }
            // 我方半屏
            Pane(
                modifier = Modifier.weight(1f),
                side = Side.ME, lang = myLang, state = state, controller = controller,
                color = Color(0xFF20301F),
            )
        }
        state.notice?.let {
            Snackbar(Modifier.align(Alignment.Center).padding(24.dp)) { Text(it) }
        }
    }
}

@Composable
private fun LangPicker(title: String, lang: Lang, onPick: (Lang) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text("$title：${lang.label}") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Lang.entries.forEach { l ->
                DropdownMenuItem(text = { Text(l.label) }, onClick = { open = false; onPick(l) })
            }
        }
    }
}

@Composable
private fun Pane(
    modifier: Modifier,
    side: Side,
    lang: Lang,
    state: UiState,
    controller: ConversationController,
    color: Color,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(state.messages.size, state.messages.lastOrNull()?.translation) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.size - 1)
    }
    val active = state.activeSide == side
    Column(modifier.fillMaxWidth().background(color).padding(12.dp)) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState) {
            items(state.messages, key = { it.id }) { m -> Bubble(m, side, controller) }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(72.dp).clip(CircleShape)
                    .background(if (active) Color(0xFFD32F2F) else Color(0xFF3D5AFE))
                    .clickable { controller.toggle(side) },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Mic, null, Modifier.size(36.dp), tint = Color.White) }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                val label = when {
                    active && state.speaking -> "…"
                    active && state.hearingSpeech -> lang.listening
                    active -> lang.listening
                    else -> lang.tapToSpeak
                }
                Text(label, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                if (active) {
                    LinearProgressIndicator(
                        progress = { (state.level * 8f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Bubble(m: Message, viewer: Side, controller: ConversationController) {
    // 观看者看到“用自己语言写的那一版”：自己说的看原文，对方说的看译文
    val mine = m.side == viewer
    val main = if (mine) m.source else m.translation
    val sub = if (mine) m.translation else m.source
    val bg = if (mine) Color(0x33FFFFFF) else Color(0x55000000)
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp)).background(bg)
            .clickable { controller.replay(m) }
            .padding(10.dp),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        when (m.status) {
            MsgStatus.RECOGNIZING -> Text("…", fontSize = 22.sp)
            MsgStatus.FAILED -> Text(m.error ?: "处理失败", color = Color(0xFFFF8A80))
            else -> {
                if (main.isNotBlank()) Text(main, fontSize = if (mine) 18.sp else 24.sp, fontWeight = if (mine) FontWeight.Normal else FontWeight.Bold)
                else Text("…", fontSize = 22.sp)
                if (sub.isNotBlank()) Text(sub, fontSize = 13.sp, color = Color.LightGray)
                if (m.online && !mine) Text("联网翻译", fontSize = 10.sp, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
