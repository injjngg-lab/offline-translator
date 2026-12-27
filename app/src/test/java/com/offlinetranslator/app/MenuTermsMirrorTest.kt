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
            if (c.has("exact_tail")) {   // D-008P：菜名带数字尾巴
                val wantTail = if (c.isNull("exact_tail")) null else c.getString("exact_tail")
                val gotTail = terms.exactTail(c.getString("text"), c.getString("lang"), c.getString("tgt"))
                if (wantTail != gotTail) { bad++; if (msgs.size < 5) msgs += "带尾巴 ${c.getString("text")}: $wantTail ≠ $gotTail" }
            }
        }
        assertEquals(msgs.joinToString("\n"), 0, bad)
    }

    @Test
    fun fixCurrencyMatchesPython() {   // D-008P：原文当地货币、译文写成“元”时改回
        val fs = JSONObject(res("menu_terms_expected.json")).getJSONArray("fix_currency")
        for (k in 0 until fs.length()) {
            val c = fs.getJSONObject(k)
            val lang = c.getString("lang")
            assertEquals(c.getString("src"), c.getString("fixed"), MenuTerms.fixCurrency(c.getString("src"), c.getString("out"), lang, if (lang == "zh") "en" else "zh"))
        }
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
