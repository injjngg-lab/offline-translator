package com.offlinetranslator.app.screen

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.offlinetranslator.app.i18n.tr

/**
 * 下拉快捷开关“屏幕翻译”（R121，用户 12-31 同意）：点一下开 / 关。
 * 开着但暂停时显示“已暂停”，点一下是继续。无障碍还没打开时点它，收起通知栏、打开引导页（打开后自动开始）。
 */
class ScreenTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    private fun refresh() {
        val t = qsTile ?: return
        val st = ScreenTranslate.state.value
        t.state = if (st.active && !st.paused) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = tr("屏幕翻译")
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = when {
            st.active && st.paused -> tr("已暂停")
            st.active -> tr("开")
            else -> tr("关")
        }
        t.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val st = ScreenTranslate.state.value
        when {
            st.active && st.paused -> ScreenTranslate.setPaused(false)
            st.active -> ScreenTranslate.stop()
            ScreenTranslate.start(this) == ScreenTranslate.StartResult.NEED_SERVICE -> openGuide()
        }
        refresh()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openGuide() {
        val i = Intent(this, ScreenGuideActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(i)
        }
    }
}
