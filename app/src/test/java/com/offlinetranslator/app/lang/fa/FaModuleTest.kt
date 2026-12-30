package com.offlinetranslator.app.lang.fa

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.Langs
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 波斯语模块（12-30 第一拨扩充语言）：登记、钩子、朗读前数字读法（和 tests/lang/fa/fa_spoken.py 逐字一样） */
class FaModuleTest {
    @Test fun registeredAndHooks() {
        assertEquals(FaModule, Langs.of(Lang.FA))
        assertEquals("fa", Langs.of(Lang.FA).ttsLangCode)
        assertTrue(FaModule.whisperCodes.contains("fa"))
        assertEquals("قیمتش هزار و دویست و پنجاه تومان است، با ده درصد تخفیف.", FaModule.ttsText("قیمتش 1,250 تومان است، با 10% تخفیف."))
        assertTrue(FaModule.rtl)
        assertEquals("یک کتاب", FaModule.afterAsr("يك كتاب"))
        assertTrue(FaModule.negation.containsMatchIn("من نمی‌دانم"))
        assertFalse(FaModule.negation.containsMatchIn("من می‌دانم"))
    }

    @Test fun translatesWithChineseByMilmmt() {
        // 波斯、乌尔都和中文互译交给 MiLMMT（翻译简单测试外→中高 5～7 分），选了就一起下载；土耳其、意大利、孟加拉照旧用混元
        val mt = com.offlinetranslator.app.model.ModelCatalog
        for (l in listOf(Lang.FA, Lang.UR)) {
            assertTrue(Langs.of(l).milmmtWithZh)
            assertTrue(mt.MT_LO in mt.mtExtraPacksFor(listOf(Lang.ZH, l)))
        }
        for (l in listOf(Lang.TR, Lang.IT, Lang.BN, Lang.EN, Lang.JA)) {
            assertFalse(Langs.of(l).milmmtWithZh)
            assertFalse(mt.MT_LO in mt.mtExtraPacksFor(listOf(Lang.ZH, l)))
        }
    }

    @Test fun spokenExamples() {
        assertEquals("صفر", FaSpoken.number(0))
        assertEquals("بیست و یک", FaSpoken.number(21))
        assertEquals("صد", FaSpoken.number(100))
        assertEquals("هزار", FaSpoken.number(1000))
        assertEquals("هزار و دویست و پنجاه", FaSpoken.number(1250))
        assertEquals("دو هزار و بیست و شش", FaSpoken.number(2026))
        assertEquals("صد هزار", FaSpoken.number(100000))
        assertEquals("یک میلیون", FaSpoken.number(1000000))
        assertEquals("هفت", FaSpoken.clock(7, 0))
        assertEquals("هفت و نیم", FaSpoken.clock(7, 30))
        assertEquals("نوزده و پنج دقیقه", FaSpoken.clock(19, 5))
        assertEquals("اتوبوس ساعت هفت و چهل دقیقه حرکت می‌کند.", FaSpoken.verbalize("اتوبوس ساعت 7:40 حرکت می‌کند."))
        assertEquals("قیمتش هزار و دویست و پنجاه تومان است، با ده درصد تخفیف.", FaSpoken.verbalize("قیمتش 1,250 تومان است، با 10% تخفیف."))
        assertEquals("تبش سی و هشت ممیز پنج درجه است.", FaSpoken.verbalize("تبش ۳۸٫۵ درجه است."))
        assertEquals("پرواز IR سه پنج هشت ساعت شش و نیم.", FaSpoken.verbalize("پرواز IR358 ساعت ۶:۳۰."))
        assertEquals("عددی ندارد.", FaSpoken.verbalize("عددی ندارد."))
    }

    @Test fun sameAsPythonMirror() {
        val rows = JSONArray(javaClass.getResource("/lang/fa/spoken_expected.json")!!.readText())
        assertTrue(rows.length() > 1300)
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val got = when {
                r.has("text") -> FaSpoken.verbalize(r.getString("text"))
                r.has("n") -> FaSpoken.number(r.getLong("n"))
                else -> FaSpoken.clock(r.getInt("h"), r.getInt("m"))
            }
            assertEquals(r.toString(), r.getString("spoken"), got)
        }
    }
}
