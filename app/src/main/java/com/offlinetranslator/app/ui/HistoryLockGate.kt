package com.offlinetranslator.app.ui

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.offlinetranslator.app.core.IntimatePrivacy
import com.offlinetranslator.app.i18n.tr

/**
 * 记录页上锁（M6，用户 12-27 同意）：[locked] 为真且手机设了锁屏时，先验证指纹/面容或锁屏密码再显示 [content]。
 * 一进来就自动弹验证框；取消了留在这页，点“解锁”再弹。App 退到后台后重新上锁（MainActivity.onStop）。
 * 安卓 9 以下没有系统验证框，交给 [legacyConfirm]（MainActivity 用 KeyguardManager 的确认锁屏页）。
 */
@Composable
fun HistoryLockGate(locked: Boolean, onBack: () -> Unit, legacyConfirm: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val unlocked by IntimatePrivacy.unlocked.collectAsState()
    if (!locked || unlocked || !IntimatePrivacy.deviceSecure(context)) {
        content()
        return
    }
    val title = tr("验证后查看对话记录")
    val sub = tr("用指纹、面容或锁屏密码")
    val ask = {
        val act = context as? Activity
        if (act != null && !IntimatePrivacy.prompt(act, title, sub, onOk = {}, onFail = {})) legacyConfirm()
    }
    LaunchedEffect(Unit) { ask() }
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.Lock, null, tint = AppColors.Primary, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(16.dp))
        Text(tr("对话记录已上锁"), color = AppColors.Text, fontSize = AppType.source)
        Spacer(Modifier.height(8.dp))
        Text(tr("可在设置的“翻译”里关掉“记录页上锁”"), color = AppColors.TextDim, fontSize = AppType.caption, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Button(onClick = { ask() }) { FitText(tr("解锁")) }
        TextButton(onClick = onBack) { FitText(tr("返回"), color = AppColors.TextDim) }
    }
}
