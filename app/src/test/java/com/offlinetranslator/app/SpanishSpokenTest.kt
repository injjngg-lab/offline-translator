package com.offlinetranslator.app

import com.offlinetranslator.app.tts.SpanishSpoken
import org.junit.Assert.assertEquals
import org.junit.Test

/** 西班牙语朗读前把数字写成词（D-001SP）；期望值由 tests/bench/gen_es_pt_spoken_tests.py 用对照实现算出，别手改 */
class SpanishSpokenTest {
    @Test fun cardinals() {
        assertEquals("cero", SpanishSpoken.number(0L))
        assertEquals("uno", SpanishSpoken.number(1L))
        assertEquals("quince", SpanishSpoken.number(15L))
        assertEquals("dieciséis", SpanishSpoken.number(16L))
        assertEquals("veintiuno", SpanishSpoken.number(21L))
        assertEquals("veintidós", SpanishSpoken.number(22L))
        assertEquals("treinta", SpanishSpoken.number(30L))
        assertEquals("treinta y uno", SpanishSpoken.number(31L))
        assertEquals("noventa y nueve", SpanishSpoken.number(99L))
        assertEquals("cien", SpanishSpoken.number(100L))
        assertEquals("ciento uno", SpanishSpoken.number(101L))
        assertEquals("ciento veintiuno", SpanishSpoken.number(121L))
        assertEquals("doscientos", SpanishSpoken.number(200L))
        assertEquals("quinientos", SpanishSpoken.number(500L))
        assertEquals("setecientos", SpanishSpoken.number(700L))
        assertEquals("novecientos", SpanishSpoken.number(900L))
        assertEquals("novecientos noventa y nueve", SpanishSpoken.number(999L))
        assertEquals("mil", SpanishSpoken.number(1000L))
        assertEquals("mil uno", SpanishSpoken.number(1001L))
        assertEquals("mil cien", SpanishSpoken.number(1100L))
        assertEquals("mil doscientos cincuenta", SpanishSpoken.number(1250L))
        assertEquals("dos mil veintiséis", SpanishSpoken.number(2026L))
        assertEquals("veintiún mil", SpanishSpoken.number(21000L))
        assertEquals("treinta y un mil", SpanishSpoken.number(31000L))
        assertEquals("cien mil", SpanishSpoken.number(100000L))
        assertEquals("ciento un mil", SpanishSpoken.number(101000L))
        assertEquals("un millón", SpanishSpoken.number(1000000L))
        assertEquals("un millón quinientos mil", SpanishSpoken.number(1500000L))
        assertEquals("dos millones", SpanishSpoken.number(2000000L))
        assertEquals("veintiún millones", SpanishSpoken.number(21000000L))
        assertEquals("mil millones", SpanishSpoken.number(1000000000L))
        assertEquals("tres mil millones", SpanishSpoken.number(3000000000L))
        assertEquals("mil un millones uno", SpanishSpoken.number(1001000001L))
    }

    @Test fun sentences() {
        assertEquals("El vuelo sale a las siete cuarenta.", SpanishSpoken.verbalize("El vuelo sale a las 7:40."))
        assertEquals("Nos vemos a las nueve.", SpanishSpoken.verbalize("Nos vemos a las 9:00."))
        assertEquals("Son las nueve cero cinco.", SpanishSpoken.verbalize("Son las 9:05."))
        assertEquals("Tengo treinta y ocho coma cinco de fiebre.", SpanishSpoken.verbalize("Tengo 38,5 de fiebre."))
        assertEquals("Cuesta mil doscientos cincuenta pesos.", SpanishSpoken.verbalize("Cuesta 1.250 pesos."))
        assertEquals("Son mil doscientos cincuenta dólares.", SpanishSpoken.verbalize("Son 1,250 dólares."))
        assertEquals("Un quince por ciento menos.", SpanishSpoken.verbalize("Un 15% menos."))
        assertEquals("Puerta veintiuno, vuelo AM cinco ocho tres.", SpanishSpoken.verbalize("Puerta 21, vuelo AM583."))
        assertEquals("Habitación B uno dos.", SpanishSpoken.verbalize("Habitación B12."))
        assertEquals("Sin números.", SpanishSpoken.verbalize("Sin números."))
    }
}
