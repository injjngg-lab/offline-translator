package com.offlinetranslator.app.ui

import com.offlinetranslator.app.i18n.tr
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.Lang
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

private const val PAGE_WELCOME = 0
private const val PAGE_LANGS = 1
private const val PAGE_MIC = 2
private const val PAGE_MODELS = 3
private const val PAGE_COUNT = 4

/**
 * 首次启动引导：欢迎 → 选语言 → 麦克风说明 → 准备模型。
 * 走完（或在最后一页点按钮）后 settings.onboarded = true，再由 [onFinish] 决定去模型页还是对话页。
 * 自己处理 WindowInsets：背景铺满全屏，内容避开状态栏、导航栏和刘海。
 */
@Composable
fun OnboardingScreen(controller: ConversationController, onFinish: () -> Unit) {
    val context = LocalContext.current
    val settings = controller.settings
    val pager = rememberPagerState(pageCount = { PAGE_COUNT })
    val scope = rememberCoroutineScope()

    var myLang by remember { mutableStateOf(settings.myLang) }
    var partnerLang by remember { mutableStateOf(settings.partnerLang) }
    // R114 常用语言（可多选）：第一次打开默认只勾中文，让用户自己勾对方常说的；老用户重走引导时沿用存过的
    var common by remember {
        mutableStateOf(if (settings.commonLangsChosen) Lang.entries.filter { it in settings.commonLangs } else listOf(Lang.ZH))
    }
    var micGranted by remember { mutableStateOf(context.hasMic()) }
    var micDenied by remember { mutableStateOf(false) }
    // 被拒且系统不再弹窗（“不再询问”），只能去系统设置里开
    var micBlocked by remember { mutableStateOf(false) }

    fun goTo(page: Int) {
        scope.launch {
            pager.animateScrollToPage(
                page.coerceIn(0, PAGE_COUNT - 1),
                animationSpec = tween(300, easing = FastOutSlowInEasing),
            )
        }
    }

    fun finish() {
        settings.myLang = myLang
        settings.partnerLang = partnerLang
        settings.commonLangs = common.toSet()   // 存时总会带上这对
        settings.onboarded = true
        onFinish()
    }

    val micAskedAt = remember { longArrayOf(0L) }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        micGranted = ok
        micDenied = !ok
        // 系统框根本没弹（马上就返回了）才算“不再询问”；弹了框点空白处关掉不算，再点一次还能弹
        micBlocked = !ok && android.os.SystemClock.elapsedRealtime() - micAskedAt[0] < 600 && context.findActivity()
            ?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == false
    }

    // 授权成功后稍作停留，让用户看到“已允许”，再自动翻到下一页
    LaunchedEffect(micGranted) {
        if (micGranted && pager.currentPage == PAGE_MIC) {
            delay(600)
            if (pager.currentPage == PAGE_MIC) goTo(PAGE_MODELS)
        }
    }
    // 翻页时、以及从系统设置回到 App 时重新检查权限
    LaunchedEffect(pager.currentPage) {
        micGranted = context.hasMic()
        if (micGranted) { micDenied = false; micBlocked = false }
    }
    val lifecycle = (context.findActivity() as? LifecycleOwner)?.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && context.hasMic()) {
                micGranted = true; micDenied = false; micBlocked = false
            }
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }

    BackHandler(enabled = pager.currentPage > 0) { goTo(pager.currentPage - 1) }

    // 要下模型时把默认一起下的（旁听/耳机同传的声纹模型）也算进清单和大小；必需的都有了就不为它拦着
    // E9：快速档先下最小的一套就能用，抗噪识别、成人微调翻译、朗读这些大件进对话页后在后台（Wi‑Fi 下）接着下
    val later = remember(myLang, partnerLang) { controller.missingLater() }
    val missing = remember(myLang, partnerLang) {
        controller.missingPacks().let { m -> if (m.isEmpty()) m else m + controller.missingExtras().filterNot { e -> later.any { it.id == e.id } } }
    }
    // 别的常用语言要补下的（这对之外的），只显示合计，选完后台排队下
    val others = remember(myLang, partnerLang, common) {
        val pairIds = (controller.pairAllPacks() + missing).map { it.id }.toSet()
        com.offlinetranslator.app.model.LanguagePacks.forLangs(
            (common + myLang + partnerLang).distinct(), settings.qualityTier, settings.mtModelUrl, settings.listenDiarize, controller.models::isInstalled,
        ).filter { it.id !in pairIds && !controller.models.isInstalled(it) }
    }
    fun toggle(l: Lang) {
        if (l == Lang.EN && l in common) EnVariant.list(false)   // 英语拿掉时“英语（印度）”一起拿掉
        val next = if (l in common) common - l else Lang.entries.filter { it in common || it == l }
        common = next
        val (m, p) = com.offlinetranslator.app.model.LanguagePacks.fixPair(next, myLang, partnerLang)
        myLang = m; partnerLang = p
        settings.myLang = myLang; settings.partnerLang = partnerLang
    }

    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            // 顶部：上一步 / 跳过
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = pager.currentPage > 0,
                        enter = fadeIn(tween(AppMotion.ENTER_MS)),
                        exit = fadeOut(tween(AppMotion.EXIT_MS)),
                    ) {
                        IconButton(onClick = { goTo(pager.currentPage - 1) }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("上一步"), tint = AppColors.Text)
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                androidx.compose.animation.AnimatedVisibility(
                    visible = pager.currentPage < PAGE_MODELS,
                    enter = fadeIn(tween(AppMotion.ENTER_MS)),
                    exit = fadeOut(tween(AppMotion.EXIT_MS)),
                ) {
                    TextButton(onClick = { goTo(PAGE_MODELS) }) {
                        Text(tr("跳过"), color = AppColors.TextDim, fontSize = AppType.body)
                    }
                }
            }

            HorizontalPager(
                state = pager,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                beyondViewportPageCount = 1,
            ) { page ->
                // 翻页时内容轻微淡出、缩小，比生硬平移更有层次
                val offset = abs((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        alpha = 1f - offset * 0.6f
                        val s = 1f - offset * 0.06f
                        scaleX = s; scaleY = s
                    },
                ) {
                    when (page) {
                        PAGE_WELCOME -> WelcomePage()
                        PAGE_LANGS -> LanguagePage(
                            common = common,
                            onToggle = ::toggle,
                            myLang = myLang,
                            partnerLang = partnerLang,
                            onMyLang = { l ->
                                if (l == partnerLang) partnerLang = myLang
                                myLang = l
                                settings.myLang = myLang; settings.partnerLang = partnerLang
                            },
                            onPartnerLang = { l ->
                                if (l == myLang) myLang = partnerLang
                                partnerLang = l
                                settings.myLang = myLang; settings.partnerLang = partnerLang
                            },
                            onSwap = {
                                val t = myLang; myLang = partnerLang; partnerLang = t
                                settings.myLang = myLang; settings.partnerLang = partnerLang
                            },
                        )
                        PAGE_MIC -> MicPage(
                            granted = micGranted,
                            denied = micDenied,
                        )
                        else -> ModelsPage(
                            myLang = myLang,
                            partnerLang = partnerLang,
                            missing = missing.map { it.title to it.approxMb },
                            laterMb = later.sumOf { it.approxMb },
                            otherLangs = (common - myLang - partnerLang).size,
                            otherMb = others.sumOf { it.approxMb },
                            freeBytes = remember { runCatching { context.filesDir.usableSpace }.getOrDefault(0L) },
                        )
                    }
                }
            }

            // 底部：页码点 + 主按钮
            Column(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 16.dp, top = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PageDots(current = pager.currentPage, count = PAGE_COUNT)
                Spacer(Modifier.height(20.dp))

                val page = pager.currentPage
                val primaryLabel = when (page) {
                    PAGE_WELCOME -> tr("开始设置")
                    PAGE_LANGS -> if (common.size < 2) tr("至少选两种语言") else tr("下一步")
                    PAGE_MIC -> if (micGranted) tr("下一步") else if (micBlocked) tr("去系统设置开启") else tr("允许使用麦克风")
                    else -> if (missing.isEmpty()) tr("已就绪，开始使用") else tr("开始下载 · {0}", formatSize(missing.sumOf { it.approxMb }))
                }
                Button(
                    onClick = {
                        when (page) {
                            PAGE_MIC -> when {
                                micGranted -> goTo(PAGE_MODELS)
                                micBlocked -> context.openAppSettings()
                                else -> { micAskedAt[0] = android.os.SystemClock.elapsedRealtime(); micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
                            }
                            PAGE_MODELS -> finish()
                            else -> goTo(page + 1)
                        }
                    },
                    enabled = page != PAGE_LANGS || common.size >= 2,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.Me, contentColor = Color.White),
                ) {
                    AnimatedContent(
                        targetState = primaryLabel,
                        transitionSpec = {
                            fadeIn(tween(AppMotion.ENTER_MS)) togetherWith fadeOut(tween(AppMotion.EXIT_MS))
                        },
                        label = "primary",
                    ) { label ->
                        Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // 次要操作占固定高度，避免翻页时主按钮上下跳动
                Box(Modifier.fillMaxWidth().heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                    when {
                        page == PAGE_MIC && !micGranted -> TextButton(onClick = { goTo(PAGE_MODELS) }) {
                            Text(tr("暂不允许"), color = AppColors.TextDim, fontSize = AppType.body)
                        }
                        page == PAGE_MODELS && (missing.isNotEmpty() || others.isNotEmpty()) -> Text(
                            if (missing.isNotEmpty()) tr("连着 Wi-Fi 会自动在后台下载，下完即可完全离线使用") else tr("其他常用语言的模型会在连着 Wi-Fi 时自动在后台下载"),
                            color = AppColors.TextDim, fontSize = AppType.caption, textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

// ───────────────────────────── 各页 ─────────────────────────────

@Composable
private fun WelcomePage() {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BridgeIllustration(Modifier.size(width = 260.dp, height = 200.dp))
        Spacer(Modifier.height(40.dp))
        Text(
            tr("不联网\n也能对话翻译"),
            fontSize = 28.sp, fontWeight = FontWeight.Bold, color = AppColors.Text,
            textAlign = TextAlign.Center, lineHeight = 36.sp,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            tr("语音不离开手机"),
            fontSize = 18.sp, color = AppColors.TextDim, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FeatureChip(Icons.Rounded.CloudOff, tr("离线可用"), Modifier.weight(1f, fill = false))
            FeatureChip(Icons.Rounded.Lock, tr("本机处理"), Modifier.weight(1f, fill = false))
        }
    }
}

@Composable
private fun FeatureChip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(CircleShape).background(AppColors.SurfaceHigh).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = AppColors.TextDim, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        FitText(text, fontSize = AppType.caption, color = AppColors.TextDim, minScale = 0.7f)   // 一行，和中文一样
    }
}

@Composable
private fun LanguagePage(
    common: List<Lang>,
    onToggle: (Lang) -> Unit,
    myLang: Lang,
    partnerLang: Lang,
    onMyLang: (Lang) -> Unit,
    onPartnerLang: (Lang) -> Unit,
    onSwap: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        PageTitle(tr("你常用哪些语言？"), tr("可多选，选好的语言会自动下载离线模型；之后可在“设置 → 语言管理”里增删"))
        Spacer(Modifier.height(24.dp))
        LangGrid(selected = common.toSet(), accent = AppColors.Me, multi = true, onPick = onToggle,
            enIndian = EnVariant.listed.value,
            onEnIndian = {
                // R115 “英语（印度）”：和英语共用模型，勾它时英语也算常用
                val on = !EnVariant.listed.value
                EnVariant.list(on)
                if (on && Lang.EN !in common) onToggle(Lang.EN)
            })

        Spacer(Modifier.height(24.dp))
        if (common.size < 2) {
            Text(tr("至少再选一种语言：一种你说的，一种对方说的"), fontSize = AppType.body, color = AppColors.Warning)
        } else {
            SectionLabel(tr("先用哪两种对话"), AppColors.Text)
            Spacer(Modifier.height(4.dp))
            Text(tr("之后可在对话页随时切换"), fontSize = AppType.caption, color = AppColors.TextDim)
            Spacer(Modifier.height(12.dp))
            PairChips(tr("我说"), common, myLang, AppColors.Me, onMyLang)
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(AppColors.SurfaceHigh)
                        .clickable(role = Role.Button, onClick = onSwap)
                        .semantics { contentDescription = tr("互换语言") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.SwapVert, null, tint = AppColors.Text)
                }
            }
            PairChips(tr("对方说"), common, partnerLang, AppColors.Partner, onPartnerLang)
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** “这次对话”选一种：只在勾选的常用语言里选，横排小圆角块，放不下可左右滑 */
@Composable
private fun PairChips(caption: String, langs: List<Lang>, selected: Lang, accent: Color, onPick: (Lang) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
        Spacer(Modifier.width(8.dp))
        Text(caption, fontSize = AppType.body, fontWeight = FontWeight.SemiBold, color = AppColors.Text, modifier = Modifier.width(64.dp))
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            langs.forEach { l ->
                val on = l == selected
                val shape = RoundedCornerShape(50)
                Box(
                    Modifier.heightIn(min = 40.dp).clip(shape)
                        .background(if (on) accent.copy(alpha = 0.14f) else AppColors.Surface)
                        .border(BorderStroke(if (on) 2.dp else 1.dp, if (on) accent else AppColors.SurfaceHigh), shape)
                        .clickable(role = Role.RadioButton) { onPick(l) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    FitText(shortLangName(l.label), fontSize = AppType.body, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (on) accent else AppColors.Text, minScale = 0.65f)
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = AppType.body, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
    }
}

@Composable
private fun LangGrid(
    selected: Set<Lang>, accent: Color, multi: Boolean = false, onPick: (Lang) -> Unit,
    enIndian: Boolean = false, onEnIndian: (() -> Unit)? = null,
) {
    androidx.compose.foundation.layout.BoxWithConstraints {
    // 系统字体很大时一行两个，不然“越南语”只剩“越南”；同一行的格子一样高
    val cols = if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.4f) 2 else 3
    // R115：“英语（印度）”紧跟在英语后面单独一格（null = 那一格）
    val cells: List<Lang?> = Lang.entries.flatMap { if (it == Lang.EN && onEnIndian != null) listOf(it, null) else listOf(it) }
    // 整张表的字一样大（12-31：以前每格各缩各的，“Chinese”大“Vietnamese”小，参差不齐）：
    // 按最长的一个词放得下的倍数统一缩小（最少 0.75 倍）；几个词的名字在空格处折成两行，词不从中间拆
    val textW = (maxWidth - 10.dp * (cols - 1)) / cols - 20.dp - 12.dp
    val (nameSize, nativeSize) = langGridSizes(cells, textW)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        cells.chunked(cols).forEach { row ->
            Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { lang ->
                    if (lang == null) LangCard(Lang.EN, enIndian && Lang.EN in selected, accent, Modifier.weight(1f).fillMaxHeight(), multi, variant = true, nameSize = nameSize, nativeSize = nativeSize) { onEnIndian?.invoke() }
                    else LangCard(lang, lang in selected, accent, Modifier.weight(1f).fillMaxHeight(), multi, nameSize = nameSize, nativeSize = nativeSize) { onPick(lang) }
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    }
}

/** 语言表统一字号：名字 16sp、本地名 caption，按最长的词放得下的倍数统一缩（最少 0.75 倍，个别更长的那格自己再缩） */
@Composable
private fun langGridSizes(cells: List<Lang?>, textW: androidx.compose.ui.unit.Dp): Pair<androidx.compose.ui.unit.TextUnit, androidx.compose.ui.unit.TextUnit> {
    val m = androidx.compose.ui.text.rememberTextMeasurer()
    val d = androidx.compose.ui.platform.LocalDensity.current
    val base = androidx.compose.material3.LocalTextStyle.current
    val ui = com.offlinetranslator.app.i18n.L10n.lang
    return remember(cells, textW, d, base, ui) {
        val avail = with(d) { textW.toPx() }.coerceAtLeast(1f)
        // 按最长的“单词”算：多个词的名字（English (India)）可以在空格处折行，但一个词绝不能从中间拆开（“Vietname/se”）
        fun scaleFor(texts: List<String>, size: androidx.compose.ui.unit.TextUnit, w: FontWeight?): Float {
            val widest = texts.flatMap { it.split(' ') }.filter { it.isNotBlank() }
                .maxOf { m.measure(it, base.copy(fontSize = size, fontWeight = w), maxLines = 1).size.width }
            return (avail / widest.coerceAtLeast(1)).coerceIn(0.75f, 1f)
        }
        val names = cells.map { if (it == null) shortLangName(EnVariant.label()) else shortLangName(it.label) }
        val natives = cells.map { if (it == null) EnVariant.NATIVE else it.nativeName }
        (16.sp * scaleFor(names, 16.sp, FontWeight.SemiBold)) to (AppType.caption * scaleFor(natives, AppType.caption, null))
    }
}

@Composable
private fun LangCard(
    lang: Lang, selected: Boolean, accent: Color, modifier: Modifier, multi: Boolean = false, variant: Boolean = false,
    nameSize: androidx.compose.ui.unit.TextUnit = 16.sp, nativeSize: androidx.compose.ui.unit.TextUnit = AppType.caption,
    onClick: () -> Unit,
) {
    val name = if (variant) EnVariant.label() else lang.label
    val native = if (variant) EnVariant.NATIVE else lang.nativeName
    val bg by animateColorAsState(
        if (selected) accent.copy(alpha = 0.12f) else AppColors.Surface, tween(AppMotion.ENTER_MS), label = "bg",
    )
    val border by animateColorAsState(
        if (selected) accent else AppColors.SurfaceHigh, tween(AppMotion.ENTER_MS), label = "border",
    )
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier.heightIn(min = 72.dp).clip(shape).background(bg)
            .border(BorderStroke(if (selected) 2.dp else 1.dp, border), shape)
            .clickable(role = if (multi) Role.Checkbox else Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
    ) {
        // 12-31 用户：外语界面排版和中文不一致——以前长语言名被拆成“Japane/e”“Vietnam/ese”、卡片高矮不齐、
        // 名字被右上角对勾盖住。现在整张表统一缩小字号、个别还放不下的折两行；右边给对勾留位
        // 对勾挪到右上角的边距里（不再给它整列留 14dp），字能用的宽度多了，不用缩那么小
        Column(Modifier.align(Alignment.CenterStart).padding(end = 6.dp)) {
            // 字号整张表统一（nameSize/nativeSize），这里不再各自缩小，放不下就折成两行
            FitText(
                shortLangName(name), fontSize = nameSize, fontWeight = FontWeight.SemiBold,
                // 统一字号估得不准时（字体、边框）这一格再自己缩一点，也不把词拆开
                color = if (selected) accent else AppColors.Text, minScale = 0.8f, wrapLines = 2,
            )
            if (native != name) {
                Spacer(Modifier.height(2.dp))
                FitText(native, fontSize = nativeSize, color = AppColors.TextDim, minScale = 0.8f, wrapLines = 2)
            }
        }
        if (selected) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-6).dp).size(16.dp).clip(CircleShape).background(accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(11.dp))
            }
        }
    }
}

@Composable
private fun MicPage(granted: Boolean, denied: Boolean) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val tint by animateColorAsState(if (granted) AppColors.Success else AppColors.Me, tween(AppMotion.ENTER_MS), label = "mic")
        Box(
            Modifier.size(120.dp).clip(CircleShape).background(tint.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(80.dp).clip(CircleShape).background(tint),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = granted,
                    transitionSpec = { fadeIn(tween(AppMotion.ENTER_MS)) togetherWith fadeOut(tween(AppMotion.EXIT_MS)) },
                    label = "micIcon",
                ) { ok ->
                    Icon(
                        if (ok) Icons.Rounded.Check else Icons.Rounded.Mic, null,
                        tint = Color.White, modifier = Modifier.size(40.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(36.dp))
        Text(
            if (granted) tr("麦克风已允许") else tr("需要使用麦克风"),
            fontSize = 24.sp, fontWeight = FontWeight.Bold, color = AppColors.Text, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            tr("只用于实时识别你们说的话"),
            fontSize = AppType.source, color = AppColors.TextDim, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AppColors.Surface)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PromiseRow(tr("录音只留在本机"))
            PromiseRow(tr("不会自动上传"))
            PromiseRow(tr("识别全程在手机上完成"))
        }
        if (denied && !granted) {
            Spacer(Modifier.height(16.dp))
            Text(
                tr("没有麦克风权限将无法语音翻译，可稍后在系统设置中开启"),
                fontSize = AppType.caption, color = AppColors.Warning, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun PromiseRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.CheckCircle, null, tint = AppColors.Success, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = AppType.body, color = AppColors.Text)
    }
}

@Composable
private fun ModelsPage(myLang: Lang, partnerLang: Lang, missing: List<Pair<String, Int>>, laterMb: Int, otherLangs: Int, otherMb: Int, freeBytes: Long) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        val total = missing.sumOf { it.second }
        if (missing.isEmpty()) {
            PageTitle(tr("一切就绪"), tr("{0} ⇄ {1} 已可离线使用", myLang.label, partnerLang.label))
            if (otherMb > 0) {
                Spacer(Modifier.height(12.dp))
                HintRow(Icons.Rounded.Download, tr("另外 {0} 种常用语言约 {1}，连着 Wi-Fi 时在后台下载", otherLangs, formatSize(otherMb)), AppColors.TextDim)
            }
            Spacer(Modifier.height(48.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(120.dp).clip(CircleShape).background(AppColors.Success.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = AppColors.Success, modifier = Modifier.size(64.dp))
                }
            }
            return@Column
        }

        PageTitle(
            tr("下载离线模型"),
            tr("{0} ⇄ {1} 对话约 {2}，只需下载一次", myLang.label, partnerLang.label, formatSize(total)),
        )
        Spacer(Modifier.height(24.dp))

        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AppColors.Surface),
        ) {
            missing.forEachIndexed { i, (title, mb) ->
                if (i > 0) Box(Modifier.fillMaxWidth().padding(start = 56.dp).height(1.dp).background(AppColors.SurfaceHigh))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(AppColors.Me.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Download, null, tint = AppColors.Me, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(title, fontSize = AppType.body, color = AppColors.Text, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text(formatSize(mb), fontSize = AppType.body, color = AppColors.TextDim)
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(AppColors.SurfaceHigh))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("这两种合计"), fontSize = AppType.body, fontWeight = FontWeight.SemiBold, color = AppColors.Text, modifier = Modifier.weight(1f))
                Text(formatSize(total), fontSize = AppType.source, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
            }
        }

        Spacer(Modifier.height(16.dp))
        if (otherMb > 0) {
            HintRow(Icons.Rounded.Download, tr("另外 {0} 种常用语言约 {1}，这两种下完后接着在后台下", otherLangs, formatSize(otherMb)), AppColors.TextDim)
            Spacer(Modifier.height(8.dp))
        }
        val lowSpace = freeBytes > 0 && freeBytes < (total + otherMb) * 1024L * 1024L * 3 / 2
        HintRow(Icons.Rounded.Wifi, tr("建议连接 Wi-Fi 后下载"), AppColors.TextDim)
        if (laterMb > 0) {
            Spacer(Modifier.height(8.dp))
            HintRow(Icons.Rounded.Download, tr("下完就能开始对话；吵闹环境用的识别、朗读等另外 {0} 会在连上 Wi-Fi 后自动在后台下载", formatSize(laterMb)), AppColors.TextDim)
        }
        if (freeBytes > 0) {
            Spacer(Modifier.height(8.dp))
            HintRow(
                Icons.Rounded.Download,
                tr("手机剩余空间 {0}", formatSize((freeBytes / (1024L * 1024L)).toInt())) + if (lowSpace) tr("，可能不够") else "",
                if (lowSpace) AppColors.Warning else AppColors.TextDim,
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun HintRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color) {
    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = AppType.caption, color = color)
    }
}

@Composable
private fun PageTitle(title: String, subtitle: String) {
    Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = AppColors.Text, lineHeight = 34.sp)
    Spacer(Modifier.height(8.dp))
    Text(subtitle, fontSize = AppType.body, color = AppColors.TextDim, lineHeight = 20.sp)
}

// ───────────────────────────── 组件 ─────────────────────────────

@Composable
private fun PageDots(current: Int, count: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.semantics { contentDescription = tr("第 {0} 页，共 {1} 页", current + 1, count) },
    ) {
        repeat(count) { i ->
            val active = i == current
            val w by animateDpAsState(if (active) 22.dp else 6.dp, tween(AppMotion.ENTER_MS), label = "dotW")
            val c by animateColorAsState(
                if (active) AppColors.Me else AppColors.TextDim.copy(alpha = 0.3f), tween(AppMotion.ENTER_MS), label = "dotC",
            )
            Box(Modifier.height(6.dp).width(w).clip(CircleShape).background(c))
        }
    }
}

/**
 * 欢迎插画：两个交叠的对话气泡（我方蓝、对方橙），中间一道拱桥把两边连起来。
 * 首次出现时用 300ms 的缩放淡入。
 */
@Composable
private fun BridgeIllustration(modifier: Modifier = Modifier) {
    val me = AppColors.Me
    val partner = AppColors.Partner
    val bg = AppColors.Background
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(300, easing = FastOutSlowInEasing)) }

    Canvas(
        modifier.graphicsLayer {
            alpha = progress.value
            val s = 0.92f + 0.08f * progress.value
            scaleX = s; scaleY = s
        },
    ) {
        val w = size.width
        val h = size.height
        val bw = w * 0.58f
        val bh = h * 0.56f
        val r = bh * 0.32f

        // 柔和的底光
        drawCircle(me.copy(alpha = 0.08f), radius = w * 0.46f, center = Offset(w * 0.42f, h * 0.52f))
        drawCircle(partner.copy(alpha = 0.08f), radius = w * 0.40f, center = Offset(w * 0.60f, h * 0.48f))

        // 左：我方气泡（尾巴朝左下）
        val leftTop = Offset(w * 0.02f, h * 0.30f)
        drawBubble(leftTop, Size(bw, bh), r, me, tailLeft = true)
        // 右：对方气泡（尾巴朝右下），半透明叠在上面，交叠处呈混色
        val rightTop = Offset(w - bw - w * 0.02f, h * 0.08f)
        drawBubble(rightTop, Size(bw, bh), r, partner.copy(alpha = 0.92f), tailLeft = false)

        // 桥：拱 + 桥面 + 吊索，白色线条贯穿两个气泡
        val stroke = h * 0.028f
        val deckY = h * 0.60f
        val x0 = w * 0.16f
        val x1 = w * 0.84f
        val arcTop = h * 0.30f
        val arc = Path().apply {
            moveTo(x0, deckY)
            quadraticTo((x0 + x1) / 2f, arcTop - (deckY - arcTop) * 0.9f, x1, deckY)
        }
        val line = Color.White.copy(alpha = 0.95f)
        drawPath(arc, line, style = Stroke(width = stroke, cap = StrokeCap.Round))
        drawLine(line, Offset(x0 - w * 0.04f, deckY), Offset(x1 + w * 0.04f, deckY), strokeWidth = stroke, cap = StrokeCap.Round)
        // 吊索：按二次贝塞尔求拱上的点
        val ctrlY = arcTop - (deckY - arcTop) * 0.9f
        for (i in 1..5) {
            val t = i / 6f
            val x = (1 - t) * (1 - t) * x0 + 2 * (1 - t) * t * ((x0 + x1) / 2f) + t * t * x1
            val y = (1 - t) * (1 - t) * deckY + 2 * (1 - t) * t * ctrlY + t * t * deckY
            drawLine(line.copy(alpha = 0.7f), Offset(x, y), Offset(x, deckY), strokeWidth = stroke * 0.55f, cap = StrokeCap.Round)
        }
        // 两端的小圆点代表两个人
        drawCircle(bg, radius = stroke * 1.6f, center = Offset(x0 - w * 0.04f, deckY))
        drawCircle(line, radius = stroke * 1.1f, center = Offset(x0 - w * 0.04f, deckY))
        drawCircle(bg, radius = stroke * 1.6f, center = Offset(x1 + w * 0.04f, deckY))
        drawCircle(line, radius = stroke * 1.1f, center = Offset(x1 + w * 0.04f, deckY))
    }
}

private fun DrawScope.drawBubble(topLeft: Offset, size: Size, radius: Float, color: Color, tailLeft: Boolean) {
    drawRoundRect(color, topLeft, size, CornerRadius(radius, radius))
    val tw = size.width * 0.16f
    val th = size.height * 0.26f
    val bottom = topLeft.y + size.height
    val tail = Path().apply {
        if (tailLeft) {
            val x = topLeft.x + size.width * 0.18f
            moveTo(x, bottom - 1f)
            lineTo(x + tw, bottom - 1f)
            lineTo(x - tw * 0.35f, bottom + th)
        } else {
            val x = topLeft.x + size.width * 0.82f
            moveTo(x, bottom - 1f)
            lineTo(x - tw, bottom - 1f)
            lineTo(x + tw * 0.35f, bottom + th)
        }
        close()
    }
    drawPath(tail, color)
}

// ───────────────────────────── 工具 ─────────────────────────────

private fun formatSize(mb: Int): String =
    if (mb >= 1024) String.format(Locale.US, "%.1f GB", mb / 1024f) else "$mb MB"

private fun Context.hasMic(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun Context.openAppSettings() {
    runCatching {
        startActivity(
            Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
