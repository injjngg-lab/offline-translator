package com.offlinetranslator.app.history

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Side
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class HistoryStoreTest {
    private lateinit var dir: File
    private val scopes = mutableListOf<CoroutineScope>()
    private var now = 1_700_000_000_000L
    private val minute = 60_000L

    @Before fun setUp() { dir = Files.createTempDirectory("history").toFile() }

    @After fun tearDown() {
        scopes.forEach { it.cancel() }
        dir.deleteRecursively()
    }

    private fun newStore(): HistoryStore {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scopes += scope
        return HistoryStore(dir, clock = { now }, scope = scope)
    }

    private suspend fun HistoryStore.say(side: Side, src: String, dst: String, from: Lang = Lang.ZH, to: Lang = Lang.EN) =
        append(side, if (side == Side.ME) from else to, if (side == Side.ME) to else from, src, dst, now)!!

    @Test fun redoReplacesTheOriginalUtterance() = runBlocking {
        val a = newStore()
        a.say(Side.ME, "你好", "Hello")
        now += minute
        val orig = a.say(Side.PARTNER, "I want too go", "我想去")
        val id = a.listSessions().single().id
        assertEquals(true, a.toggleFavorite(id, orig.id))
        now += minute
        // 改原文后重翻：换掉原来那句，时间、收藏不变，句数不变
        a.replaceOrAppend(Side.PARTNER, Lang.EN, Lang.ZH, "I want too go", "我想去", "I want to go home", "我想回家")
        val s = a.getSession(id)!!
        assertEquals(2, s.utterances.size)
        val u = s.utterances.last()
        assertEquals(orig.id, u.id)
        assertEquals(orig.timestamp, u.timestamp)
        assertTrue(u.favorite)
        assertEquals("I want to go home", u.srcText)
        assertEquals("我想回家", u.dstText)
        // 找不到原来那句：照常新记一句
        a.replaceOrAppend(Side.ME, Lang.ZH, Lang.EN, "没记过的", "never", "新的一句", "A new one")
        assertEquals(3, a.getSession(id)!!.utterances.size)
    }

    @Test fun roundTripSurvivesReload() = runBlocking {
        val a = newStore()
        a.say(Side.ME, "你好", "Hello")
        now += minute
        a.say(Side.PARTNER, "Nice to meet you", "很高兴认识你")
        val id = a.listSessions().single().id
        val fav = a.getSession(id)!!.utterances.first()
        assertEquals(true, a.toggleFavorite(id, fav.id))
        a.rename(id, "机场问路")

        val b = newStore()
        val s = b.getSession(id)!!
        assertEquals(a.getSession(id), s)
        assertEquals("机场问路", s.title)
        assertEquals(Lang.ZH, s.langA)
        assertEquals(Lang.EN, s.langB)
        assertEquals(listOf(Side.ME, Side.PARTNER), s.utterances.map { it.side })
        assertEquals(Lang.EN, s.utterances[1].srcLang)
        assertTrue(s.utterances[0].favorite)
        assertFalse(s.utterances[1].favorite)
        assertEquals(1, b.favorites().size)
        // 不应留下临时文件
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test fun specialCharactersAndCorruptFiles() = runBlocking {
        val a = newStore()
        val text = "引号\"、换行\n、反斜杠\\、emoji 😀、ภาษาไทย"
        a.say(Side.ME, text, "Tiếng Việt", to = Lang.VI)
        File(dir, "broken.json").writeText("{not json")
        File(dir, "left.json.tmp").writeText("half")
        val b = newStore()
        val s = b.listSessions().single()
        assertEquals(text, b.getSession(s.id)!!.utterances.single().srcText)
        assertFalse(File(dir, "left.json.tmp").exists())
    }

    @Test fun sessionsListedNewestFirstAndAutoSplit() = runBlocking {
        val st = newStore()
        st.say(Side.ME, "第一段", "first")
        now += 10 * minute
        st.say(Side.PARTNER, "still first", "仍是第一段")   // 方向相反但语言对相同：同一会话
        assertEquals(1, st.listSessions().size)

        now += 31 * minute                                   // 超过 30 分钟：新会话
        st.say(Side.ME, "第二段", "second")
        now += minute
        st.say(Side.ME, "第三段", "ダイサン", to = Lang.JA)   // 语言对变化：新会话

        val list = st.listSessions()
        assertEquals(3, list.size)
        assertEquals(listOf("第三段", "第二段", "第一段"), list.map { it.preview })
        assertEquals(2, list[2].count)
        assertEquals(st.sessions.value, list)
    }

    @Test fun startSessionForcesNewOnlyWhenUsed() = runBlocking {
        val st = newStore()
        st.say(Side.ME, "一", "one")
        val forced = st.startSession(Lang.ZH, Lang.EN)
        assertEquals(1, st.listSessions().size)          // 空会话不出现在列表
        assertNotNull(st.getSession(forced.id))
        now += minute
        st.say(Side.ME, "二", "two")
        val list = st.listSessions()
        assertEquals(2, list.size)
        assertEquals(forced.id, list.first().id)
    }

    @Test fun blankTextIgnored() = runBlocking {
        val st = newStore()
        assertNull(st.append(Side.ME, Lang.ZH, Lang.EN, "  ", "", now))
        assertTrue(st.listSessions().isEmpty())
    }

    @Test fun searchMatchesSourceOrTranslation() = runBlocking {
        val st = newStore()
        st.say(Side.ME, "火车站在哪里", "Where is the train station")
        now += minute
        st.say(Side.PARTNER, "Go straight", "一直往前走")
        now += minute
        st.say(Side.ME, "谢谢", "Thank you")

        assertEquals(listOf("火车站在哪里"), st.search("火车").map { it.utterance.srcText })
        assertEquals(listOf("火车站在哪里"), st.search("TRAIN").map { it.utterance.srcText })   // 忽略大小写
        assertEquals(listOf("Go straight"), st.search("往前").map { it.utterance.srcText })      // 匹配译文
        assertTrue(st.search("   ").isEmpty())
        assertTrue(st.search("不存在").isEmpty())
        // 新的在前
        val hits = st.search("e")
        assertEquals(hits.sortedByDescending { it.utterance.timestamp }, hits)
        assertEquals(st.listSessions().single().id, hits.first().session.id)
    }

    @Test fun deleteUtteranceSessionAndClear() = runBlocking {
        val st = newStore()
        val u1 = st.say(Side.ME, "一", "one")
        now += minute
        val u2 = st.say(Side.ME, "二", "two")
        val id = st.listSessions().single().id

        assertTrue(st.deleteUtterance(id, u1.id))
        assertFalse(st.deleteUtterance(id, u1.id))
        assertEquals(listOf(u2.id), st.getSession(id)!!.utterances.map { it.id })

        val snapshot = st.getSession(id)!!
        assertTrue(st.deleteUtterance(id, u2.id))         // 删到不剩：会话一起删除
        assertNull(st.getSession(id))
        assertTrue(st.listSessions().isEmpty())
        assertFalse(File(dir, "$id.json").exists())

        st.restore(snapshot)                               // 撤销
        assertEquals(snapshot, st.getSession(id))

        now += minute
        st.say(Side.ME, "三", "three", to = Lang.TH)
        assertEquals(2, st.listSessions().size)
        assertTrue(st.deleteSession(id))
        assertFalse(st.deleteSession(id))
        assertEquals(1, newStore().listSessions().size)

        st.clearAll()
        assertTrue(st.listSessions().isEmpty())
        assertTrue(st.sessions.value.isEmpty())
        assertTrue(newStore().listSessions().isEmpty())
        // 清空后再说话从新会话开始
        val again = st.say(Side.ME, "四", "four")
        assertNotEquals(id, st.listSessions().single().id)
        assertEquals(again, st.listSessions().single().let { st.getSession(it.id)!!.utterances.single() })
    }

    /** R92：整个清除之后，清除前就开始处理的那句不许写回来；收藏的句子跟着对话一起清掉 */
    @Test fun wipeBlocksLateAppends() = runBlocking {
        val st = newStore()
        val old = st.say(Side.ME, "第一次用", "first use")
        st.toggleFavorite(st.listSessions().single().id, old.id)
        assertEquals(1, st.favorites().size)
        val since = st.epoch
        st.wipe()
        assertNull(st.append(Side.ME, Lang.ZH, Lang.EN, "清除前没译完的", "late one", now, since))
        assertTrue(st.listSessions().isEmpty())
        assertTrue(st.favorites().isEmpty())
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".json") })
        // 清除之后新说的照常存，而且是新的一段
        assertNotNull(st.append(Side.ME, Lang.ZH, Lang.EN, "第二次用", "second use", now, st.epoch))
        assertEquals(1, newStore().listSessions().single().count)
        // 平时的“清空全部对话记录”不作废手上的话
        val s2 = st.epoch
        st.clearAll()
        assertEquals(s2, st.epoch)
    }

    @Test fun reloadContinuesRecentSession() = runBlocking {
        val a = newStore()
        a.say(Side.ME, "一", "one")
        now += 5 * minute
        val b = newStore()                                  // 重启 App 后 5 分钟内继续说
        b.say(Side.PARTNER, "two", "二")
        assertEquals(1, b.listSessions().size)
        assertEquals(2, b.listSessions().single().count)
    }

    @Test fun toggleFavoriteUnknownReturnsNull() = runBlocking {
        val st = newStore()
        assertNull(st.toggleFavorite("nope", "nope"))
        val u = st.say(Side.ME, "一", "one")
        val id = st.listSessions().single().id
        assertEquals(true, st.toggleFavorite(id, u.id))
        assertEquals(1, st.listSessions().single().favoriteCount)
        assertEquals(false, st.toggleFavorite(id, u.id))
        assertTrue(st.favorites().isEmpty())
    }
}
