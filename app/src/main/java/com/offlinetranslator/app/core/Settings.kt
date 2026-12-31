package com.offlinetranslator.app.core

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.offlinetranslator.app.i18n.trKey
import com.offlinetranslator.app.model.ModelCatalog

/**
 * 联网大模型预设。地址和模型名都可在设置里改。
 * 2026-12-14 选型（标准：免费、反应快、好用、少拒译）：默认 Google Gemini 免费档 gemini-3.5-flash-lite
 * （官方定位“翻译、高并发”，免费档不绑卡；走原生接口才能把安全过滤关到 BLOCK_NONE，成人口语不被拦）。
 */
data class LlmProvider(
    val id: String,
    val name: String,
    val region: String, // "推荐" / "国内" / "国外" / "自定义"
    val baseUrl: String,
    val defaultModel: String,
    /** 一句话说明（免费额度、注册方式），设置页显示 */
    val note: String = "",
    /** 申请密钥的网址 */
    val keyUrl: String = "",
)

object LlmProviders {
    val all = listOf(
        LlmProvider(
            "gemini", trKey("Google Gemini（免费）"), trKey("推荐"), "https://generativelanguage.googleapis.com/v1beta", "gemini-3.5-flash-lite",
            note = trKey("免费、不绑卡，九种语言都好；免费档每天约几百句，谷歌会用内容改进产品"),
            keyUrl = "https://aistudio.google.com/apikey",
        ),
        LlmProvider(
            "groq", trKey("Groq（免费、极快）"), trKey("国外"), "https://api.groq.com/openai/v1", "qwen/qwen3.8-27b",
            note = trKey("免费档每天约 1000 句，出字极快；小语种略弱于 Gemini"),
            keyUrl = "https://console.groq.com/keys",
        ),
        // 12-27 核对：deepseek-chat 旧名 2026-07-24 已停用，现名 deepseek-flash；智谱免费的是 glm-4.7-flash（glm-4.5-flash 已下线）。
        // 以后改名不用发版：CI 把 config/llm-models.json 写进 update.json，App 查更新时取回（见 LlmRemoteDefaults）
        LlmProvider("deepseek", "DeepSeek", trKey("国内"), "https://api.deepseek.com/v1", "deepseek-flash"),
        LlmProvider("qwen", trKey("通义千问"), trKey("国内"), "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
        LlmProvider("doubao", trKey("豆包（火山方舟）"), trKey("国内"), "https://ark.cn-beijing.volces.com/api/v3", ""),
        LlmProvider("kimi", "Kimi", trKey("国内"), "https://api.moonshot.cn/v1", ""),
        LlmProvider("zhipu", trKey("智谱 GLM"), trKey("国内"), "https://open.bigmodel.cn/api/paas/v4", "glm-4.7-flash"),
        LlmProvider("openai", "OpenAI", trKey("国外"), "https://api.openai.com/v1", ""),
        LlmProvider("claude", "Anthropic Claude", trKey("国外"), "https://api.anthropic.com/v1", "claude-haiku-5-5"),
        LlmProvider("custom", trKey("自定义（OpenAI 兼容）"), trKey("自定义"), "", ""),
    )

    fun byId(id: String) = all.firstOrNull { it.id == id } ?: all.first()

    /** 按密钥长相认出是哪家（傻瓜式：粘贴密钥就自动切到对应服务商）；认不出返回 null */
    fun detectByKey(key: String): LlmProvider? {
        val k = key.trim()
        return when {
            k.startsWith("AIza") -> byId("gemini")
            k.startsWith("gsk_") -> byId("groq")
            k.startsWith("sk-ant-") -> byId("claude")
            else -> null
        }
    }

    /** 默认服务商 */
    const val DEFAULT_ID = "gemini"

    /** 旧版 Gemini 预设用的是 OpenAI 兼容地址且没填模型：读到这个地址按“未自定义”处理，换成原生接口 */
    const val OLD_GEMINI_COMPAT_URL = "https://generativelanguage.googleapis.com/v1beta/openai"
}

/**
 * 联网翻译各家的默认模型名在线更新（全方位再审查 12-27：以前写死在安装包里，服务商改名后要等发新版）。
 * 纯逻辑，单元测试直接测。
 */
object LlmRemoteDefaults {
    const val KEY_PREFIX = "remoteModel_"
    private val NAME = Regex("^[A-Za-z0-9][A-Za-z0-9._:/@-]{0,79}$")

    /** 只留认识的服务商（自定义不管）、长相像模型名的 */
    fun sanitize(models: Map<String, String>): Map<String, String> = models
        .mapValues { it.value.trim() }
        .filter { (id, m) -> id != "custom" && LlmProviders.all.any { it.id == id } && NAME.matches(m) }
}

/** 联网朗读（小米 MiMo-V2.5-TTS，限时免费，只有中文、英文音色） */
object OnlineVoices {
    const val BASE_URL = "https://api.xiaomimimo.com/v1"
    const val MODEL = "mimo-v2.5-tts"
    const val KEY_URL = "https://platform.xiaomimimo.com"
    /** 音色 id → 显示名 */
    val ZH = listOf("冰糖" to trKey("冰糖（活泼女声）"), "茉莉" to trKey("茉莉（知性女声）"), "苏打" to trKey("苏打（阳光男声）"), "白桦" to trKey("白桦（成熟男声）"))
    val EN = listOf("Mia" to trKey("Mia（活泼女声）"), "Chloe" to trKey("Chloe（甜美女声）"), "Milo" to trKey("Milo（阳光男声）"), "Dean" to trKey("Dean（沉稳男声）"))
}

/** 离线模型档位 */
enum class QualityTier { STANDARD, HIGH }

/** 普通设置存在 SharedPreferences，API 密钥单独加密保存。 */
class Settings(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** 第一次用到密钥时才建：建加密库要访问系统密钥库，放在启动时会拖慢打开 App（启动后由后台线程先建好，见 TranslatorApp） */
    private val secure: SharedPreferences by lazy { runCatching {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "secure_settings", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }.getOrElse { context.getSharedPreferences("secure_fallback", Context.MODE_PRIVATE) } }

    /** 后台线程里提前建好加密库 */
    fun warmSecure() { secure }

    var myLang: Lang
        get() = Lang.fromCode(prefs.getString("myLang", null)) ?: Lang.ZH
        set(v) { if (v != myLang) diagSetting("myLang", v.code); prefs.edit().putString("myLang", v.code).apply() }

    /** 界面语言（R57，默认中文）：设置页、按钮提示、通知等全部文字用这种语言；对方半屏仍用对方语言 */
    var uiLang: Lang
        get() = Lang.fromCode(prefs.getString("uiLang", null)) ?: Lang.ZH
        set(v) = prefs.edit().putString("uiLang", v.code).apply()

    /** 用户是否在 App 里选过界面语言（没选过时，跟随系统“应用语言”里给本应用设的语言） */
    val uiLangChosen: Boolean get() = prefs.contains("uiLang")

    var partnerLang: Lang
        get() = Lang.fromCode(prefs.getString("partnerLang", null)) ?: Lang.EN
        set(v) { if (v != partnerLang) diagSetting("partnerLang", v.code); prefs.edit().putString("partnerLang", v.code).apply() }

    /**
     * 常用语言（R114，用户 12-27）：首次打开时勾选、设置→语言管理里增删；这些语言的模型自动下载，对话页选语言只列它们。
     * 没存过（老用户）= 当前这对，行为和以前一样。读出来总带上当前这对（这对的模型一定要留着）。
     */
    var commonLangs: Set<Lang>
        get() = (com.offlinetranslator.app.model.LanguagePacks.decode(prefs.getString("commonLangs", null)) + myLang + partnerLang)
        set(v) {
            val s = com.offlinetranslator.app.model.LanguagePacks.encode(v + myLang + partnerLang)
            if (s != prefs.getString("commonLangs", null)) diagSetting("commonLangs", s)
            prefs.edit().putString("commonLangs", s).apply()
        }

    /** 存过常用语言没有（首次引导页据此决定默认只勾中文） */
    val commonLangsChosen: Boolean get() = prefs.contains("commonLangs")

    /**
     * 离线模型档位：STANDARD 体积小、速度快；HIGH 用更大更准的模型（识别、翻译、朗读按语种各自选择）。
     * 默认按手机内存自动选择（≥ 12GB 用高质量）。
     */
    var qualityTier: QualityTier
        get() = prefs.getString("qualityTier", null)?.let { runCatching { QualityTier.valueOf(it) }.getOrNull() }
            ?: QualityTier.STANDARD
        set(v) { if (v != qualityTier) diagSetting("qualityTier", v.name); prefs.edit().putString("qualityTier", v.name).apply() }

    /** 换语言、对调、换档记进诊断记录（R71 第三批）：会话中途改了设置，诊断时一眼看出 */
    private fun diagSetting(key: String, value: String) =
        runCatching { com.offlinetranslator.app.diag.DiagJournal.record("settings", mapOf("key" to key, "value" to value)) }

    /** 用户是否手动选过档位；没选过时由 App 首次启动按内存决定 */
    val qualityTierChosen: Boolean get() = prefs.contains("qualityTier")

    /** 升级时把档位改回快速档、朗读关掉、界面改回“自己用”单屏，只做一次（用户 12-22：默认快速模式、默认不朗读、默认单屏） */
    fun applyFastDefaultsOnce() {
        if (prefs.getBoolean("fastDefaults_1222", false)) return
        prefs.edit()
            .putString("qualityTier", QualityTier.STANDARD.name)
            .putBoolean("speakEnabled", false)
            .putBoolean("flipPartner", false)
            .putBoolean("fastDefaults_1222", true)
            .apply()
    }

    var onlineEnabled: Boolean
        get() = prefs.getBoolean("onlineEnabled", false)
        set(v) = prefs.edit().putBoolean("onlineEnabled", v).apply()

    /**
     * 当前联网服务商。旧版设置页每次关闭都会把当时的服务商（默认 DeepSeek）写回，并不是用户选的：
     * 12-14 起默认改为 Gemini，升级时若存着的服务商没填过密钥，就清掉，跟着新默认走（只做一次）。
     */
    var providerId: String
        get() {
            if (!prefs.getBoolean(PROVIDER_MIGRATED_KEY, false)) {
                val e = prefs.edit().putBoolean(PROVIDER_MIGRATED_KEY, true)
                val old = prefs.getString("providerId", null)
                if (old != null && apiKey(old).isBlank()) e.remove("providerId")
                if (prefs.getLong("onlineTimeoutMs", -1L) == OLD_DEFAULT_ONLINE_TIMEOUT_MS) e.remove("onlineTimeoutMs")
                e.apply()
            }
            return prefs.getString("providerId", null) ?: LlmProviders.DEFAULT_ID
        }
        set(v) = prefs.edit().putString("providerId", v).putBoolean(PROVIDER_MIGRATED_KEY, true).apply()

    fun baseUrl(providerId: String = this.providerId): String =
        prefs.getString("baseUrl_$providerId", null)?.takeIf { it != LlmProviders.OLD_GEMINI_COMPAT_URL }
            ?: LlmProviders.byId(providerId).baseUrl

    fun setBaseUrl(providerId: String, v: String) = prefs.edit().putString("baseUrl_$providerId", v.trim()).apply()

    /** 用户自己填的 → 在线更新下来的默认名 → 安装包里写的默认名 */
    fun model(providerId: String = this.providerId): String =
        prefs.getString("model_$providerId", null)?.takeIf { it.isNotBlank() }
            ?: prefs.getString(LlmRemoteDefaults.KEY_PREFIX + providerId, null)?.takeIf { it.isNotBlank() }
            ?: LlmProviders.byId(providerId).defaultModel

    /** 查更新时取回的各家默认模型名（只认识的服务商、名字合法才存；空表不动旧值） */
    fun setRemoteModels(models: Map<String, String>) {
        val clean = LlmRemoteDefaults.sanitize(models)
        if (clean.isEmpty()) return
        val e = prefs.edit()
        clean.forEach { (id, m) -> e.putString(LlmRemoteDefaults.KEY_PREFIX + id, m) }
        e.apply()
    }

    fun setModel(providerId: String, v: String) = prefs.edit().putString("model_$providerId", v.trim()).apply()

    fun apiKey(providerId: String = this.providerId): String = secure.getString("key_$providerId", "") ?: ""
    fun setApiKey(providerId: String, v: String) = secure.edit().putString("key_$providerId", v.trim()).apply()

    /**
     * 联网翻译超过这个时间还没出第一个字，就改用离线译文（离线在后台同时开跑，所以最多多等这么久）。
     * 默认 1.5 秒：Gemini flash-lite 首字一般在 1 秒内；再长对面就觉得卡了。
     */
    var onlineTimeoutMs: Long
        get() {
            providerId // 触发一次性迁移（旧默认 2.5 秒清掉）
            return prefs.getLong("onlineTimeoutMs", DEFAULT_ONLINE_TIMEOUT_MS)
        }
        set(v) = prefs.edit().putLong("onlineTimeoutMs", v).apply()

    /** 联网朗读：中文、英文用小米 MiMo 在线音色（更自然）；其他语言、没网或出错时照旧用离线朗读 */
    var onlineTtsEnabled: Boolean
        get() = prefs.getBoolean("onlineTtsEnabled", false)
        set(v) = prefs.edit().putBoolean("onlineTtsEnabled", v).apply()

    var mimoKey: String
        get() = secure.getString("key_mimo_tts", "") ?: ""
        set(v) = secure.edit().putString("key_mimo_tts", v.trim()).apply()

    var mimoVoiceZh: String
        get() = prefs.getString("mimoVoiceZh", null) ?: OnlineVoices.ZH.first().first
        set(v) = prefs.edit().putString("mimoVoiceZh", v).apply()

    var mimoVoiceEn: String
        get() = prefs.getString("mimoVoiceEn", null) ?: OnlineVoices.EN.first().first
        set(v) = prefs.edit().putString("mimoVoiceEn", v).apply()

    /** 联网朗读超过这个时间还没出声，就改用离线朗读 */
    var onlineTtsWaitMs: Long
        get() = prefs.getLong("onlineTtsWaitMs", 1500L)
        set(v) = prefs.edit().putLong("onlineTtsWaitMs", v).apply()

    /**
     * 用户自己调过的“停顿多久算说完”（秒）；null = 没调过，按说话的语言自动定（[silenceFor]，R67）。
     * 旧版设置页每次关闭都会把当时的值写回，所以存着的 0.7、1.0 只是旧默认值而不是用户选的：升级后各清掉一次。
     */
    var silenceCustom: Float?
        get() {
            if (!prefs.getBoolean(SILENCE_MIGRATED_KEY, false)) {
                val e = prefs.edit().putBoolean(SILENCE_MIGRATED_KEY, true)
                if (prefs.contains("silenceSeconds") && prefs.getFloat("silenceSeconds", 0f) in OLD_DEFAULT_SILENCES) {
                    e.remove("silenceSeconds")
                }
                e.apply()
            }
            return if (prefs.contains("silenceSeconds")) prefs.getFloat("silenceSeconds", PauseDefaults.FALLBACK) else null
        }
        set(v) {
            val e = prefs.edit().putBoolean(SILENCE_MIGRATED_KEY, true)
            if (v == null) e.remove("silenceSeconds") else e.putFloat("silenceSeconds", v)
            e.apply()
        }

    /** 停顿多久算一句话说完（秒）：用户调过就用他的；没调过按 [langs]（这一轮可能说的语言）自动定 */
    fun silenceFor(langs: Collection<Lang>): Float = silenceCustom ?: PauseDefaults.secondsFor(langs)

    /** 按住说话松手后再多录多久（秒，0–1），防最后一个字被截；不做停顿判断。用户 12-22：“算了默认0.2秒，设置里可调” */
    var pttTailSeconds: Float
        get() = prefs.getFloat("pttTailSeconds", 0.2f).coerceIn(0f, 1f)
        set(v) = prefs.edit().putFloat("pttTailSeconds", v.coerceIn(0f, 1f)).apply()

    var ttsSpeed: Float
        get() = prefs.getFloat("ttsSpeed", 1.0f)
        set(v) = prefs.edit().putFloat("ttsSpeed", v).apply()

    /**
     * 朗读落后时自动加快（D-006J，用户 12-26：“除了同声传译，其他模型的朗读也有调整语速的功能，避免…朗读太慢，导致落后”）：
     * 对话、连续对话、旁听朗读时，前面排着没念完的越多念得越快（和耳机同传同一条曲线，最快 1.5 倍），不跳不漏；
     * 默认开，关掉一直按 [ttsSpeed] 念。用户自己点的重播、常用句不加速。
     */
    var readAuto: Boolean
        get() = prefs.getBoolean("readAuto", true)
        set(v) = prefs.edit().putBoolean("readAuto", v).apply()

    var speakEnabled: Boolean
        get() = prefs.getBoolean("speakEnabled", false)   // 用户 12-22：默认不朗读，需要时在对话页打开
        set(v) = prefs.edit().putBoolean("speakEnabled", v).apply()

    /**
     * 自动朗读念谁的话（12-31 功能盘点第 5 条，用户“都做”）：[SPEAK_BOTH] 都念（默认，和以前一样）；
     * [SPEAK_PARTNER] 只念对方说的（译成我的语言念给我听）；[SPEAK_MINE] 只念我说的（译成对方语言念给对方听）。
     * 只管对话页的自动朗读；旁听只有对方在说，看旁听自己的开关；重播、常用句等手动点的照念。
     */
    var speakWho: Int
        get() = prefs.getInt("speakWho", SPEAK_BOTH).let { if (it in SPEAK_BOTH..SPEAK_MINE) it else SPEAK_BOTH }
        set(v) = prefs.edit().putInt("speakWho", v).apply()

    /**
     * 场景模式（12-31 第 9 条）：""＝日常（默认，和以前一样）；选了场景，常用句直接打开那个场景，
     * 场景术语按这个场景给（比如“交通出行”时 gate 直接译“登机口”）。值和常用句的场景编号一致。
     */
    var sceneMode: String
        get() = prefs.getString("sceneMode", "")?.takeIf { it in SCENES } ?: ""
        set(v) = prefs.edit().putString("sceneMode", v).apply()

    /** 译文下面附读音（12-31 第 8 条）：我说的话译成中/日/韩/泰/老挝/俄/印地文时，下面用拉丁字母写出怎么念。默认关 */
    var showRomanize: Boolean
        get() = prefs.getBoolean("showRomanize", false)
        set(v) = prefs.edit().putBoolean("showRomanize", v).apply()

    /** 译文价格后附“约合人民币”（12-31，用户“价格应该加上货币”）：默认开 */
    var showPriceCny: Boolean
        get() = prefs.getBoolean("showPriceCny", true)
        set(v) = prefs.edit().putBoolean("showPriceCny", v).apply()

    /** 朗读音量（12-31 第 12 条）：占手机媒体音量的比例，0.2～1，默认 1（和以前一样） */
    var ttsVolume: Float
        get() = prefs.getFloat("ttsVolume", 1f).coerceIn(0.2f, 1f)
        set(v) = prefs.edit().putFloat("ttsVolume", v.coerceIn(0.2f, 1f)).apply()

    /** 用听筒念（12-31 第 12 条）：手机贴耳朵小声听；戴耳机时照旧走耳机。默认关 */
    var ttsEarpiece: Boolean
        get() = prefs.getBoolean("ttsEarpiece", false)
        set(v) = prefs.edit().putBoolean("ttsEarpiece", v).apply()

    /**
     * 朗读声音（12-31 第 7 条）：[ttsVoiceOut] 念给对方听的（我说的话译成对方语言）："" 跟“我的性别”（默认，和以前一样）/ "f" 女声 / "m" 男声；
     * [ttsVoiceIn] 念给我听的（对方的话译成我的语言）："" 原来的声音（默认）/ "f" / "m"。
     * 只是换同一个朗读模型里的音色，不多加载模型、不变慢；只有一种声音的语言（中文小雅、老挝等）照旧。
     */
    var ttsVoiceOut: String
        get() = prefs.getString("ttsVoiceOut", "")?.takeIf { it in VOICE_CHOICES } ?: ""
        set(v) = prefs.edit().putString("ttsVoiceOut", v).apply()
    var ttsVoiceIn: String
        get() = prefs.getString("ttsVoiceIn", "")?.takeIf { it in VOICE_CHOICES } ?: ""
        set(v) = prefs.edit().putString("ttsVoiceIn", v).apply()

    /** 外观（12-31 第 1 条）：[THEME_SYSTEM] 跟随系统（默认）/ [THEME_LIGHT] 浅色 / [THEME_DARK] 深色 */
    var themeMode: Int
        get() = prefs.getInt("themeMode", THEME_SYSTEM).let { if (it in THEME_SYSTEM..THEME_DARK) it else THEME_SYSTEM }
        set(v) = prefs.edit().putInt("themeMode", v).apply()

    /** 振动反馈（12-31 第 6 条）：开始听、翻完、出错时轻震一下；默认开，仍跟随系统“触摸振动” */
    var haptics: Boolean
        get() = prefs.getBoolean("haptics", true)
        set(v) = prefs.edit().putBoolean("haptics", v).apply()

    /** 对话记录保留多少天（12-31 第 3 条）：0 = 一直保留（默认）；7 / 30 / 90 天。收藏过句子的那次对话不自动删 */
    var historyKeepDays: Int
        get() = prefs.getInt("historyKeepDays", 0).let { if (it in HISTORY_KEEP_CHOICES) it else 0 }
        set(v) = prefs.edit().putInt("historyKeepDays", v).apply()

    /**
     * 恢复默认设置（12-31 第 2 条）：把用户在设置页能改的项都清掉，回到出厂默认。
     * 不动：语言（我的/对方/常用/界面）、联网密钥和服务商、引导做没做过、亲密模式的记录锁、已下载的模型、对话记录、词表、常用句。
     */
    fun resetToDefaults() {
        val e = prefs.edit()
        RESETTABLE_KEYS.forEach { e.remove(it) }
        prefs.all.keys.filter { k -> RESETTABLE_PREFIXES.any { k.startsWith(it) } }.forEach { e.remove(it) }
        e.apply()
    }

    /** 备份用：设置里能导出的项（和 [resetToDefaults] 同一张表，再加上语言），值原样导出 */
    fun exportPrefs(): Map<String, Any?> {
        val keep = RESETTABLE_KEYS + BACKUP_EXTRA_KEYS
        return prefs.all.filterKeys { k -> k in keep || RESETTABLE_PREFIXES.any { k.startsWith(it) } }
    }

    /** 从备份写回（只认表里的键和类型，不认识的跳过） */
    fun importPrefs(values: Map<String, Any?>) {
        val keep = RESETTABLE_KEYS + BACKUP_EXTRA_KEYS
        val e = prefs.edit()
        for ((k, v) in values) {
            if (k !in keep && RESETTABLE_PREFIXES.none { k.startsWith(it) }) continue
            when (v) {
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is Long -> e.putLong(k, v)
                is Float -> e.putFloat(k, v)
                is String -> e.putString(k, v)
                is Set<*> -> e.putStringSet(k, v.filterIsInstance<String>().toSet())
                null -> e.remove(k)
            }
        }
        e.apply()
    }

    /**
     * 连续对话模式（原“自动模式”）：点一次后持续聆听，自动判断说的是两种语言里的哪一种并翻译成另一种。
     * R54（12-21 用户）：默认是两个按钮按住说话，所以默认关；App 每次冷启动都回到按住说话（见 TranslatorApp）。
     */
    var autoDetect: Boolean
        get() = prefs.getBoolean("autoDetect", false)
        set(v) = prefs.edit().putBoolean("autoDetect", v).apply()

    /** 面对面模式：上半屏倒转 180 度，方便坐在对面的人阅读。默认关 = “自己用”单屏（用户 12-22：“界面默认这个模式，而不是双屏模式”） */
    var flipPartner: Boolean
        get() = prefs.getBoolean("flipPartner", false)
        set(v) = prefs.edit().putBoolean("flipPartner", v).apply()

    /** 一方说完并朗读后，自动切换为听另一方 */
    var autoSwitch: Boolean
        get() = prefs.getBoolean("autoSwitch", false)
        set(v) = prefs.edit().putBoolean("autoSwitch", v).apply()

    /**
     * 手动结束录音：点一下开始录，中间怎么停顿都不断句，再点一下才结束，然后整段识别、翻译、朗读。
     * 关闭时（默认）停顿一下就自动断句。
     */
    var manualStop: Boolean
        get() = prefs.getBoolean("manualStop", false)
        set(v) = prefs.edit().putBoolean("manualStop", v).apply()

    /**
     * R125（用户 12-30）对话页“嘈杂环境”开关，默认关。开：对话的正式识别每句都用各语言声明的抗噪模型（英/韩/越 大号 Cohere），
     * 草稿照旧快模型；更准、每句稍慢、更费电。关：照常按每段录音吵不吵自动选。实时字幕、文件翻译不受影响。
     */
    var noisyMode: Boolean
        get() = prefs.getBoolean("noisyMode", false)
        set(v) = prefs.edit().putBoolean("noisyMode", v).apply()

    /**
     * D-010E（用户 12-24）：标准档英语吵的时候用哪个抗噪模型。false＝更准（大号 Cohere，默认），true＝更快（Cohere Nano）。
     * R125 起设置页不再单独放这一项，并进“嘈杂环境”开关（见 ModelCatalog.NOISY_OFF_EN_NANO）；这个存值不再读，留着只为老版本数据不出错。
     */
    var enNoisyFast: Boolean
        get() = prefs.getBoolean("enNoisyFast", false)
        set(v) = prefs.edit().putBoolean("enNoisyFast", v).apply()

    /**
     * R115（12-28）选了“英语（印度）”（选语言时和“英语”并排的一项，见 ui/EnVariant），默认不选（英语母语为主，R101★）。选了后标准档安静时也用 Cohere Nano：
     * 印度口音实测（云端运行 52284543248）安静词错 电话对话 31.3→28.0、Svarah 14.8→9.2、CV 朗读 15.0→7.2；每段识别慢一些（实时率 0.035→0.13）。
     * 用户 12-28：“一成也是好啊，先上更好的”。吵时照旧（大号 / 更快 Nano）。
     */
    var enIndianAccent: Boolean
        get() = prefs.getBoolean("enIndianAccent", false)
        set(v) { if (v != enIndianAccent) diagSetting("enIndianAccent", v.toString()); prefs.edit().putBoolean("enIndianAccent", v).apply() }

    /** 常用语言里有没有“英语（印度）”（[com.offlinetranslator.app.ui.EnVariant]；模型和英语共用） */
    var commonEnIndian: Boolean
        get() = prefs.getBoolean("commonEnIndian", false)
        set(v) = prefs.edit().putBoolean("commonEnIndian", v).apply()

    /** 英语识别（标准档）：自动 / 一律 VoxNexus / 一律 SenseVoice，见 [ModelCatalog.EnAsrMode]。默认自动 */
    var enAsrMode: ModelCatalog.EnAsrMode
        get() = prefs.getString("enAsrMode", null)?.let { runCatching { ModelCatalog.EnAsrMode.valueOf(it) }.getOrNull() }
            ?: ModelCatalog.EnAsrMode.AUTO
        set(v) = prefs.edit().putString("enAsrMode", v.name).apply()

    /**
     * 高质量档里，普通对话的短句用标准翻译模型（1.8B）翻，速度快三四倍；长句和亲密对话仍用 7B。
     * 默认开：短句两个模型译文差别不大，7B 一句要等两三秒，体验差得多。
     */
    var fastShortInHigh: Boolean
        get() = prefs.getBoolean("fastShortInHigh", true)
        set(v) = prefs.edit().putBoolean("fastShortInHigh", v).apply()

    /**
     * 离线翻译带上前两句对话当上下文（快速小模型 D-002N 和标准翻译模型，且涉及中文时；7B 不带）：人名、省略的主语、人称和语气更连贯。
     * 日韩泰越↔中实测 COMET +0.4～0.7，每句多约 0.3 秒（CI）。默认开。
     */
    /**
     * 翻译优先速度（用户 12-22：“快模型可以在选项里自己选”）：默认关 = 每个方向自动用最准的模型；
     * 开 = 中→英亲密句也用 VoxNexus 小模型（见 ModelCatalog.VNX_OPT_IN_DIRECTIONS），快但偶尔弄错谁对谁；D-006E 起中→英普通句默认就用小模型。
     */
    var preferFastMt: Boolean
        get() = prefs.getBoolean("preferFastMt", false)
        set(v) = prefs.edit().putBoolean("preferFastMt", v).apply()

    /**
     * 快速档中译英定稿用混元（用户 12-31：“这个定稿改成可选设置”）：默认关 = 中译英定稿用小模型（快）；
     * 开 = 普通句定稿也交混元 1.8B（整句意思对约高 10 点、每句晚约 0.5～0.8 秒），边说边出的草稿仍用小模型。只管中译英。
     */
    var zhEnFinalHy: Boolean
        get() = prefs.getBoolean("zhEnFinalHy", false)
        set(v) = prefs.edit().putBoolean("zhEnFinalHy", v).apply()

    /**
     * 翻译时带前面几句一起理解（用户 12-26：“设置里可选前文几句结合”，选项 [CONTEXT_CHOICES]）。
     * 0 = 每句单独翻（最快）。快速小模型和混元都按这个数带；老挝语专用模型 MiLMMT 只按模型卡格式测过，仍不带。
     * 旧版本只有开关（translateWithContext）：关过的升级后是 0，其余用默认。
     */
    var contextTurns: Int
        get() = if (prefs.contains("contextTurns")) prefs.getInt("contextTurns", CONTEXT_DEFAULT).coerceIn(CONTEXT_AUTO, CONTEXT_CHOICES.last())
            else if (!prefs.getBoolean("translateWithContext", true)) 0 else CONTEXT_DEFAULT
        set(v) = prefs.edit().putInt("contextTurns", v.coerceIn(CONTEXT_AUTO, CONTEXT_CHOICES.last())).apply()

    /**
     * 我的性别（优化清单 C1，用户 12-27 同意）：""（不填，默认，和以前一样）/ "m" / "f"。
     * 中文译成泰语时按它选句末 ครับ/ค่ะ 和“我”的说法，译成越南语时按它选自称 anh/chị（见 mt/SpeakerGender）。
     */
    var myGender: String
        get() = prefs.getString("myGender", "")?.takeIf { it == "m" || it == "f" } ?: ""
        set(v) = prefs.edit().putString("myGender", if (v == "m" || v == "f") v else "").apply()

    /**
     * 说话口气（优化清单 E7，用户 12-27 同意）："polite"（礼貌，默认）/ "casual"（随意）。
     * 中文译成韩语、日语时写进混元提示词（Translators.formalityNote），联网翻译写进系统提示词；中译泰选随意时去掉句末礼貌词。
     */
    var formality: String
        get() = prefs.getString("formality", "polite")?.takeIf { it == "polite" || it == "casual" } ?: "polite"
        set(v) = prefs.edit().putString("formality", if (v == "casual") "casual" else "polite").apply()

    /** 对方的性别（同上，可不填）：中文译成越南语时，称呼对方用 anh 还是 chị */
    var partnerGender: String
        get() = prefs.getString("partnerGender", "")?.takeIf { it == "m" || it == "f" } ?: ""
        set(v) = prefs.edit().putString("partnerGender", if (v == "m" || v == "f") v else "").apply()

    /** 快速小模型翻 [from]→[to] 实际带几句：自动 = [fastAutoTurns]（按方向定），手动选了就按选的 */
    fun fastContextTurns(from: String, to: String): Int = turnsFor(contextTurns, fast = true, from = from, to = to)
    /** 混元（高质量档等）实际带几句：自动 = [HQ_AUTO_TURNS] */
    val hqContextTurns: Int get() = turnsFor(contextTurns, fast = false)

    /** 带不带前文（[contextTurns] 不是 0） */
    var translateWithContext: Boolean
        get() = contextTurns != 0
        set(v) { contextTurns = if (v) CONTEXT_DEFAULT else 0 }

    /**
     * 停顿时提前识别和翻译（R29 提速，D-005/D-006）：停顿到一半就先在后台识别，说完时音频没变就直接用，结果和原来一模一样；
     * 识别出字后（离线翻译、前面没有别的句子时）接着在后台先翻译，正式那句文字一样就直接用。
     * 代价：用户停一下又接着说时白算一次（实测 8%～41% 的提前识别作废），多耗一点电。
     */
    /**
     * 朗读时继续听（J1，D-015）：朗读期间不再暂停收音，用朗读声当参考消掉回声，对方在朗读时开口也不丢话。
     * 系统朗读引擎（拿不到声音数据）和“自动切换说话方”打开的按钮模式下仍然暂停。
     */
    /** 吵的时候提示“拿近一点说”（[NearTalkHint]）；提示上点“不再提示”就关掉，设置里可再打开 */
    var nearTalkHint: Boolean
        get() = prefs.getBoolean("nearTalkHint", true)
        set(v) = prefs.edit().putBoolean("nearTalkHint", v).apply()

    var listenWhileSpeaking: Boolean
        get() = prefs.getBoolean("listenWhileSpeaking", true)
        set(v) = prefs.edit().putBoolean("listenWhileSpeaking", v).apply()

    /**
     * 旁听模式（D-016S，用户 12-20：“只是想知道对方外国人在说什么，自己并不说话”）：只按对方语言听（不判断语种，
     * 每句省 0.1–0.4 秒，越南语/泰语也不会被认成中文），整屏字幕式显示中文译文，屏幕常亮。
     */
    var listenMode: Boolean
        get() = prefs.getBoolean("listenMode", false)
        set(v) = prefs.edit().putBoolean("listenMode", v).apply()

    /** 旁听时朗读译文（默认关：旁听多半不想出声；戴耳机时可打开） */
    var listenSpeak: Boolean
        get() = prefs.getBoolean("listenSpeak", false)
        set(v) = prefs.edit().putBoolean("listenSpeak", v).apply()

    /**
     * 耳机同传（R89，D-001J，用户 12-24：“戴着耳机对方一边说，耳朵里一边听译好的中文”）：旁听时戴着耳机就边听边念、不停收音、
     * 每句都念（落后时自动加快）。默认开，只在检测到耳机时生效；没戴耳机照旧（按“朗读开/不朗读”）。
     */
    var earInterp: Boolean
        get() = prefs.getBoolean("earInterp", true)
        set(v) = prefs.edit().putBoolean("earInterp", v).apply()

    /**
     * 耳机同传的语速（D-005J，用户 12-25 同意“慢 0.8 / 正常 1.0 / 稍快 1.2 / 快 1.4，默认正常”，“尽量还是快点”）：
     * 只管耳机里念的快慢，屏幕照旧；和“朗读语速”分开。
     */
    var earSpeed: Float
        get() = prefs.getFloat("earSpeed", 1.0f)
        set(v) = prefs.edit().putFloat("earSpeed", v).apply()

    /** 耳机同传落后时自动加快（默认开，最快 1.5 倍、不删内容；关掉就一直按 [earSpeed] 念） */
    var earAuto: Boolean
        get() = prefs.getBoolean("earAuto", true)
        set(v) = prefs.edit().putBoolean("earAuto", v).apply()

    /** 耳机同传时用耳机的麦克风收音（默认关 = 手机麦克风收对方，蓝牙耳机只放声音，用户 12-24 确认） */
    var earMic: Boolean
        get() = prefs.getBoolean("earMic", false)
        set(v) = prefs.edit().putBoolean("earMic", v).apply()

    /** 旁听时按声音区分说话人（说话人 1/2/3，需要 28 MB 声纹模型） */
    var listenDiarize: Boolean
        get() = prefs.getBoolean("listenDiarize", true)
        set(v) = prefs.edit().putBoolean("listenDiarize", v).apply()

    /** 旁听时大约最多几个人说话（区分说话人的人数上限；实测给上限比不限少错约四分之一） */
    var listenSpeakers: Int
        get() = prefs.getInt("listenSpeakers", SpeakerTracker.DEFAULT_MAX_SPEAKERS).coerceIn(2, 6)
        set(v) = prefs.edit().putInt("listenSpeakers", v.coerceIn(2, 6)).apply()

    /**
     * 切到其他应用、锁屏时继续听和翻译（R48，D-001B）：开始听时启动“对话进行中”前台服务（通知栏显示最新译文）。
     * 关掉就恢复原来的：一离开对话页就停止收音。
     */
    var backgroundListen: Boolean
        get() = prefs.getBoolean("backgroundListen", true)
        set(v) = prefs.edit().putBoolean("backgroundListen", v).apply()

    /** M3：上次清空对话的时刻（清空过的那段不再在重新打开时放回对话页） */
    var convClearedAt: Long
        get() = prefs.getLong("convClearedAt", 0L)
        set(v) = prefs.edit().putLong("convClearedAt", v).apply()

    /** M8（排查清单第十节）：连续对话 15 分钟没人说话就自动暂停收音，对话页点一下继续（默认开） */
    var idlePause: Boolean
        get() = prefs.getBoolean("idlePause", true)
        set(v) = prefs.edit().putBoolean("idlePause", v).apply()

    /**
     * 耳机按键开始/停止说话（E8，R104，用户 12-27 同意第二轮清单）：有线耳机中间键、蓝牙耳机播放/暂停键按一下开始或停止收音。
     * 默认开；只在对话页开着或正在听时接管按键，离开对话页按键还给音乐等应用。
     */
    var headsetKey: Boolean
        get() = prefs.getBoolean("headsetKey", true)
        set(v) = prefs.edit().putBoolean("headsetKey", v).apply()

    var earlyAsr: Boolean
        get() = prefs.getBoolean("earlyAsr", true)
        set(v) = prefs.edit().putBoolean("earlyAsr", v).apply()

    /**
     * 停顿时先用灰字显示（D-010 提速，R29）：提前识别出字就先把原文和正在出的译文用灰字显示，
     * 用户接着说就换成整句，满停顿判断才变正常字并朗读（不切句、不提前念，见 ConversationController.preview）。
     * 只在“停顿时提前识别和翻译”开着时有用。
     */
    var earlyPreview: Boolean
        get() = prefs.getBoolean("earlyPreview", true)
        set(v) = prefs.edit().putBoolean("earlyPreview", v).apply()

    /** 在每句译文下面显示各步耗时（识别、翻译用了多久、用的哪个模型），排查慢的时候用 */
    /** F4：对话中切到后台时，通知栏留一个“继续对话”入口（默认开） */
    var continueNotice: Boolean
        get() = prefs.getBoolean("continueNotice", true)
        set(v) = prefs.edit().putBoolean("continueNotice", v).apply()

    /**
     * 边说边出时要不要显示还会变的淡色字（R72，用户 12-23：“不要这个老是跳来跳去的灰色的字，改来改去的”“选项里面加个选项”）。
     * 默认不显示：屏幕上只出已经定下来的原文和说完的小半句的译文。
     * 用户 12-23 再定：原文、译文各一个开关，默认都关（“可以选项里面打开原文的灰字，或者说译文的灰字”）。
     * 译文这个：没说完的半句也先翻出来用淡色显示。
     */
    var showDraftGray: Boolean
        get() = prefs.getBoolean("showDraftGray", false)
        set(v) = prefs.edit().putBoolean("showDraftGray", v).apply()

    /**
     * 原文这个：每次识别的结果直接显示（末尾几个字会跟着改）；关 = 只出两次识别一致的部分。
     * 默认开（R77，用户 12-23 真机：“用户使用时往往是希望看到对方说的最新的话”“希望最新这段直接用正常颜色显示（哪怕之后还会改几个字）”）；
     * 上午按 R72 默认关过一版，设置页退出时会把当时的“关”存下来，所以换了存储名，老用户也按新默认来。
     */
    var showDraftLiveSource: Boolean
        get() = prefs.getBoolean("showDraftLiveSourceV2", true)
        set(v) = prefs.edit().putBoolean("showDraftLiveSourceV2", v).apply()

    /**
     * 对话气泡里显示什么（R73，用户 12-23：“只显示译文…或者高亮原文，或者高亮译文”）：
     * 0 自动（自己说的突出原文、对方说的突出译文，原来的样子）、1 都显示突出原文、2 都显示突出译文、3 只显示译文、4 只显示原文。
     */
    var bubbleView: Int
        // 默认 2（都显示、突出译文）：用户 12-23 19:28 真机后更正“应该是译文在上高亮，原文在下面灰色”“默认译文突出，是的”。
        // 之前默认 1（突出原文）；设置页退出时会把当时的值存下来，所以换了存储名，老用户也跟着新默认走
        get() = prefs.getInt("bubbleViewV2", 2).coerceIn(0, 4)
        set(v) = prefs.edit().putInt("bubbleViewV2", v).apply()

    /** 对话页顶栏放哪些按钮、什么顺序（ui/BarLayout parseBar；没设过=默认四个） */
    var topBar: String?
        get() = prefs.getString("topBar", null)
        set(v) = prefs.edit().putString("topBar", v).apply()

    /** 对话文字大小（R75，用户 12-23：“字号选择小，但高亮的文字还是非常大”）“字号现在选到最小，可能还是有点大…调整的范围”）：
     * 按百分比存（[BUBBLE_FONT_MIN]～[BUBBLE_FONT_MAX]，每 [BUBBLE_FONT_STEP] 一档），原文、译文、突出的大字一起变。
     * 用户 12-27“当前的字体选项档还是太少了”→ 原来 5 档（72/85/100/120/140%）改成拖动条，两头都放宽，默认仍是最小。
     * 老设置：自己挑过 小～特大 的照原来的大小换算；没挑过（特小，也是原来的默认）跟着新的最小 */
    var bubbleFont: Int
        get() {
            if (prefs.contains("bubbleFontPct")) return prefs.getInt("bubbleFontPct", BUBBLE_FONT_MIN).coerceIn(BUBBLE_FONT_MIN, BUBBLE_FONT_MAX)
            return when (prefs.getInt("bubbleFontV2", 0)) { 1 -> 85; 2 -> 100; 3 -> 120; 4 -> 140; else -> BUBBLE_FONT_MIN }
        }
        set(v) = prefs.edit().putInt("bubbleFontPct", v.coerceIn(BUBBLE_FONT_MIN, BUBBLE_FONT_MAX)).apply()

    /** 长段话不分小段、整段显示（R74，用户 12-23：“默认是这种短的，然后可以选择长的”）；默认关 = 分成短小段，原文挨着译文 */
    var longParas: Boolean
        get() = prefs.getBoolean("longParas", false)
        set(v) = prefs.edit().putBoolean("longParas", v).apply()

    var showTiming: Boolean
        get() = prefs.getBoolean("showTiming", false)
        set(v) = prefs.edit().putBoolean("showTiming", v).apply()

    /**
     * 拍照/实时取景盖在原图上的译文样式（12-31 用户看了贴原图色的截图“感觉译文不够明显”，同意：默认醒目，另可选白底黑字、贴近原图）：
     * 0 醒目（原图底色拉开反差 + 粗体 + 细边）、1 白底黑字、2 贴近原图（原图底色、原字色）。
     */
    var photoStyle: Int
        get() = prefs.getInt("photoStyle", 0).coerceIn(0, 2)
        set(v) = prefs.edit().putInt("photoStyle", v).apply()

    /** R71：本机留最近 30 句录音，“上传诊断数据”时一起带上（查听错用）；关掉就不留、已留的删掉 */
    /** R71 第二批：对话页录屏（只录本 App 对话页最近约 3 分钟，开发测试用，上传诊断数据时一起带上）；关掉就不录、已录的删掉 */
    var diagScreenRecord: Boolean
        get() = prefs.getBoolean("diagScreenRecord", true)
        set(v) = prefs.edit().putBoolean("diagScreenRecord", v).apply()

    var diagKeepAudio: Boolean
        get() = prefs.getBoolean("diagKeepAudio", true)
        set(v) = prefs.edit().putBoolean("diagKeepAudio", v).apply()

    /**
     * R110 保存对话录音（用户 12-27 同意：默认存最近几次对话，设置里能关、能一键删，占空间自动清）：
     * 用完可在对话记录里点“生成精确记录”，用整段录音重新识别、按声音分人、带上下文重翻。只在本机。
     */
    var saveConvAudio: Boolean
        get() = prefs.getBoolean("saveConvAudio", true)
        set(v) = prefs.edit().putBoolean("saveConvAudio", v).apply()

    /**
     * 亲密模式（R52，用户 12-21：“软件默认普通场景不进入成人向，打开亲密模式才优先成人向”；同日同意并成一个开关）：默认关。
     * 关：不自动进入成人语境，只有对方这句话本身说了明确的成人说法才按原意忠实翻（多义词一律按普通意思）；
     * 开：从第一句起就按亲密/成人对话翻（原来的“始终按亲密对话翻译”），不等自动判断。
     * 以前打开过“始终按亲密对话翻译”的，升级后亲密模式按开算（不让已经在用的人突然变了）。
     */
    var intimateMode: Boolean
        get() = prefs.getBoolean("intimateMode", prefs.getBoolean("intimateAlways", false))
        set(v) {
            prefs.edit().putBoolean("intimateMode", v).apply()
            applyIntimate()
        }

    /** 把亲密模式写进成人语境判断（启动时、改设置时调用） */
    fun applyIntimate() {
        val on = intimateMode
        com.offlinetranslator.app.mt.AdultContext.mode = on
        com.offlinetranslator.app.mt.AdultContext.always = on
        com.offlinetranslator.app.mt.AdultContext.reset()
        IntimatePrivacy.keepHistory = intimateKeepHistory
        IntimatePrivacy.lockHistory = historyLock
        IntimatePrivacy.on.value = on
    }

    /** M6（用户 12-27 同意）：亲密模式下也保存对话记录。默认关 = 亲密模式开着时说的话不进记录页 */
    var intimateKeepHistory: Boolean
        get() = prefs.getBoolean("intimateKeepHistory", false)
        set(v) {
            prefs.edit().putBoolean("intimateKeepHistory", v).apply()
            IntimatePrivacy.keepHistory = v
        }

    /** M6：打开记录页先验证指纹/锁屏密码。没单独设过时跟着亲密模式（开了亲密模式就上锁） */
    var historyLock: Boolean
        get() = if (prefs.contains("historyLock")) prefs.getBoolean("historyLock", false) else intimateMode
        set(v) {
            prefs.edit().putBoolean("historyLock", v).apply()
            IntimatePrivacy.lockHistory = v
        }
    /** 用户单独设过“记录页上锁”（没设过就跟着亲密模式） */
    val historyLockSet: Boolean get() = prefs.contains("historyLock")

    /** GitHub 下载加速前缀，例如 https://ghfast.top/ ，留空表示直连 */
    var githubMirror: String
        get() = prefs.getString("githubMirror", "")!!
        set(v) = prefs.edit().putString("githubMirror", v.trim()).apply()

    /**
     * 当前档位的离线翻译模型（GGUF）下载地址：用户自定义过就用用户的地址，否则用该档位的默认地址。
     * 写入时：留空或等于任一内置默认地址，视为“没有自定义”（不保存），这样设置页原样保存不会把默认地址固化下来，
     * 以后默认地址或档位变化时仍能跟着走。
     */
    var mtModelUrl: String
        get() = mtModelUrlFor(qualityTier)
        set(v) = setMtModelUrlFor(qualityTier, v)

    /** 指定档位的翻译模型下载地址（自定义优先） */
    fun mtModelUrlFor(tier: QualityTier): String = customMtModelUrl(tier) ?: defaultMtUrl(tier)

    /** 指定档位用户自定义的地址；没有自定义返回 null */
    fun customMtModelUrl(tier: QualityTier): String? {
        // 标准档兼容旧版本的键 "mtModelUrl"（旧版只有一个 1.8B 模型）
        val raw = prefs.getString(mtUrlKey(tier), null)
            ?: if (tier == QualityTier.STANDARD) prefs.getString(LEGACY_MT_URL_KEY, null) else null
        return raw?.trim()?.takeIf { it.isNotEmpty() && it !in BUILTIN_MT_URLS }
    }

    fun setMtModelUrlFor(tier: QualityTier, v: String) {
        val url = v.trim()
        prefs.edit().apply {
            if (tier == QualityTier.STANDARD) remove(LEGACY_MT_URL_KEY)
            if (url.isEmpty() || url in BUILTIN_MT_URLS) remove(mtUrlKey(tier)) else putString(mtUrlKey(tier), url)
        }.apply()
    }

    private fun mtUrlKey(tier: QualityTier) = "mtModelUrl_${tier.name}"

    /** 翻译计算线程数。不能超过 CPU 核数：线程多于核数时 llama.cpp 会慢十几倍（CI 上实测）。 */
    var threads: Int
        get() = prefs.getInt("threads", 4).coerceIn(1, Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
        set(v) = prefs.edit().putInt("threads", v.coerceIn(1, 8)).apply()

    /** 是否已走完首次启动引导 */
    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(v) = prefs.edit().putBoolean("onboarded", v).apply()

    companion object {
        const val SPEAK_BOTH = 0
        const val SPEAK_PARTNER = 1
        const val SPEAK_MINE = 2
        const val THEME_SYSTEM = 0
        const val THEME_LIGHT = 1
        const val THEME_DARK = 2
        val HISTORY_KEEP_CHOICES = listOf(0, 7, 30, 90)

        /** 设置页能改的项（恢复默认时清掉、备份时导出）。语言、密钥、引导、记录锁、运行状态（旁听开着没有）不在里面 */
        val RESETTABLE_KEYS = setOf(
            "autoDetect", "autoSwitch", "backgroundListen", "bubbleFontPct", "bubbleFontV2", "bubbleViewV2",
            "contextTurns", "continueNotice", "diagKeepAudio", "diagScreenRecord", "earAuto", "earInterp", "earMic",
            "earSpeed", "earlyAsr", "earlyPreview", "enAsrMode", "enNoisyFast", "fastShortInHigh", "flipPartner",
            "formality", "githubMirror", "haptics", "headsetKey", "historyKeepDays", "idlePause", "intimateMode",
            "intimateKeepHistory", "listenDiarize", "listenSpeak", "listenSpeakers", "listenWhileSpeaking",
            "longParas", "manualStop", "myGender", "nearTalkHint", "noisyMode", "onlineEnabled", "onlineTimeoutMs",
            "onlineTtsEnabled", "onlineTtsWaitMs", "partnerGender", "preferFastMt", "pttTailSeconds", "qualityTier",
            "readAuto", "saveConvAudio", "showDraftGray", "showDraftLiveSourceV2", "showTiming", "silenceSeconds",
            "speakEnabled", "speakWho", "themeMode", "threads", "topBar", "translateWithContext", "ttsSpeed",
            "hqContextTurns", "mimoVoiceZh", "mimoVoiceEn", "ttsVoiceOut", "ttsVoiceIn", "ttsVolume", "ttsEarpiece", "showRomanize",
            "sceneMode", "showPriceCny",
        )
        val RESETTABLE_PREFIXES = listOf("mtModelUrl_")
        val VOICE_CHOICES = setOf("", "f", "m")
        /** 场景模式可选的场景（和常用句场景编号一致） */
        val SCENES = listOf("", "food", "hotel", "transit", "shop", "medical", "work", "date")
        /** 备份时另外带上的：语言选择 */
        val BACKUP_EXTRA_KEYS = setOf("myLang", "partnerLang", "commonLangs", "uiLang", "enIndianAccent", "commonEnIndian", "providerId")

        /** 对话文字大小范围（百分比）：原来最小 72%（原文约 11.5sp），最大 140% */
        const val BUBBLE_FONT_MIN = 60
        const val BUBBLE_FONT_MAX = 180
        const val BUBBLE_FONT_STEP = 5
        /** 自动：每种模型用测下来最准的句数（[FAST_AUTO_TURNS] / [HQ_AUTO_TURNS]） */
        const val CONTEXT_AUTO = -1
        /** 翻译带前文几句的可选档（设置 → 翻译），第一项是自动 */
        val CONTEXT_CHOICES = listOf(CONTEXT_AUTO, 0, 1, 2, 3, 5)
        const val CONTEXT_DEFAULT = CONTEXT_AUTO
        /**
         * D-021E 大样本（英日韩越泰 ↔ 中 10 个方向，每档约 3100 题 API 盲评）：
         * 快速小模型 前 2 句最好（65.7%，3 句、5 句反而低 1.1～1.3 点，每句还多 30～90 毫秒）；
         * 混元 1.8B 带得越多越准（0/2/5 句 63.8/71.7/73.9%，5 句比 2 句 +2.2 点），而且提示词复用，每句几乎不变慢。
         */
        const val FAST_AUTO_TURNS = 2
        const val HQ_AUTO_TURNS = 5

        /**
         * 快速小模型“自动”时按方向带几句（语言代码）。没单独量过的方向用 [FAST_AUTO_TURNS]。
         * D-001VN：越↔中不带——D-021E 大样本 API 盲评里这两个方向带不带前文整句意思对、地道都打平
         * （中→越 63.5 对 62.1%，越→中 57.7 对 57.2%），不带每句快四成（193 对 324 毫秒）。
         */
        val FAST_AUTO_TURNS_BY_DIR = mapOf("vi>zh" to 0, "zh>vi" to 0)
        fun fastAutoTurns(from: String, to: String): Int = FAST_AUTO_TURNS_BY_DIR["$from>$to"] ?: FAST_AUTO_TURNS

        /** 设置值 [setting]（自动或 0～5）→ 这个模型实际带几句 */
        fun turnsFor(setting: Int, fast: Boolean, from: String = "", to: String = ""): Int = when {
            setting == CONTEXT_AUTO -> if (fast) fastAutoTurns(from, to) else HQ_AUTO_TURNS
            else -> setting.coerceIn(0, CONTEXT_CHOICES.last())
        }

        // 文件名以 Hugging Face 页面为准（腾讯官方仓库，2026-12 核对）；
        // 国内可改成 ModelScope 地址，或在“模型管理”里从手机本地导入。
        const val DEFAULT_ONLINE_TIMEOUT_MS = 1500L
        private const val OLD_DEFAULT_ONLINE_TIMEOUT_MS = 2500L
        private const val PROVIDER_MIGRATED_KEY = "onlineDefaultsMigrated1214"

        /** “停顿多久算说完”历次的统一默认值（现在按语言定，见 [PauseDefaults]） */
        private val OLD_DEFAULT_SILENCES = setOf(0.7f, 1.0f)
        private const val SILENCE_MIGRATED_KEY = "silenceDefaultMigrated2"

        // 2026-12 实测（FLoRes 20 个方向，COMET wmt22-da）：Hy-MT3-1.8B Q4_K_M 87.2，优于 Hy-MT2-1.8B Q4 86.7、
        // Q8_0 87.1 不值得；Hy-MT3-7B Q4_K_M 87.8，但速度慢 4–5 倍。
        /**
         * 标准档：Hy-MT3-1.8B，Q4_0 量化（约 1.1 GB，12-31 起；之前是官方 Q4_K_M 1.35 GB）。
         * 用户 12-31 选“把混元换成 Q4_0 格式”：手机 ARM 上 llama.cpp 会把 Q4_0 重排成专用格式，算得更快；大规模翻译评测 q40-1
         * （云端运行 53010687664，十个重点方向）普通句持平、亲密句中↔泰合格率低约 5 点（用户知道）。官方仓库没有 Q4_0，
         * 由 mirror-hy-q40.yml 从官方 Q8_0 转好放在本仓库 model-mirror。
         */
        const val DEFAULT_MT_URL = ModelCatalog.RELEASE_MIRROR_BASE + "Hy-MT3-1.8B-Q4_0.gguf"
        /** 12-31 之前的标准档默认地址（官方 Q4_K_M） */
        const val OFFICIAL_MT_URL_Q4KM =
            "https://huggingface.co/tencent/Hy-MT3-1.8B-GGUF/resolve/main/Hy-MT3-1.8B-Q4_K_M.gguf"
        /**
         * 高质量档：Hy-MT3-7B 去审查版（heresy，kalle07 量化 Q4_K_M，约 4.4 GB）。D-009L 第 3 批实测和官方版同分
         * （口语对话带上文 外→中 88.0 / 中→外 87.5，亲密台词不拒译），按“同等条件用无审查”（项目规则第 3 条）换用，12-18。
         */
        const val DEFAULT_MT_URL_HIGH =
            "https://huggingface.co/kalle07/Hy-MT3-7B-heresy-ara-GGUF/resolve/main/Hy-MT3-7B-heresy-ara-Q4_K_M.gguf"
        /** 12-18 之前的高质量档默认地址（官方 7B） */
        const val OFFICIAL_MT_URL_HIGH =
            "https://huggingface.co/tencent/Hy-MT3-7B-GGUF/resolve/main/Hy-MT3-7B-Q4_K_M.gguf"
        /** 上一版（Hy-MT2）的默认地址，用户设置里存着这些地址时按“未自定义”处理，自动升级到 Hy-MT3 */
        private val PREVIOUS_DEFAULT_MT_URLS = setOf(
            "https://huggingface.co/tencent/Hy-MT2-1.8B-GGUF/resolve/main/Hy-MT2-1.8B-Q6_K.gguf",
            "https://huggingface.co/tencent/Hy-MT2-7B-GGUF/resolve/main/Hy-MT2-7B-Q4_K_M.gguf",
            OFFICIAL_MT_URL_HIGH,
            OFFICIAL_MT_URL_Q4KM,
        )
        /** 旧版本的默认地址（1.8B Q4_K_M）。旧版设置页会把它原样存下，读取时按“未自定义”处理 */
        const val LEGACY_DEFAULT_MT_URL =
            "https://huggingface.co/tencent/Hy-MT2-1.8B-GGUF/resolve/main/Hy-MT2-1.8B-Q4_K_M.gguf"
        private const val LEGACY_MT_URL_KEY = "mtModelUrl"

        /** 内置的默认地址：用户“保存”这些地址不算自定义 */
        val BUILTIN_MT_URLS = setOf(DEFAULT_MT_URL, DEFAULT_MT_URL_HIGH, LEGACY_DEFAULT_MT_URL) + PREVIOUS_DEFAULT_MT_URLS

        fun defaultMtUrl(tier: QualityTier): String = when (tier) {
            QualityTier.STANDARD -> DEFAULT_MT_URL
            QualityTier.HIGH -> DEFAULT_MT_URL_HIGH
        }
    }
}
