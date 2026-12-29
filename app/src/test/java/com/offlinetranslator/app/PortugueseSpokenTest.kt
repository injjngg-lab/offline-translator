package com.offlinetranslator.app

import com.offlinetranslator.app.tts.PortugueseSpoken
import org.junit.Assert.assertEquals
import org.junit.Test

/** 葡萄牙语朗读前把数字写成词（D-001SP）；期望值由 tests/bench/gen_es_pt_spoken_tests.py 用对照实现算出，别手改 */
class PortugueseSpokenTest {
    @Test fun cardinals() {
        assertEquals("zero", PortugueseSpoken.number(0L))
        assertEquals("um", PortugueseSpoken.number(1L))
        assertEquals("quinze", PortugueseSpoken.number(15L))
        assertEquals("dezesseis", PortugueseSpoken.number(16L))
        assertEquals("vinte e um", PortugueseSpoken.number(21L))
        assertEquals("vinte e dois", PortugueseSpoken.number(22L))
        assertEquals("trinta", PortugueseSpoken.number(30L))
        assertEquals("trinta e um", PortugueseSpoken.number(31L))
        assertEquals("noventa e nove", PortugueseSpoken.number(99L))
        assertEquals("cem", PortugueseSpoken.number(100L))
        assertEquals("cento e um", PortugueseSpoken.number(101L))
        assertEquals("cento e vinte e um", PortugueseSpoken.number(121L))
        assertEquals("duzentos", PortugueseSpoken.number(200L))
        assertEquals("quinhentos", PortugueseSpoken.number(500L))
        assertEquals("setecentos", PortugueseSpoken.number(700L))
        assertEquals("novecentos", PortugueseSpoken.number(900L))
        assertEquals("novecentos e noventa e nove", PortugueseSpoken.number(999L))
        assertEquals("mil", PortugueseSpoken.number(1000L))
        assertEquals("mil e um", PortugueseSpoken.number(1001L))
        assertEquals("mil e cem", PortugueseSpoken.number(1100L))
        assertEquals("mil duzentos e cinquenta", PortugueseSpoken.number(1250L))
        assertEquals("dois mil e vinte e seis", PortugueseSpoken.number(2026L))
        assertEquals("vinte e um mil", PortugueseSpoken.number(21000L))
        assertEquals("trinta e um mil", PortugueseSpoken.number(31000L))
        assertEquals("cem mil", PortugueseSpoken.number(100000L))
        assertEquals("cento e um mil", PortugueseSpoken.number(101000L))
        assertEquals("um milhão", PortugueseSpoken.number(1000000L))
        assertEquals("um milhão e quinhentos mil", PortugueseSpoken.number(1500000L))
        assertEquals("dois milhões", PortugueseSpoken.number(2000000L))
        assertEquals("vinte e um milhões", PortugueseSpoken.number(21000000L))
        assertEquals("um bilhão", PortugueseSpoken.number(1000000000L))
        assertEquals("três bilhões", PortugueseSpoken.number(3000000000L))
        assertEquals("um bilhão e um milhão e um", PortugueseSpoken.number(1001000001L))
    }

    @Test fun sentences() {
        assertEquals("O voo sai às sete e quarenta.", PortugueseSpoken.verbalize("O voo sai às 7:40."))
        assertEquals("A gente se vê às nove.", PortugueseSpoken.verbalize("A gente se vê às 9:00."))
        assertEquals("Estou com trinta e oito vírgula cinco de febre.", PortugueseSpoken.verbalize("Estou com 38,5 de febre."))
        assertEquals("Custa R\$ mil duzentos e cinquenta vírgula cinquenta.", PortugueseSpoken.verbalize("Custa R\$ 1.250,50."))
        assertEquals("São dois mil e quinhentos reais.", PortugueseSpoken.verbalize("São 2.500 reais."))
        assertEquals("quinze por cento a menos.", PortugueseSpoken.verbalize("15% a menos."))
        assertEquals("Portão vinte e um, voo LA três cinco oito dois.", PortugueseSpoken.verbalize("Portão 21, voo LA3582."))
        assertEquals("Ônibus cento e doze.", PortugueseSpoken.verbalize("Ônibus 112."))
        assertEquals("Sem números.", PortugueseSpoken.verbalize("Sem números."))
    }
}
