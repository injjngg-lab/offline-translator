package com.offlinetranslator.app.ui

import com.offlinetranslator.app.i18n.tr
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.core.Paragraphs
import com.offlinetranslator.app.history.HistoryExport
import com.offlinetranslator.app.history.HistoryFormat
import com.offlinetranslator.app.history.HistoryShare
import com.offlinetranslator.app.history.HistoryStore
import com.offlinetranslator.app.history.SearchHit
import com.offlinetranslator.app.history.Session
import com.offlinetranslator.app.history.SessionSummary
import com.offlinetranslator.app.history.Utterance
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * 对话记录页：
 * - 列表：顶部搜索框，“全部 / 收藏”切换，会话按日期分组（今天 / 昨天 / 日期）；
 * - 详情：逐句显示原文与译文，我方 / 对方左右区分；点按朗读，长按复制、收藏、删除；
 * - 会话可分享导出、删除（确认）；右上角可清空全部（确认）。
 * 颜色全部取自 AppColors 与 MaterialTheme，间距按 8dp 体系。
 */

/** 本页统一的尺寸（8dp 体系） */
private object HistoryDims {
    val PagePadding = 16.dp
    val CardRadius = 16.dp
    val CardPadding = 16.dp
    val Gap = 8.dp
    val SmallGap = 4.dp
}

private enum class HistoryFilter { ALL, FAVORITES, RECORDINGS }

/**
 * 对话记录页面。
 * @param onReplay 点按某一句时回调（通常用于朗读译文）。
 * 调用方负责避开系统栏（与设置页一样包一层 safeDrawingPadding）。
 */
@Composable
fun HistoryScreen(
    store: HistoryStore,
    onBack: () -> Unit,
    onReplay: (Utterance) -> Unit,
    /** R110 精确记录要用（录音、整理）；null 时不显示录音相关的入口 */
    controller: com.offlinetranslator.app.core.ConversationController? = null,
) {
    // 状态都放在这一层：从详情返回时，搜索词、筛选与滚动位置保持不变
    var openSessionId by rememberSaveable { mutableStateOf<String?>(null) }
    var focusUtteranceId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(HistoryFilter.ALL) }
    val listState = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    // 删除、撤销等操作挂在本层：详情页退出后，提示条和撤销仍然有效
    val scope = rememberCoroutineScope()

    // R110：打开的精确记录（盖在列表/详情上面）
    var refineId by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = openSessionId != null) { openSessionId = null }
    BackHandler(enabled = refineId != null) { refineId = null }
    // 离开对话记录页时按规则清一次旧录音（删掉的对话、超出最近 10 段的），对话删了的精确记录一起删
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { com.offlinetranslator.app.refine.ConvAudio.pruneAsync() } }
    // 每段对话录了多少（毫秒）、哪些生成过精确记录：录音文件和记录变化时重算
    val context = LocalContext.current
    val refinedStore = remember { com.offlinetranslator.app.refine.RefineStore.get(context) }
    val refineChanges by refinedStore.changes.collectAsState()
    val sessionsNow by store.sessions.collectAsState()
    var audio by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var refinedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(sessionsNow, refineChanges, controller != null) {
        if (controller == null) return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val chunks = com.offlinetranslator.app.refine.ConvAudio.chunks()
            audio = sessionsNow.associate { it.id to com.offlinetranslator.app.refine.RecordPlan.durationMs(chunks, com.offlinetranslator.app.refine.RecordPlan.Span(it.id, it.startedAt, it.lastActiveAt)) }
                .filterValues { it > 0 }
            refinedIds = refinedStore.ids().toSet()
        }
    }

    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        AnimatedContent(
            targetState = openSessionId,
            transitionSpec = {
                val forward = targetState != null
                val enter = slideInHorizontally(tween(260)) { w -> if (forward) w / 5 else -w / 5 } + fadeIn(tween(220))
                val exit = slideOutHorizontally(tween(260)) { w -> if (forward) -w / 10 else w / 10 } + fadeOut(tween(160))
                enter togetherWith exit
            },
            label = "history-page",
        ) { sessionId ->
            if (sessionId == null) {
                HistoryListPage(
                    store = store,
                    query = query,
                    onQueryChange = { query = it },
                    filter = filter,
                    onFilterChange = { filter = it },
                    listState = listState,
                    snackbar = snackbar,
                    scope = scope,
                    onBack = onBack,
                    onOpen = { id, utteranceId -> focusUtteranceId = utteranceId; openSessionId = id },
                    audio = audio,
                    refinedIds = refinedIds,
                    onOpenRefine = { refineId = it },
                    onClearExtras = {
                        com.offlinetranslator.app.refine.ConvAudio.clear()
                        refinedStore.clear()
                    },
                )
            } else {
                SessionDetailPage(
                    store = store,
                    sessionId = sessionId,
                    focusUtteranceId = focusUtteranceId,
                    highlight = query.trim(),
                    snackbar = snackbar,
                    scope = scope,
                    onBack = { openSessionId = null },
                    onReplay = onReplay,
                    audioMs = if (controller == null) null else audio[sessionId] ?: 0L,
                    refined = sessionId in refinedIds,
                    onOpenRefine = { refineId = sessionId },
                )
            }
        }
        if (controller != null) refineId?.let { id ->
            RefineScreen(controller, store, id, onBack = { refineId = null })
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).padding(HistoryDims.PagePadding),
        ) { data ->
            Snackbar(
                snackbarData = data,
                shape = RoundedCornerShape(12.dp),
                containerColor = AppColors.SurfaceHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                actionColor = AppColors.Primary,
            )
        }
    }
}

// ============================ 列表页 ============================

@Composable
private fun HistoryListPage(
    store: HistoryStore,
    query: String,
    onQueryChange: (String) -> Unit,
    filter: HistoryFilter,
    onFilterChange: (HistoryFilter) -> Unit,
    listState: LazyListState,
    snackbar: SnackbarHostState,
    scope: CoroutineScope,
    onBack: () -> Unit,
    onOpen: (sessionId: String, utteranceId: String?) -> Unit,
    audio: Map<String, Long> = emptyMap(),
    refinedIds: Set<String> = emptySet(),
    onOpenRefine: (String) -> Unit = {},
    onClearExtras: suspend () -> Unit = {},
) {
    val sessions by store.sessions.collectAsState()
    val loaded by store.loaded.collectAsState()
    val context = LocalContext.current
    val now = remember { System.currentTimeMillis() }
    val favoriteCount = sessions.sumOf { it.favoriteCount }
    val trimmed = query.trim()

    var menuOpen by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<SessionSummary?>(null) }

    // 搜索 / 收藏结果：输入稍停再查，避免每敲一个字都全量搜索
    var hits by remember { mutableStateOf<List<SearchHit>?>(null) }
    LaunchedEffect(trimmed, filter, sessions) {
        hits = when {
            trimmed.isNotEmpty() -> {
                delay(120)
                store.search(trimmed).let { r -> if (filter == HistoryFilter.FAVORITES) r.filter { it.utterance.favorite } else r }
            }
            filter == HistoryFilter.FAVORITES -> store.favorites()
            else -> null
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("对话记录"), onBack) {
            if (sessions.isNotEmpty()) {
                Box {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, tr("更多")) }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { FitText(tr("清空全部"), color = AppColors.Danger) },
                            leadingIcon = { Icon(Icons.Filled.DeleteSweep, null, tint = AppColors.Danger) },
                            onClick = { menuOpen = false; confirmClear = true },
                        )
                    }
                }
            }
        }

        if (sessions.isNotEmpty() || trimmed.isNotEmpty()) {
            SearchField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.padding(horizontal = HistoryDims.PagePadding, vertical = HistoryDims.Gap),
            )
            Row(
                Modifier.padding(horizontal = HistoryDims.PagePadding).padding(bottom = HistoryDims.Gap),
                horizontalArrangement = Arrangement.spacedBy(HistoryDims.Gap),
            ) {
                FilterPill(tr("全部"), sessions.size, filter == HistoryFilter.ALL) { onFilterChange(HistoryFilter.ALL) }
                FilterPill(tr("收藏"), favoriteCount, filter == HistoryFilter.FAVORITES, icon = Icons.Filled.Star) {
                    onFilterChange(HistoryFilter.FAVORITES)
                }
                // R110：录音记录（有录音的对话，点进去生成/查看精确记录）
                if (audio.isNotEmpty() || filter == HistoryFilter.RECORDINGS) {
                    FilterPill(tr("录音"), audio.size, filter == HistoryFilter.RECORDINGS, icon = Icons.Filled.Mic) {
                        onFilterChange(HistoryFilter.RECORDINGS)
                    }
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            val currentHits = hits
            when {
                !loaded -> Unit // 读取通常只要几十毫秒，留白比闪一下空状态更顺
                filter == HistoryFilter.RECORDINGS && trimmed.isEmpty() -> {
                    val withAudio = sessions.filter { audio.containsKey(it.id) }
                    if (withAudio.isEmpty()) EmptyState(
                        icon = Icons.Filled.Mic,
                        title = tr("还没有对话录音"),
                        message = tr("设置 → 对话与录音 → “保存对话录音”开着时，对话的录音会存在这里，可以生成更准、分说话人的精确记录"),
                    ) else RecordingList(withAudio, audio, refinedIds, now, onOpenRefine)
                }
                trimmed.isNotEmpty() || filter == HistoryFilter.FAVORITES -> when {
                    currentHits == null -> Unit
                    currentHits.isEmpty() && trimmed.isNotEmpty() -> EmptyState(
                        icon = Icons.Filled.SearchOff,
                        title = tr("没有找到相关内容"),
                        message = tr("换个关键词试试，原文和译文都能搜到"),
                    )
                    currentHits.isEmpty() -> EmptyState(
                        icon = Icons.Filled.StarBorder,
                        title = tr("还没有收藏"),
                        message = tr("在对话详情里长按一句话，即可收藏常用表达"),
                    )
                    else -> HitList(currentHits, trimmed, now) { hit -> onOpen(hit.session.id, hit.utterance.id) }
                }
                sessions.isEmpty() -> EmptyState(
                    icon = Icons.Filled.Forum,
                    title = tr("还没有对话记录"),
                    message = tr("开始翻译后，每段对话都会自动保存在这里，随时回看、搜索和分享"),
                )
                else -> SessionList(
                    sessions = sessions,
                    now = now,
                    listState = listState,
                    onOpen = { onOpen(it.id, null) },
                    onShare = { s -> scope.launch { store.getSession(s.id)?.let { HistoryShare.share(context, it) } } },
                    onDelete = { confirmDelete = it },
                )
            }
        }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = tr("清空全部对话记录？"),
            message = tr("共 {0} 段对话将被永久删除（连同录音和精确记录），此操作无法撤销。", sessions.size),
            confirmText = tr("清空"),
            onConfirm = {
                confirmClear = false
                scope.launch {
                    store.clearAll()
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { onClearExtras() }
                    onQueryChange("")
                    onFilterChange(HistoryFilter.ALL)
                    snackbar.showSnackbar(tr("已清空全部记录"))
                }
            },
            onDismiss = { confirmClear = false },
        )
    }
    confirmDelete?.let { target ->
        ConfirmDialog(
            title = tr("删除这段对话？"),
            message = tr("这段对话共 {0} 句，删除后可在提示条上撤销。", target.count),
            confirmText = tr("删除"),
            onConfirm = {
                confirmDelete = null
                scope.launch { deleteSessionWithUndo(store, target.id, snackbar) }
            },
            onDismiss = { confirmDelete = null },
        )
    }
}

@Composable
private fun SessionList(
    sessions: List<SessionSummary>,
    now: Long,
    listState: LazyListState,
    onOpen: (SessionSummary) -> Unit,
    onShare: (SessionSummary) -> Unit,
    onDelete: (SessionSummary) -> Unit,
) {
    val groups = remember(sessions, now) { HistoryFormat.groupByDay(sessions, now) { it.lastActiveAt } }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = HistoryDims.PagePadding, end = HistoryDims.PagePadding, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(HistoryDims.Gap),
    ) {
        groups.forEach { (label, items) ->
            item(key = "day-$label", contentType = "header") {
                SectionHeader(label, Modifier.animateItem())
            }
            items(items, key = { it.id }, contentType = { "session" }) { s ->
                SessionCard(s, Modifier.animateItem(), onOpen = { onOpen(s) }, onShare = { onShare(s) }, onDelete = { onDelete(s) })
            }
        }
    }
}

@Composable
private fun SectionHeader(label: String, modifier: Modifier = Modifier) {
    Text(
        label,
        modifier = modifier.padding(top = HistoryDims.PagePadding, bottom = HistoryDims.SmallGap, start = HistoryDims.SmallGap),
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = AppColors.TextDim,
    )
}

@OptIn(ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SessionCard(
    s: SessionSummary,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    Box(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(HistoryDims.CardRadius))
                .background(AppColors.Surface)
                .combinedClickable(
                    onClick = onOpen,
                    onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true },
                    onLongClickLabel = tr("更多操作"),
                )
                .padding(HistoryDims.CardPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    s.title ?: s.preview,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(HistoryDims.Gap))
                // 语言标签 + 时间 + 收藏数，一行放不下就换行，不省略
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(HistoryDims.Gap), verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    LangPairTag("${s.langA.label} ⇄ ${s.langB.label}")
                    Text(
                        tr("{0} · {1} 句", HistoryFormat.timeRange(s.startedAt, s.lastActiveAt), s.count),
                        fontSize = 13.sp,
                        color = AppColors.TextDim,
                    )
                    if (s.favoriteCount > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Star, tr("含收藏"), Modifier.size(14.dp), tint = AppColors.Accent)
                        Spacer(Modifier.width(2.dp))
                        Text("${s.favoriteCount}", fontSize = 13.sp, color = AppColors.Accent)
                    }
                }
            }
            Spacer(Modifier.width(HistoryDims.Gap))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = AppColors.TextDim.copy(alpha = 0.6f))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { FitText(tr("分享")) },
                leadingIcon = { Icon(Icons.Filled.Share, null) },
                onClick = { menu = false; onShare() },
            )
            DropdownMenuItem(
                text = { FitText(tr("删除"), color = AppColors.Danger) },
                leadingIcon = { Icon(Icons.Filled.Delete, null, tint = AppColors.Danger) },
                onClick = { menu = false; onDelete() },
            )
        }
    }
}

@Composable
private fun HitList(hits: List<SearchHit>, query: String, now: Long, onOpen: (SearchHit) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = HistoryDims.PagePadding, end = HistoryDims.PagePadding, top = HistoryDims.Gap, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(HistoryDims.Gap),
    ) {
        item(key = "count", contentType = "header") {
            Text(
                if (query.isEmpty()) tr("{0} 句收藏", hits.size) else tr("找到 {0} 句", hits.size),
                fontSize = 13.sp,
                color = AppColors.TextDim,
                modifier = Modifier.padding(start = HistoryDims.SmallGap, bottom = HistoryDims.SmallGap),
            )
        }
        items(hits, key = { it.session.id + "/" + it.utterance.id }, contentType = { "hit" }) { hit ->
            val u = hit.utterance
            Column(
                Modifier.animateItem().fillMaxWidth()
                    .clip(RoundedCornerShape(HistoryDims.CardRadius))
                    .background(AppColors.Surface)
                    .clickable { onOpen(hit) }
                    .padding(HistoryDims.CardPadding),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SideBadge(u)
                    Spacer(Modifier.weight(1f))
                    if (u.favorite && query.isNotEmpty()) {
                        Icon(Icons.Filled.Star, tr("已收藏"), Modifier.size(14.dp), tint = AppColors.Accent)
                        Spacer(Modifier.width(HistoryDims.SmallGap))
                    }
                    Text(
                        "${HistoryFormat.dayLabel(u.timestamp, now)} ${HistoryFormat.time(u.timestamp)}",
                        fontSize = 12.sp,
                        color = AppColors.TextDim,
                    )
                }
                Spacer(Modifier.height(HistoryDims.Gap))
                Text(
                    highlight(u.srcText, query, AppColors.Primary),
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(HistoryDims.SmallGap))
                Text(
                    highlight(u.dstText, query, AppColors.Primary),
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ============================ 详情页 ============================

@Composable
private fun SessionDetailPage(
    store: HistoryStore,
    sessionId: String,
    focusUtteranceId: String?,
    highlight: String,
    snackbar: SnackbarHostState,
    scope: CoroutineScope,
    onBack: () -> Unit,
    onReplay: (Utterance) -> Unit,
    audioMs: Long? = null,
    refined: Boolean = false,
    onOpenRefine: () -> Unit = {},
) {
    val sessionFlow = remember(sessionId) { store.sessionFlow(sessionId) }
    val session by sessionFlow.collectAsState(initial = store.peekSession(sessionId))
    var everLoaded by remember(sessionId) { mutableStateOf(false) }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val now = remember { System.currentTimeMillis() }
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    // 导出成文件（12-31 第 14 条）：会议记录 / 表格 / 字幕，存到用户选的位置
    val exportText = remember { arrayOf("") }
    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(exportText[0].toByteArray(Charsets.UTF_8)) }
        }.onSuccess { android.widget.Toast.makeText(context, tr("已导出"), android.widget.Toast.LENGTH_SHORT).show() }
            .onFailure { android.widget.Toast.makeText(context, tr("导出失败，换个保存位置再试"), android.widget.Toast.LENGTH_SHORT).show() }
    }
    fun exportAs(text: String, ext: String) {
        exportText[0] = text
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date(session?.startedAt ?: now))
        exportLauncher.launch("conversation-$stamp.$ext")
    }

    // 会话被删除（例如删掉了最后一句）后自动返回列表
    LaunchedEffect(session) {
        if (session != null) everLoaded = true else if (everLoaded) onBack()
    }

    val s = session
    // 从搜索 / 收藏进入时，滚动到那一句并短暂高亮
    var flashId by remember(sessionId) { mutableStateOf<String?>(null) }
    LaunchedEffect(sessionId, s != null) {
        if (s == null || focusUtteranceId == null) return@LaunchedEffect
        val index = s.utterances.indexOfFirst { it.id == focusUtteranceId }
        if (index >= 0) {
            listState.scrollToItem(index + 1 + (if (audioMs != null && (audioMs > 0 || refined)) 1 else 0)) // 前面是概要卡片（和精确记录入口）
            flashId = focusUtteranceId
        }
    }

    Column(Modifier.fillMaxSize()) {
        val title = s?.let { it.title ?: "${HistoryFormat.dayLabel(it.startedAt, now)} ${HistoryFormat.time(it.startedAt)}" } ?: ""
        ScreenHeader(title, onBack) {
            if (s != null) {
                IconButton(onClick = { HistoryShare.share(context, s) }) { Icon(Icons.Filled.Share, tr("分享")) }
                Box {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, tr("更多")) }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { FitText(tr("以 Markdown 分享")) },
                            leadingIcon = { Icon(Icons.Filled.Share, null) },
                            onClick = { menuOpen = false; HistoryShare.share(context, s, markdown = true) },
                        )
                        DropdownMenuItem(
                            text = { FitText(tr("导出会议记录（按说话人分段）")) },
                            leadingIcon = { Icon(Icons.Filled.Description, null) },
                            onClick = { menuOpen = false; exportAs(HistoryExport.toMinutes(s, withSource = true), "txt") },
                        )
                        DropdownMenuItem(
                            text = { FitText(tr("导出表格（Excel 可打开）")) },
                            leadingIcon = { Icon(Icons.Filled.TableChart, null) },
                            onClick = { menuOpen = false; exportAs(HistoryExport.toCsv(s), "csv") },
                        )
                        DropdownMenuItem(
                            text = { FitText(tr("导出字幕（SRT）")) },
                            leadingIcon = { Icon(Icons.Filled.Subtitles, null) },
                            onClick = { menuOpen = false; exportAs(HistoryExport.toSrt(s), "srt") },
                        )
                        DropdownMenuItem(
                            text = { FitText(tr("复制全文")) },
                            leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                            onClick = {
                                menuOpen = false
                                clipboard.setText(AnnotatedString(HistoryExport.toPlainText(s)))
                                scope.launch { snackbar.showSnackbar(tr("已复制全文")) }
                            },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { FitText(tr("删除对话"), color = AppColors.Danger) },
                            leadingIcon = { Icon(Icons.Filled.Delete, null, tint = AppColors.Danger) },
                            onClick = { menuOpen = false; confirmDelete = true },
                        )
                    }
                }
            }
        }

        if (s != null) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = HistoryDims.PagePadding,
                    end = HistoryDims.PagePadding,
                    top = HistoryDims.Gap,
                    bottom = 96.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(HistoryDims.Gap),
            ) {
                item(key = "overview", contentType = "overview") { SessionOverview(s, now) }
                if (audioMs != null && (audioMs > 0 || refined)) item(key = "refine", contentType = "refine") {
                    RefineEntry(audioMs, refined, onOpenRefine)
                }
                items(s.utterances, key = { it.id }, contentType = { "utterance" }) { u ->
                    UtteranceCard(
                        u = u,
                        highlight = highlight,
                        flash = flashId == u.id,
                        modifier = Modifier.animateItem(),
                        onReplay = { onReplay(u) },
                        onCopy = { text, what ->
                            clipboard.setText(AnnotatedString(text))
                            scope.launch { snackbar.showSnackbar(tr("已复制{0}", what)) }
                        },
                        onToggleFavorite = {
                            scope.launch {
                                val fav = store.toggleFavorite(s.id, u.id)
                                if (fav != null) snackbar.showSnackbar(if (fav) tr("已收藏") else tr("已取消收藏"))
                            }
                        },
                        onDelete = {
                            scope.launch {
                                val snapshot = store.getSession(s.id) ?: return@launch
                                if (store.deleteUtterance(s.id, u.id)) {
                                    val r = snackbar.showSnackbar(tr("已删除这句"), actionLabel = tr("撤销"), duration = SnackbarDuration.Short)
                                    if (r == SnackbarResult.ActionPerformed) store.restore(snapshot)
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    if (confirmDelete && s != null) {
        ConfirmDialog(
            title = tr("删除这段对话？"),
            message = tr("这段对话共 {0} 句，删除后可在提示条上撤销。", s.utterances.size),
            confirmText = tr("删除"),
            onConfirm = {
                confirmDelete = false
                onBack()
                scope.launch { deleteSessionWithUndo(store, s.id, snackbar) }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun SessionOverview(s: Session, now: Long) {
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(HistoryDims.CardRadius))
            .background(AppColors.Surface)
            .padding(HistoryDims.CardPadding),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Translate, null, Modifier.size(18.dp), tint = AppColors.Primary)
            Spacer(Modifier.width(HistoryDims.Gap))
            Text(
                "${s.langA.label} ⇄ ${s.langB.label}",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.height(HistoryDims.Gap))
        val favs = s.utterances.count { it.favorite }
        Text(
            buildString {
                append(HistoryFormat.dayLabel(s.startedAt, now)).append(' ')
                append(HistoryFormat.timeRange(s.startedAt, s.lastActiveAt))
                append(" · ").append(s.utterances.size).append(tr(" 句"))
                if (favs > 0) append(" · ").append(favs).append(tr(" 句收藏"))
            },
            fontSize = 13.sp,
            color = AppColors.TextDim,
        )
        Spacer(Modifier.height(HistoryDims.SmallGap))
        Text(tr("点按朗读译文，长按可复制、收藏或删除"), fontSize = 12.sp, color = AppColors.TextDim.copy(alpha = 0.7f))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UtteranceCard(
    u: Utterance,
    highlight: String,
    flash: Boolean,
    modifier: Modifier = Modifier,
    onReplay: () -> Unit,
    onCopy: (text: String, what: String) -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit,
) {
    val mine = u.side == Side.ME
    val sideColor = if (mine) AppColors.Accent else AppColors.Primary
    val baseBg = if (mine) AppColors.MyPane else AppColors.PartnerPane
    var menu by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current

    // 定位到的句子：底色由主色渐隐回常态，提示“就是这一句”
    val flashAlpha = remember(u.id) { Animatable(0f) }
    LaunchedEffect(flash) {
        if (flash) {
            flashAlpha.snapTo(0.28f)
            delay(400)
            flashAlpha.animateTo(0f, tween(900))
        }
    }

    Box(
        modifier.fillMaxWidth().padding(start = if (mine) 32.dp else 0.dp, end = if (mine) 0.dp else 32.dp),
        contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box {
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(HistoryDims.CardRadius))
                    .background(baseBg)
                    .background(sideColor.copy(alpha = flashAlpha.value))
                    .combinedClickable(
                        onClick = onReplay,
                        onClickLabel = tr("朗读译文"),
                        onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menu = true },
                        onLongClickLabel = tr("更多操作"),
                    )
                    .padding(HistoryDims.CardPadding),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SideBadge(u)
                    Spacer(Modifier.weight(1f))
                    if (u.favorite) {
                        Icon(Icons.Filled.Star, tr("已收藏"), Modifier.size(16.dp), tint = AppColors.Accent)
                        Spacer(Modifier.width(HistoryDims.Gap))
                    }
                    Text(HistoryFormat.time(u.timestamp), fontSize = 12.sp, color = AppColors.TextDim)
                }
                Spacer(Modifier.height(HistoryDims.Gap))
                // 长段话一小段原文跟着一小段译文（R69）；最后一段（或只有一段）带朗读图标
                val paras = remember(u.srcText, u.dstText) { Paragraphs.fromLines(u.srcText, u.dstText) }
                for (p in paras.dropLast(1)) {
                    Text(
                        highlight(p.source, highlight, AppColors.Primary),
                        fontSize = 15.sp, lineHeight = 22.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                    )
                    Spacer(Modifier.height(HistoryDims.SmallGap))
                    Text(
                        highlight(p.translation, highlight, AppColors.Primary),
                        fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(HistoryDims.Gap))
                    HorizontalDivider(color = AppColors.TextDim.copy(alpha = 0.12f))
                    Spacer(Modifier.height(HistoryDims.Gap))
                }
                Text(
                    highlight(paras.last().source, highlight, AppColors.Primary),
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                )
                Spacer(Modifier.height(HistoryDims.Gap))
                HorizontalDivider(color = AppColors.TextDim.copy(alpha = 0.12f))
                Spacer(Modifier.height(HistoryDims.Gap))
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        highlight(paras.last().translation, highlight, AppColors.Primary),
                        fontSize = 18.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(HistoryDims.Gap))
                    Icon(
                        Icons.AutoMirrored.Filled.VolumeUp,
                        null,
                        Modifier.padding(top = 3.dp).size(18.dp),
                        tint = sideColor.copy(alpha = 0.8f),
                    )
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { FitText(tr("复制译文")) },
                    leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                    onClick = { menu = false; onCopy(u.dstText, tr("译文")) },
                )
                DropdownMenuItem(
                    text = { FitText(tr("复制原文")) },
                    leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                    onClick = { menu = false; onCopy(u.srcText, tr("原文")) },
                )
                DropdownMenuItem(
                    text = { FitText(if (u.favorite) tr("取消收藏") else tr("收藏")) },
                    leadingIcon = {
                        Icon(
                            if (u.favorite) Icons.Filled.StarBorder else Icons.Filled.Star,
                            null,
                            tint = AppColors.Accent,
                        )
                    },
                    onClick = { menu = false; onToggleFavorite() },
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text = { FitText(tr("删除"), color = AppColors.Danger) },
                    leadingIcon = { Icon(Icons.Filled.Delete, null, tint = AppColors.Danger) },
                    onClick = { menu = false; onDelete() },
                )
            }
        }
    }
}

// ============================ 通用小组件 ============================

/** 我方 / 对方标记：彩色圆点 + “我 · 中文” */
@Composable
private fun SideBadge(u: Utterance) {
    val color = if (u.side == Side.ME) AppColors.Accent else AppColors.Primary
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(HistoryDims.Gap))
        Text(
            "${HistoryFormat.sideLabel(u.side)} · ${u.srcLang.label}",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = color,
        )
    }
}

@Composable
private fun LangPairTag(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = AppColors.Primary,
        maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(8.dp))
            .background(AppColors.Primary.copy(alpha = 0.14f))
            .padding(horizontal = HistoryDims.Gap, vertical = 2.dp),
    )
}

@Composable
private fun FilterPill(label: String, count: Int, selected: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    val bg = if (selected) AppColors.Primary.copy(alpha = 0.18f) else AppColors.SurfaceHigh
    val fg = if (selected) AppColors.Primary else AppColors.TextDim
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(bg).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(14.dp), tint = fg)
            Spacer(Modifier.width(HistoryDims.SmallGap))
        }
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = fg)
        if (count > 0) {
            Spacer(Modifier.width(HistoryDims.SmallGap))
            Text("$count", fontSize = 12.sp, color = fg.copy(alpha = 0.75f))
        }
    }
}

@Composable
private fun SearchField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    val textColor = MaterialTheme.colorScheme.onSurface
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(fontSize = 15.sp, color = textColor),
        cursorBrush = SolidColor(AppColors.Primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(HistoryDims.CardRadius))
                    .background(AppColors.SurfaceHigh)
                    .padding(start = 12.dp, end = HistoryDims.SmallGap)
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, null, Modifier.size(20.dp), tint = AppColors.TextDim)
                Spacer(Modifier.width(HistoryDims.Gap))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(tr("搜索原文或译文"), fontSize = 15.sp, color = AppColors.TextDim)
                    inner()
                }
                if (value.isNotEmpty()) {
                    IconButton(onClick = { onValueChange("") }, Modifier.size(40.dp)) {
                        Icon(Icons.Filled.Close, tr("清除搜索"), Modifier.size(18.dp), tint = AppColors.TextDim)
                    }
                }
            }
        },
    )
}

@Composable
private fun EmptyState(icon: ImageVector, title: String, message: String) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 40.dp).padding(bottom = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(AppColors.Surface),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(32.dp), tint = AppColors.TextDim)
        }
        Spacer(Modifier.height(HistoryDims.PagePadding))
        Text(
            title,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(HistoryDims.Gap))
        Text(message, fontSize = 14.sp, lineHeight = 21.sp, color = AppColors.TextDim, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.SurfaceHigh,
        shape = RoundedCornerShape(24.dp),
        title = { Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
        text = { Text(message, fontSize = 14.sp, lineHeight = 21.sp, color = AppColors.TextDim) },
        confirmButton = {
            TextButton(onClick = onConfirm) { FitText(confirmText, color = AppColors.Danger, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { FitText(tr("取消"), color = MaterialTheme.colorScheme.onSurface) }
        },
    )
}

/** 删除会话，并在提示条上提供撤销 */
private suspend fun deleteSessionWithUndo(store: HistoryStore, sessionId: String, snackbar: SnackbarHostState) {
    val snapshot = store.getSession(sessionId) ?: return
    if (!store.deleteSession(sessionId)) return
    val r = snackbar.showSnackbar(tr("已删除对话"), actionLabel = tr("撤销"), duration = SnackbarDuration.Short)
    if (r == SnackbarResult.ActionPerformed) store.restore(snapshot)
}

/** 把关键词在文字中的所有出现处（忽略大小写）标成主色 */
private fun highlight(text: String, query: String, color: Color): AnnotatedString {
    if (query.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        var start = 0
        while (true) {
            val i = text.indexOf(query, start, ignoreCase = true)
            if (i < 0) break
            append(text.substring(start, i))
            withStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold, background = color.copy(alpha = 0.16f))) {
                append(text.substring(i, i + query.length))
            }
            start = i + query.length
        }
        append(text.substring(start))
    }
}


// ============================ 录音记录 / 精确记录入口（R110） ============================

/** 对话详情里的入口：有录音时“生成精确记录”，生成过时“查看精确记录”，整理中显示进度 */
@Composable
private fun RefineEntry(audioMs: Long, refined: Boolean, onOpen: () -> Unit) {
    val job by com.offlinetranslator.app.refine.RefineJobs.state.collectAsState()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(HistoryDims.CardRadius)).background(AppColors.Surface)
            .clickable(onClick = onOpen).padding(HistoryDims.CardPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.AutoAwesome, null, Modifier.size(20.dp), tint = AppColors.Primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(if (refined) tr("查看精确记录") else tr("生成精确记录"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
            Text(
                if (audioMs > 0) tr("用录音（{0}）重新识别、分出说话人、带上下文重翻", com.offlinetranslator.app.refine.RefinePlan.clock(audioMs))
                else tr("录音已清理，精确记录还在"),
                fontSize = 13.sp, color = AppColors.TextDim,
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = AppColors.TextDim)
    }
}

/** 录音记录：有录音的对话，显示时间、录音时长、有没有生成过精确记录；点一下进精确记录页 */
@Composable
private fun RecordingList(
    sessions: List<SessionSummary>, audio: Map<String, Long>, refinedIds: Set<String>, now: Long, onOpen: (String) -> Unit,
) {
    val job by com.offlinetranslator.app.refine.RefineJobs.state.collectAsState()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = HistoryDims.PagePadding, end = HistoryDims.PagePadding, top = HistoryDims.SmallGap, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(HistoryDims.Gap),
    ) {
        item(key = "tip") {
            Text(tr("对话的录音只留最近 10 段；生成过的精确记录一直保留"), fontSize = 12.sp, color = AppColors.TextDim)
        }
        items(sessions, key = { it.id }) { s ->
            val running = job?.sessionId == s.id && com.offlinetranslator.app.refine.RefineJobs.running()
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(HistoryDims.CardRadius)).background(AppColors.Surface)
                    .clickable { onOpen(s.id) }.padding(HistoryDims.CardPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Mic, null, Modifier.size(20.dp), tint = AppColors.Primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        s.title ?: s.preview.ifBlank { "${s.langA.label} ⇄ ${s.langB.label}" },
                        fontSize = 15.sp, color = AppColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${HistoryFormat.dayLabel(s.startedAt, now)} ${HistoryFormat.time(s.startedAt)} · " +
                            tr("录音 {0}", com.offlinetranslator.app.refine.RefinePlan.clock(audio[s.id] ?: 0L)),
                        fontSize = 13.sp, color = AppColors.TextDim,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
                        running -> tr("整理中 {0}%", ((job?.fraction ?: 0f) * 100).toInt())
                        s.id in refinedIds -> tr("已生成")
                        else -> tr("生成精确记录")
                    },
                    fontSize = 13.sp,
                    color = if (s.id in refinedIds && !running) AppColors.Success else AppColors.Primary,
                )
            }
        }
    }
}
