package com.offlinetranslator.app

import android.view.KeyEvent
import com.offlinetranslator.app.core.HeadsetKey
import com.offlinetranslator.app.core.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 耳机按键开始/停止说话（E8，R104）的纯逻辑 */
class HeadsetKeyTest {
    private val down = 0
    private val up = 1

    @Test fun keysCovered() {
        assertTrue(HeadsetKey.isKey(KeyEvent.KEYCODE_HEADSETHOOK))
        assertTrue(HeadsetKey.isKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertTrue(HeadsetKey.isKey(KeyEvent.KEYCODE_MEDIA_PLAY))
        assertTrue(HeadsetKey.isKey(KeyEvent.KEYCODE_MEDIA_PAUSE))
        // 音量、下一首不归我们
        assertFalse(HeadsetKey.isKey(KeyEvent.KEYCODE_VOLUME_UP))
        assertFalse(HeadsetKey.isKey(KeyEvent.KEYCODE_MEDIA_NEXT))
    }

    @Test fun onePressCountsOnce() {
        val d = HeadsetKey.Debounce()
        assertTrue(d.accept(KeyEvent.KEYCODE_HEADSETHOOK, down, 0, 1000))
        // 同一下的抬起、页面和会话各转一次、长按自动重复，都不再算
        assertFalse(d.accept(KeyEvent.KEYCODE_HEADSETHOOK, up, 0, 1080))
        assertFalse(d.accept(KeyEvent.KEYCODE_HEADSETHOOK, down, 0, 1010))
        assertFalse(d.accept(KeyEvent.KEYCODE_HEADSETHOOK, down, 3, 1600))
        // 蓝牙耳机 PLAY、PAUSE 紧接着连发两下：当一下
        assertFalse(d.accept(KeyEvent.KEYCODE_MEDIA_PAUSE, down, 0, 1300))
        // 隔开了是第二下
        assertTrue(d.accept(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, down, 0, 2000))
        assertFalse(d.accept(KeyEvent.KEYCODE_VOLUME_UP, down, 0, 5000))
    }

    @Test fun whichSideStarts() {
        assertEquals(Side.PARTNER, HeadsetKey.startSide(listenMode = true, autoMode = false, lastSide = Side.ME))
        assertNull(HeadsetKey.startSide(listenMode = false, autoMode = true, lastSide = Side.ME))
        assertEquals(Side.ME, HeadsetKey.startSide(listenMode = false, autoMode = false, lastSide = Side.ME))
        assertEquals(Side.PARTNER, HeadsetKey.startSide(listenMode = false, autoMode = false, lastSide = null))
    }
}
