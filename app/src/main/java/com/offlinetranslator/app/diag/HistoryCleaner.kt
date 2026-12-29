package com.offlinetranslator.app.diag

import android.content.Context
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.media.CaptionEngine
import com.offlinetranslator.app.media.CaptureService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * 设置 → 问题反馈 → “清除历史和诊断数据”（R92，用户 12-25：两次使用的诊断数据混在一起；对话历史“一起清掉”）。
 * 清完再用、再上传，包里只有清除之后的内容。
 *
 * 清：对话记录（含收藏的句子）、对话页当前显示的内容、逐句录音、连续原始录音、放大后的连续录音、对话页录屏、诊断记录、闪退记录、
 * 上次的原生步骤、打好待分享的诊断包、拍照翻译的临时照片；系统运行日志删不了，记下清除时刻，打包时只取之后的（见 [DiagPackage]）。
 * 不动：模型、设置、词表、常用句（含自己加的和标星的）、更新安装包、回声消除学到的参数。
 *
 * 顺序很要紧：先停下收音和字幕、等手上那句真的处理完，再清——不然旧内容会在清完之后又写回来。
 */
object HistoryCleaner {
    private const val PREFS = "diag_state"
    private const val CLEARED_AT = "clearedAt"

    /** 单独一个作用域：用户中途离开设置页也清完，不会清一半 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 上次清除的时刻（毫秒），没清过为 0 */
    fun clearedAt(ctx: Context): Long = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(CLEARED_AT, 0L)

    /** 全部清掉；返回 true = 该删的都删掉了 */
    suspend fun clear(context: Context, controller: ConversationController): Boolean {
        val ctx = context.applicationContext
        return scope.async { run(ctx, controller) }.await()
    }

    private suspend fun run(ctx: Context, controller: ConversationController): Boolean {
        CaptureService.stop(ctx)
        withTimeoutOrNull(5_000) { while (CaptureService.state.value.active) delay(50) }
        controller.wipe()
        withContext(Dispatchers.Main) { ScreenRecorder.stop() }
        val ok = withContext(Dispatchers.IO) {
            // 正在打包时等它读完再删，不会打出一个半新半旧的包
            synchronized(DiagPackage.lock) {
                ScreenRecorder.awaitClosed()
                RawAudio.clear()
                AmpAudio.clear()
                MtTrace.reset()
                // R110：对话录音和精确记录也是对话记录的一部分
                com.offlinetranslator.app.refine.ConvAudio.clear()
                com.offlinetranslator.app.refine.RefineStore.get(ctx).clear()
                DiagJournal.clear()
                CrashLog.clear(ctx)
                LastUsed.clearStep()
                CaptionEngine.lastDiag = ""
                StorageJanitor.clearPhotos(ctx)
                val dirs = listOfNotNull(
                    DiagJournal.audioDir(), RawAudio.dir(), AmpAudio.dir(),
                    File(ctx.cacheDir, ScreenRecorder.DIR), File(ctx.cacheDir, DiagUploader.OUT_DIR),
                )
                dirs.forEach { d -> d.listFiles()?.forEach { it.delete() } }
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(CLEARED_AT, System.currentTimeMillis()).commit()
                dirs.all { it.listFiles().isNullOrEmpty() }
            }
        }
        DiagJournal.record("cleared", emptyMap())
        return ok
    }
}
