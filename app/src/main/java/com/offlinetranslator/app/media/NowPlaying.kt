package com.offlinetranslator.app.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat

/**
 * 只为拿到“别的软件正在放哪首歌、放到第几秒”（R55 V3a 歌曲字幕走歌词库）：安卓只给“读取通知”权限的应用看播放信息。
 * 本应用不读、不存任何通知内容。
 */
class MediaListener : NotificationListenerService()

/** 正在播放的歌（来自播放软件自己报给系统的媒体信息：锁屏、蓝牙耳机显示的就是这个） */
object NowPlaying {
    data class Track(
        val pkg: String,
        val title: String,
        val artist: String,
        /** 歌的总长，毫秒；播放软件没报就是 0 */
        val durationMs: Long,
        /** 现在放到第几毫秒（按系统报的上次位置 + 过去的时间 × 播放速度推算） */
        val positionMs: Long,
        val playing: Boolean,
    ) {
        val key get() = "$pkg|$title|$artist"
    }

    fun hasAccess(ctx: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    /** 打开系统“读取通知”权限页（安卓 11 起直接到本应用那一项） */
    fun openAccessSettings(ctx: Context) {
        val detail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(ctx, MediaListener::class.java).flattenToString())
        } else null
        val fallback = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        for (i in listOfNotNull(detail, fallback)) {
            if (runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }

    /** 当前在放的歌；没权限、没在放、或者是本应用自己在放就返回 null（[includeSelf] 只给整机测试用） */
    fun current(ctx: Context, includeSelf: Boolean = false): Track? {
        if (!hasAccess(ctx)) return null
        val msm = ctx.getSystemService(MediaSessionManager::class.java) ?: return null
        val sessions = runCatching { msm.getActiveSessions(ComponentName(ctx, MediaListener::class.java)) }.getOrNull() ?: return null
        for (c in sessions) {
            if (c.packageName == ctx.packageName && !includeSelf) continue
            val st = c.playbackState ?: continue
            val playing = st.state == PlaybackState.STATE_PLAYING
            if (!playing) continue
            val md = c.metadata ?: continue
            val title = md.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim().orEmpty()
            if (title.isEmpty()) continue
            val artist = (md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty().trim()
            val dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0)
            val elapsed = SystemClock.elapsedRealtime() - st.lastPositionUpdateTime
            val pos = (st.position + (elapsed * st.playbackSpeed).toLong()).coerceAtLeast(0)
            return Track(c.packageName, title, artist, dur, if (dur > 0) pos.coerceAtMost(dur) else pos, playing)
        }
        return null
    }
}
