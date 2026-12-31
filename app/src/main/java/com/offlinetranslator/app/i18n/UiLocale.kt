package com.offlinetranslator.app.i18n

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Settings

/**
 * 界面语言和系统“应用语言”（安卓 13 起，系统设置 → 应用 → 语言）保持一致（R57）。
 * - App 设置里选了：写进 [Settings.uiLang]，同时告诉系统（这样桌面图标名、快捷方式、小组件也跟着换）。
 * - 用户在系统设置里给本应用换了语言：下次启动按系统的来。
 */
object UiLocale {
    fun applyAtStartup(context: Context, settings: Settings) {
        val sys = systemAppLang(context)
        val lang = when {
            sys != null && sys in L10n.SUPPORTED && sys != settings.uiLang -> sys.also { settings.uiLang = it }
            else -> settings.uiLang
        }
        L10n.init(context, lang)
    }

    /**
     * 设置页选了新的界面语言：立刻生效，不重建页面（界面文字都读 [L10n.lang]，Compose 自动重画；
     * MainActivity 声明了 configChanges=locale，系统改应用语言时也不会重建，设置页里没保存的改动不会丢）。
     */
    fun change(context: Context, settings: Settings, lang: Lang) {
        settings.uiLang = lang
        L10n.set(lang)
        if (Build.VERSION.SDK_INT >= 33) {
            // 告诉系统：桌面图标名、快捷方式、小组件、系统设置里的“应用语言”都跟着换
            runCatching {
                context.getSystemService(LocaleManager::class.java)
                    .applicationLocales = LocaleList.forLanguageTags(lang.tag())
            }
        }
        com.offlinetranslator.app.widget.QuickWidget.refresh(context)   // 小组件文字马上跟着换（R57）
    }

    /** 用户在系统设置里给本应用换了语言（App 开着时）：跟着换 */
    fun onConfigurationChanged(context: Context, settings: Settings) {
        val sys = systemAppLang(context) ?: return
        if (sys in L10n.SUPPORTED && sys != L10n.lang) {
            settings.uiLang = sys; L10n.set(sys)
            com.offlinetranslator.app.widget.QuickWidget.refresh(context)
        }
    }

    private fun systemAppLang(context: Context): Lang? {
        if (Build.VERSION.SDK_INT < 33) return null
        val list = runCatching { context.getSystemService(LocaleManager::class.java).applicationLocales }.getOrNull() ?: return null
        if (list.isEmpty) return null
        return Lang.fromCode(list[0].language)
    }

    private fun Lang.tag(): String = when (this) { Lang.ZH -> "zh-CN"; Lang.TL -> "fil"; else -> code }
}
