package com.offlinetranslator.app.lang

import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.asr.ZhNumbers
import com.offlinetranslator.app.core.PauseDefaults
import com.offlinetranslator.app.core.QualityTier
import com.offlinetranslator.app.model.ModelPack
import com.offlinetranslator.app.core.TurnWindow
import com.offlinetranslator.app.mt.CjkPunct
import com.offlinetranslator.app.lang.shared.ScriptChars

/**
 * 一种语言自己的那一块（用户 12-29：“注意各语言直接解耦，考虑之后的更改，维护，免得麻烦”）。
 *
 * 规矩（详见 docs/lang/README.md）：
 * - 只跟这一种语言有关的规则、参数、文字都写在 lang/<代码>/ 里，公共代码（core/ asr/ mt/ tts/ cut/ ui/）
 *   只通过 [Langs.of] 拿到这个接口来用，不再写 `when (lang)`、`lang == Lang.XX`。
 * - 公共代码需要一个新的“按语言不同”的点时，先在这里加一个带默认值的钩子（默认 = 现在没有特殊处理的语言的行为），
 *   再让各语言模块覆盖；别在公共代码里加分支。
 * - 好几种语言共用的东西（模型、读数字的表、同一个文字系统的规则）放 lang/shared/ 或原来的公共位置，只存一份，
 *   各语言模块引用它，不复制（用户 12-29：“可以共用的资源，别重复复制”）。
 *
 * 每个钩子的默认值都等于“这语言没有特殊处理”，所以新语言起步只要填 [lang] 和 [ui]。
 */
interface LangModule {
    val lang: Lang

    /** 给对方看的按钮、提示文字（用这种语言本身写） */
    val ui: LangUi

    /** 从右往左写（阿拉伯语）：对方半屏和气泡按右到左排版、右对齐 */
    val rtl: Boolean get() = false

    // ── 切段 / 停顿 ───────────────────────────────────────────────

    /** 停顿多久算说完的默认值（R67，按母语者句内停顿量的；设置里可改） */
    val pauseSeconds: Float get() = PauseDefaults.FALLBACK

    /** 整轮重识别的窗口最多几秒（D-001JP 等：量过“短窗更好”的语言用 [TurnWindow.SHORT_OPEN_SECONDS]） */
    val openSeconds: Int get() = TurnWindow.MAX_OPEN_SECONDS

    // ── 文字写法 ──────────────────────────────────────────────────

    /** 词之间不写空格、按字对齐的语言（中日泰老）：切口文字去重、重识别把关按字比 */
    val noSpaces: Boolean get() = false

    /** 两段译文直接接、不空格（中日）。泰语虽不写空格，句与句之间仍空一格（R96） */
    val joinWithoutSpace: Boolean get() = false

    /** 只留结尾若干“单位”时，一个单位按几个字符截（中日泰 1、老挝 3）；null = 按空格分的词截 */
    val charsPerUnit: Int? get() = null

    /** 否定词（重识别把关：否定词被改掉的地方换回旧的）；null = 不查 */
    val negation: Regex? get() = null

    /** 按字对齐时不能拆开的否定词（正则里的几个选项，如“ません|ない”）；只对 [noSpaces] 的语言有用 */
    val atomicNegation: String? get() = null

    // ── 打字猜语言（core/TextLang：打字、粘贴、选中文字时只看字母猜是哪种语言） ─────────

    /** 本语言自己的字母（Unicode 范围），一看就知道（泰、老挝、天城文、孟加拉、韩、西里尔、阿拉伯字母）；拉丁字母语言留空 */
    val scriptRanges: List<IntRange> get() = emptyList()

    /** 几种语言共用同一套字母时（阿拉伯、波斯、乌尔都），按特有字母分到底是哪种；只调登记处里排第一个的那个模块 */
    fun resolveScript(text: String, prefer: List<Lang>): Lang = lang

    /** 拉丁字母语言的常用小词：文字里每出现一个 +1 */
    val guessWords: Set<String> get() = emptySet()

    /** 只有本语言才用的拉丁字母（ñ、ß、ğ…），有就 +2 */
    val guessMarks: Regex? get() = null

    /** 本语言特有的词形（法语省音 l'、j'…），每个这样的词 +1 */
    val guessWordPattern: Regex? get() = null

    /** 只有本语言才有的字母，有就直接判本语言（越南语声调字母） */
    val guessSureMarks: Regex? get() = null

    /**
     * 几种语言都用的字母（â ê ô：越南、法、葡）：有这些字母时，有常用小词表的那几种各 +1；
     * 它们一个小词都没对上时，判给没有小词表的那种（越南语，“Tôi tên Nam”）
     */
    val guessSharedMarks: Regex? get() = null

    // ── 识别 ──────────────────────────────────────────────────────

    /**
     * 自动模式用 Whisper 判断语种时只听开头几秒（提速）；null = 整段都听。一对语言里两边都给了取小的。
     * 只有量过“截了不掉判对率”的语言才填（法德 D-001FD：6 秒判对率不变，Whisper 每段约 300→250 毫秒）
     */
    val lidHeadSeconds: Float? get() = null

    /**
     * 本语言自己选的识别主模型（按档位）；null = 用 ModelCatalog.asrPackFor 的公共表。
     * 几种语言共用的模型包只在 ModelCatalog 定义一次，这里只引用（用户 12-29：“可以共用的资源，别重复复制”）。
     */
    fun asrPack(tier: QualityTier): ModelPack? = null

    /**
     * 边说边出草稿和按意思切段用的快识别模型；null = 和标准档主模型同一个。主模型给不出每个词的时刻（Cohere 系）时要填一个能给的，
     * 不然草稿只能排在正式识别后面、按意思切段也用不了。会跟着这种语言一起下载。
     */
    fun draftAsrPack(): ModelPack? = null

    /**
     * 对话页“嘈杂环境”开关打开时（R125），本语言正式识别（定稿）改用的抗噪模型；null = 开关对本语言不换模型（照常按噪声自动选）。
     * 只填实测过“吵时明显更准、安静时不更差”的模型（数字写在各模块里），按优先顺序排：公共代码取第一个已下载、这台手机用得了的
     * （大号 Cohere 加载崩过就跳过）；一个都用不了时照常自动选，不会没模型可用。空 = 开关对本语言不换模型。草稿仍用快模型。
     */
    fun noisyAsrPacks(tier: QualityTier): List<ModelPack> = emptyList()

    /**
     * 嘈杂开关打开时，正式识别前对这一段做轻度降噪的强度（掩码指数，越小越轻；见 asr/NoisyDenoise），null = 不降噪（默认）。
     * 只给实测过“吵时明显更准、外放/干净不更差”的语言填（D-001DN 12-31：越泰老日韩的识别模型吃降噪声反而更差，不填）。
     */
    fun noisyDenoise(tier: QualityTier): Float? = null

    /**
     * SenseVoice 认这种语言时给它的语种参数：中/日/韩固定成自己的代码；英语认得但给 "auto"（固定英语在纯噪声里多编词，
     * 197 段噪声 auto 1045 字、固定英语 1290 字）；null = SenseVoice 不认（ModelCatalog.SENSEVOICE_LANGS 按它算）
     */
    val senseVoiceLang: String? get() = null

    /** SenseVoice 不认、自动模式要靠 Whisper 判断语种（选了会一起下载 Whisper 语种模型）；默认 = 填了 [whisperCodes] */
    val whisperLid: Boolean get() = whisperCodes != null

    /** SenseVoice 常把它标成中文/粤语，和中英日韩配对时 SenseVoice 说是中英日韩要再用 Whisper 复核（越南语、泰语） */
    val whisperAssist: Boolean get() = false

    /**
     * 老规则的 Whisper 近亲代码（标成这些就认为是这种语言说的，不再问 SenseVoice）；和 [whisperCodes] 不同，
     * 只用在“是不是对方说的”这一步，不改 SpeechRecognizer.pickLangWhisper 的归并规则。null = 只认自己的代码
     */
    val whisperNear: Set<String>? get() = null

    /** 识别结果里要去掉的文字（这种语言不会用到的，正则字符类写法，lang/shared/ScriptChars 拼）；拉丁字母和数字各语言都留 */
    val asrForeignChars: String get() = ScriptChars.KANA + ScriptChars.HANGUL + ScriptChars.HAN + ScriptChars.THAI + ScriptChars.LAO

    /** 识别结果去外文之前先做的统一写法（老挝文拆开写的元音合成标准写法） */
    fun asrRawFix(text: String): String = text

    /** Qwen3-ASR 会漏出提示词残片（“language Chinese”、整段 user）的语言：开头那截去掉（中、韩） */
    val asrPromptEcho: Boolean get() = false

    /** 识别结果去外文之后的整理（只剩杂音返回空、去字间空格、句首大写等） */
    fun asrTidy(text: String): String = text

    /** 模型出全大写时不改成正常大小写的语言（本来就不分大小写的文字，或印地语这样改了会出错的） */
    val asrKeepCase: Boolean get() = false

    /**
     * 自动模式用 Whisper 判断语种时，Whisper 会给这种语言标的代码（自己的代码 + 常被标成的近亲语种，如乌尔都语常被标成 hi）；
     * null = 用公共表（SpeechRecognizer.whisperFamily / pickLangWhisper）。填了就表示 SenseVoice 不认这种语言、要靠 Whisper 判断，
     * 选了它会一起下载 Whisper 语种判断模型（ModelCatalog.WHISPER_LID_LANGS）。
     */
    val whisperCodes: Set<String>? get() = null

    /**
     * 和中文互译交给 MiLMMT-46-4B（ModelCatalog.MT_LO，和老挝语、印地语共用一份）：外→中一律用它，中→外在本来由 1.8B 翻时用它
     * （和中→印地同一规则）。选了这种语言会一起下载 MiLMMT。没下载或内存紧张时照旧用混元。
     */
    val milmmtWithZh: Boolean get() = false

    /**
     * 混元词表里这种文字切得碎：同样意思的译文，词元数是中文字数的 2.5 倍以上（老挝、印地按字节切约 5～7 倍）。
     * 是的话，中/日/韩译成这种语言时生成上限按字数 × 8、长句先切到 50 字以内再分块翻（GenBudget），免得后半句被截掉。
     * 12-30 全面核对模型调用：孟加拉 2.91、乌尔都 2.52 倍（原来按 × 3 给，长句会丢结尾）；波斯 1.78 倍不用。
     */
    val hyFragmentedScript: Boolean get() = false

    /** Cohere Transcribe 系识别模型的 language 参数（本语言在它支持的语言里、又选了它时填）；null = 公共表 */
    val cohereLang: String? get() = null

    /**
     * 切掉段首段尾旁人说话时，挨着的 0.3 秒不真切、压低留着（AudioGate.trim）：识别模型一上来就是人声会漏开头、甚至整句不出的语言才填。
     * D-018D 量过：静 5 秒后开口 老挝 6.39→5.46、泰 15.89→15.50；日韩英旁边有人说话时反而差 0.4～1.0 点，不填
     */
    val softEdge: Boolean get() = false

    /** 识别结果最后一道、只属于本语言的后处理（补标点、统一写法、数字写法等）。公共的新词纠回、中文数字统一已在前面做过 */
    fun afterAsr(text: String): String = text

    /** 这段识别结果先别拿去边说边出草稿、提前翻译（等正式那路）：比如印地语识别结果里出现了阿拉伯字母（乌尔都文写法） */
    fun holdDraft(text: String): Boolean = false

    // ── 翻译 ──────────────────────────────────────────────────────

    /** 本语言作原文、送翻译前的口语清理（去口吃、去语气词）；清完是空的公共代码会退回原文 */
    fun beforeMt(text: String): String = text

    /**
     * 本语言作原文、喂给翻译模型前把口语写法改成模型认得的写法（嘴上说的数字钟点改成阿拉伯数字、方言高频词换成标准写法）。
     * 只改喂给模型的文字，屏幕上的识别结果不变；术语表仍按原文查。公共入口是 mt/SpokenNumbers.normalize
     */
    fun spokenNumbers(text: String): String = text

    /** 本语言作译文、翻完显示前的整理（标点、写法、残留外文换写）。src 是原文，from 是原文语言 */
    fun afterMt(out: String, src: String, from: Lang): String = out

    /**
     * 原文句末有句号/问号/感叹号、译文却没有时，本语言作译文补的标点（[com.offlinetranslator.app.mt.EndPunct]）。
     * kind 是 '.'、'?'、'!'；null = 本语言不写句末标点、不补（泰、老挝靠空格分句）。默认照搬半角。
     */
    fun endMark(kind: Char): String? = kind.toString()

    /** 本语言作译文的最后一道（整句和逐段都走）：默认中文数字统一（R87）+ 中日全角标点（[CjkPunct]），别的语言两者都不动 */
    fun finishMt(out: String): String = CjkPunct.fix(lang, ZhNumbers.out(lang, out))

    /** 中文→本语言时，设置里“口气”选礼貌/随意要在提示词里加的一句（日韩有敬体/简体之分），空 = 不加 */
    fun formalityNote(formality: String): String = ""

    /** 预热打分小模型用的一句招呼（要是本语言的文字），null = 用 Hello */
    val greeting: String? get() = null

    // ── 朗读 ──────────────────────────────────────────────────────

    /** 交给离线朗读模型前的文字：数字、编号里的字母写成读法（系统自带朗读不走这里） */
    fun ttsText(text: String): String = text

    /**
     * 本语言的离线朗读模型；null = 用 ModelCatalog.ttsPackFor 的公共表（表里也没有就用手机系统朗读）。
     * 几种语言共用的包（Supertonic 3）只在 ModelCatalog 定义一次，这里只引用。
     */
    fun ttsPack(): ModelPack? = null

    /** Supertonic 等多语朗读模型用的语言代码（马来语借印尼语） */
    val ttsLangCode: String get() = lang.code

    // ── 资源 ──────────────────────────────────────────────────────

    /** 本语言专用的资源文件放 assets/ 下这个目录（几种语言共用的放 assets/ 原位置或 assets/lang/shared/） */
    val assetDir: String get() = "lang/${lang.code}"
}
