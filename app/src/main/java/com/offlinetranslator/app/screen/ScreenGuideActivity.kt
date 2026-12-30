package com.offlinetranslator.app.screen

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.offlinetranslator.app.i18n.tr
import com.offlinetranslator.app.ui.AppTheme
import com.offlinetranslator.app.ui.ScreenGuide

/** 屏幕翻译引导页：无障碍开关没开时显示；用户在系统设置里打开、回到这里时自动开始并关掉本页 */
class ScreenGuideActivity : ComponentActivity() {
    companion object {
        fun start(ctx: Context) = ctx.startActivity(Intent(ctx, ScreenGuideActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AppTheme {
                ScreenGuide(
                    onOpenSettings = { ScreenTranslate.openServiceSettings(this) },
                    onOpenAppInfo = { ScreenTranslate.openAppInfo(this) },
                    onCancel = { finish() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val st = ScreenTranslate.state.value
        if (st.connected && ScreenTranslate.serviceEnabled(this)) {
            if (!st.active) ScreenTranslate.start(this)
            Toast.makeText(this, tr("屏幕翻译已打开，去别的 App 看看吧"), Toast.LENGTH_LONG).show()
            finish()
        }
    }
}
