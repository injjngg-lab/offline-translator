package com.offlinetranslator.app.audio

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.HeadsetKey
import com.offlinetranslator.app.core.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 耳机按键开始/停止说话（E8，R104）：有线耳机中间键、蓝牙耳机播放/暂停键按一下 = 开始或停止收音。
 *
 * 安卓 8 起，页面不在前台时媒体键交给“最近在本机放过声音、且有媒体会话”的应用
 * （developer.android.com/media/legacy/media-buttons）。所以：
 * - 对话页在前台、或正在听（含切到后台继续听）时开一个媒体会话；离开对话页且没在听就释放，
 *   按键回到音乐等其他应用。
 * - 默认朗读是关的，本应用可能一直没出过声，抢不到按键：开会话时放 0.3 秒静音（不申请音频焦点，
 *   不压别人的音乐），让系统把本应用算作最近出声的。
 * - 页面在前台时按键先到页面（[onKeyEvent]），会话那边再来一次也被 [HeadsetKey.Debounce] 当同一下。
 * - 不碰音频焦点：朗读的焦点照旧由 Speaker 管；耳机同传用蓝牙耳机麦克风（通话模式）时耳机键多半走通话，
 *   那种情况按键可能收不到，待真机确认。
 */
object HeadsetButton {
    private const val TAG = "HeadsetButton"
    private val main = Handler(Looper.getMainLooper())
    private val debounce = HeadsetKey.Debounce()
    private var session: MediaSession? = null
    private lateinit var app: Context
    private lateinit var settings: Settings
    private lateinit var controller: ConversationController
    @Volatile private var uiVisible = false
    @Volatile private var listening = false

    /** 测试用：最近一次按键处理的结果（true 开始 / false 停止），以及走的哪条路（page/session） */
    @Volatile var lastHandled: Pair<Boolean, String>? = null
        private set

    val active: Boolean get() = session?.isActive == true

    fun init(context: Context, settings: Settings, controller: ConversationController) {
        app = context.applicationContext
        this.settings = settings
        this.controller = controller
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            controller.state.map { it.activeSide != null || it.autoListening }.distinctUntilChanged().collect {
                listening = it
                refresh()
            }
        }
    }

    /** 对话页进入前台/离开前台 */
    fun onUiVisible(visible: Boolean) {
        uiVisible = visible
        main.post { refresh() }
    }

    /** 设置里开关改了 */
    fun onSettingChanged() = main.post { refresh() }

    /** 页面在前台时的按键（MainActivity.dispatchKeyEvent）。返回 true = 吃掉这个键 */
    fun onKeyEvent(e: KeyEvent): Boolean {
        if (!::settings.isInitialized || !settings.headsetKey || !HeadsetKey.isKey(e.keyCode)) return false
        if (debounce.accept(e.keyCode, e.action, e.repeatCount, SystemClock.uptimeMillis())) press("page")
        return true
    }

    private fun press(via: String) {
        val started = controller.headsetPress()
        lastHandled = started to via
        Log.i(TAG, "耳机按键（$via）→ ${if (started) "开始听" else "停止"}")
    }

    private fun refresh() {
        if (!::settings.isInitialized) return
        val want = settings.headsetKey && (uiVisible || listening)
        if (!want) { release(); return }
        val s = session ?: create().also { session = it }
        s.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE)
                .setState(if (listening) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, 0L, 1f)
                .build(),
        )
        if (!s.isActive) {
            s.isActive = true
            primeSilence()
        }
    }

    private fun create(): MediaSession = MediaSession(app, "offline-translator-headset").apply {
        setCallback(object : MediaSession.Callback() {
            override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                val e: KeyEvent? = if (Build.VERSION.SDK_INT >= 33) mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                else @Suppress("DEPRECATION") mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                if (e == null || !HeadsetKey.isKey(e.keyCode)) return super.onMediaButtonEvent(mediaButtonIntent)
                if (debounce.accept(e.keyCode, e.action, e.repeatCount, SystemClock.uptimeMillis())) press("session")
                return true
            }

            // 手表、车机等直接发“播放/暂停”的：播放 = 没在听就开始，暂停 = 在听就停
            override fun onPlay() { if (!listening) press("session") }
            override fun onPause() { if (listening) press("session") }
        }, main)
    }

    private fun release() {
        val s = session ?: return
        session = null
        runCatching { s.isActive = false; s.release() }
    }

    /** 放 0.3 秒静音，让系统把本应用算作“最近出声的”（不申请焦点，别人的声音不受影响） */
    private fun primeSilence() {
        Thread {
            runCatching {
                val rate = 16000
                val n = rate * 3 / 10
                val t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(n * 2)
                    .build()
                try {
                    t.write(ShortArray(n), 0, n)
                    t.play()
                    Thread.sleep(400)
                    t.stop()
                } finally {
                    t.release()
                }
            }.onFailure { Log.w(TAG, "静音预放失败：$it") }
        }.apply { name = "headset-prime"; isDaemon = true }.start()
    }
}
