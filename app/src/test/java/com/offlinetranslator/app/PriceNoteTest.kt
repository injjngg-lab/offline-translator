package com.offlinetranslator.app

import com.offlinetranslator.app.core.FxRates
import com.offlinetranslator.app.core.PriceNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 译文价格带货币名 + 约合人民币（用户 12-31：“价格应该加上货币”），按内置汇率算 */
class PriceNoteTest {
    private fun ap(src: String, out: String, lang: String) = PriceNote.apply(src, out, lang, "zh")

    @Test
    fun userExampleVietnamMenu() {
        // 用户举的例子：越南菜单只写 50,000 → 50,000越南盾（约 14 元人民币）
        assertEquals("50,000越南盾（约 14 元人民币）", PriceNote.priceBlock("50,000", "vi", "zh", emptySet()))
        assertEquals("50.000越南盾（约 14 元人民币）", PriceNote.priceBlock("50.000", "vi", "zh", emptySet()))
        assertEquals("50,000越南盾（约 14 元人民币）", PriceNote.priceBlock("50,000đ", "vi", "zh", emptySet()))
    }

    @Test
    fun bareNumberUsesPageCurrencyThenLanguage() {
        // 页面上别处写了 ₩：只写数字的价格按韩元算
        assertTrue(PriceNote.priceBlock("15,000", "en", "zh", setOf("KRW")).startsWith("15,000韩元（约 77 元人民币）"))
        // 英语页面没有货币符号：猜不出就原样
        assertEquals("15", PriceNote.priceBlock("15", "en", "zh", emptySet()))
        // 不是译成中文不动
        assertEquals("50,000", PriceNote.priceBlock("50,000", "vi", "en", emptySet()))
    }

    @Test
    fun localCurrencyWrittenAsYuanIsFixed() {
        // 原来的韩元写成“元”问题，推广到各货币
        assertEquals("拌饭 15,000韩元（约 77 元人民币）", ap("비빔밥 15,000원", "拌饭 15,000元", "ko"))
        assertEquals("咖啡 60泰铢（约 13 元人民币）", ap("กาแฟ 60 บาท", "咖啡 60元", "th"))
        assertEquals("1杯 980日元（约 47 元人民币）", ap("1杯 980円", "1杯 980元", "ja"))
    }

    @Test
    fun speechAmountsGetNote() {
        assertEquals("这个五万越南盾（约 14 元人民币）。", ap("cái này năm mươi nghìn đồng", "这个五万越南盾。", "vi"))
        assertEquals("一共20美元（约 143 元人民币）", ap("it's twenty dollars in total", "一共20美元", "en"))
        assertEquals("门票1.5万韩元（约 77 元人民币）", ap("입장료 1만5천원", "门票1.5万韩元", "ko"))
        assertEquals("$5（约 36 元人民币）一杯", ap("$5 a cup", "$5一杯", "en"))
        assertEquals("100到200泰铢（约 22～43 元人民币）", ap("100-200 baht", "100到200泰铢", "th"))
    }

    @Test
    fun noDoubleNoteAndNoChangeWithoutMoney() {
        val once = ap("50.000đ", "50,000越南盾", "vi")
        assertEquals(once, ap("50.000đ", once, "vi"))
        assertEquals("我们三个人", ap("We are three", "我们三个人", "en"))
        // 原文本身就是人民币：不把“元”改成外币
        assertEquals("100元", ap("100 yuan", "100元", "en"))
        // 原文是中文不加
        assertEquals("5美元", PriceNote.apply("5美元", "5美元", "zh", "zh"))
    }

    @Test
    fun parseAmounts() {
        assertEquals(50000.0, PriceNote.parseAmount("50.000", "VND")!!, 0.01)
        assertEquals(12.5, PriceNote.parseAmount("12.50", "USD")!!, 0.01)
        assertEquals(1500.0, PriceNote.parseAmount("1,500", "USD")!!, 0.01)
        assertEquals(15000.0, PriceNote.parseAmount("1.5万", "KRW")!!, 0.01)
        assertEquals(3500.0, PriceNote.parseAmount("三千五", "KRW")!!, 0.01)
        assertEquals(15000.0, PriceNote.parseAmount("一万五", "KRW")!!, 0.01)
        assertEquals(15000.0, PriceNote.parseAmount("一点五万", "KRW")!!, 0.01)
        assertEquals(12.0, PriceNote.parseAmount("十二", "USD")!!, 0.01)
    }

    @Test
    fun onlineRatesParsedAndSanityChecked() {
        val r = FxRates.parseOnline("""{"date":"2026-12-31","cny":{"usd":0.139,"vnd":3650,"krw":9999999}}""")
        assertEquals(0.139, r["USD"]!!, 1e-9)
        assertEquals(3650.0, r["VND"]!!, 1e-9)
        assertTrue("和内置差太多的不要", "KRW" !in r)
        val r2 = FxRates.parseOnline("""{"result":"success","rates":{"USD":0.14,"THB":4.5}}""")
        assertEquals(4.5, r2["THB"]!!, 1e-9)
    }
}
