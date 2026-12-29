package com.offlinetranslator.app.lang.de

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.Langs
import org.junit.Assert.assertEquals
import org.junit.Test

/** 德语朗读前的数字读法（lang/de/DeSpoken） */
class DeSpokenTest {
    @Test
    fun cardinals() {
        val want = mapOf(
            0L to "null", 1L to "eins", 7L to "sieben", 12L to "zwölf", 16L to "sechzehn", 17L to "siebzehn",
            21L to "einundzwanzig", 30L to "dreißig", 44L to "vierundvierzig", 99L to "neunundneunzig",
            100L to "hundert", 101L to "hunderteins", 121L to "hunderteinundzwanzig", 412L to "vierhundertzwölf",
            1000L to "tausend", 1001L to "tausendeins", 1100L to "tausendeinhundert", 1967L to "tausendneunhundertsiebenundsechzig",
            21000L to "einundzwanzigtausend", 201000L to "zweihunderteintausend", 1000000L to "eine Million",
            2500000L to "zwei Millionen fünfhunderttausend", 3000000000L to "drei Milliarden",
        )
        want.forEach { (n, s) -> assertEquals(s, DeSpoken.number(n)) }
    }

    @Test
    fun sentences() {
        assertEquals("Meine Maschine geht um sieben Uhr vierzig.", DeSpoken.verbalize("Meine Maschine geht um 7:40."))
        assertEquals("Wir treffen uns um vierzehn Uhr fünfzehn.", DeSpoken.verbalize("Wir treffen uns um 14:15 Uhr."))
        assertEquals("Wir treffen uns um neun Uhr dreißig.", DeSpoken.verbalize("Wir treffen uns um 9.30 Uhr."))
        assertEquals("Komm um ein Uhr.", DeSpoken.verbalize("Komm um 1:00."))
        assertEquals("Boarding ist um sieben Uhr.", DeSpoken.verbalize("Boarding ist um 7 Uhr."))
        assertEquals("Eine Fahrkarte kostet drei Euro achtzig.", DeSpoken.verbalize("Eine Fahrkarte kostet 3,80 €."))
        assertEquals("Das macht neunundfünfzig Euro.", DeSpoken.verbalize("Das macht 59 €."))
        assertEquals("Ich habe achtunddreißig Komma fünf Fieber.", DeSpoken.verbalize("Ich habe 38,5 Fieber."))
        assertEquals("Zwanzig Prozent Rabatt? Nein, zwanzig Prozent.", DeSpoken.verbalize("Zwanzig Prozent Rabatt? Nein, 20 %."))
        assertEquals("Es sind fünfzehntausend Leute.", DeSpoken.verbalize("Es sind 15.000 Leute."))
        assertEquals("Zimmer vierhundertzwölf, Gate B vierundvierzig.", DeSpoken.verbalize("Zimmer 412, Gate B44."))
        assertEquals("Wir treffen uns am fünfzehnten März um achtzehn Uhr dreißig.", DeSpoken.verbalize("Wir treffen uns am 15. März um 18:30 Uhr."))
        assertEquals("Am ersten Mai, bis zum einunddreißigsten Mai.", DeSpoken.verbalize("Am 1. Mai, bis zum 31. Mai."))
        assertEquals("Guten Tag, wie geht's?", DeSpoken.verbalize("Guten Tag, wie geht's?"))
    }

    @Test
    fun moduleUsesIt() {
        assertEquals(DeSpoken.verbalize("Gleis 9"), Langs.of(Lang.DE).ttsText("Gleis 9"))
    }

    @Test
    fun lidHeadAndAsr() {
        assertEquals(6f, Langs.of(Lang.DE).lidHeadSeconds)
        assertEquals(null, Langs.of(Lang.ZH).lidHeadSeconds)
        assertEquals("de", Langs.of(Lang.DE).cohereLang)
    }
}
