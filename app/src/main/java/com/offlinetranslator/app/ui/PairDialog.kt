package com.offlinetranslator.app.ui

import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.i18n.tr
import com.offlinetranslator.app.pair.PairHub
import com.offlinetranslator.app.pair.PairNet
import com.offlinetranslator.app.pair.PairPage
import kotlinx.coroutines.delay

/**
 * 双机对话（R105）：对方用手机相机扫码就能看对话，每句都是他自己的语言在前。
 *
 * 用户要求“减少选择、要有默认、连上即用”：
 * - 打开就开始，不问用哪种方式：这台连着 Wi-Fi → 一个码（对方连同一个 Wi-Fi）；没连 → 自动开临时热点、两个码；
 * - 对方一连上这个框自己收起，回到对话页照常说；
 * - 只有连不上时才出提示和“改用热点”。
 */
@Composable
fun PairDialog(controller: ConversationController, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val st by PairHub.state.collectAsState()
    if (st.joined) { JoinedDialog(st, onDismiss); return }
    // 用热点：这台没连 Wi-Fi 时默认用；连着 Wi-Fi 但对方连不上时，用户点“改用热点”
    var wantHotspot by rememberSaveable { mutableStateOf(!PairNet.onWifi(ctx) || PairNet.hotspotOn) }
    var denied by remember { mutableStateOf(false) }
    val askPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.all { it }) PairHub.startHotspot(ctx) else denied = true
    }

    LaunchedEffect(Unit) { PairHub.start(ctx, controller) }
    LaunchedEffect(wantHotspot) {
        if (wantHotspot && st.hotspot == null && !st.startingHotspot) {
            val need = PairNet.hotspotPermissions()
            if (need.all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }) PairHub.startHotspot(ctx)
            else askPerm.launch(need)
        }
    }
    // 连上了：稍停一下让用户看到“已连接”，然后自己收起
    var sawPeers by remember { mutableStateOf(st.peers) }
    LaunchedEffect(st.peers) {
        if (st.peers > sawPeers) { delay(900); onDismiss() }
        sawPeers = st.peers
    }
    // 等了 25 秒还没人连上，才给“连不上怎么办”
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(st.url, st.hotspot) { slow = false; delay(25_000); slow = true }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(20.dp).widthIn(max = 420.dp).fillMaxWidth()
                .clip(RoundedCornerShape(24.dp)).background(AppColors.Surface)
                .verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(tr("双机对话"), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
            Spacer(Modifier.height(4.dp))
            Text(tr("对方用手机相机扫码，就能在他手机上看到每句话，他的语言在前"),
                fontSize = AppType.body, color = AppColors.TextDim, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))

            val hot = st.hotspot
            when {
                st.error != null && st.error != "hotspot" -> Text(tr("没能开启，请再试一次"), color = AppColors.Danger, fontSize = AppType.body)
                wantHotspot && hot == null -> {
                    if (denied || st.error == "hotspot") {
                        Text(
                            if (denied) tr("没有权限开热点。请让对方和你连同一个 Wi-Fi，或在系统设置里打开个人热点后再试")
                            else tr("这台手机现在开不了临时热点（可能已经开着个人热点）。请让对方和你连同一个 Wi-Fi，或连你的个人热点"),
                            fontSize = AppType.body, color = AppColors.Warning, textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(12.dp))
                        st.url?.let { QrBlock(null, it) }
                    } else {
                        CircularProgressIndicator(Modifier.size(36.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(tr("正在开热点…"), fontSize = AppType.body, color = AppColors.TextDim)
                    }
                }
                wantHotspot && hot != null -> {
                    QrBlock(tr("① 扫码连上我的热点"), hot.qr)
                    Text(tr("热点 {0}  密码 {1}", hot.ssid, hot.pass), fontSize = AppType.caption, color = AppColors.TextDim)
                    Spacer(Modifier.height(16.dp))
                    st.url?.let { QrBlock(tr("② 再扫这个码打开对话"), it) }
                        ?: Text(tr("正在准备…"), fontSize = AppType.body, color = AppColors.TextDim)
                }
                st.url != null -> {
                    QrBlock(tr("对方和你连同一个 Wi-Fi，扫这个码"), st.url!!)
                }
                else -> Text(tr("正在准备…"), fontSize = AppType.body, color = AppColors.TextDim)
            }

            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(if (st.peers > 0) AppColors.Success else AppColors.Warning))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (st.peers > 0) tr("已连接 {0} 台手机", st.peers) else tr("等对方扫码…"),
                    fontSize = AppType.body, color = AppColors.Text,
                )
            }

            if (slow && st.peers == 0) {
                Spacer(Modifier.height(12.dp))
                Text(
                    if (wantHotspot) tr("对方打不开页面：他手机提示“此网络无法上网”时选“保持连接”，或先关掉他的移动数据再扫第二个码")
                    else tr("对方打不开页面：确认他连的是同一个 Wi-Fi；有些酒店、商场的 Wi-Fi 不让手机互相连，可以改用我的热点"),
                    fontSize = AppType.caption, color = AppColors.TextDim, textAlign = TextAlign.Center,
                )
                if (!wantHotspot) TextButton(onClick = { wantHotspot = true }) { FitText(tr("改用我的热点")) }
            }

            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { PairHub.stop(); onDismiss() }) { FitText(tr("结束双机对话"), color = AppColors.Danger) }
                TextButton(onClick = onDismiss) { FitText(tr("收起")) }
            }
        }
    }
}

/**
 * 别人页面上点了“用 App 说话”跳进来：先问一句再连（链接谁都能做，不能一点就连上、改语言、被念话）。
 * 连上后两边语言临时按对方手机的来，结束双机对话时改回原来的；只传连上之后说的话。
 */
@Composable
fun PairJoinConfirm(controller: ConversationController, onJoined: () -> Unit) {
    val pending by PairHub.pendingJoin.collectAsState()
    val p = pending ?: return
    val ctx = LocalContext.current
    Dialog(onDismissRequest = { PairHub.dismissJoin() }) {
        Column(
            Modifier.clip(RoundedCornerShape(24.dp)).background(AppColors.Surface).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(tr("连接对方手机？"), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
            Spacer(Modifier.height(12.dp))
            Text(tr("和 {0} 上的双机对话连起来：你说的话会显示在对方手机上，对方说的显示在这里。", p.first.substringBefore(':')),
                fontSize = AppType.body, color = AppColors.Text, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(tr("连上后两边语言按对方手机设置，结束后改回来；只传连上之后说的话。"),
                fontSize = AppType.caption, color = AppColors.TextDim, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { PairHub.dismissJoin() }) { FitText(tr("取消")) }
                TextButton(onClick = { PairHub.join(ctx, controller, p.first, p.second); onJoined() }) {
                    Text(tr("连接"), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** 这台是扫码连过去的“对方”：只显示连接状态和结束 */
@Composable
private fun JoinedDialog(st: PairHub.State, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.clip(RoundedCornerShape(24.dp)).background(AppColors.Surface).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(tr("双机对话"), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(if (st.joinedUp) AppColors.Success else AppColors.Warning))
                Spacer(Modifier.width(8.dp))
                Text(if (st.joinedUp) tr("已连上对方手机") else tr("正在连对方手机…"), fontSize = AppType.body, color = AppColors.Text)
            }
            Spacer(Modifier.height(8.dp))
            Text(tr("按住你语言的按钮说，对方手机上会出他的语言"), fontSize = AppType.caption, color = AppColors.TextDim, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { PairHub.leave(); onDismiss() }) { FitText(tr("结束双机对话"), color = AppColors.Danger) }
                TextButton(onClick = onDismiss) { FitText(tr("收起")) }
            }
        }
    }
}

@Composable
private fun QrBlock(title: String?, text: String) {
    val bmp = remember(text) { runCatching { PairPage.qr(text) }.getOrNull() }
    if (title != null) {
        Text(title, fontSize = AppType.source, color = AppColors.Text, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
    }
    if (bmp != null) {
        // 白底二维码：深色主题下也要白底，否则不少相机扫不出
        Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White).padding(6.dp)) {
            Image(bmp.asImageBitmap(), contentDescription = title, Modifier.size(220.dp), filterQuality = FilterQuality.None)
        }
    }
}

/** 对话页顶上的一条：双机对话开着时显示，点开再看二维码 */
@Composable
fun PairBanner(onClick: () -> Unit) {
    val st by PairHub.state.collectAsState()
    if (!st.running && !st.joined) return
    Row(
        Modifier.fillMaxWidth().background(AppColors.SurfaceHigh).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (st.peers > 0 || st.joinedUp) AppColors.Success else AppColors.Warning))
        Spacer(Modifier.width(8.dp))
        Text(
            if (st.joined) { if (st.joinedUp) tr("双机对话：已连上对方手机") else tr("双机对话：正在连对方手机…") }
            else if (st.peers > 0) tr("双机对话：已连接 {0} 台手机", st.peers)
            else if (st.everConnected) tr("双机对话：对方断开了，点这里再扫码") else tr("双机对话：等对方扫码，点这里看二维码"),
            fontSize = AppType.caption, color = AppColors.Text,
        )
    }
}
