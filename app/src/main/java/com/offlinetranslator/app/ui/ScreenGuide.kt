package com.offlinetranslator.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinetranslator.app.i18n.tr

/**
 * 屏幕翻译第一次打开时的引导（R121）：要在系统设置里打开本 App 的无障碍开关。
 * 三步写清楚，按钮直接带到对应的系统页面；打开后自动开始，不用再回来点。
 */
@Composable
fun ScreenGuide(onOpenSettings: () -> Unit, onOpenAppInfo: () -> Unit, onCancel: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(AppColors.Background).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(tr("屏幕翻译"), color = AppColors.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(
            tr("在别的 App 里看菜单、文件时，外文上直接盖一层译文，滑动时跟着走，点击和滑动照常。全部在手机上离线处理，不上传。"),
            color = AppColors.TextDim, fontSize = AppType.body,
        )
        Step("1", tr("点下面“去打开”，在列表里找到“屏幕翻译”（可能在“已下载的应用”里），把开关打开。"))
        Step("2", tr("如果开关是灰的、点不动：点“应用信息”，再点右上角 ⋮ →“允许受限设置”，然后回来重新打开。"))
        Step("3", tr("小米等手机建议在应用信息里把省电策略设成“无限制”，免得被系统关掉。"))
        Text(
            tr("打开后会自动开始：屏幕右边出现蓝色小按钮，点“译”暂停或继续，按住可以拖到不碍事的地方，点 × 关掉。通知栏和下拉快捷开关里也能暂停、开关。屏幕上一阵子没有外文时会自动歇着省电。"),
            color = AppColors.TextDim, fontSize = AppType.caption,
        )
        Spacer(Modifier.height(4.dp))
        Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) { Text(tr("去打开")) }
        OutlinedButton(onClick = onOpenAppInfo, modifier = Modifier.fillMaxWidth()) { Text(tr("应用信息")) }
        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text(tr("取消")) }
    }
}

@Composable
private fun Step(n: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            n, color = AppColors.Background, fontSize = AppType.body, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(AppColors.Primary).padding(horizontal = 9.dp, vertical = 2.dp),
        )
        Text(text, color = AppColors.Text, fontSize = AppType.body)
    }
}
