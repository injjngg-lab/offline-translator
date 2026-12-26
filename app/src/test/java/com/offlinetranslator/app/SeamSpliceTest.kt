package com.offlinetranslator.app

import com.offlinetranslator.app.mt.SeamSplice
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** D-007E 拼接再截必须与 tests/bench/seam_splice.py 一致；seam_splice_expected.json 由 `python3 tests/bench/seam_splice.py --gen` 生成 */
class SeamSpliceTest {
    private val expected = JSONObject(javaClass.classLoader!!.getResource("seam_splice_expected.json")!!.readText())

    @Test
    fun casesMatchPython() {
        val cases = expected.getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val ls = SeamSplice.lastSentence(c.getString("prev"))
            val (head, rest) = SeamSplice.firstSentence(c.getString("cur"))
            assertEquals(c.getString("last"), ls)
            assertEquals(c.getString("head"), head)
            assertEquals(c.getString("rest"), rest)
            assertEquals(c.getString("joined"), SeamSplice.join(ls, head))
            val want = if (c.isNull("trimmed")) null else c.getString("trimmed")
            assertEquals(c.getString("spliced"), want,
                SeamSplice.trim(c.getString("prev_out"), c.getString("spliced"), SeamSplice.words(ls), SeamSplice.words(head)))
        }
    }

    /** 真机诊断那类：后半截单独翻会少了“不是因为…而是因为”的衔接 */
    @Test
    fun keepsOnlyNewPart() {
        assertEquals("而是因为老板一直逼她。",
            SeamSplice.trim("她辞职了,但并不是因为工作时间长。", "她辞职了,但并不是因为工作时间长,而是因为老板一直逼她。", 10, 7))
        // 完全对不上：退回单独翻
        assertEquals(null, SeamSplice.trim("这是个大的。", "没错,我们今天的计划。", 3, 7))
    }
}
