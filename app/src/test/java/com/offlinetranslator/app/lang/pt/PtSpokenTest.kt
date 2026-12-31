package com.offlinetranslator.app.lang.pt

import org.junit.Assert.assertEquals
import org.junit.Test

/** 葡萄牙语朗读前把数字写成词（D-001SP）；期望值由 tests/lang/shared/gen_es_pt_spoken_tests.py 用对照实现算出，别手改 */
class PtSpokenTest {
    @Test fun cardinals() {
        assertEquals("zero", PtSpoken.number(0L))
        assertEquals("um", PtSpoken.number(1L))
        assertEquals("quinze", PtSpoken.number(15L))
        assertEquals("dezesseis", PtSpoken.number(16L))
        assertEquals("vinte e um", PtSpoken.number(21L))
        assertEquals("vinte e dois", PtSpoken.number(22L))
        assertEquals("trinta", PtSpoken.number(30L))
        assertEquals("trinta e um", PtSpoken.number(31L))
        assertEquals("noventa e nove", PtSpoken.number(99L))
        assertEquals("cem", PtSpoken.number(100L))
        assertEquals("cento e um", PtSpoken.number(101L))
        assertEquals("cento e vinte e um", PtSpoken.number(121L))
        assertEquals("duzentos", PtSpoken.number(200L))
        assertEquals("quinhentos", PtSpoken.number(500L))
        assertEquals("setecentos", PtSpoken.number(700L))
        assertEquals("novecentos", PtSpoken.number(900L))
        assertEquals("novecentos e noventa e nove", PtSpoken.number(999L))
        assertEquals("mil", PtSpoken.number(1000L))
        assertEquals("mil e um", PtSpoken.number(1001L))
        assertEquals("mil e cem", PtSpoken.number(1100L))
        assertEquals("mil duzentos e cinquenta", PtSpoken.number(1250L))
        assertEquals("dois mil e vinte e seis", PtSpoken.number(2026L))
        assertEquals("vinte e um mil", PtSpoken.number(21000L))
        assertEquals("trinta e um mil", PtSpoken.number(31000L))
        assertEquals("cem mil", PtSpoken.number(100000L))
        assertEquals("cento e um mil", PtSpoken.number(101000L))
        assertEquals("um milhão", PtSpoken.number(1000000L))
        assertEquals("um milhão e quinhentos mil", PtSpoken.number(1500000L))
        assertEquals("dois milhões", PtSpoken.number(2000000L))
        assertEquals("vinte e um milhões", PtSpoken.number(21000000L))
        assertEquals("um bilhão", PtSpoken.number(1000000000L))
        assertEquals("três bilhões", PtSpoken.number(3000000000L))
        assertEquals("um bilhão e um milhão e um", PtSpoken.number(1001000001L))
    }

    @Test fun sentences() {
        assertEquals("O voo sai às sete e quarenta.", PtSpoken.verbalize("O voo sai às 7:40."))
        assertEquals("A gente se vê às nove.", PtSpoken.verbalize("A gente se vê às 9:00."))
        assertEquals("Estou com trinta e oito vírgula cinco de febre.", PtSpoken.verbalize("Estou com 38,5 de febre."))
        assertEquals("Custa R\$ mil duzentos e cinquenta vírgula cinquenta.", PtSpoken.verbalize("Custa R\$ 1.250,50."))
        assertEquals("São dois mil e quinhentos reais.", PtSpoken.verbalize("São 2.500 reais."))
        assertEquals("quinze por cento a menos.", PtSpoken.verbalize("15% a menos."))
        assertEquals("Portão vinte e um, voo LA três cinco oito dois.", PtSpoken.verbalize("Portão 21, voo LA3582."))
        assertEquals("Ônibus cento e doze.", PtSpoken.verbalize("Ônibus 112."))
        assertEquals("Sem números.", PtSpoken.verbalize("Sem números."))
    }
}
