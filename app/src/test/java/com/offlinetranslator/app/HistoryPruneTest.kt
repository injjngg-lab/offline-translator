package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.history.AppBackup
import com.offlinetranslator.app.history.HistoryPrune
import com.offlinetranslator.app.history.Session
import com.offlinetranslator.app.history.Utterance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 12-31 设置“对话记录保留多久”和备份文件的设置值编码 */
class HistoryPruneTest {
    private val day = HistoryPrune.DAY_MS
    private fun sess(id: String, last: Long, fav: Boolean = false) = Session(
        id, last - 1000, Lang.ZH, Lang.EN,
        utterances = listOf(Utterance("$id-u", last, Side.ME, Lang.ZH, Lang.EN, "你好", "hello", favorite = fav)),
    )

    @Test fun 一直保留时不删() {
        assertNull(HistoryPrune.cutoff(0, 100 * day))
    }

    @Test fun 只删过期的_收藏过和正在续写的留着() {
        val now = 100 * day
        val cut = HistoryPrune.cutoff(30, now)!!
        val list = listOf(
            sess("old", now - 40 * day),
            sess("oldFav", now - 40 * day, fav = true),
            sess("oldCurrent", now - 40 * day),
            sess("new", now - 2 * day),
        )
        assertEquals(listOf("old"), HistoryPrune.expired(list, cut, currentId = "oldCurrent").map { it.id })
    }

    @Test fun 备份的设置值按原类型来回() {
        val m = mapOf<String, Any?>("a" to true, "b" to 3, "c" to 5L, "d" to 1.5f, "e" to "x", "f" to setOf("zh", "en"))
        val back = AppBackup.decodePrefs(AppBackup.encodePrefs(m))
        assertEquals(m, back)
    }
}
