package com.offlinetranslator.app

import com.offlinetranslator.app.tts.ThaiG2p
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 泰语朗读的“文字 → 读音符号”（D-002R）：和电脑对照版 tests/bench/thai_g2p.py 逐句一致。
 * 期望值由 `python3 tests/bench/thai_g2p.py --expected` 生成（200 句日常话 + 数字钟点单位字母等写法 + 50 个词典外生词）。
 */
class ThaiG2pTest {
    private val g by lazy { File("src/main/assets/tts/th-g2p.tsv.gz.dat").inputStream().use { ThaiG2p(it) } }
    private val expected by lazy { JSONObject(File("src/test/resources/thai_g2p_expected.json").readText()) }

    @Test fun sentencesMatchPythonMirror() {
        val rows = expected.getJSONArray("sentences")
        assertTrue(rows.length() >= 200)
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val text = r.getString("text")
            assertEquals(text, r.getString("ph"), g.phonemes(text))
            val ids = r.getJSONArray("ids")
            assertArrayEquals(text, LongArray(ids.length()) { ids.getLong(it) }, g.ids(text))
            // 男声 Vachana 用同一套读音，只是符号写法不同
            assertEquals(text, r.getString("vph"), g.vachanaSymbols(text))
            val vids = r.getJSONArray("vids")
            assertArrayEquals(text, LongArray(vids.length()) { vids.getLong(it) }, g.vachanaIds(text))
        }
    }

    @Test fun unknownWordsSpelledByRule() {
        val rows = expected.getJSONArray("spell")
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            assertEquals(r.getString("word"), r.getString("ph"), ThaiG2p.spell(r.getString("word")))
        }
    }

    @Test fun numbersClockUnitsLetters() {
        assertEquals("หนึ่งพันสองร้อยห้าสิบ", ThaiG2p.normalize("1,250"))
        assertEquals("ยี่สิบเอ็ด", ThaiG2p.normalize("21"))
        assertEquals("สิบสี่นาฬิกาสามสิบนาที", ThaiG2p.normalize("14:30 น."))
        assertEquals("ยี่สิบเปอร์เซ็นต์", ThaiG2p.normalize("20%"))
        assertEquals("ซีเอหนึ่งสองสาม", ThaiG2p.normalize("CA123"))
        assertEquals("สิบสองกิโลเมตร", ThaiG2p.normalize("12 km"))
        assertEquals("ทำ", ThaiG2p.normalize("ทํา"))
    }

    @Test fun idsWrappedAndCapped() {
        val ids = g.ids("สวัสดีครับ ".repeat(200))
        assertEquals(510, ids.size)
        assertEquals(0L, ids.first())
        assertEquals(0L, ids.last())
        assertEquals(2, g.ids("").size)
    }
}
