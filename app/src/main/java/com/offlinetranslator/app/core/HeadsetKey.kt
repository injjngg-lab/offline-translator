package com.offlinetranslator.app.core

import android.view.KeyEvent

/**
 * 耳机按键开始/停止说话（E8，R104）的纯逻辑：哪些键算、按一下算一次、同一下按键别算两次。
 *
 * - 有线耳机中间键是 KEYCODE_HEADSETHOOK；蓝牙耳机按一下发 MEDIA_PLAY_PAUSE，有的耳机按 PLAY/PAUSE 交替发。
 * - 只在按下（ACTION_DOWN 且不是长按自动重复）时算一次；系统和页面可能各转一次、蓝牙偶尔连发两下，
 *   [GAP_MS] 内的第二下当同一次。
 * - 长按交给系统（语音助手等），这里不处理长按。
 */
object HeadsetKey {
    /** 同一下按键的去重间隔 */
    const val GAP_MS = 400L

    val KEYS = setOf(
        KeyEvent.KEYCODE_HEADSETHOOK,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_MEDIA_PLAY,
        KeyEvent.KEYCODE_MEDIA_PAUSE,
    )

    fun isKey(keyCode: Int): Boolean = keyCode in KEYS

    /** 按一下的时刻（毫秒）记在这里，判断是不是同一下 */
    class Debounce(private val gapMs: Long = GAP_MS) {
        private var last = Long.MIN_VALUE / 2

        /** [action] 0 = 按下、1 = 抬起；[repeat] 长按自动重复次数。返回 true = 这一下要处理 */
        @Synchronized
        fun accept(keyCode: Int, action: Int, repeat: Int, nowMs: Long): Boolean {
            if (!isKey(keyCode) || action != 0 || repeat != 0) return false
            if (nowMs - last < gapMs) return false
            last = nowMs
            return true
        }
    }

    /**
     * 按一下以后听哪一方（不在听时）；正在听就停止。
     * 旁听/耳机同传只听对方；连续对话（自动认语言）两边一起听（null）；两个按钮的普通对话接着听上次那一方，
     * 头一次默认对方（戴耳机多半是要听对方说）。
     */
    fun startSide(listenMode: Boolean, autoMode: Boolean, lastSide: Side?): Side? = when {
        listenMode -> Side.PARTNER
        autoMode -> null
        else -> lastSide ?: Side.PARTNER
    }
}
