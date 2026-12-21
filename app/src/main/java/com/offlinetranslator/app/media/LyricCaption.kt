package com.offlinetranslator.app.media

import android.content.Context
import android.util.Log
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Lyrics
import com.offlinetranslator.app.mt.Turn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * 歌曲字幕走歌词库（R55 V3a）：别的软件在放歌、系统报了歌名和进度、歌词库有带时间的歌词 → 按播放进度直接显示歌词和译文。
 *
 * - 歌词是现成的原文，比听伴奏里的唱腔识别准得多（云端基线英语歌曲识别错 58%）；进度跟着播放器走，拖动、暂停都跟得上。
 * - 译文后台从当前这句往后提前翻（同一句只翻一次，带前两句当上文），按“文档”规则，不进亲密语境（R52★）。
 * - 歌词和自己的语言一样（中文歌给中文用户）就不翻，直接显示歌词。
 * - 任何一步不成（没给“读取通知”权限、没网、库里没有、只有不带时间的歌词、暂停了）：[view] 为 null，字幕照旧听声音识别。
 *
 * [tick] 在主线程每 0.4 秒调一次。
 */
class LyricCaption(
    private val ctx: Context,
    private val controller: ConversationController,
    private val target: Lang,
    private val scope: CoroutineScope,
) {
    private class Song(val lines: List<Lyrics.LrcLine>, val from: Lang?) {
        val translations = ConcurrentHashMap<String, String>()
    }

    private val _view = MutableStateFlow<CaptionEngine.View?>(null)
    /** 歌词模式在显示的内容；null = 没接管 */
    val view: StateFlow<CaptionEngine.View?> = _view

    private var key: String? = null
    private var song: Song? = null
    private var jobs = mutableListOf<Job>()
    @Volatile private var curIdx = 0

    fun tick() {
        val t = NowPlaying.current(ctx)
        if (t == null) { _view.value = null; return }
        if (t.key != key) {
            key = t.key
            song = null
            jobs.forEach { it.cancel() }; jobs.clear()
            _view.value = null
            val k = t.key
            jobs += scope.launch {
                val lines = LyricsFetcher.fetch(t.title, t.artist, t.durationMs.takeIf { it > 0 }?.div(1000.0))
                if (key != k || lines.none { it.text.isNotBlank() }) return@launch
                val from = Lang.fromCode(Lyrics.guessLang(lines.joinToString("\n") { it.text }))
                val s = Song(lines, from)
                song = s
                Log.i(TAG, "歌词接管：${lines.size} 行，${from?.code ?: "?"} → ${target.code}")
                if (from != null && from != target) jobs += scope.launch(Dispatchers.Default) { pretranslate(s, from) }
            }
            return
        }
        val s = song ?: run { _view.value = null; return }
        val idx = Lyrics.lineAt(s.lines, t.positionMs)
        curIdx = maxOf(0, idx)
        val text = s.lines.getOrNull(idx)?.text.orEmpty()
        _view.value = when {
            text.isBlank() -> CaptionEngine.View(status = "♪")
            s.from == null || s.from == target -> CaptionEngine.View(lines = listOf(CaptionEngine.Line("", text, true)))
            else -> {
                val tr = s.translations[text]
                CaptionEngine.View(lines = listOf(CaptionEngine.Line(text, tr.orEmpty(), tr != null)))
            }
        }
    }

    /** 从当前这句往后，一句句先翻好（唱到时直接显示，不用等） */
    private suspend fun pretranslate(s: Song, from: Lang) {
        val texts = s.lines.map { it.text }
        fun todo(i: Int) = texts[i].isNotBlank() && !s.translations.containsKey(texts[i])
        while (currentCoroutineContext().isActive) {
            val start = curIdx
            val i = (start until texts.size).firstOrNull(::todo) ?: texts.indices.firstOrNull(::todo) ?: break
            val history = (i - 1 downTo maxOf(0, i - 8)).map { texts[it] }.filter { it.isNotBlank() }.take(2).reversed()
                .mapNotNull { src -> s.translations[src]?.takeIf { it.isNotEmpty() }?.let { Turn(from, src, it) } }
            val t0 = System.currentTimeMillis()
            val out = try {
                controller.translateDetached(texts[i], from, target, history, false) { }
            } catch (e: CancellationException) {
                throw e // 换歌了：停
            } catch (e: Exception) {
                Log.w(TAG, "歌词翻译失败", e); null
            }
            // 失败也记一笔（空），不在同一句上反复卡住
            s.translations[texts[i]] = out?.trim().orEmpty()
            if (i == start) Log.i(TAG, "当前句译好 ${System.currentTimeMillis() - t0} ms")
        }
    }

    fun close() {
        jobs.forEach { it.cancel() }; jobs.clear()
        _view.value = null
    }

    companion object {
        private const val TAG = "LyricCaption"
    }
}
