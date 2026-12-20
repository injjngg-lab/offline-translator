package com.offlinetranslator.app

import com.offlinetranslator.app.ocr.MenuTerms
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** 菜名词表匹配和 Python 对照实现（tests/ocr/menu_terms.py）逐条一致（G-mirror，D-001P） */
class MenuTermsMirrorTest {
    private fun res(name: String): String {
        val u = javaClass.classLoader!!.getResource(name)
        return if (u != null) u.readText() else File("src/test/resources/$name").readText()
    }

    private fun asset(): String =
        listOf(File("src/main/assets/lexicon/menu_terms.json"), File("app/src/main/assets/lexicon/menu_terms.json")).first { it.exists() }.readText()

    @Test
    fun lookupMatchesPython() {
        val terms = MenuTerms.parse(asset())
        val exp = JSONObject(res("menu_terms_expected.json"))
        val cs = exp.getJSONArray("cases")
        var bad = 0
        val msgs = ArrayList<String>()
        for (k in 0 until cs.length()) {
            val c = cs.getJSONObject(k)
            val want = c.getJSONArray("terms").let { a -> (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } } }
            val got = terms.lookup(c.getString("text"), c.getString("lang"), c.getString("tgt"))
            if (want != got) { bad++; if (msgs.size < 5) msgs += "${c.getString("lang")} ${c.getString("text")}: $want ≠ $got" }
            val wantExact = if (c.isNull("exact")) null else c.getString("exact")
            val gotExact = terms.exact(c.getString("text"), c.getString("lang"), c.getString("tgt"))
            if (wantExact != gotExact) { bad++; if (msgs.size < 5) msgs += "整块 ${c.getString("text")}: $wantExact ≠ $gotExact" }
        }
        assertEquals(msgs.joinToString("\n"), 0, bad)
    }

    @Test
    fun menuPageMatchesPython() {
        val ps = JSONObject(res("menu_terms_expected.json")).getJSONArray("menu_page")
        for (k in 0 until ps.length()) {
            val p = ps.getJSONObject(k)
            val a = p.getJSONArray("prices")
            val t = p.getJSONArray("texts")
            assertEquals(p.getBoolean("out"), MenuTerms.isMenuPage((0 until a.length()).map { a.getBoolean(it) }, (0 until t.length()).map { t.getString(it) }))
        }
    }
}
