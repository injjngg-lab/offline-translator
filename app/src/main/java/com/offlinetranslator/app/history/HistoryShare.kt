package com.offlinetranslator.app.history

import com.offlinetranslator.app.i18n.tr
import android.content.Context
import android.content.Intent

/** 调起系统分享面板分享一段对话记录。 */
object HistoryShare {

    /**
     * 构造系统文本分享 Intent（已包在选择器里）。
     * 从 Activity 以外的 Context 启动时需自行加 FLAG_ACTIVITY_NEW_TASK，[share] 已处理。
     */
    fun intent(session: Session, markdown: Boolean = false): Intent {
        val text = if (markdown) HistoryExport.toMarkdown(session) else HistoryExport.toPlainText(session)
        val send = Intent(Intent.ACTION_SEND).apply {
            // Markdown 也按纯文本分享：多数聊天、笔记应用不接收 text/markdown
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, HistoryExport.titleOf(session))
            putExtra(Intent.EXTRA_TEXT, text)
        }
        return Intent.createChooser(send, tr("分享对话记录"))
    }

    fun share(context: Context, session: Session, markdown: Boolean = false) {
        val i = intent(session, markdown)
        if (context !is android.app.Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i)
    }
}
