package com.offlinetranslator.app.core

import java.util.Locale

/** 支持的十五种语言（2026-12-13 新增老挝语、印地语、马来语；12-20 新增阿拉伯语；12-26 新增俄语；12-29 新增西班牙语、葡萄牙语、法语、德语）。chineseName/englishName 用于拼翻译提示词，nativeName 显示给对方看。 */
enum class Lang(
    val code: String,
    /** 中文名（旧字段，界面显示请用 [label]，会随界面语言变） */
    val zhLabel: String,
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
    KO("ko", "韩语", "韩语", "Korean", "한국어", Locale.KOREA),
    LO("lo", "老挝语", "老挝语", "Lao", "ພາສາລາວ", Locale("lo", "LA")),
    HI("hi", "印地语", "印地语", "Hindi", "हिन्दी", Locale("hi", "IN")),
    MS("ms", "马来语", "马来语", "Malay", "Bahasa Melayu", Locale("ms", "MY")),
    AR("ar", "阿拉伯语", "阿拉伯语", "Arabic", "العربية", Locale("ar")),
    RU("ru", "俄语", "俄语", "Russian", "Русский", Locale("ru", "RU")),
    ES("es", "西班牙语", "西班牙语", "Spanish", "Español", Locale("es", "ES")),
    PT("pt", "葡萄牙语", "葡萄牙语", "Portuguese", "Português", Locale("pt", "BR")),
    FR("fr", "法语", "法语", "French", "Français", Locale.FRANCE),
    DE("de", "德语", "德语", "German", "Deutsch", Locale.GERMANY);

    /** 界面上显示的语言名，按界面语言写（R57） */
    val label: String get() = com.offlinetranslator.app.i18n.L10n.langName(this)

    /** 文字从右往左写（阿拉伯语）：对方半屏和气泡按右到左排版、右对齐 */
    val rtl: Boolean get() = this == AR

    /** 对方看的“请说话”提示，用对方自己的语言 */
    val tapToSpeak: String
        get() = when (this) {
            ZH -> "点击说话"
            EN -> "Tap to speak"
            JA -> "タップして話す"
            VI -> "Nhấn để nói"
            TH -> "แตะเพื่อพูด"
            KO -> "탭하여 말하기"
            LO -> "ແຕະເພື່ອເວົ້າ"
            HI -> "बोलने के लिए टैप करें"
            MS -> "Ketik untuk bercakap"
            AR -> "اضغط للتحدث"
            RU -> "Нажмите, чтобы говорить"
            ES -> "Toca para hablar"
            PT -> "Toque para falar"
            FR -> "Touchez pour parler"
            DE -> "Zum Sprechen tippen"
        }

    val listening: String
        get() = when (this) {
            ZH -> "正在听…"
            EN -> "Listening…"
            JA -> "聞いています…"
            VI -> "Đang nghe…"
            TH -> "กำลังฟัง…"
            KO -> "듣는 중…"
            LO -> "ກຳລັງຟັງ…"
            HI -> "सुन रहा है…"
            MS -> "Sedang mendengar…"
            AR -> "جارٍ الاستماع…"
            RU -> "Слушаю…"
            ES -> "Escuchando…"
            PT -> "Ouvindo…"
            FR -> "J'écoute…"
            DE -> "Ich höre zu…"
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
            LO -> "ກຳລັງບັນທຶກ… ແຕະອີກເທື່ອໜຶ່ງເພື່ອຈົບ"
            HI -> "रिकॉर्डिंग हो रही है… खत्म करने के लिए फिर से टैप करें"
            MS -> "Sedang merakam… ketik sekali lagi untuk selesai"
            AR -> "جارٍ التسجيل… اضغط مرة أخرى للإنهاء"
            RU -> "Запись… нажмите ещё раз, чтобы закончить"
            ES -> "Grabando… toca otra vez para terminar"
            PT -> "Gravando… toque de novo para terminar"
            FR -> "Enregistrement… touchez à nouveau pour terminer"
            DE -> "Aufnahme… zum Beenden erneut tippen"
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
            LO -> "ແຕະເພື່ອຈົບ"
            HI -> "खत्म करने के लिए टैप करें"
            MS -> "Ketik untuk selesai"
            AR -> "اضغط للإنهاء"
            RU -> "Нажмите, чтобы закончить"
            ES -> "Toca para terminar"
            PT -> "Toque para terminar"
            FR -> "Touchez pour terminer"
            DE -> "Zum Beenden tippen"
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
            LO -> "ແຕະເທື່ອດຽວເພື່ອເລີ່ມແປອັດຕະໂນມັດ"
            HI -> "ऑटो अनुवाद शुरू करने के लिए एक बार टैप करें"
            MS -> "Ketik sekali untuk mula terjemahan automatik"
            AR -> "اضغط مرة واحدة لبدء الترجمة التلقائية"
            RU -> "Нажмите один раз, чтобы начать автоперевод"
            ES -> "Toca una vez para iniciar la traducción automática"
            PT -> "Toque uma vez para iniciar a tradução automática"
            FR -> "Touchez une fois pour lancer la traduction automatique"
            DE -> "Einmal tippen, um die automatische Übersetzung zu starten"
        }

    val speakingLabel: String
        get() = when (this) {
            ZH -> "正在朗读…"
            EN -> "Speaking…"
            JA -> "読み上げ中…"
            VI -> "Đang đọc…"
            TH -> "กำลังอ่านออกเสียง…"
            KO -> "읽는 중…"
            LO -> "ກຳລັງອ່ານອອກສຽງ…"
            HI -> "बोल रहा है…"
            MS -> "Sedang membaca…"
            AR -> "جارٍ القراءة…"
            RU -> "Озвучиваю…"
            ES -> "Leyendo en voz alta…"
            PT -> "Lendo em voz alta…"
            FR -> "Lecture en cours…"
            DE -> "Wird vorgelesen…"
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
            LO -> "ກຳລັງອ່ານ · ແຕະເພື່ອຂັດແລ້ວເວົ້າ"
            HI -> "बोल रहा है · रोककर बोलने के लिए टैप करें"
            MS -> "Sedang membaca · ketik untuk mencelah dan bercakap"
            AR -> "جارٍ القراءة · اضغط للمقاطعة والتحدث"
            RU -> "Озвучиваю · нажмите, чтобы перебить и сказать"
            ES -> "Leyendo · toca para interrumpir y hablar"
            PT -> "Lendo · toque para interromper e falar"
            FR -> "Lecture · touchez pour interrompre et parler"
            DE -> "Wird vorgelesen · tippen, um zu unterbrechen und zu sprechen"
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
            LO -> "ແຕະເພື່ອຂັດ"
            HI -> "रोकने के लिए टैप करें"
            MS -> "Ketik untuk mencelah"
            AR -> "اضغط للمقاطعة"
            RU -> "Нажмите, чтобы перебить"
            ES -> "Toca para interrumpir"
            PT -> "Toque para interromper"
            FR -> "Touchez pour interrompre"
            DE -> "Zum Unterbrechen tippen"
        }

    /** 空白对话区的说明（轮流模式） */
    val emptyHintManual: String
        get() = when (this) {
            ZH -> "按住下方按钮说中文，松开就翻译\n对方的话会翻译成中文显示在这里"
            EN -> "Hold the button below and speak English; release to translate.\nThe other person's words will appear here in English."
            JA -> "下のボタンを押したまま日本語で話し、指を離すと翻訳します。\n相手の言葉は日本語でここに表示されます。"
            VI -> "Nhấn giữ nút bên dưới và nói tiếng Việt, thả ra để dịch.\nLời của người kia sẽ hiển thị ở đây bằng tiếng Việt."
            TH -> "กดปุ่มด้านล่างค้างไว้แล้วพูดภาษาไทย ปล่อยนิ้วเพื่อแปล\nคำพูดของอีกฝ่ายจะแสดงที่นี่เป็นภาษาไทย"
            KO -> "아래 버튼을 누른 채 한국어로 말하고, 손을 떼면 번역돼요\n상대방의 말이 여기에 한국어로 표시됩니다"
            LO -> "ກົດປຸ່ມຂ້າງລຸ່ມຄ້າງໄວ້ແລ້ວເວົ້າພາສາລາວ ປ່ອຍມືເພື່ອແປ\nຄຳເວົ້າຂອງອີກຝ່າຍຈະສະແດງຢູ່ນີ້ເປັນພາສາລາວ"
            HI -> "नीचे दिया बटन दबाए रखकर हिंदी में बोलें, छोड़ते ही अनुवाद होगा\nसामने वाले की बात यहाँ हिंदी में दिखेगी"
            MS -> "Tekan dan tahan butang di bawah sambil bercakap dalam bahasa Melayu, lepaskan untuk terjemah.\nKata-kata orang lain akan dipaparkan di sini dalam bahasa Melayu."
            AR -> "اضغط مع الاستمرار على الزر في الأسفل وتحدث بالعربية، ثم ارفع إصبعك للترجمة.\nسيظهر كلام الطرف الآخر هنا بالعربية."
            RU -> "Удерживайте кнопку внизу и говорите по-русски, отпустите — и будет перевод.\nСлова собеседника появятся здесь на русском."
            ES -> "Mantén pulsado el botón de abajo y habla en español; suelta para traducir.\nLo que diga la otra persona aparecerá aquí en español."
            PT -> "Segure o botão abaixo e fale em português; solte para traduzir.\nO que a outra pessoa disser aparecerá aqui em português."
            FR -> "Maintenez le bouton ci-dessous et parlez en français ; relâchez pour traduire.\nLes paroles de l'autre personne s'afficheront ici en français."
            DE -> "Halten Sie die Taste unten gedrückt und sprechen Sie Deutsch; zum Übersetzen loslassen.\nWas die andere Person sagt, erscheint hier auf Deutsch."
        }

    /** 按住说话（R54）：按钮待命时的提示，用对方自己的语言 */
    val holdToSpeak: String
        get() = when (this) {
            ZH -> "按住说话"
            EN -> "Hold to speak"
            JA -> "押したまま話す"
            VI -> "Nhấn giữ để nói"
            TH -> "กดค้างเพื่อพูด"
            KO -> "누른 채 말하기"
            LO -> "ກົດຄ້າງເພື່ອເວົ້າ"
            HI -> "दबाकर बोलें"
            MS -> "Tekan dan tahan untuk bercakap"
            AR -> "اضغط مع الاستمرار للتحدث"
            RU -> "Удерживайте, чтобы говорить"
            ES -> "Mantén pulsado para hablar"
            PT -> "Segure para falar"
            FR -> "Maintenez pour parler"
            DE -> "Zum Sprechen gedrückt halten"
        }

    /** 按住说话进行中：松开就结束、翻译 */
    val releaseToFinish: String
        get() = when (this) {
            ZH -> "正在听 · 松开结束"
            EN -> "Listening · release to finish"
            JA -> "聞いています・離すと終了"
            VI -> "Đang nghe · thả ra để kết thúc"
            TH -> "กำลังฟัง · ปล่อยเพื่อจบ"
            KO -> "듣는 중 · 손을 떼면 끝나요"
            LO -> "ກຳລັງຟັງ · ປ່ອຍເພື່ອຈົບ"
            HI -> "सुन रहा है · खत्म करने के लिए छोड़ें"
            MS -> "Sedang mendengar · lepaskan untuk selesai"
            AR -> "جارٍ الاستماع · ارفع إصبعك للإنهاء"
            RU -> "Слушаю · отпустите, чтобы закончить"
            ES -> "Escuchando · suelta para terminar"
            PT -> "Ouvindo · solte para terminar"
            FR -> "J'écoute · relâchez pour terminer"
            DE -> "Ich höre zu · zum Beenden loslassen"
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
            LO -> "ເມື່ອເລີ່ມແລ້ວ ເວົ້າພາສາລາວໄດ້ເລີຍ\nຄຳເວົ້າຂອງອີກຝ່າຍຈະສະແດງຢູ່ນີ້ເປັນພາສາລາວ"
            HI -> "शुरू करने के बाद बस हिंदी में बोलें\nसामने वाले की बात यहाँ हिंदी में दिखेगी"
            MS -> "Selepas bermula, cakap sahaja dalam bahasa Melayu.\nKata-kata orang lain akan dipaparkan di sini dalam bahasa Melayu."
            AR -> "بعد البدء، تحدث بالعربية فقط.\nسيظهر كلام الطرف الآخر هنا بالعربية."
            RU -> "После запуска просто говорите по-русски.\nСлова собеседника появятся здесь на русском."
            ES -> "Una vez iniciado, simplemente habla en español.\nLo que diga la otra persona aparecerá aquí en español."
            PT -> "Depois de iniciar, é só falar em português.\nO que a outra pessoa disser aparecerá aqui em português."
            FR -> "Une fois lancé, parlez simplement en français.\nLes paroles de l'autre personne s'afficheront ici en français."
            DE -> "Nach dem Start einfach Deutsch sprechen.\nWas die andere Person sagt, erscheint hier auf Deutsch."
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
            LO -> "ເຄິ່ງເທິງສະແດງປີ້ນຫົວ ເພື່ອໃຫ້ຄົນທີ່ນັ່ງກົງກັນຂ້າມອ່ານໄດ້"
            HI -> "ऊपर का आधा हिस्सा उल्टा दिखाया गया है ताकि सामने बैठा व्यक्ति पढ़ सके"
            MS -> "Separuh atas diterbalikkan supaya orang di hadapan anda boleh membacanya"
            AR -> "النصف العلوي مقلوب ليتمكن الشخص المقابل لك من قراءته"
            RU -> "Верхняя половина перевёрнута для того, кто сидит напротив"
            ES -> "La mitad superior está invertida para que la lea la persona de enfrente"
            PT -> "A metade de cima fica invertida para a pessoa à sua frente ler"
            FR -> "La moitié supérieure est inversée pour la personne en face de vous"
            DE -> "Die obere Hälfte steht auf dem Kopf, damit Ihr Gegenüber sie lesen kann"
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
            LO -> "ຂໍໂທດ, ຟັງບໍ່ຈະແຈ້ງ ກະລຸນາເວົ້າອີກຄັ້ງ"
            HI -> "माफ़ कीजिए, ठीक से सुनाई नहीं दिया। कृपया फिर से बोलें।"
            MS -> "Maaf, saya tidak dengar dengan jelas. Sila cakap sekali lagi."
            AR -> "عذراً، لم أسمع جيداً. من فضلك أعد ما قلته."
            RU -> "Извините, я не расслышал. Повторите, пожалуйста."
            ES -> "Perdón, no se ha entendido bien. Repítelo, por favor."
            PT -> "Desculpe, não deu para entender. Repita, por favor."
            FR -> "Désolé, je n'ai pas bien compris. Répétez, s'il vous plaît."
            DE -> "Entschuldigung, das war nicht zu verstehen. Bitte noch einmal."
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
            LO -> "ແປປະໂຫຍກນີ້ບໍ່ສຳເລັດ ກະລຸນາລອງໃໝ່"
            HI -> "इसका अनुवाद नहीं हो सका। कृपया फिर से कोशिश करें।"
            MS -> "Ayat ini gagal diterjemah. Sila cuba lagi."
            AR -> "تعذّرت ترجمة هذه الجملة. حاول مرة أخرى من فضلك."
            RU -> "Не получилось перевести. Попробуйте ещё раз."
            ES -> "No se pudo traducir esta frase. Inténtalo de nuevo."
            PT -> "Não foi possível traduzir esta frase. Tente de novo."
            FR -> "Cette phrase n'a pas pu être traduite. Veuillez réessayer."
            DE -> "Dieser Satz konnte nicht übersetzt werden. Bitte noch einmal versuchen."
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
            LO -> "ຫຼິ້ນຄືນ"
            HI -> "फिर से सुनें"
            MS -> "Main semula"
            AR -> "إعادة التشغيل"
            RU -> "Повторить"
            ES -> "Repetir"
            PT -> "Repetir"
            FR -> "Réécouter"
            DE -> "Wiederholen"
        }

    val copyLabel: String
        get() = when (this) {
            ZH -> "复制"
            EN -> "Copy"
            JA -> "コピー"
            VI -> "Sao chép"
            TH -> "คัดลอก"
            KO -> "복사"
            LO -> "ສຳເນົາ"
            HI -> "कॉपी करें"
            MS -> "Salin"
            AR -> "نسخ"
            RU -> "Копировать"
            ES -> "Copiar"
            PT -> "Copiar"
            FR -> "Copier"
            DE -> "Kopieren"
        }

    val copiedLabel: String
        get() = when (this) {
            ZH -> "已复制"
            EN -> "Copied"
            JA -> "コピーしました"
            VI -> "Đã sao chép"
            TH -> "คัดลอกแล้ว"
            KO -> "복사됨"
            LO -> "ສຳເນົາແລ້ວ"
            HI -> "कॉपी हो गया"
            MS -> "Disalin"
            AR -> "تم النسخ"
            RU -> "Скопировано"
            ES -> "Copiado"
            PT -> "Copiado"
            FR -> "Copié"
            DE -> "Kopiert"
        }

    val closeLabel: String
        get() = when (this) {
            ZH -> "关闭"
            EN -> "Close"
            JA -> "閉じる"
            VI -> "Đóng"
            TH -> "ปิด"
            KO -> "닫기"
            LO -> "ປິດ"
            HI -> "बंद करें"
            MS -> "Tutup"
            AR -> "إغلاق"
            RU -> "Закрыть"
            ES -> "Cerrar"
            PT -> "Fechar"
            FR -> "Fermer"
            DE -> "Schließen"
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
            LO -> "ແຕະຂໍ້ຄວາມເພື່ອຟັງອີກຄັ້ງ"
            HI -> "दोबारा सुनने के लिए टेक्स्ट पर टैप करें"
            MS -> "Ketik teks untuk dengar semula"
            AR -> "اضغط على النص لسماعه مرة أخرى"
            RU -> "Нажмите на текст, чтобы прослушать ещё раз"
            ES -> "Toca el texto para volver a escucharlo"
            PT -> "Toque no texto para ouvir de novo"
            FR -> "Touchez le texte pour le réécouter"
            DE -> "Text antippen, um ihn noch einmal zu hören"
        }

    companion object {
        fun fromCode(code: String?): Lang? = entries.firstOrNull { it.code == code }
    }
}

enum class Side { ME, PARTNER }
