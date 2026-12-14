package com.offlinetranslator.app.core

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** 联网大模型预设。地址和模型名都可在设置里改；预设值上线前需再核对。 */
data class LlmProvider(
    val id: String,
    val name: String,
    val region: String, // "国内" / "国外" / "自定义"
    val baseUrl: String,
    val defaultModel: String,
)

object LlmProviders {
    val all = listOf(
        LlmProvider("deepseek", "DeepSeek", "国内", "https://api.deepseek.com/v1", "deepseek-chat"),
        LlmProvider("qwen", "通义千问", "国内", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
        LlmProvider("doubao", "豆包（火山方舟）", "国内", "https://ark.cn-beijing.volces.com/api/v3", ""),
        LlmProvider("kimi", "Kimi", "国内", "https://api.moonshot.cn/v1", ""),
        LlmProvider("zhipu", "智谱 GLM", "国内", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"),
        LlmProvider("openai", "OpenAI", "国外", "https://api.openai.com/v1", ""),
        LlmProvider("gemini", "Google Gemini", "国外", "https://generativelanguage.googleapis.com/v1beta/openai", ""),
        LlmProvider("claude", "Anthropic Claude", "国外", "https://api.anthropic.com/v1", "claude-haiku-5-5"),
        LlmProvider("custom", "自定义（OpenAI 兼容）", "自定义", "", ""),
    )

    fun byId(id: String) = all.firstOrNull { it.id == id } ?: all.first()
}

/** 离线模型档位 */
enum class QualityTier { STANDARD, HIGH }

/** 普通设置存在 SharedPreferences，API 密钥单独加密保存。 */
class Settings(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val secure: SharedPreferences = runCatching {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "secure_settings", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }.getOrElse { context.getSharedPreferences("secure_fallback", Context.MODE_PRIVATE) }

    var myLang: Lang
        get() = Lang.fromCode(prefs.getString("myLang", null)) ?: Lang.ZH
        set(v) = prefs.edit().putString("myLang", v.code).apply()

    var partnerLang: Lang
        get() = Lang.fromCode(prefs.getString("partnerLang", null)) ?: Lang.EN
        set(v) = prefs.edit().putString("partnerLang", v.code).apply()

    /**
     * 离线模型档位：STANDARD 体积小、速度快；HIGH 用更大更准的模型（识别、翻译、朗读按语种各自选择）。
     * 默认按手机内存自动选择（≥ 12GB 用高质量）。
     */
    var qualityTier: QualityTier
        get() = prefs.getString("qualityTier", null)?.let { runCatching { QualityTier.valueOf(it) }.getOrNull() }
            ?: QualityTier.STANDARD
        set(v) = prefs.edit().putString("qualityTier", v.name).apply()

    /** 用户是否手动选过档位；没选过时由 App 首次启动按内存决定 */
    val qualityTierChosen: Boolean get() = prefs.contains("qualityTier")

    var onlineEnabled: Boolean
        get() = prefs.getBoolean("onlineEnabled", false)
        set(v) = prefs.edit().putBoolean("onlineEnabled", v).apply()

    var providerId: String
        get() = prefs.getString("providerId", "deepseek")!!
        set(v) = prefs.edit().putString("providerId", v).apply()

    fun baseUrl(providerId: String = this.providerId): String =
        prefs.getString("baseUrl_$providerId", null) ?: LlmProviders.byId(providerId).baseUrl

    fun setBaseUrl(providerId: String, v: String) = prefs.edit().putString("baseUrl_$providerId", v.trim()).apply()

    fun model(providerId: String = this.providerId): String =
        prefs.getString("model_$providerId", null) ?: LlmProviders.byId(providerId).defaultModel

    fun setModel(providerId: String, v: String) = prefs.edit().putString("model_$providerId", v.trim()).apply()

    fun apiKey(providerId: String = this.providerId): String = secure.getString("key_$providerId", "") ?: ""
    fun setApiKey(providerId: String, v: String) = secure.edit().putString("key_$providerId", v.trim()).apply()

    /** 联网翻译超过这个时间没返回，就改用离线译文 */
    var onlineTimeoutMs: Long
        get() = prefs.getLong("onlineTimeoutMs", 2500L)
        set(v) = prefs.edit().putLong("onlineTimeoutMs", v).apply()

    /**
     * 停顿多久算一句话说完（秒）。默认 1.0 秒（原来 0.7 秒，说话中间换口气就被切断、还没说完就开始朗读）。
     * 旧版设置页每次关闭都会把当时的值写回，所以存着的 0.7 只是旧默认值而不是用户选的：升级后清掉一次。
     */
    var silenceSeconds: Float
        get() {
            if (!prefs.getBoolean(SILENCE_MIGRATED_KEY, false)) {
                val e = prefs.edit().putBoolean(SILENCE_MIGRATED_KEY, true)
                if (prefs.contains("silenceSeconds") && prefs.getFloat("silenceSeconds", OLD_DEFAULT_SILENCE) == OLD_DEFAULT_SILENCE) {
                    e.remove("silenceSeconds")
                }
                e.apply()
            }
            return prefs.getFloat("silenceSeconds", DEFAULT_SILENCE)
        }
        set(v) = prefs.edit().putFloat("silenceSeconds", v).putBoolean(SILENCE_MIGRATED_KEY, true).apply()

    var ttsSpeed: Float
        get() = prefs.getFloat("ttsSpeed", 1.0f)
        set(v) = prefs.edit().putFloat("ttsSpeed", v).apply()

    var speakEnabled: Boolean
        get() = prefs.getBoolean("speakEnabled", true)
        set(v) = prefs.edit().putBoolean("speakEnabled", v).apply()

    /** 自动模式：点一次后持续聆听，自动判断说的是哪种语言并翻译成另一种 */
    var autoDetect: Boolean
        get() = prefs.getBoolean("autoDetect", true)
        set(v) = prefs.edit().putBoolean("autoDetect", v).apply()

    /** 面对面模式：上半屏倒转 180 度，方便坐在对面的人阅读 */
    var flipPartner: Boolean
        get() = prefs.getBoolean("flipPartner", true)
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
     * 高质量档里，普通对话的短句用标准翻译模型（1.8B）翻，速度快三四倍；长句和亲密对话仍用 7B。
     * 默认开：短句两个模型译文差别不大，7B 一句要等两三秒，体验差得多。
     */
    var fastShortInHigh: Boolean
        get() = prefs.getBoolean("fastShortInHigh", true)
        set(v) = prefs.edit().putBoolean("fastShortInHigh", v).apply()

    /**
     * 离线翻译带上前两句对话当上下文（只在标准翻译模型翻、且涉及中文时）：人名、省略的主语、人称和语气更连贯。
     * 日韩泰越↔中实测 COMET +0.4～0.7，每句多约 0.3 秒（CI）。默认开。
     */
    var translateWithContext: Boolean
        get() = prefs.getBoolean("translateWithContext", true)
        set(v) = prefs.edit().putBoolean("translateWithContext", v).apply()

    /** 在每句译文下面显示各步耗时（识别、翻译用了多久、用的哪个模型），排查慢的时候用 */
    var showTiming: Boolean
        get() = prefs.getBoolean("showTiming", false)
        set(v) = prefs.edit().putBoolean("showTiming", v).apply()

    /** 始终按亲密/成人对话翻译（关闭时自动判断：出现成人说法后的一段时间内才按亲密口语翻） */
    var intimateAlways: Boolean
        get() = prefs.getBoolean("intimateAlways", false)
        set(v) {
            prefs.edit().putBoolean("intimateAlways", v).apply()
            com.offlinetranslator.app.mt.AdultContext.always = v
        }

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
        // 文件名以 Hugging Face 页面为准（腾讯官方仓库，2026-12 核对）；
        // 国内可改成 ModelScope 地址，或在“模型管理”里从手机本地导入。
        /** “停顿多久算说完”的默认值（秒） */
        const val DEFAULT_SILENCE = 1.0f
        private const val OLD_DEFAULT_SILENCE = 0.7f
        private const val SILENCE_MIGRATED_KEY = "silenceDefaultMigrated"

        // 2026-12 实测（FLoRes 20 个方向，COMET wmt22-da）：Hy-MT3-1.8B Q4_K_M 87.2，优于 Hy-MT2-1.8B Q4 86.7、
        // Q8_0 87.1 不值得；Hy-MT3-7B Q4_K_M 87.8，但速度慢 4–5 倍。
        /** 标准档：Hy-MT3-1.8B，Q4_K_M 量化（约 1.35 GB） */
        const val DEFAULT_MT_URL =
            "https://huggingface.co/tencent/Hy-MT3-1.8B-GGUF/resolve/main/Hy-MT3-1.8B-Q4_K_M.gguf"
        /** 高质量档：Hy-MT3-7B，Q4_K_M 量化（约 4.6 GB） */
        const val DEFAULT_MT_URL_HIGH =
            "https://huggingface.co/tencent/Hy-MT3-7B-GGUF/resolve/main/Hy-MT3-7B-Q4_K_M.gguf"
        /** 上一版（Hy-MT2）的默认地址，用户设置里存着这些地址时按“未自定义”处理，自动升级到 Hy-MT3 */
        private val PREVIOUS_DEFAULT_MT_URLS = setOf(
            "https://huggingface.co/tencent/Hy-MT2-1.8B-GGUF/resolve/main/Hy-MT2-1.8B-Q6_K.gguf",
            "https://huggingface.co/tencent/Hy-MT2-7B-GGUF/resolve/main/Hy-MT2-7B-Q4_K_M.gguf",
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
