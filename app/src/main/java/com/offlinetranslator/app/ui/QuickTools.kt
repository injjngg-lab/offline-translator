package com.offlinetranslator.app.ui

import com.offlinetranslator.app.i18n.tr
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.core.TextLang
import com.offlinetranslator.app.history.HistoryStore
import com.offlinetranslator.app.phrases.Phrase
import com.offlinetranslator.app.phrases.PhraseCategory
import com.offlinetranslator.app.phrases.Phrasebook

/** 对话页的两个小工具入口（F1 打字翻译、F3 常用句），由对话页顶层提供，大按钮两边显示 */
internal class QuickTools(val onType: () -> Unit, val onPhrases: () -> Unit)

internal val LocalQuickTools = compositionLocalOf<QuickTools?> { null }

/** 大按钮两边各一个小圆按钮：左“打字”，右“常用句”。[show] 为 false（对方那半屏）时只画大按钮 */
@Composable
internal fun MicWithTools(show: Boolean, mic: @Composable () -> Unit) {
    val tools = LocalQuickTools.current
    if (!show || tools == null) { mic(); return }
    Row(verticalAlignment = Alignment.CenterVertically) {
        ToolButton(Icons.Filled.Keyboard, tr("打字"), tr("打字或粘贴文字翻译"), tools.onType)
        Spacer(Modifier.width(20.dp))
        mic()
        Spacer(Modifier.width(20.dp))
        ToolButton(Icons.Filled.Bookmarks, tr("常用句"), tr("打开常用句"), tools.onPhrases)
    }
}

/**
 * 轮流模式两个并排按钮下面的一行小入口（打字翻译、常用句 + 朗读、嘈杂两个小图标）。
 * 12-31 用户：“排版都跟中文界面不一致”——以前外语字长放不下就整组换到第二行。现在不管什么界面语言都排成一行，
 * 和中文一样；字长了胶囊里的字自动缩小（FitText），不换行、不改布局。
 */
@Composable
internal fun ToolRow(extra: (@Composable () -> Unit)? = null) {
    val tools = LocalQuickTools.current
    if (tools == null && extra == null) return
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tools != null) {
            // 两个按钮按各自字的长短分宽度，放不下时一起缩小，字一样大（图标+间隔+内边距约 46dp）
            val labels = listOf(tr("打字翻译"), tr("常用句"))
            val chrome = with(androidx.compose.ui.platform.LocalDensity.current) { 46.dp.toPx() }
            val w = rememberTextWidths(labels, AppType.caption)
            ToolChip(Icons.Filled.Keyboard, labels[0], tools.onType, Modifier.weight(w[0] + chrome, fill = false))
            ToolChip(Icons.Filled.Bookmarks, labels[1], tools.onPhrases, Modifier.weight(w[1] + chrome, fill = false))
        }
        if (extra != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { extra() }
    }
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, description: String, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(16.dp))
            .clickable(onClickLabel = description, role = Role.Button, onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(AppColors.SurfaceHigh),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(22.dp), tint = AppColors.TextDim) }
        Text(label, fontSize = AppType.caption, color = AppColors.TextDim, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun ToolChip(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(50)).background(AppColors.SurfaceHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = AppColors.TextDim)
        Spacer(Modifier.width(6.dp))
        FitText(label, fontSize = AppType.caption, color = AppColors.TextDim)
    }
}

// ============================== F1 打字翻译 ==============================

/**
 * 打字翻译：输入框可以打字、粘贴，或用输入法自带的手写/语音输入。谁说的（翻译方向）按文字自动判断，
 * 也可以点上面两个按钮改；翻译结果进对话气泡。
 */
@Composable
internal fun TextInputDialog(
    myLang: Lang,
    partnerLang: Lang,
    initial: String = "",
    onSend: (Side, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(initial) }
    var side by remember { mutableStateOf(TextLang.sideFor(initial, myLang, partnerLang, Side.ME)) }
    var sideTouched by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun changed(t: String) {
        text = t
        if (!sideTouched) side = TextLang.sideFor(t, myLang, partnerLang, side)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.SurfaceHigh,
        shape = RoundedCornerShape(24.dp),
        title = { Text(tr("打字翻译"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // 按字长分宽，放不下两个一起缩小、字一样大
                    val sl = listOf(tr("我说 {0}", myLang.label), tr("对方说 {0}", partnerLang.label))
                    val sw = rememberTextWidths(sl, AppType.caption, FontWeight.SemiBold)
                    val sp = with(androidx.compose.ui.platform.LocalDensity.current) { 24.dp.toPx() }
                    SideChip(sl[0], side == Side.ME, AppColors.Me, Modifier.weight(sw[0] + sp, fill = false)) { side = Side.ME; sideTouched = true }
                    SideChip(sl[1], side == Side.PARTNER, AppColors.Partner, Modifier.weight(sw[1] + sp, fill = false)) { side = Side.PARTNER; sideTouched = true }
                }
                OutlinedTextField(
                    value = text, onValueChange = { changed(it) },
                    placeholder = { Text(tr("输入或粘贴要翻译的话（也可以用输入法的手写、语音）"), fontSize = 14.sp) },
                    minLines = 3, maxLines = 8,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                Text(
                    "${(if (side == Side.ME) myLang else partnerLang).label} → ${(if (side == Side.ME) partnerLang else myLang).label}，" +
                        tr("译文显示在对话里，“朗读”开着时也会念"),
                    fontSize = AppType.caption, color = AppColors.TextDim,
                )
            }
        },
        // 三个按钮固定一行（12-31 用户：外语界面排版和中文不一致——以前英/日文“翻译”被挤到上面单独一行）；字长了先缩小，再不行按钮里折两行
        confirmButton = {
            // 三个按钮按字的长短分宽度，放不下时一起缩小（字一样大），再不行折两行
            val labels = listOf(tr("粘贴"), tr("取消"), tr("翻译"))
            val px = with(androidx.compose.ui.platform.LocalDensity.current) { 24.dp.toPx() }
            val bw = rememberTextWidths(labels, androidx.compose.material3.MaterialTheme.typography.labelLarge.fontSize)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                    if (!clip.isNullOrBlank()) changed(if (text.isBlank()) clip else text + clip)
                }, Modifier.weight(bw[0] + px + px * 0.85f, fill = false)) {
                    Icon(Icons.Filled.ContentPaste, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    FitText(tr("粘贴"), wrapLines = 2, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.weight(0.01f))
                TextButton(onClick = onDismiss, Modifier.weight(bw[1] + px, fill = false)) { FitText(tr("取消"), wrapLines = 2, textAlign = TextAlign.Center) }
                TextButton(onClick = { onSend(side, text.trim()) }, Modifier.weight(bw[2] + px, fill = false), enabled = text.isNotBlank()) {
                    FitText(tr("翻译"), fontWeight = FontWeight.SemiBold, wrapLines = 2, textAlign = TextAlign.Center)
                }
            }
        },
    )
}

@Composable
private fun SideChip(label: String, selected: Boolean, accent: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    // 一行放不下先缩小字（最多到 0.8 倍），还放不下才折成两行，不截断（12-31 俄语“Я говорю: Китайский”缩得太小看不清）
    Box(
        modifier.clip(RoundedCornerShape(50))
            .background(if (selected) accent.copy(alpha = 0.14f) else AppColors.Surface)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        FitText(label, fontSize = AppType.caption, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) accent else AppColors.TextDim, minScale = 0.8f, wrapLines = 2, textAlign = TextAlign.Center)
    }
}

// ============================== F3 常用句 ==============================

private const val TAB_FAV = "__fav"
private const val TAB_MINE = "__mine"

/**
 * 常用句：按场景分页，每句上面是我的语言、下面是对方语言的说法；点一下就朗读并放进对话（之后可以长按气泡全屏出示）。
 * 星标收藏；“收藏”页里还有对话记录里收藏过的句子。可以按任一语言搜索。
 */
@Composable
internal fun PhrasebookDialog(
    myLang: Lang,
    partnerLang: Lang,
    history: HistoryStore,
    onPick: (source: String, target: String) -> Unit,
    onReplayHistory: (text: String, lang: Lang) -> Unit,
    onDismiss: () -> Unit,
    onSpeak: (text: String, lang: Lang) -> Unit = onReplayHistory,
    /** 自己加的句子翻成对方语言（离线翻译模型；空串=没翻出来） */
    onTranslate: (suspend (text: String, from: Lang, to: Lang) -> String)? = null,
    /** 亲密模式开着才显示亲密类场景（调情/亲密/事后） */
    intimate: Boolean = false,
    /** 设置里“我的性别”选了女：用女性说话人版本（泰语 ค่ะ、阴性词尾、约会类对方换男性） */
    female: Boolean = false,
) {
    val context = LocalContext.current
    var mine by remember { mutableStateOf(Phrasebook.customs(context)) }
    var adding by remember { mutableStateOf(false) }
    var translating by remember { mutableStateOf(setOf<String>()) }
    // 自己加的句子还没有对方语言的说法（刚加、或换了对方语言）：自动翻好存下，下次一点就念
    LaunchedEffect(mine.map { it.id }, partnerLang, onTranslate) {
        val translate = onTranslate ?: return@LaunchedEffect
        mine.filter { !it.has(partnerLang) && it.id !in translating }.forEach { p ->
            val src = if (p.has(myLang)) myLang else Lang.entries.firstOrNull { p.has(it) } ?: return@forEach
            translating = translating + p.id
            val out = runCatching { translate(p.text(src), src, partnerLang) }.getOrDefault("").trim()
            if (out.isNotEmpty()) Phrasebook.putCustomText(context, p.id, partnerLang.code, out)
            translating = translating - p.id
            mine = Phrasebook.customs(context)
        }
    }
    // 句库 2700 多句（约 2MB），放到后台读，打开时不卡界面；读过一次就缓存
    val allCats by produceState(initialValue = emptyList<PhraseCategory>()) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { Phrasebook.categories(context) }.getOrDefault(emptyList())
        }
    }
    val cats = remember(allCats, intimate) { Phrasebook.visible(allCats, intimate) }
    var favs by remember { mutableStateOf(Phrasebook.favorites(context)) }
    val historyFavs by produceState(initialValue = emptyList<com.offlinetranslator.app.history.SearchHit>()) {
        // M6：记录页上了锁、还没解锁时，记录里的收藏也不在常用句里露出来
        value = if (com.offlinetranslator.app.core.IntimatePrivacy.historyHidden) emptyList() else runCatching { history.favorites() }.getOrDefault(emptyList())
    }
    // 场景模式（12-31）选了场景：常用句直接打开那个场景（没选场景时有收藏先停在收藏）
    val scene = remember { com.offlinetranslator.app.core.Settings(context).sceneMode }
    var tab by remember { mutableStateOf(if (favs.isNotEmpty() && scene.isEmpty()) TAB_FAV else "") }
    // 句库读好后，没选过场景就停在场景模式那个场景或第一个场景；当前场景被隐藏了（关了亲密模式）也回到第一个
    LaunchedEffect(cats) {
        if (cats.isNotEmpty() && tab != TAB_FAV && tab != TAB_MINE && cats.none { it.id == tab })
            tab = cats.firstOrNull { scene.isNotEmpty() && it.id == scene }?.id ?: cats.first().id
    }
    var query by remember { mutableStateOf("") }

    if (adding) AddPhraseDialog(
        onSave = { t ->
            adding = false
            if (t.isNotBlank()) {
                Phrasebook.addCustom(context, mapOf(myLang.code to t))
                mine = Phrasebook.customs(context)
                tab = TAB_MINE
            }
        },
        onDismiss = { adding = false },
    )
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(AppColors.Background)
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("常用句"), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
                    Text(tr("点一句就朗读给对方听并放进对话；点喇叭只朗读"), fontSize = AppType.caption, color = AppColors.TextDim)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, tr("关闭"), tint = AppColors.TextDim) }
            }
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                placeholder = { Text(tr("搜索（任一语言）"), fontSize = 14.sp) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (query.isBlank()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SideChip(tr("★ 收藏"), tab == TAB_FAV, AppColors.Me) { tab = TAB_FAV }
                    SideChip(tr("我的"), tab == TAB_MINE, AppColors.Me) { tab = TAB_MINE }
                    cats.forEach { c -> SideChip(if (c.names.isEmpty()) tr(c.name) else c.label(com.offlinetranslator.app.i18n.L10n.lang), tab == c.id, AppColors.Me) { tab = c.id } }
                }
            }
            val list: List<Phrase> = when {
                query.isNotBlank() -> Phrasebook.search(listOf(PhraseCategory(TAB_MINE, "", mine)) + cats, query)
                tab == TAB_MINE -> mine
                tab == TAB_FAV -> cats.flatMap { it.items }.filter { it.id in favs }
                else -> cats.firstOrNull { it.id == tab }?.items.orEmpty()
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
            ) {
                if (query.isBlank() && tab == TAB_MINE) item(key = "add") {
                    AddPhraseRow { adding = true }
                }
                items(list, key = { it.id }) { p ->
                    val custom = p.id.startsWith(Phrasebook.CUSTOM_PREFIX)
                    val ready = p.has(partnerLang) || !custom
                    val mineText = p.text(myLang, female)
                    val theirText = p.text(partnerLang, female)
                    PhraseRow(
                        mine = mineText,
                        theirs = if (ready) theirText else if (p.id in translating) tr("正在翻译…") else tr("还没翻译（翻译模型下载好后自动翻）"),
                        favorite = p.id in favs,
                        onClick = { if (ready) onPick(mineText, theirText) },
                        onStar = if (custom) null else ({ Phrasebook.toggleFavorite(context, p.id); favs = Phrasebook.favorites(context) }),
                        onSpeak = { if (ready) onSpeak(theirText, partnerLang) },
                        onDelete = if (custom) ({ Phrasebook.removeCustom(context, p.id); mine = Phrasebook.customs(context) }) else null,
                    )
                }
                if (query.isBlank() && tab == TAB_MINE && mine.isEmpty()) item(key = "mine-empty") {
                    Text(
                        tr("把自己常说的话加进来：用你的语言写一句，会自动翻成对方语言，以后一点就念。"),
                        fontSize = AppType.body, color = AppColors.TextDim, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                    )
                }
                if (query.isBlank() && tab == TAB_FAV) {
                    val usable = historyFavs.map { it.utterance }
                    if (usable.isNotEmpty()) item(key = "hist-title") {
                        Text(tr("对话记录里收藏的"), fontSize = AppType.caption, color = AppColors.TextDim, modifier = Modifier.padding(top = 8.dp))
                    }
                    items(usable, key = { "h-" + it.id }) { u ->
                        // 方向和现在一样（我→对方）就像常用句一样放进对话；不一样就只重播译文
                        val same = u.srcLang == myLang && u.dstLang == partnerLang
                        PhraseRow(
                            mine = u.srcText, theirs = u.dstText, favorite = true,
                            onClick = { if (same) onPick(u.srcText, u.dstText) else onReplayHistory(u.dstText, u.dstLang) },
                            onStar = null,
                            onSpeak = { onSpeak(u.dstText, u.dstLang) },
                        )
                    }
                    if (list.isEmpty() && usable.isEmpty()) item(key = "empty") {
                        Text(
                            tr("还没有收藏。点句子右边的星星收藏常用的话；对话记录里收藏的句子也会出现在这里。"),
                            fontSize = AppType.body, color = AppColors.TextDim, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 40.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PhraseRow(
    mine: String, theirs: String, favorite: Boolean, onClick: () -> Unit, onStar: (() -> Unit)?, onSpeak: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AppColors.Surface)
            .clickable(onClickLabel = tr("朗读并放进对话"), role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp).padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(mine, fontSize = AppType.source, color = AppColors.Text, fontWeight = FontWeight.Medium)
            if (theirs != mine) Text(theirs, fontSize = AppType.body, color = AppColors.TextDim, modifier = Modifier.padding(top = 2.dp))
        }
        // 只朗读、不放进对话（12-22 用户：常用句“没有朗读按钮”）
        IconButton(onClick = onSpeak) {
            Icon(Icons.AutoMirrored.Filled.VolumeUp, tr("朗读"), tint = AppColors.Me)
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, tr("删除"), tint = AppColors.TextDim) }
        }
        if (onStar != null) {
            IconButton(onClick = onStar) {
                Icon(
                    if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    if (favorite) tr("取消收藏") else tr("收藏"), tint = if (favorite) AppColors.Warning else AppColors.TextDim,
                )
            }
        }
    }
}

@Composable
private fun AddPhraseRow(onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AppColors.Surface)
            .clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Add, null, tint = AppColors.Me)
        Text(tr("添加我的常用句"), fontSize = AppType.body, color = AppColors.Me, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 8.dp))
    }
}

/** 加一句自己的常用句：用我的语言写，保存后自动翻成对方语言 */
@Composable
private fun AddPhraseDialog(onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("添加我的常用句"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, minLines = 2,
                placeholder = { Text(tr("用你的语言写一句常说的话"), fontSize = 14.sp) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text.trim()) }, enabled = text.isNotBlank()) { FitText(tr("保存")) } },
        dismissButton = { TextButton(onClick = onDismiss) { FitText(tr("取消")) } },
    )
}

// ============================== F7 对话摘要 ==============================

/** 对话摘要：有网且开了联网增强时用联网大模型写几条要点；否则（或联网失败）离线挑出要紧的原话，能复制。 */
@Composable
internal fun SummaryDialog(controller: com.offlinetranslator.app.core.ConversationController, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val can = remember { controller.canSummarize() }
    val empty = controller.state.value.messages.none { it.status == com.offlinetranslator.app.core.MsgStatus.DONE }
    var result by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (empty) return@LaunchedEffect
        fun offline(note: String?) = runCatching { controller.summarizeOffline() }
            .onSuccess { result = if (note == null) it else note + "\n\n" + it }
            .onFailure { error = tr("没总结成功：") + (it.message ?: tr("请再试一次")) }
        if (!can) { offline(null); return@LaunchedEffect }
        try { result = controller.summarize() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) {
            offline(tr("联网总结没成功，先给你离线挑的要点："))
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.SurfaceHigh,
        shape = RoundedCornerShape(24.dp),
        title = { Text(tr("对话摘要"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            val msg = when {
                empty -> tr("还没有对话内容。")
                error != null -> error!!
                result == null -> tr("正在总结…")
                else -> result!!
            }
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(msg, fontSize = 15.sp, lineHeight = 23.sp, color = if (error != null) AppColors.Danger else AppColors.Text)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { FitText(tr("关闭")) }
        },
        dismissButton = {
            if (result != null) TextButton(onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText(tr("对话摘要"), result))
            }) { Text(tr("复制")) }
        },
    )
}
