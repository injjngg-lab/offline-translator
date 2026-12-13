package com.offlinetranslator.app.core

import java.util.Locale

/** 支持的六种语言。chineseName/englishName 用于拼翻译提示词，nativeName 显示给对方看。 */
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
    TH("th", "泰语", "泰语", "Thai", "ภาษาไทย", Locale("th", "TH")),
    KO("ko", "韩语", "韩语", "Korean", "한국어", Locale.KOREA);

    /** 对方看的“请说话”提示，用对方自己的语言 */
    val tapToSpeak: String
        get() = when (this) {
            ZH -> "点击说话"
            EN -> "Tap to speak"
            JA -> "タップして話す"
            VI -> "Nhấn để nói"
            TH -> "แตะเพื่อพูด"
            KO -> "탭하여 말하기"
        }

    val listening: String
        get() = when (this) {
            ZH -> "正在听…"
            EN -> "Listening…"
            JA -> "聞いています…"
            VI -> "Đang nghe…"
            TH -> "กำลังฟัง…"
            KO -> "듣는 중…"
        }

    /** 手动结束录音方式下，正在录音时的提示 */
    val tapToFinish: String
        get() = when (this) {
            ZH -> "录音中，再点一下结束"
            EN -> "Recording… tap again to finish"
            JA -> "録音中…もう一度タップで終了"
            VI -> "Đang ghi âm… nhấn lần nữa để kết thúc"
            TH -> "กำลังบันทึก… แตะอีกครั้งเพื่อจบ"
            KO -> "녹음 중… 다시 탭하면 끝나요"
        }

    /** 同上，窄按钮用的短版 */
    val tapToFinishShort: String
        get() = when (this) {
            ZH -> "再点一下结束"
            EN -> "Tap to finish"
            JA -> "タップで終了"
            VI -> "Nhấn để kết thúc"
            TH -> "แตะเพื่อจบ"
            KO -> "탭하면 종료"
        }

    /** 自动模式下未开始时的提示 */
    val tapToStartAuto: String
        get() = when (this) {
            ZH -> "点一下，开始自动翻译"
            EN -> "Tap once to start auto translation"
            JA -> "タップして自動翻訳を開始"
            VI -> "Nhấn một lần để bắt đầu dịch tự động"
            TH -> "แตะครั้งเดียวเพื่อเริ่มแปลอัตโนมัติ"
            KO -> "한 번 탭하면 자동 번역을 시작합니다"
        }

    val speakingLabel: String
        get() = when (this) {
            ZH -> "正在朗读…"
            EN -> "Speaking…"
            JA -> "読み上げ中…"
            VI -> "Đang đọc…"
            TH -> "กำลังอ่านออกเสียง…"
            KO -> "읽는 중…"
        }

    /** 朗读中按钮上方的提示：点一下就停掉朗读、直接开始说（面对面模式对方半屏用对方语言） */
    val speakingInterrupt: String
        get() = when (this) {
            ZH -> "正在朗读 · 点一下打断，接着说"
            EN -> "Speaking · tap to interrupt and talk"
            JA -> "読み上げ中・タップで中断して話す"
            VI -> "Đang đọc · nhấn để ngắt và nói"
            TH -> "กำลังอ่าน · แตะเพื่อขัดจังหวะแล้วพูด"
            KO -> "읽는 중 · 탭하면 끊고 바로 말해요"
        }

    /** 同上，窄按钮用的短版 */
    val speakingInterruptShort: String
        get() = when (this) {
            ZH -> "朗读中 · 点我打断"
            EN -> "Tap to interrupt"
            JA -> "タップで中断"
            VI -> "Nhấn để ngắt"
            TH -> "แตะเพื่อขัดจังหวะ"
            KO -> "탭하면 중단"
        }

    /** 空白对话区的说明（轮流模式） */
    val emptyHintManual: String
        get() = when (this) {
            ZH -> "点下方按钮说中文\n对方的话会翻译成中文显示在这里"
            EN -> "Tap the button below and speak English.\nThe other person's words will appear here in English."
            JA -> "下のボタンを押して日本語で話してください。\n相手の言葉は日本語でここに表示されます。"
            VI -> "Nhấn nút bên dưới và nói tiếng Việt.\nLời của người kia sẽ hiển thị ở đây bằng tiếng Việt."
            TH -> "แตะปุ่มด้านล่างแล้วพูดภาษาไทย\nคำพูดของอีกฝ่ายจะแสดงที่นี่เป็นภาษาไทย"
            KO -> "아래 버튼을 누르고 한국어로 말하세요\n상대방의 말이 여기에 한국어로 표시됩니다"
        }

    /** 空白对话区的说明（自动模式） */
    val emptyHintAuto: String
        get() = when (this) {
            ZH -> "开始后直接说中文就行\n对方的话会翻译成中文显示在这里"
            EN -> "Once started, just speak English.\nThe other person's words will appear here in English."
            JA -> "開始したら、そのまま日本語で話してください。\n相手の言葉は日本語でここに表示されます。"
            VI -> "Sau khi bắt đầu, chỉ cần nói tiếng Việt.\nLời của người kia sẽ hiển thị ở đây bằng tiếng Việt."
            TH -> "เมื่อเริ่มแล้ว พูดภาษาไทยได้เลย\nคำพูดของอีกฝ่ายจะแสดงที่นี่เป็นภาษาไทย"
            KO -> "시작한 후 한국어로 말하면 됩니다\n상대방의 말이 여기에 한국어로 표시됩니다"
        }

    /** 面对面模式时，在自己这半屏说明上半屏为什么是倒的 */
    val flipNote: String
        get() = when (this) {
            ZH -> "上半屏倒过来显示，方便坐在对面的人阅读"
            EN -> "The top half is upside down for the person across from you"
            JA -> "上半分は向かいの人が読めるよう逆さまに表示しています"
            VI -> "Nửa trên được lật ngược để người đối diện dễ đọc"
            TH -> "ครึ่งบนกลับหัวเพื่อให้คนที่นั่งตรงข้ามอ่านได้"
            KO -> "맞은편 사람이 읽을 수 있도록 위쪽 절반을 거꾸로 표시합니다"
        }

    /** 没听清时卡片内的温和提示（用该半屏语言） */
    val unclearHint: String
        get() = when (this) {
            ZH -> "没听清，请再说一遍"
            EN -> "Sorry, I didn't catch that. Please say it again."
            JA -> "聞き取れませんでした。もう一度お話しください。"
            VI -> "Xin lỗi, tôi nghe không rõ. Vui lòng nói lại."
            TH -> "ขออภัย ฟังไม่ชัด กรุณาพูดอีกครั้ง"
            KO -> "잘 듣지 못했어요. 다시 말씀해 주세요."
        }

    /** 识别或翻译出错时卡片内的温和提示（不出现技术报错） */
    val failedHint: String
        get() = when (this) {
            ZH -> "这句没翻译成功，请再说一遍"
            EN -> "That didn't translate. Please try again."
            JA -> "翻訳できませんでした。もう一度お話しください。"
            VI -> "Chưa dịch được câu này. Vui lòng thử lại."
            TH -> "แปลประโยคนี้ไม่สำเร็จ กรุณาลองอีกครั้ง"
            KO -> "이 문장은 번역하지 못했어요. 다시 말씀해 주세요."
        }

    /** 全屏大字卡片上的按钮，用阅读者的语言 */
    val replayLabel: String
        get() = when (this) {
            ZH -> "重播"
            EN -> "Replay"
            JA -> "もう一度再生"
            VI -> "Phát lại"
            TH -> "เล่นซ้ำ"
            KO -> "다시 듣기"
        }

    val copyLabel: String
        get() = when (this) {
            ZH -> "复制"
            EN -> "Copy"
            JA -> "コピー"
            VI -> "Sao chép"
            TH -> "คัดลอก"
            KO -> "복사"
        }

    val copiedLabel: String
        get() = when (this) {
            ZH -> "已复制"
            EN -> "Copied"
            JA -> "コピーしました"
            VI -> "Đã sao chép"
            TH -> "คัดลอกแล้ว"
            KO -> "복사됨"
        }

    val closeLabel: String
        get() = when (this) {
            ZH -> "关闭"
            EN -> "Close"
            JA -> "閉じる"
            VI -> "Đóng"
            TH -> "ปิด"
            KO -> "닫기"
        }

    /** 全屏卡片底部的小提示 */
    val tapToReplayHint: String
        get() = when (this) {
            ZH -> "点文字可重播"
            EN -> "Tap the text to hear it again"
            JA -> "文字をタップすると再生します"
            VI -> "Chạm vào chữ để nghe lại"
            TH -> "แตะข้อความเพื่อฟังอีกครั้ง"
            KO -> "문장을 탭하면 다시 들을 수 있어요"
        }

    companion object {
        fun fromCode(code: String?): Lang? = entries.firstOrNull { it.code == code }
    }
}

enum class Side { ME, PARTNER }
