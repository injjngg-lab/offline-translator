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
    )

    fun name(target: Lang, ui: Lang): String =
        (TABLE[ui] ?: TABLE.getValue(Lang.ZH))[target.ordinal]
}
