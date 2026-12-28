package com.offlinetranslator.app

import com.offlinetranslator.app.asr.EnGhost
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** I3：Kotlin 的 EnGhost 和 Python 对照 tests/bench/en_ghost.py 逐条一致（en_ghost_expected.json 由 --gen 生成） */
class EnGhostTest {
    private val exp = JSONObject(javaClass.classLoader!!.getResource("en_ghost_expected.json")!!.readText())

    @Test fun sameThreshold() = assertEquals(exp.getDouble("MIN_AGREE"), EnGhost.MIN_AGREE, 1e-9)

    @Test fun sameAsPython() {
        val cases = exp.getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val m = c.getString("main"); val k = c.getString("check")
            assertEquals("$m ｜ $k", c.getDouble("agree"), EnGhost.agree(m, k), 1e-6)
            assertEquals("$m ｜ $k", c.getBoolean("ghost"), EnGhost.ghost(m, k))
        }
    }
}
