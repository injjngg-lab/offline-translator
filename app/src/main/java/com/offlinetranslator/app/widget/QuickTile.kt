package com.offlinetranslator.app.widget

import android.annotation.SuppressLint
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.offlinetranslator.app.launch.LaunchAction

/**
 * F4 下拉快捷开关“开始翻译对话”：点一下收起通知栏、打开 App 并马上开始听（锁屏时先解锁）。
 * 安卓 14 起只能用 PendingIntent 版的 startActivityAndCollapse。
 */
class QuickTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.let { it.state = Tile.STATE_INACTIVE; it.updateTile() }
    }

    override fun onClick() {
        super.onClick()
        val go = Runnable { open() }
        if (isLocked) unlockAndRun(go) else go.run()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun open() {
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(LaunchAction.pending(this, LaunchAction.LISTEN))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(LaunchAction.intent(this, LaunchAction.LISTEN))
        }
    }
}
