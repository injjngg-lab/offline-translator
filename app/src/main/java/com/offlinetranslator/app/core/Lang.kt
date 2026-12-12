package com.offlinetranslator.app.core

import java.util.Locale

/** 支持的五种语言。chineseName/englishName 用于拼翻译提示词，nativeName 显示给对方看。 */
enum class Lang(
    val code: String,
    val label: String,
    val chineseName: String,
    val englishName: String,
    val nativeName: String,
    val locale: Locale,
) {
    ZH("zh", "中文", "中文", "Chinese", "中文", Locale.SIMPLIFIED_CHINESE),
    EN("en", "英语", "英语", "English", "English", Locale.US),
    JA("ja", "日语", "日语", "Japanese", "日本語", Locale.JAPAN),
    VI("vi", "越南语", "越南语", "Vietnamese", "Tiếng Việt", Locale("vi", "VN")),
    TH("th", "泰语", "泰语", "Thai", "ภาษาไทย", Locale("th", "TH"));

    /** 对方看的“请说话”提示，用对方自己的语言 */
    val tapToSpeak: String
        get() = when (this) {
            ZH -> "点击说话"
            EN -> "Tap to speak"
            JA -> "タップして話す"
            VI -> "Nhấn để nói"
            TH -> "แตะเพื่อพูด"
        }

    val listening: String
        get() = when (this) {
            ZH -> "正在听…"
            EN -> "Listening…"
            JA -> "聞いています…"
            VI -> "Đang nghe…"
            TH -> "กำลังฟัง…"
        }

    /** 自动模式下未开始时的提示 */
    val tapToStartAuto: String
        get() = when (this) {
            ZH -> "点一下，开始自动翻译"
            EN -> "Tap once to start auto translation"
            JA -> "タップして自動翻訳を開始"
            VI -> "Nhấn một lần để bắt đầu dịch tự động"
            TH -> "แตะครั้งเดียวเพื่อเริ่มแปลอัตโนมัติ"
        }

    val speakingLabel: String
        get() = when (this) {
            ZH -> "正在朗读…"
            EN -> "Speaking…"
            JA -> "読み上げ中…"
            VI -> "Đang đọc…"
            TH -> "กำลังอ่านออกเสียง…"
        }

    /** 空白对话区的说明（轮流模式） */
    val emptyHintManual: String
        get() = when (this) {
            ZH -> "点下方按钮说中文\n对方的话会翻译成中文显示在这里"
            EN -> "Tap the button below and speak English.\nThe other person's words will appear here in English."
            JA -> "下のボタンを押して日本語で話してください。\n相手の言葉は日本語でここに表示されます。"
            VI -> "Nhấn nút bên dưới và nói tiếng Việt.\nLời của người kia sẽ hiển thị ở đây bằng tiếng Việt."
            TH -> "แตะปุ่มด้านล่างแล้วพูดภาษาไทย\nคำพูดของอีกฝ่ายจะแสดงที่นี่เป็นภาษาไทย"
        }

    /** 空白对话区的说明（自动模式） */
    val emptyHintAuto: String
        get() = when (this) {
            ZH -> "开始后直接说中文就行\n对方的话会翻译成中文显示在这里"
            EN -> "Once started, just speak English.\nThe other person's words will appear here in English."
            JA -> "開始したら、そのまま日本語で話してください。\n相手の言葉は日本語でここに表示されます。"
            VI -> "Sau khi bắt đầu, chỉ cần nói tiếng Việt.\nLời của người kia sẽ hiển thị ở đây bằng tiếng Việt."
            TH -> "เมื่อเริ่มแล้ว พูดภาษาไทยได้เลย\nคำพูดของอีกฝ่ายจะแสดงที่นี่เป็นภาษาไทย"
        }

    /** 面对面模式时，在自己这半屏说明上半屏为什么是倒的 */
    val flipNote: String
        get() = when (this) {
            ZH -> "上半屏倒过来显示，方便坐在对面的人阅读"
            EN -> "The top half is upside down for the person across from you"
            JA -> "上半分は向かいの人が読めるよう逆さまに表示しています"
            VI -> "Nửa trên được lật ngược để người đối diện dễ đọc"
            TH -> "ครึ่งบนกลับหัวเพื่อให้คนที่นั่งตรงข้ามอ่านได้"
        }

    /** 没听清时卡片内的温和提示（用该半屏语言） */
    val unclearHint: String
        get() = when (this) {
            ZH -> "没听清，请再说一遍"
            EN -> "Sorry, I didn't catch that. Please say it again."
            JA -> "聞き取れませんでした。もう一度お話しください。"
            VI -> "Xin lỗi, tôi nghe không rõ. Vui lòng nói lại."
            TH -> "ขออภัย ฟังไม่ชัด กรุณาพูดอีกครั้ง"
        }

    /** 识别或翻译出错时卡片内的温和提示（不出现技术报错） */
    val failedHint: String
        get() = when (this) {
            ZH -> "这句没翻译成功，请再说一遍"
            EN -> "That didn't translate. Please try again."
            JA -> "翻訳できませんでした。もう一度お話しください。"
            VI -> "Chưa dịch được câu này. Vui lòng thử lại."
            TH -> "แปลประโยคนี้ไม่สำเร็จ กรุณาลองอีกครั้ง"
        }

    /** 全屏大字卡片上的按钮，用阅读者的语言 */
    val replayLabel: String
        get() = when (this) {
            ZH -> "重播"
            EN -> "Replay"
            JA -> "もう一度再生"
            VI -> "Phát lại"
            TH -> "เล่นซ้ำ"
        }

    val copyLabel: String
        get() = when (this) {
            ZH -> "复制"
            EN -> "Copy"
            JA -> "コピー"
            VI -> "Sao chép"
            TH -> "คัดลอก"
        }

    val copiedLabel: String
        get() = when (this) {
            ZH -> "已复制"
            EN -> "Copied"
            JA -> "コピーしました"
            VI -> "Đã sao chép"
            TH -> "คัดลอกแล้ว"
        }

    val closeLabel: String
        get() = when (this) {
            ZH -> "关闭"
            EN -> "Close"
            JA -> "閉じる"
            VI -> "Đóng"
            TH -> "ปิด"
        }

    /** 全屏卡片底部的小提示 */
    val tapToReplayHint: String
        get() = when (this) {
            ZH -> "点文字可重播"
            EN -> "Tap the text to hear it again"
            JA -> "文字をタップすると再生します"
            VI -> "Chạm vào chữ để nghe lại"
            TH -> "แตะข้อความเพื่อฟังอีกครั้ง"
        }

    companion object {
        fun fromCode(code: String?): Lang? = entries.firstOrNull { it.code == code }
    }
}

enum class Side { ME, PARTNER }
