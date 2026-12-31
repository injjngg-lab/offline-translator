package com.offlinetranslator.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.i18n.tr
import com.offlinetranslator.app.mt.UserWords

/** 识别、翻译用到的语言（印地/马来/阿拉伯暂停，R56；俄语 12-26 加入，R103） */
private val WORD_LANGS = listOf(Lang.ZH, Lang.EN, Lang.VI, Lang.TH, Lang.LO, Lang.JA, Lang.KO, Lang.RU, Lang.AR)

/**
 * 我的词表（R70）：自己加新词、人名、行话、热门说法的译法。默认原文 = 我的语言、翻成 = 对方语言，填两格就能存。
 */
@Composable
fun MyWordsDialog(context: android.content.Context, myLang: Lang, partnerLang: Lang, onDismiss: () -> Unit) {
    var words by remember { mutableStateOf(UserWords.all) }
    var blocked by remember { mutableStateOf(UserWords.blocked) }
    var adding by remember { mutableStateOf(words.isEmpty()) }
    var form by remember { mutableStateOf("") }
    var trText by remember { mutableStateOf("") }
    var asr by remember { mutableStateOf("") }
    var src by remember { mutableStateOf(myLang) }
    var to by remember { mutableStateOf(partnerLang) }
    var adult by remember { mutableStateOf(false) }
    var langMenu by remember { mutableStateOf<String?>(null) }   // "src" / "to"

    fun reset() { form = ""; trText = ""; asr = ""; adult = false }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.Surface,
        titleContentColor = AppColors.Text,
        textContentColor = AppColors.Text,
        title = { Text(tr("我的词表")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    tr("新词、人名、行话、热门说法翻不对或听不对时，在这里加上正确译法。识别和翻译都会用，只存在本机。"),
                    color = AppColors.TextDim, fontSize = AppType.caption,
                )
                Spacer(Modifier.height(12.dp))
                if (adding) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { langMenu = "src" }) { FitText(src.label) }
                        Text("→", color = AppColors.TextDim)
                        TextButton(onClick = { langMenu = "to" }) { FitText(to.label) }
                    }
                    OutlinedTextField(
                        value = form, onValueChange = { form = it.take(UserWords.MAX_LEN) }, singleLine = true,
                        label = { Text(tr("词语（{0}）", src.label)) }, modifier = Modifier.fillMaxWidth(),
                        shape = FieldShape, colors = appFieldColors(),
                    )
                    // 自带词表里已有这个词：给出现成译法，也可以停用（以后词表更新也不再用）
                    val typed = UserWords.clean(form)
                    val have = typed?.let { com.offlinetranslator.app.mt.NewWords.builtin(src.code, it) }
                    if (typed != null && have != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                tr("词表里已有：{0} → {1}", typed, have.tr[to.code] ?: have.tr.values.firstOrNull().orEmpty()),
                                Modifier.weight(1f), color = AppColors.TextDim, fontSize = AppType.caption,
                            )
                            TextButton(onClick = {
                                UserWords.block(context, src, typed); blocked = UserWords.blocked; reset()
                            }) { Text(tr("不再使用")) }
                        }
                    }
                    // D-009W：平时也常用的词加进来，每次出现都会照这个译法换，提醒一句，建议改成更长的说法
                    if (typed != null && have == null && UserWords.risky(typed, src)) {
                        Text(tr("这个词平时也常用，加了以后每次出现都会这样翻，可能弄错别的句子。写长一点更稳。"),
                            Modifier.fillMaxWidth(), color = AppColors.TextDim, fontSize = AppType.caption)
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = trText, onValueChange = { trText = it.take(UserWords.MAX_LEN) }, singleLine = true,
                        label = { Text(tr("翻成{0}的说法", to.label)) }, modifier = Modifier.fillMaxWidth(),
                        shape = FieldShape, colors = appFieldColors(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = asr, onValueChange = { asr = it.take(200) }, singleLine = true,
                        label = { Text(tr("常被听成（可不填，多个用逗号隔开）")) }, modifier = Modifier.fillMaxWidth(),
                        shape = FieldShape, colors = appFieldColors(),
                    )
                    Row(
                        Modifier.fillMaxWidth().clickable { adult = !adult }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(tr("只在亲密模式用"), Modifier.weight(1f), fontSize = AppType.body)
                        Switch(
                            checked = adult, onCheckedChange = { adult = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White, checkedTrackColor = AppColors.Primary, checkedBorderColor = AppColors.Primary,
                                uncheckedThumbColor = AppColors.TextDim, uncheckedTrackColor = AppColors.SurfaceHigh,
                            ),
                        )
                    }
                    val f = UserWords.clean(form)
                    val t = UserWords.clean(trText)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        if (words.isNotEmpty()) TextButton(onClick = { adding = false; reset() }) { FitText(tr("取消")) }
                        TextButton(
                            enabled = f != null && t != null && src != to,
                            onClick = {
                                UserWords.add(context, UserWords.Word(f!!, src, to, t!!, UserWords.splitAsr(asr), adult))
                                words = UserWords.all
                                reset()
                            },
                        ) { Text(tr("保存")) }
                    }
                } else {
                    TextButton(onClick = { adding = true }) { FitText(tr("＋ 添加词语")) }
                }
                if (words.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(tr("已添加 {0} 个", words.size), color = AppColors.TextDim, fontSize = AppType.caption)
                }
                words.asReversed().forEach { w ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${w.form} → ${w.tr}", fontSize = AppType.body)
                            val note = buildList {
                                add("${w.src.label} → ${w.to.label}")
                                if (w.asr.isNotEmpty()) add(tr("常被听成：{0}", w.asr.joinToString("、")))
                                if (w.adult) add(tr("只在亲密模式"))
                            }.joinToString(" · ")
                            Text(note, color = AppColors.TextDim, fontSize = AppType.caption)
                        }
                        IconButton(onClick = { UserWords.remove(context, w); words = UserWords.all; blocked = UserWords.blocked }) {
                            Icon(Icons.Outlined.DeleteOutline, tr("删除"), Modifier.size(20.dp), tint = AppColors.Danger)
                        }
                    }
                }
                if (blocked.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(tr("已停用 {0} 个（词表更新也不会再用）", blocked.size), color = AppColors.TextDim, fontSize = AppType.caption)
                }
                blocked.asReversed().forEach { b ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${b.form} · ${b.src.label}", Modifier.weight(1f), color = AppColors.TextDim, fontSize = AppType.body)
                        TextButton(onClick = { UserWords.unblock(context, b); blocked = UserWords.blocked }) { FitText(tr("恢复")) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { FitText(tr("完成")) } },
    )

    langMenu?.let { which ->
        AlertDialog(
            onDismissRequest = { langMenu = null },
            containerColor = AppColors.Surface,
            titleContentColor = AppColors.Text,
            textContentColor = AppColors.Text,
            title = { Text(if (which == "src") tr("词语是哪种语言") else tr("翻成哪种语言")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    WORD_LANGS.forEach { l ->
                        Text(
                            l.label,
                            Modifier.fillMaxWidth().clickable {
                                if (which == "src") { src = l; if (to == l) to = if (l == myLang) partnerLang else myLang } else to = l
                                langMenu = null
                            }.heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 12.dp),
                            color = if ((which == "src" && l == src) || (which == "to" && l == to)) AppColors.Primary else AppColors.Text,
                            fontSize = AppType.source,
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { langMenu = null }) { FitText(tr("关闭")) } },
        )
    }
}
