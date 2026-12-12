package com.offlinetranslator.app

import android.app.Application
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.Settings
import com.offlinetranslator.app.model.ModelManager

class TranslatorApp : Application() {
    lateinit var settings: Settings
    lateinit var models: ModelManager
    lateinit var controller: ConversationController

    override fun onCreate() {
        super.onCreate()
        com.offlinetranslator.app.diag.CrashLog.install(this)
        com.offlinetranslator.app.mt.LlamaBridge.nativeLibDir = applicationInfo.nativeLibraryDir
        settings = Settings(this)
        models = ModelManager(this, settings)
        controller = ConversationController(this, settings, models)
        // 清理旧版本下载、现已不用的模型（后台进行，不拖慢启动）
        Thread({ runCatching { models.removeObsoletePacks() } }, "cleanup-models").start()
    }
}
