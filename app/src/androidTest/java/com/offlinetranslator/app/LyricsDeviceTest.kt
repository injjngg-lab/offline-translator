package com.offlinetranslator.app

import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Lyrics
import com.offlinetranslator.app.media.LyricsFetcher
import com.offlinetranslator.app.media.MediaListener
import com.offlinetranslator.app.media.NowPlaying
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * 歌曲字幕走歌词库（R55 V3a）整机：本应用自己建一个“正在播放”的媒体会话（模拟音乐软件放歌，报歌名/歌手/时长/进度）→
 * 用“读取通知”权限读到歌名和进度 → 查歌词库 → 按进度取到这句 → 翻成中文。
 * 云端模拟器连不上歌词库时跳过查歌词那一半（只验读进度）。
 */
@RunWith(AndroidJUnit4::class)
class LyricsDeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<TranslatorApp>()
    private fun log(msg: String) = android.util.Log.i("OnDeviceTest", "LYRICS $msg")

    private fun shell(cmd: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
    }

    @Test
    fun nowPlayingToLyricsToChinese() = runBlocking {
        val comp = "${app.packageName}/${MediaListener::class.java.name}"
        log("授权 ${shell("cmd notification allow_listener $comp").trim()}")
        var ok = false
        for (i in 0 until 50) { if (NowPlaying.hasAccess(app)) { ok = true; break }; Thread.sleep(100) }
        assertTrue("读取通知权限没生效", ok)

        val session = MediaSession(app, "lyrics-test")
        try {
            session.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, "Shape of You")
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "Ed Sheeran")
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, 234_000)
                    .build(),
            )
            session.setPlaybackState(
                PlaybackState.Builder()
                    .setState(PlaybackState.STATE_PLAYING, 60_000, 1f, SystemClock.elapsedRealtime())
                    .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE)
                    .build(),
            )
            session.isActive = true
            var t: NowPlaying.Track? = null
            for (i in 0 until 50) { t = NowPlaying.current(app, includeSelf = true); if (t != null) break; Thread.sleep(100) }
            assertNotNull("读不到正在播放的歌", t)
            log("正在播放 ${t!!.title} / ${t.artist} 时长 ${t.durationMs} 进度 ${t.positionMs}")
            assertEquals("Shape of You", t.title)
            assertTrue("进度应在 60 秒附近：${t.positionMs}", abs(t.positionMs - 60_000) < 8_000)
            // 真实使用时本应用自己放的不算
            assertEquals(null, NowPlaying.current(app))

            val t0 = System.currentTimeMillis()
            val lines = LyricsFetcher.fetch(t.title, t.artist, t.durationMs / 1000.0)
            log("歌词 ${lines.size} 行，${System.currentTimeMillis() - t0} ms")
            assumeTrue("模拟器连不上歌词库（只验读进度）", lines.isNotEmpty())
            val idx = Lyrics.lineAt(lines, t.positionMs)
            val line = lines.subList(maxOf(0, idx), lines.size).first { it.text.isNotBlank() }.text
            assertEquals("en", Lyrics.guessLang(lines.joinToString("\n") { it.text }))
            val t1 = System.currentTimeMillis()
            val zh = app.controller.translateDetached(line, Lang.EN, Lang.ZH) { }
            log("第 $idx 行「$line」→「$zh」翻译 ${System.currentTimeMillis() - t1} ms")
            assertTrue("译文里应有中文：$zh", zh.any { it in '\u4e00'..'\u9fff' })
        } finally {
            session.release()
        }
    }
}
