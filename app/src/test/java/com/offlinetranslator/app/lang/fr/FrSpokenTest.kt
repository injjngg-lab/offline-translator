package com.offlinetranslator.app.lang.fr

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.Langs
import org.junit.Assert.assertEquals
import org.junit.Test

/** 法语朗读前的数字读法（lang/fr/FrSpoken） */
class FrSpokenTest {
    @Test
    fun cardinals() {
        val want = mapOf(
            0L to "zéro", 1L to "un", 16L to "seize", 17L to "dix-sept", 21L to "vingt et un", 22L to "vingt-deux",
            70L to "soixante-dix", 71L to "soixante et onze", 77L to "soixante-dix-sept", 80L to "quatre-vingts",
            81L to "quatre-vingt-un", 90L to "quatre-vingt-dix", 91L to "quatre-vingt-onze", 99L to "quatre-vingt-dix-neuf",
            100L to "cent", 101L to "cent un", 200L to "deux cents", 201L to "deux cent un", 412L to "quatre cent douze",
            1000L to "mille", 1967L to "mille neuf cent soixante-sept", 2000L to "deux mille", 6213L to "six mille deux cent treize",
            80000L to "quatre-vingt mille", 200000L to "deux cent mille", 1000000L to "un million",
            2500000L to "deux millions cinq cent mille", 3000000000L to "trois milliards",
        )
        want.forEach { (n, s) -> assertEquals(s, FrSpoken.number(n)) }
    }

    @Test
    fun sentences() {
        assertEquals("Mon avion décolle à sept heures quarante.", FrSpoken.verbalize("Mon avion décolle à 7:40."))
        assertEquals("Rendez-vous jeudi à quatorze heures quinze.", FrSpoken.verbalize("Rendez-vous jeudi à 14h15."))
        assertEquals("On se voit à une heure.", FrSpoken.verbalize("On se voit à 1:00."))
        assertEquals("Ça ouvre à neuf heures.", FrSpoken.verbalize("Ça ouvre à 9 h."))
        assertEquals("Un ticket coûte deux euros cinquante.", FrSpoken.verbalize("Un ticket coûte 2,50 €."))
        assertEquals("Ça fait cinquante-huit euros.", FrSpoken.verbalize("Ça fait 58 €."))
        assertEquals("J'ai trente-huit virgule cinq de fièvre.", FrSpoken.verbalize("J'ai 38,5 de fièvre."))
        assertEquals("Une remise de vingt pour cent.", FrSpoken.verbalize("Une remise de 20 %."))
        assertEquals("Il y a quinze mille personnes.", FrSpoken.verbalize("Il y a 15 000 personnes."))
        assertEquals("En deux mille vingt-quatre cent cinquante personnes.", FrSpoken.verbalize("En 2024 150 personnes."))
        assertEquals("Chambre quatre cent douze, porte K quarante-trois.", FrSpoken.verbalize("Chambre 412, porte K43."))
        assertEquals("Bonjour, ça va ?", FrSpoken.verbalize("Bonjour, ça va ?"))
    }

    @Test
    fun moduleUsesIt() {
        assertEquals(FrSpoken.verbalize("Voie 9"), Langs.of(Lang.FR).ttsText("Voie 9"))
    }

    @Test
    fun lidHeadAndAsr() {
        assertEquals(6f, Langs.of(Lang.FR).lidHeadSeconds)
        assertEquals(null, Langs.of(Lang.ZH).lidHeadSeconds)
        assertEquals("fr", Langs.of(Lang.FR).cohereLang)
    }
}
