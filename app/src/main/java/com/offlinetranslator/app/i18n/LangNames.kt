package com.offlinetranslator.app.i18n

import com.offlinetranslator.app.core.Lang

/** 各语言的名字，用界面语言写。顺序同 [Lang]：中 英 日 越 泰 韩 老挝 印地 马来 阿拉伯 俄 西 葡 法 德 印尼 菲律宾 土耳其 意大利 波斯 孟加拉 乌尔都 */
internal object LangNames {
    private val TABLE: Map<Lang, List<String>> = mapOf(
        Lang.ZH to listOf("中文", "英语", "日语", "越南语", "泰语", "韩语", "老挝语", "印地语", "马来语", "阿拉伯语", "俄语", "西班牙语", "葡萄牙语", "法语", "德语", "印尼语", "菲律宾语", "土耳其语", "意大利语", "波斯语", "孟加拉语", "乌尔都语"),
        Lang.EN to listOf("Chinese", "English", "Japanese", "Vietnamese", "Thai", "Korean", "Lao", "Hindi", "Malay", "Arabic", "Russian", "Spanish", "Portuguese", "French", "German", "Indonesian", "Filipino", "Turkish", "Italian", "Persian", "Bengali", "Urdu"),
        Lang.JA to listOf("中国語", "英語", "日本語", "ベトナム語", "タイ語", "韓国語", "ラオス語", "ヒンディー語", "マレー語", "アラビア語", "ロシア語", "スペイン語", "ポルトガル語", "フランス語", "ドイツ語", "インドネシア語", "フィリピン語", "トルコ語", "イタリア語", "ペルシア語", "ベンガル語", "ウルドゥー語"),
        Lang.VI to listOf("Tiếng Trung", "Tiếng Anh", "Tiếng Nhật", "Tiếng Việt", "Tiếng Thái", "Tiếng Hàn", "Tiếng Lào", "Tiếng Hindi", "Tiếng Mã Lai", "Tiếng Ả Rập", "Tiếng Nga", "Tiếng Tây Ban Nha", "Tiếng Bồ Đào Nha", "Tiếng Pháp", "Tiếng Đức", "Tiếng Indonesia", "Tiếng Philippines", "Tiếng Thổ Nhĩ Kỳ", "Tiếng Ý", "Tiếng Ba Tư", "Tiếng Bengal", "Tiếng Urdu"),
        Lang.TH to listOf("ภาษาจีน", "ภาษาอังกฤษ", "ภาษาญี่ปุ่น", "ภาษาเวียดนาม", "ภาษาไทย", "ภาษาเกาหลี", "ภาษาลาว", "ภาษาฮินดี", "ภาษามลายู", "ภาษาอาหรับ", "ภาษารัสเซีย", "ภาษาสเปน", "ภาษาโปรตุเกส", "ภาษาฝรั่งเศส", "ภาษาเยอรมัน", "ภาษาอินโดนีเซีย", "ภาษาฟิลิปปินส์", "ภาษาตุรกี", "ภาษาอิตาลี", "ภาษาเปอร์เซีย", "ภาษาเบงกาลี", "ภาษาอูรดู"),
        Lang.KO to listOf("중국어", "영어", "일본어", "베트남어", "태국어", "한국어", "라오어", "힌디어", "말레이어", "아랍어", "러시아어", "스페인어", "포르투갈어", "프랑스어", "독일어", "인도네시아어", "필리핀어", "튀르키예어", "이탈리아어", "페르시아어", "벵골어", "우르두어"),
        Lang.LO to listOf("ພາສາຈີນ", "ພາສາອັງກິດ", "ພາສາຍີ່ປຸ່ນ", "ພາສາຫວຽດນາມ", "ພາສາໄທ", "ພາສາເກົາຫຼີ", "ພາສາລາວ", "ພາສາຮິນດີ", "ພາສາມາເລ", "ພາສາອາຣັບ", "ພາສາຣັດເຊຍ", "ພາສາສະເປນ", "ພາສາປອກຕຸຍການ", "ພາສາຝຣັ່ງ", "ພາສາເຢຍລະມັນ", "ພາສາອິນໂດເນເຊຍ", "ພາສາຟີລິບປິນ", "ພາສາຕຸລະກີ", "ພາສາອີຕາລີ", "ພາສາເປີເຊຍ", "ພາສາເບັງກາລີ", "ພາສາອູຣດູ"),
        Lang.HI to listOf("चीनी", "अंग्रेज़ी", "जापानी", "वियतनामी", "थाई", "कोरियाई", "लाओ", "हिन्दी", "मलय", "अरबी", "रूसी", "स्पैनिश", "पुर्तगाली", "फ़्रेंच", "जर्मन", "इंडोनेशियाई", "फ़िलिपीनो", "तुर्की", "इतालवी", "फ़ारसी", "बंगाली", "उर्दू"),
        Lang.MS to listOf("Cina", "Inggeris", "Jepun", "Vietnam", "Thai", "Korea", "Lao", "Hindi", "Melayu", "Arab", "Rusia", "Sepanyol", "Portugis", "Perancis", "Jerman", "Indonesia", "Filipino", "Turki", "Itali", "Parsi", "Benggali", "Urdu"),
        Lang.AR to listOf("الصينية", "الإنجليزية", "اليابانية", "الفيتنامية", "التايلاندية", "الكورية", "اللاوية", "الهندية", "الملايوية", "العربية", "الروسية", "الإسبانية", "البرتغالية", "الفرنسية", "الألمانية", "الإندونيسية", "الفلبينية", "التركية", "الإيطالية", "الفارسية", "البنغالية", "الأردية"),
        Lang.RU to listOf("Китайский", "Английский", "Японский", "Вьетнамский", "Тайский", "Корейский", "Лаосский", "Хинди", "Малайский", "Арабский", "Русский", "Испанский", "Португальский", "Французский", "Немецкий", "Индонезийский", "Филиппинский", "Турецкий", "Итальянский", "Персидский", "Бенгальский", "Урду"),
        Lang.ES to listOf("Chino", "Inglés", "Japonés", "Vietnamita", "Tailandés", "Coreano", "Lao", "Hindi", "Malayo", "Árabe", "Ruso", "Español", "Portugués", "Francés", "Alemán", "Indonesio", "Filipino", "Turco", "Italiano", "Persa", "Bengalí", "Urdu"),
        Lang.PT to listOf("Chinês", "Inglês", "Japonês", "Vietnamita", "Tailandês", "Coreano", "Laosiano", "Híndi", "Malaio", "Árabe", "Russo", "Espanhol", "Português", "Francês", "Alemão", "Indonésio", "Filipino", "Turco", "Italiano", "Persa", "Bengali", "Urdu"),
        Lang.FR to listOf("Chinois", "Anglais", "Japonais", "Vietnamien", "Thaï", "Coréen", "Lao", "Hindi", "Malais", "Arabe", "Russe", "Espagnol", "Portugais", "Français", "Allemand", "Indonésien", "Filipino", "Turc", "Italien", "Persan", "Bengali", "Ourdou"),
        Lang.DE to listOf("Chinesisch", "Englisch", "Japanisch", "Vietnamesisch", "Thai", "Koreanisch", "Lao", "Hindi", "Malaiisch", "Arabisch", "Russisch", "Spanisch", "Portugiesisch", "Französisch", "Deutsch", "Indonesisch", "Filipino", "Türkisch", "Italienisch", "Persisch", "Bengalisch", "Urdu"),
        Lang.ID to listOf("Tionghoa", "Inggris", "Jepang", "Vietnam", "Thai", "Korea", "Lao", "Hindi", "Melayu", "Arab", "Rusia", "Spanyol", "Portugis", "Prancis", "Jerman", "Indonesia", "Filipino", "Turki", "Italia", "Persia", "Bengali", "Urdu"),
        Lang.TL to listOf("Chinese", "Ingles", "Japanese", "Vietnamese", "Thai", "Korean", "Lao", "Hindi", "Malay", "Arabic", "Russian", "Spanish", "Portuguese", "French", "German", "Indonesian", "Filipino", "Turkish", "Italian", "Persian", "Bengali", "Urdu"),
        Lang.TR to listOf("Çince", "İngilizce", "Japonca", "Vietnamca", "Tayca", "Korece", "Laoca", "Hintçe", "Malayca", "Arapça", "Rusça", "İspanyolca", "Portekizce", "Fransızca", "Almanca", "Endonezce", "Filipince", "Türkçe", "İtalyanca", "Farsça", "Bengalce", "Urduca"),
        Lang.IT to listOf("Cinese", "Inglese", "Giapponese", "Vietnamita", "Thailandese", "Coreano", "Lao", "Hindi", "Malese", "Arabo", "Russo", "Spagnolo", "Portoghese", "Francese", "Tedesco", "Indonesiano", "Filippino", "Turco", "Italiano", "Persiano", "Bengalese", "Urdu"),
        Lang.FA to listOf("چینی", "انگلیسی", "ژاپنی", "ویتنامی", "تایلندی", "کره‌ای", "لائوسی", "هندی", "مالایی", "عربی", "روسی", "اسپانیایی", "پرتغالی", "فرانسوی", "آلمانی", "اندونزیایی", "فیلیپینی", "ترکی", "ایتالیایی", "فارسی", "بنگالی", "اردو"),
        Lang.BN to listOf("চীনা", "ইংরেজি", "জাপানি", "ভিয়েতনামি", "থাই", "কোরিয়ান", "লাও", "হিন্দি", "মালয়", "আরবি", "রুশ", "স্প্যানিশ", "পর্তুগিজ", "ফরাসি", "জার্মান", "ইন্দোনেশীয়", "ফিলিপিনো", "তুর্কি", "ইতালীয়", "ফার্সি", "বাংলা", "উর্দু"),
        Lang.UR to listOf("چینی", "انگریزی", "جاپانی", "ویتنامی", "تھائی", "کورین", "لاؤ", "ہندی", "ملائی", "عربی", "روسی", "ہسپانوی", "پرتگالی", "فرانسیسی", "جرمن", "انڈونیشیائی", "فلپائنی", "ترکی", "اطالوی", "فارسی", "بنگالی", "اردو"),
    )

    fun name(target: Lang, ui: Lang): String =
        (TABLE[ui] ?: TABLE.getValue(Lang.ZH))[target.ordinal]
}
