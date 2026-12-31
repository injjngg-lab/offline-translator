package com.offlinetranslator.app

import android.app.Application
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.Settings
import com.offlinetranslator.app.core.recommendedTier
import com.offlinetranslator.app.model.DownloadCenter
import com.offlinetranslator.app.model.ModelManager
import kotlinx.coroutines.launch

class TranslatorApp : Application() {
    lateinit var settings: Settings
    lateinit var models: ModelManager
    lateinit var controller: ConversationController
    lateinit var downloads: DownloadCenter

    override fun onCreate() {
        super.onCreate()
        com.offlinetranslator.app.diag.CrashLog.install(this)
        com.offlinetranslator.app.diag.DiagJournal.init(this)
        com.offlinetranslator.app.diag.RawAudio.init(java.io.File(cacheDir, com.offlinetranslator.app.diag.RawAudio.DIR))
        com.offlinetranslator.app.diag.AmpAudio.init(java.io.File(cacheDir, com.offlinetranslator.app.diag.AmpAudio.DIR))
        com.offlinetranslator.app.refine.ConvAudio.init(java.io.File(filesDir, com.offlinetranslator.app.refine.ConvAudio.DIR))
        com.offlinetranslator.app.diag.LastUsed.init(this)
        com.offlinetranslator.app.diag.DiagSys.init(this)
        com.offlinetranslator.app.core.ThermalGuard.start(this)
        com.offlinetranslator.app.diag.DiagJournal.record("launch", mapOf(
            "version" to runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull(),
            "lastStep" to com.offlinetranslator.app.diag.LastUsed.previousStep))
        com.offlinetranslator.app.mt.LlamaBridge.nativeLibDir = applicationInfo.nativeLibraryDir
        settings = Settings(this)
        com.offlinetranslator.app.ui.themeModeState.intValue = settings.themeMode
        com.offlinetranslator.app.tts.PlaybackPrefs.load(settings.ttsVolume, settings.ttsEarpiece)
        com.offlinetranslator.app.core.FxRates.enabled = settings.showPriceCny
        com.offlinetranslator.app.core.Romanize.init { assets.open(it) }
        com.offlinetranslator.app.core.Romanize.enabled = settings.showRomanize
        com.offlinetranslator.app.mt.SceneTerms.forcedContexts = com.offlinetranslator.app.mt.SceneTerms.contextsForScene(settings.sceneMode)
        // 界面语言（R57）：要在任何界面文字生成之前定下来
        com.offlinetranslator.app.i18n.UiLocale.applyAtStartup(this, settings)
        // R54：默认界面是两个按钮按住说话；连续对话是点开才用的模式，每次冷启动回到默认
        settings.autoDetect = false
        settings.applyIntimate()   // 亲密模式（R52，默认关；开 = 从第一句起按成人语境）写进成人语境判断
        // 首次启动、用户还没手动选过档位时，按手机内存定一次（之后以用户选择为准）
        if (!settings.qualityTierChosen) settings.qualityTier = recommendedTier(this)
        // 用户 12-22 改默认为快速档、默认不朗读：老版本按内存自动选成高质量档的、开着朗读的，升级后改一次（之后以用户选择为准）
        settings.applyFastDefaultsOnce()
        models = ModelManager(this, settings)
        downloads = DownloadCenter(this, models)
        controller = ConversationController(this, settings, models)
        com.offlinetranslator.app.ui.EnVariant.bind(settings)   // R115 “英语（印度）”当单独一种语言选
        // 耳机按键开始/停止说话（E8）
        com.offlinetranslator.app.audio.HeadsetButton.init(this, settings, controller)
        // R110 保存对话录音：开关跟设置；清理旧录音按对话记录的时间范围（对话记录读完前不清），对话删了的精确记录一起删
        com.offlinetranslator.app.refine.ConvAudio.enabled = settings.saveConvAudio
        com.offlinetranslator.app.refine.ConvAudio.spans = {
            val store = controller.historyStore
            if (!store.loaded.value) null
            else store.sessions.value.map { com.offlinetranslator.app.refine.RecordPlan.Span(it.id, it.startedAt, it.lastActiveAt) }
        }
        com.offlinetranslator.app.refine.ConvAudio.onPruned = { ids -> com.offlinetranslator.app.refine.RefineStore.get(this).prune(ids) }
        pruneHistory()
        // 切到其他应用、锁屏时继续听和翻译（R48）：开始听时启动前台服务
        controller.onListenStart = { if (settings.backgroundListen) com.offlinetranslator.app.bg.ListenService.start(this) }
        // 加密库界面线程也可能用到（懒加载带锁），保持普通优先级，免得界面线程反过来等低优先级线程
        Thread({ runCatching { settings.warmSecure() } }, "warm-secure").start()
        // 清理旧版本下载、现已不用的模型（后台进行，不拖慢启动）
        Thread({ lowPriority(); runCatching { models.removeObsoletePacks() } }, "cleanup-models").start()
        // 拍照翻译留下的照片、已装上的更新安装包（用完就没用，不删会越积越多）
        Thread({
            lowPriority()
            com.offlinetranslator.app.diag.StorageJanitor.runAtStartup(this, com.offlinetranslator.app.update.AppUpdater.installedCode(this))
        }, "cleanup-cache").start()
        // 翻译术语表（约 300KB JSON），后台加载
        Thread({
            lowPriority()
            com.offlinetranslator.app.mt.LongWords.load(this)   // 各词表查词边界要用，最先读（D-009W）
            com.offlinetranslator.app.mt.TermGlossary.load(this)
            com.offlinetranslator.app.mt.SceneTerms.load(this)
            com.offlinetranslator.app.ocr.MenuTerms.load(this)
            // 亲密程度打分小模型（六语各 256KB 权重表）
            com.offlinetranslator.app.mt.IntimacyScorer.load(this)
            // 中文同音纠错依赖术语表里的中文说法
            com.offlinetranslator.app.asr.ChineseHomophoneFixer.load(this)
            com.offlinetranslator.app.asr.ZhNumbers.load(this)   // 中文数字统一成阿拉伯数字时的保留词（R87）
            // 新词表（团播、yyds…，D-001W）：自带的和有网时下载来的，用新的；然后有网就查一下有没有更新的
            com.offlinetranslator.app.mt.NewWords.load(this)
            runCatching { com.offlinetranslator.app.mt.EnSound.load(this) }   // 英语专名读音纠错、生词保留用的词频表（D-004W，约 2MB）；出错不连累后面
            com.offlinetranslator.app.mt.UserWords.load(this)   // 我的词表（设置里自己加的词）
            com.offlinetranslator.app.mt.NewWordsUpdater.checkInBackground(this)
            // 汇率（价格附约合人民币）：先读上次存的，有网且满一天再查一次
            com.offlinetranslator.app.core.FxRates.load(this)
            runCatching { com.offlinetranslator.app.core.FxRates.refreshInBackground(this) }
            // 专名词表（D-006E：英↔中快模型前先换地名人名品牌的标准译法）
            com.offlinetranslator.app.mt.ProperNames.load(this)
            // 越泰老日韩↔中专名词表（D-007N：快模型前先换地名人名的标准译法；约 2.4 万条，后台加载）
            com.offlinetranslator.app.mt.ProperNamesAsia.load(this)
        }, "load-glossary").start()
        // 看上下文的打分小模型：D-022 起亲密模式两档都不用它，启动时不加载（省内存和启动时间）；手动下载完由 DownloadCenter 触发加载。
    }

    /**
     * R66（D-004S）：启动时的后台活（读词表、清理、预读密钥等）降到后台优先级，
     * 不和打开 App、画第一帧的界面线程抢处理器
     */
    private fun lowPriority() {
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
    }

    /** 对话记录保留多久（12-31）：打开 App 和改了设置时，后台删掉太久的对话（一直保留时什么都不做） */
    fun pruneHistory() {
        val cut = com.offlinetranslator.app.history.HistoryPrune.cutoff(settings.historyKeepDays, System.currentTimeMillis()) ?: return
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching { controller.historyStore.pruneOlderThan(cut) }
        }
    }
}
