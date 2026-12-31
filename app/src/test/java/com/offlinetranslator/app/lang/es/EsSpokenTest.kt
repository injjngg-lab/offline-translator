package com.offlinetranslator.app.lang.es

import org.junit.Assert.assertEquals
import org.junit.Test

/** 西班牙语朗读前把数字写成词（D-001SP）；期望值由 tests/lang/shared/gen_es_pt_spoken_tests.py 用对照实现算出，别手改 */
class EsSpokenTest {
    @Test fun cardinals() {
        assertEquals("cero", EsSpoken.number(0L))
        assertEquals("uno", EsSpoken.number(1L))
        assertEquals("quince", EsSpoken.number(15L))
        assertEquals("dieciséis", EsSpoken.number(16L))
        assertEquals("veintiuno", EsSpoken.number(21L))
        assertEquals("veintidós", EsSpoken.number(22L))
        assertEquals("treinta", EsSpoken.number(30L))
        assertEquals("treinta y uno", EsSpoken.number(31L))
        assertEquals("noventa y nueve", EsSpoken.number(99L))
        assertEquals("cien", EsSpoken.number(100L))
        assertEquals("ciento uno", EsSpoken.number(101L))
        assertEquals("ciento veintiuno", EsSpoken.number(121L))
        assertEquals("doscientos", EsSpoken.number(200L))
        assertEquals("quinientos", EsSpoken.number(500L))
        assertEquals("setecientos", EsSpoken.number(700L))
        assertEquals("novecientos", EsSpoken.number(900L))
        assertEquals("novecientos noventa y nueve", EsSpoken.number(999L))
        assertEquals("mil", EsSpoken.number(1000L))
        assertEquals("mil uno", EsSpoken.number(1001L))
        assertEquals("mil cien", EsSpoken.number(1100L))
        assertEquals("mil doscientos cincuenta", EsSpoken.number(1250L))
        assertEquals("dos mil veintiséis", EsSpoken.number(2026L))
        assertEquals("veintiún mil", EsSpoken.number(21000L))
        assertEquals("treinta y un mil", EsSpoken.number(31000L))
        assertEquals("cien mil", EsSpoken.number(100000L))
        assertEquals("ciento un mil", EsSpoken.number(101000L))
        assertEquals("un millón", EsSpoken.number(1000000L))
        assertEquals("un millón quinientos mil", EsSpoken.number(1500000L))
        assertEquals("dos millones", EsSpoken.number(2000000L))
        assertEquals("veintiún millones", EsSpoken.number(21000000L))
        assertEquals("mil millones", EsSpoken.number(1000000000L))
        assertEquals("tres mil millones", EsSpoken.number(3000000000L))
        assertEquals("mil un millones uno", EsSpoken.number(1001000001L))
    }

    @Test fun sentences() {
        assertEquals("El vuelo sale a las siete cuarenta.", EsSpoken.verbalize("El vuelo sale a las 7:40."))
        assertEquals("Nos vemos a las nueve.", EsSpoken.verbalize("Nos vemos a las 9:00."))
        assertEquals("Son las nueve cero cinco.", EsSpoken.verbalize("Son las 9:05."))
        assertEquals("Tengo treinta y ocho coma cinco de fiebre.", EsSpoken.verbalize("Tengo 38,5 de fiebre."))
        assertEquals("Cuesta mil doscientos cincuenta pesos.", EsSpoken.verbalize("Cuesta 1.250 pesos."))
        assertEquals("Son mil doscientos cincuenta dólares.", EsSpoken.verbalize("Son 1,250 dólares."))
        assertEquals("Un quince por ciento menos.", EsSpoken.verbalize("Un 15% menos."))
        assertEquals("Puerta veintiuno, vuelo AM cinco ocho tres.", EsSpoken.verbalize("Puerta 21, vuelo AM583."))
        assertEquals("Habitación B uno dos.", EsSpoken.verbalize("Habitación B12."))
        assertEquals("Sin números.", EsSpoken.verbalize("Sin números."))
    }
}
