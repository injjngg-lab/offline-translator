package com.offlinetranslator.app.widget

import com.offlinetranslator.app.i18n.tr
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.offlinetranslator.app.R
import com.offlinetranslator.app.core.Settings
import com.offlinetranslator.app.launch.LaunchAction

/**
 * F4 桌面小组件：左边大按钮“开始对话”（一点打开 App 马上开始听），右边“打字”“常用句”。
 * 大按钮下写着当前语言对（如“中文 ⇄ 英语”），换语言后下次刷新小组件时更新。
 */
class QuickWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pair = runCatching { Settings(context).let { "${it.myLang.label} ⇄ ${it.partnerLang.label}" } }.getOrNull()
        for (id in ids) {
            val v = RemoteViews(context.packageName, R.layout.widget_quick)
            v.setTextViewText(R.id.widget_listen_text, if (pair != null) tr("开始对话\n{0}", pair) else tr("开始对话"))
            v.setTextViewText(R.id.widget_type_text, tr("打字"))
            v.setTextViewText(R.id.widget_phrases_text, tr("常用句"))
            v.setOnClickPendingIntent(R.id.widget_listen, LaunchAction.pending(context, LaunchAction.LISTEN))
            v.setOnClickPendingIntent(R.id.widget_type, LaunchAction.pending(context, LaunchAction.TYPE))
            v.setOnClickPendingIntent(R.id.widget_phrases, LaunchAction.pending(context, LaunchAction.PHRASES))
            manager.updateAppWidget(id, v)
        }
    }

    companion object {
        /** 换了语言后刷新桌面上的小组件（没放小组件时什么都不做） */
        fun refresh(context: Context) {
            runCatching {
                val m = AppWidgetManager.getInstance(context)
                val ids = m.getAppWidgetIds(android.content.ComponentName(context, QuickWidget::class.java))
                if (ids.isNotEmpty()) QuickWidget().onUpdate(context, m, ids)
            }
        }
    }
}
