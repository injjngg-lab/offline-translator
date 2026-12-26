package com.offlinetranslator.app.core

import com.offlinetranslator.app.i18n.trKey

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * “检测其他软件能不能被录”（R55 实时字幕，V0）的纯逻辑部分，和安卓无关，单元测试直接测。
 *
 * 背景（2026-12-21 查的安卓文档）：本 App 用系统的“录制正在播放的声音”接口（AudioPlaybackCapture）抓别的软件放出来的声音。
 * 放音的软件可以禁止被录（清单 allowAudioPlaybackCapture=false 或代码设 ALLOW_CAPTURE_BY_SYSTEM/NONE），
 * 通话、走听筒的语音也不在可录范围——这些情况我们抓到的是一片静音。哪些常用软件会禁，公开资料查不到，所以做成检测页让用户逐个试。
 *
 * 判法：每 [FRAME_MS] 毫秒一帧，记“系统说有声音在播放”和“我们抓到的音量”。
 * - 抓到的音量 ≥ [HEARD_DB] 的帧累计 ≥ [HEARD_NEED_MS] → [Verdict.HEARD] 能录（抓到声音本身就是证据，不管系统说没说在放）；
 * - 系统说在播放累计 ≥ [SILENT_NEED_MS]，但抓到声音的帧不到 [HEARD_NEED_MS] → [Verdict.SILENT] 有播放但抓不到（多半禁录，或走通话通道）；
 * - 都不够 → [Verdict.WAITING]（还在等）；检测结束时仍是 WAITING 记为 [Verdict.NO_PLAYBACK]（没检测到播放，可能没点播放）。
 */
object CaptureProbe {
    const val FRAME_MS = 100
    /** 抓到“有声音”的门槛（dBFS）：数字静音是 -inf，模拟器/安静底噪也在 -80 以下；正常音量的视频人声在 -40～-15 */
    const val HEARD_DB = -60.0
    const val HEARD_NEED_MS = 1000
    const val SILENT_NEED_MS = 3000

    enum class Verdict(val label: String) {
        WAITING(trKey("检测中")),
        HEARD(trKey("能录")),
        SILENT(trKey("有播放但录到静音（多半禁止被录）")),
        NO_PLAYBACK(trKey("没检测到播放")),
        UNTESTED(trKey("未测")),
    }

    /** 一段 16 位 PCM 的音量（dBFS，静音返回 -120） */
    fun levelDb(pcm: ShortArray, from: Int = 0, to: Int = pcm.size): Double {
        if (to <= from) return -120.0
        var sum = 0.0
        for (i in from until to) { val v = pcm[i] / 32768.0; sum += v * v }
        val rms = sqrt(sum / (to - from))
        return if (rms <= 1e-6) -120.0 else max(-120.0, 20 * log10(rms))
    }

    /** 一次检测（一个软件）的累计判断 */
    class Judge {
        var heardMs = 0; private set
        var playingMs = 0; private set
        var peakDb = -120.0; private set
        /** 第一次抓到声音时已经过了多少毫秒（从开始检测算；没抓到是 -1）——粗看内录延迟用 */
        var firstHeardAtMs = -1; private set
        private var elapsedMs = 0

        fun feed(levelDb: Double, playing: Boolean, frameMs: Int = FRAME_MS) {
            elapsedMs += frameMs
            if (playing) playingMs += frameMs
            if (levelDb >= HEARD_DB) {
                if (firstHeardAtMs < 0) firstHeardAtMs = elapsedMs - frameMs
                heardMs += frameMs
            }
            if (levelDb > peakDb) peakDb = levelDb
        }

        fun verdict(): Verdict = when {
            heardMs >= HEARD_NEED_MS -> Verdict.HEARD
            playingMs >= SILENT_NEED_MS -> Verdict.SILENT
            else -> Verdict.WAITING
        }

        /** 检测结束时的结论（还在等就算没检测到播放） */
        fun finalVerdict(): Verdict = verdict().let { if (it == Verdict.WAITING) Verdict.NO_PLAYBACK else it }
    }

    /** 字幕开着时：系统说有声音在播放、录到的却一直是静音，连续这么久就提示“这个软件不让录”（比检测页的 [SILENT_NEED_MS] 多 1 秒，少误报视频里的静音） */
    const val BLOCKED_NEED_MS = 4000

    /**
     * 字幕模式的禁录提示（R55：被禁录的软件不绕过，提示用户；审查 12-24：以前字幕一直停在“正在听…”）。
     * 和 [Judge] 不同，这里是滚动判断：一录到声音、或者系统说没在播放了（换了软件、暂停），马上清零，换软件不沿用旧结论。
     */
    class BlockWatch {
        var blocked = false; private set
        private var silentPlayingMs = 0

        /** 喂一帧；返回 [blocked] 有没有变 */
        fun feed(levelDb: Double, playing: Boolean, frameMs: Int = FRAME_MS): Boolean {
            val was = blocked
            when {
                levelDb >= HEARD_DB || !playing -> { silentPlayingMs = 0; blocked = false }
                else -> { silentPlayingMs += frameMs; if (silentPlayingMs >= BLOCKED_NEED_MS) blocked = true }
            }
            return was != blocked
        }
    }

    /** 检测页默认列出的常用软件（用户手机上逐个试；也能加自定义名字） */
    val COMMON_APPS = listOf(
        "抖音", "快手", "哔哩哔哩", "YouTube", trKey("西瓜视频"), trKey("微信视频号"),
        "爱奇艺", "腾讯视频", "优酷", "Netflix",
        "网易云音乐", "QQ音乐", "酷狗音乐", "Spotify",
        trKey("微信语音消息（外放）"), trKey("微信语音消息（听筒）"), trKey("WhatsApp 语音消息"), trKey("Telegram 语音消息"), trKey("LINE 语音消息"),
        trKey("浏览器里的视频"), trKey("系统相册/视频播放器"),
    )

    data class Result(val app: String, val verdict: Verdict, val peakDb: Double, val atMs: Long)

    /** 存储格式：每行 app\tVERDICT\tpeakDb\tatMs（app 名里的制表符/换行替换成空格） */
    fun encode(results: Collection<Result>): String = results.joinToString("\n") {
        "${it.app.replace('\t', ' ').replace('\n', ' ')}\t${it.verdict.name}\t${"%.1f".format(java.util.Locale.ROOT, it.peakDb)}\t${it.atMs}"
    }

    fun decode(s: String?): List<Result> = s.orEmpty().lines().mapNotNull { line ->
        val p = line.split('\t')
        if (p.size < 4) return@mapNotNull null
        val v = runCatching { Verdict.valueOf(p[1]) }.getOrNull() ?: return@mapNotNull null
        Result(p[0], v, p[2].toDoubleOrNull() ?: -120.0, p[3].toLongOrNull() ?: 0L)
    }

    /** “复制结果”的文字：发回给我们（开发）看哪些软件能录 */
    fun report(results: Collection<Result>, device: String): String = buildString {
        append("其他软件能不能被录（").append(device).append("）\n")
        val sorted = results.sortedBy { it.verdict.ordinal }
        for (r in sorted) {
            append("· ").append(r.app).append("：").append(r.verdict.label)
            if (r.verdict == Verdict.HEARD) append("（最大音量 ").append("%.0f".format(java.util.Locale.ROOT, r.peakDb)).append(" dB）")
            append('\n')
        }
    }.trimEnd()
}
