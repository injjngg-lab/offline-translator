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

    @Test fun latinLanguagesByWordsAndLetters() {
        // 12-29 西葡法德：看特有字母和常用小词
        assertEquals(Lang.FR, TextLang.guess("Où sont les toilettes, s'il vous plaît ?"))
        assertEquals(Lang.FR, TextLang.guess("Je voudrais un café"))
        assertEquals(Lang.FR, TextLang.guess("C'est l'hôtel près de la gare"))   // ô 越南语也用，有法语省音写法就算法语
        assertEquals(Lang.DE, TextLang.guess("Entschuldigung, wo ist die Toilette?"))
        assertEquals(Lang.DE, TextLang.guess("Ich möchte zwei Bier, bitte"))
        assertEquals(Lang.ES, TextLang.guess("¿Dónde está el baño?"))
        assertEquals(Lang.ES, TextLang.guess("Muchas gracias, hasta luego"))
        assertEquals(Lang.PT, TextLang.guess("Onde fica o banheiro? Muito obrigado"))
        assertEquals(Lang.PT, TextLang.guess("Você fala inglês?"))            // ê 越南语也用，有葡语小词就算葡语
        assertEquals(Lang.VI, TextLang.guess("Tôi tên Nam"))                   // 只有 ô ê、没有法语葡语迹象：还是越南语
        assertEquals(Lang.EN, TextLang.guess("Where is the restroom, please?", listOf(Lang.FR, Lang.ZH)))
        // 分不出时跟这次对话的语言；英语对话里的 no problem 不被当成西班牙语
        assertEquals(Lang.DE, TextLang.guess("Berlin", listOf(Lang.DE, Lang.ZH)))
        assertEquals(Lang.EN, TextLang.guess("no problem", listOf(Lang.EN, Lang.ZH)))
        assertEquals(Side.PARTNER, TextLang.sideFor("Bonjour, comment ça va ?", Lang.ZH, Lang.FR, Side.ME))
        assertEquals(Lang.DE to Lang.ZH, TextLang.directionFor("Wie viel kostet das?", Lang.ZH, Lang.DE))
    }

    @Test fun indonesianAndFilipino() {
        // 12-29 印尼语、菲律宾语
        assertEquals(Lang.TL, TextLang.guess("Magkano po ito?"))
        assertEquals(Lang.TL, TextLang.guess("Saan ang CR? Salamat po"))
        assertEquals(Lang.ID, TextLang.guess("Kamu bisa bahasa Mandarin nggak?"))
        assertEquals(Lang.ID, TextLang.guess("Permisi, toilet di mana ya?", listOf(Lang.ID, Lang.ZH)))
        // 印尼语和马来语共有的句子：跟这次对话选的语言
        assertEquals(Lang.ID, TextLang.guess("Terima kasih", listOf(Lang.ID, Lang.ZH)))
        assertEquals(Lang.MS, TextLang.guess("Terima kasih", listOf(Lang.MS, Lang.ZH)))
        assertEquals(Lang.MS, TextLang.guess("Awak boleh cakap bahasa Cina tak?"))
        assertEquals(Lang.EN, TextLang.guess("Where is the restroom, please?", listOf(Lang.TL, Lang.ZH)))
        assertEquals(Lang.TL to Lang.ZH, TextLang.directionFor("Magkano ito?", Lang.ZH, Lang.TL))
    }

    @Test fun wave1Languages() {
        // 12-30 土耳其、意大利、波斯、孟加拉、乌尔都
        assertEquals(Lang.TR, TextLang.guess("Bu ne kadar? Teşekkür ederim."))
        assertEquals(Lang.TR, TextLang.guess("Tuvalet nerede, lütfen?"))
        assertEquals(Lang.IT, TextLang.guess("Scusi, dov'è il bagno?"))
        assertEquals(Lang.IT, TextLang.guess("Quanto costa questo? Grazie mille."))
        assertEquals(Lang.BN, TextLang.guess("এটার দাম কত?"))
        assertEquals(Lang.UR, TextLang.guess("معاف کیجیے، بیت الخلا کہاں ہے؟"))
        assertEquals(Lang.FA, TextLang.guess("ببخشید، دستشویی کجاست؟"))
        assertEquals(Lang.AR, TextLang.guess("من فضلك، أين الحمام؟"))
        // 看不出来的短句：跟这次对话选的语言
        assertEquals(Lang.FA, TextLang.guess("سلام", listOf(Lang.FA, Lang.ZH)))
        assertEquals(Lang.UR, TextLang.guess("سلام", listOf(Lang.UR, Lang.ZH)))
        assertEquals(Lang.AR, TextLang.guess("سلام"))
        // 原有语言不受影响
        assertEquals(Lang.ES, TextLang.guess("Perdone, ¿dónde está el baño?"))
        assertEquals(Lang.FR, TextLang.guess("Bonjour, comment ça va ?"))
        assertEquals(Lang.HI, TextLang.guess("आज मौसम बहुत अच्छा है"))
        assertEquals(Lang.UR to Lang.ZH, TextLang.directionFor("آپ کیسے ہیں؟", Lang.ZH, Lang.UR))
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
