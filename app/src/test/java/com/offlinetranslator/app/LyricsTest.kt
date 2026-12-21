package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lyrics
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** 歌曲字幕歌词库逻辑：和 tests/media_cap/lyrics.py 逐条一致（G-mirror，镜像 lyrics） */
class LyricsTest {
    private val data by lazy { JSONObject(javaClass.classLoader!!.getResource("lyrics_expected.json")!!.readText()) }

    private fun strs(a: JSONArray) = (0 until a.length()).map { a.getString(it) }

    @Test
    fun parseAndLineAtMatchPython() {
        val pos = data.getJSONArray("pos")
        val arr = data.getJSONArray("lrc")
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val got = Lyrics.parseLrc(c.getString("text"))
            val exp = c.getJSONArray("lines")
            assertEquals("第 $i 首行数", exp.length(), got.size)
            for (k in 0 until exp.length()) {
                assertEquals("第 $i 首第 $k 行时间", exp.getJSONArray(k).getLong(0), got[k].ms)
                assertEquals("第 $i 首第 $k 行文字", exp.getJSONArray(k).getString(1), got[k].text)
            }
            val at = c.getJSONArray("at")
            for (k in 0 until pos.length()) assertEquals("第 $i 首 位置 ${pos.getLong(k)}", at.getInt(k), Lyrics.lineAt(got, pos.getLong(k)))
        }
    }

    @Test
    fun titleArtistMatchPython() {
        val t = data.getJSONArray("title")
        for (i in 0 until t.length()) {
            val c = t.getJSONObject(i)
            assertEquals("歌名 $i", c.getString("clean"), Lyrics.cleanTitle(c.getString("t")))
            assertEquals("歌名别名 $i", strs(c.getJSONArray("keys")).sorted(), Lyrics.titleKeys(c.getString("t")).sorted())
        }
        val a = data.getJSONArray("artist")
        for (i in 0 until a.length()) {
            val c = a.getJSONObject(i)
            assertEquals("歌手 $i", c.getString("first"), Lyrics.firstArtist(c.getString("a")))
        }
    }

    @Test
    fun pickMatchesPython() {
        val arr = data.getJSONArray("pick")
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val cands = c.getJSONArray("cands").let { ca ->
                (0 until ca.length()).map { k ->
                    val o = ca.getJSONObject(k)
                    Lyrics.Cand(
                        o.getString("trackName"), o.getString("artistName"),
                        if (o.isNull("duration")) null else o.getDouble("duration"),
                        if (o.isNull("syncedLyrics")) null else o.getString("syncedLyrics"),
                        if (o.isNull("plainLyrics")) null else o.getString("plainLyrics"),
                        o.getBoolean("instrumental"),
                    )
                }
            }
            val dur = if (c.isNull("dur")) null else c.getDouble("dur")
            val got = Lyrics.pick(cands, c.getString("title"), c.getString("artist"), dur)
            assertEquals("挑歌 $i ${c.getString("title")}", c.getInt("picked"), got?.let { cands.indexOf(it) } ?: -1)
        }
    }

    @Test
    fun langMatchesPython() {
        val arr = data.getJSONArray("lang")
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val exp = if (c.isNull("lang")) null else c.getString("lang")
            assertEquals("语言 ${c.getString("text")}", exp, Lyrics.guessLang(c.getString("text")))
        }
    }
}
