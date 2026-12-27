package com.offlinetranslator.app.launch

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.offlinetranslator.app.MainActivity

/**
 * 一键开始（F4，12-20）：从桌面小组件、下拉快捷开关、长按图标的快捷方式、通知栏进 App 时要做的事。
 * 都是先把 App 带到前台再开麦（安卓不允许在后台打开麦克风），所以统一经过 [MainActivity]。
 */
enum class LaunchAction(val key: String) {
    /** 只打开对话页 */
    OPEN("open"),
    /** 打开就开始听（自动模式不分谁说；轮流模式从“我说”开始） */
    LISTEN("listen"),
    /** 打开打字翻译 */
    TYPE("type"),
    /** 打开常用句 */
    PHRASES("phrases");

    companion object {
        const val EXTRA = "com.offlinetranslator.app.LAUNCH_ACTION"

        fun from(key: String?): LaunchAction? = entries.firstOrNull { it.key == key }

        fun of(intent: Intent?): LaunchAction? = intent?.getStringExtra(EXTRA)?.let { from(it) }

        fun intent(context: Context, action: LaunchAction): Intent =
            Intent(context, MainActivity::class.java)
                .setAction("com.offlinetranslator.app.action." + action.key)
                .putExtra(EXTRA, action.key)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)

        /** 每种动作一个独立的 PendingIntent（requestCode 不同，互不覆盖） */
        fun pending(context: Context, action: LaunchAction): PendingIntent =
            PendingIntent.getActivity(
                context, 100 + action.ordinal, intent(context, action),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
    }
}
