package com.offlinetranslator.app

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.core.TextLang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** F1/F2 打字、选中文字时按字母表猜语言、定翻译方向 */
class TextLangTest {
    @Test fun scripts() {
        assertEquals(Lang.ZH, TextLang.guess("请问洗手间在哪里？"))
        assertEquals(Lang.JA, TextLang.guess("トイレはどこですか？"))
        assertEquals(Lang.JA, TextLang.guess("東京駅に行きたいです"))
        assertEquals(Lang.KO, TextLang.guess("화장실이 어디예요?"))
        assertEquals(Lang.TH, TextLang.guess("ห้องน้ำอยู่ที่ไหนครับ"))
        assertEquals(Lang.LO, TextLang.guess("ຫ້ອງນ້ຳຢູ່ໃສ?"))
        assertEquals(Lang.HI, TextLang.guess("शौचालय कहाँ है?"))
        assertEquals(Lang.AR, TextLang.guess("لو سمحت، أين الحمّام؟"))
        assertEquals(Lang.AR, TextLang.guess("رحلتي EK 307 إلى دبي"))   // 夹航班号也认阿拉伯语
        assertEquals(Lang.RU, TextLang.guess("Извините, где туалет?"))
        assertEquals(Lang.RU, TextLang.guess("Мой рейс SU 204 в Пекин"))   // 夹航班号也认俄语
        assertEquals(Lang.VI, TextLang.guess("Nhà vệ sinh ở đâu?"))
        assertEquals(Lang.EN, TextLang.guess("Where is the restroom, please?"))
        assertEquals(Lang.MS, TextLang.guess("Di mana tandas? Terima kasih"))
        assertNull(TextLang.guess("123 456 !!"))
    }

    @Test fun ambiguousLatinFollowsPreference() {
        // 人名、单词这种分不出英语还是马来语的：按对方语言
        assertEquals(Lang.MS, TextLang.guess("Ahmad", listOf(Lang.MS, Lang.ZH)))
        assertEquals(Lang.EN, TextLang.guess("Ahmad", listOf(Lang.ZH)))
    }

    @Test fun mixedChineseWithEnglishWordIsChinese() {
        assertEquals(Lang.ZH, TextLang.guess("我在 Hilton 酒店等你"))
    }

    @Test fun sideFor() {
        assertEquals(Side.ME, TextLang.sideFor("你好", Lang.ZH, Lang.EN, Side.PARTNER))
        assertEquals(Side.PARTNER, TextLang.sideFor("hello there, how are you", Lang.ZH, Lang.EN, Side.ME))
        // 猜出的语言两边都不是：按输入框当前选的
        assertEquals(Side.ME, TextLang.sideFor("ห้องน้ำ", Lang.ZH, Lang.EN, Side.ME))
        assertEquals(Side.PARTNER, TextLang.sideFor("", Lang.ZH, Lang.EN, Side.PARTNER))
    }

    @Test fun directionForSelectedText() {
        assertEquals(Lang.ZH to Lang.VI, TextLang.directionFor("多少钱？", Lang.ZH, Lang.VI))
        assertEquals(Lang.VI to Lang.ZH, TextLang.directionFor("Bao nhiêu tiền?", Lang.ZH, Lang.VI))
        // 聊天软件里收到的是第三种语言（日语），对方语言设的是英语：照样翻成中文
        assertEquals(Lang.JA to Lang.ZH, TextLang.directionFor("ありがとうございます", Lang.ZH, Lang.EN))
    }
}
