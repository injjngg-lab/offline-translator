package com.offlinetranslator.app.media

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.offlinetranslator.app.TranslatorApp
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.i18n.tr
import com.offlinetranslator.app.model.ModelCatalog

/**
 * 字幕“视频里说的语言”（用户 12-22：“还加个自己可选择语言点选项”）：
 * 默认自动（在对方语言和我的语言之间每句判断，同对话页自动模式）；也可以直接指定一种（看别的语言的视频不用回对话页改）。
 * 字幕开着时改，马上生效。
 */
object CaptionLang {
    /** 指定的语言；null = 自动 */
    fun fixed(ctx: Context): Lang? =
        Lang.fromCode(ctx.getSharedPreferences(CaptionOverlay.PREFS, Context.MODE_PRIVATE).getString(CaptionOverlay.KEY_SRC_LANG, ""))

    fun set(ctx: Context, lang: Lang?) {
        ctx.getSharedPreferences(CaptionOverlay.PREFS, Context.MODE_PRIVATE).edit()
            .putString(CaptionOverlay.KEY_SRC_LANG, lang?.code.orEmpty()).apply()
    }

    private fun app(ctx: Context) = ctx.applicationContext as TranslatorApp

    /** 自动那一项的说明：“自动（英语 / 中文）” */
    fun autoLabel(ctx: Context): String {
        val s = app(ctx).controller.settings
        return tr("自动（{0} / {1}）", s.partnerLang.label, s.myLang.label)
    }

    fun label(ctx: Context): String = fixed(ctx)?.label ?: autoLabel(ctx)

    /** 悬浮窗上的小标签：自动 / 语言名 */
    fun shortLabel(ctx: Context): String = fixed(ctx)?.label ?: tr("自动")

    /** 这种语言的识别模型下载了没有（指定了没下载的语言，字幕会听不出来） */
    fun canHear(ctx: Context, lang: Lang): Boolean = app(ctx).controller.models.isInstalled(ModelCatalog.asrPackFor(lang))

    /** 选了没下载模型的语言：提示，不生效；返回是否生效 */
    fun choose(ctx: Context, lang: Lang?): Boolean {
        if (lang != null && !canHear(ctx, lang)) {
            Toast.makeText(ctx, tr("{0}的识别模型还没下载：请先到“模型管理”下载", lang.label), Toast.LENGTH_LONG).show()
            return false
        }
        set(ctx, lang)
        return true
    }
}

/** 悬浮窗上点语言标签弹出的选择框（悬浮窗本身不能弹对话框，借一个透明页） */
class CaptionLangActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val choices = listOf<Lang?>(null) + Lang.entries
        val cur = CaptionLang.fixed(this)
        val names = choices.map { it?.label ?: CaptionLang.autoLabel(this) }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr("视频里说的语言"))
            .setSingleChoiceItems(names, choices.indexOf(cur)) { d, i ->
                CaptionLang.choose(this, choices[i])
                d.dismiss()
            }
            .setNegativeButton(tr("关闭")) { d, _ -> d.dismiss() }
            .setOnDismissListener { finish() }
            .show()
    }

    companion object {
        fun start(ctx: Context) = ctx.startActivity(
            Intent(ctx, CaptionLangActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
        )
    }
}
