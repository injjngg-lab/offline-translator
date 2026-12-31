package com.offlinetranslator.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.i18n.tr
import java.text.BreakIterator
import java.util.Locale

/**
 * 点词查义（12-31 第 11 条）：长按气泡 → “查词义”，把原文和译文拆成一个个词，点哪个词就单独翻成另一种语言看意思，
 * 还能听这个词怎么念、看读音。拆词用系统自带的分词（泰文、老挝文、中文、日文都认得词边界），不用另加词典。
 */
object WordSplit {
    /** 把 [text] 拆成词（去掉标点、数字，同一个词只留一次，最多 [max] 个） */
    fun words(text: String, lang: Lang, max: Int = 40): List<String> {
        val it = BreakIterator.getWordInstance(Locale.forLanguageTag(lang.code))
        it.setText(text)
        val out = LinkedHashSet<String>()
        var start = it.first()
        var end = it.next()
        while (end != BreakIterator.DONE && out.size < max) {
            val w = text.substring(start, end).trim()
            if (w.any { c -> c.isLetter() }) out.add(w)
            start = end
            end = it.next()
        }
        return out.toList()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WordLookupDialog(
    source: String, from: Lang, translation: String, to: Lang,
    lookup: suspend (String, Lang, Lang) -> String,
    speak: (String, Lang) -> Unit,
    onDismiss: () -> Unit,
) {
    val trWords = remember(translation, to) { WordSplit.words(translation, to) }
    val srcWords = remember(source, from) { WordSplit.words(source, from) }
    var picked by remember { mutableStateOf<Pair<String, Lang>?>(null) }
    var meaning by remember { mutableStateOf<String?>(null) }
    var reading by remember { mutableStateOf<String?>(null) }
    val p = picked
    LaunchedEffect(p) {
        meaning = null; reading = null
        if (p == null) return@LaunchedEffect
        val other = if (p.second == to) from else to
        reading = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching { com.offlinetranslator.app.core.Romanize.of(p.first, p.second.code) }.getOrNull()
        }
        meaning = lookup(p.first, p.second, other).ifEmpty { tr("没查到") }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.Surface,
        titleContentColor = AppColors.Text,
        textContentColor = AppColors.Text,
        title = { Text(tr("查词义")) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(tr("点一个词看意思"), fontSize = AppType.caption, color = AppColors.TextDim)
                if (p != null) {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(AppColors.Background)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.first, Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = AppColors.Text)
                            IconButton(onClick = { speak(p.first, p.second) }) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, tr("朗读"), tint = AppColors.Primary)
                            }
                        }
                        reading?.let { Text(it, fontSize = AppType.caption, color = AppColors.TextDim) }
                        Spacer(Modifier.height(4.dp))
                        Text(meaning ?: tr("正在查…"), fontSize = AppType.body, color = if (meaning == null) AppColors.TextDim else AppColors.Text)
                    }
                }
                listOf(trWords to to, srcWords to from).filter { it.first.isNotEmpty() }.forEach { (ws, lang) ->
                    Spacer(Modifier.height(10.dp))
                    Text(if (lang == to) tr("译文") else tr("原文"), fontSize = AppType.caption, color = AppColors.TextDim)
                    Spacer(Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ws.forEach { w ->
                            val sel = p?.first == w && p.second == lang
                            Text(
                                w,
                                Modifier.clip(RoundedCornerShape(14.dp))
                                    .background(if (sel) AppColors.Primary.copy(alpha = 0.18f) else AppColors.Background)
                                    .clickable { picked = w to lang }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                fontSize = AppType.body, color = if (sel) AppColors.Primary else AppColors.Text,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("关闭")) } },
    )
}
