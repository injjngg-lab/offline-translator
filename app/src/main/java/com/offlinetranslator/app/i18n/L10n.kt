package com.offlinetranslator.app.i18n

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.lang.Langs
import org.json.JSONObject

/**
 * 界面语言（R57，12-22 用户：“软件设置里可调语言，然后界面，设置啥的都换成对应语言”）。
 *
 * 做法：界面文字仍然直接写中文原文，外面包一层 [tr]；中文原文就是查表的键。
 * 其他语言的译文放在 assets/i18n/<语言代码>.json（{"中文原文": "译文"}）。
 * 查不到就显示中文（不会空白、不会崩）。tests/acceptance/i18n_check.py 在 CI 里检查：
 * 源码里每个 tr("…") 在每种界面语言里都有译文、{0} 这类占位符一个不少。
 *
 * 占位符写成 {0}、{1}…，参数按顺序传：tr("识别{0}文字", lang.label)。
 * `%.1f` 这类 format 写法原样保留在译文里，调用处照旧 .format(...)。
 *
 * 不能在对象初始化时就把文字翻好存起来（换语言后不会变）：那种地方用 [trKey] 只登记原文，显示时再 tr(原文)。
 */
object L10n {
    /**
     * 可选的界面语言：App 支持的语言全都能选（12-31 用户：“这个界面语言不全”）。
     * 顺序按重点语言优先级（中英越泰老挝日韩，再俄印地马来印尼阿拉伯菲律宾，再西葡法德，再第一拨扩充语言）。
     */
    val SUPPORTED = listOf(
        Lang.ZH, Lang.EN, Lang.VI, Lang.TH, Lang.LO, Lang.JA, Lang.KO,
        Lang.RU, Lang.HI, Lang.MS, Lang.ID, Lang.AR, Lang.TL,
        Lang.ES, Lang.PT, Lang.FR, Lang.DE,
        Lang.TR, Lang.IT, Lang.FA, Lang.BN, Lang.UR,
    )

    /** 界面语言从右往左写（阿拉伯语、波斯语、乌尔都语）：整个 App 按右到左排版 */
    val rtl: Boolean get() = Langs.of(lang).rtl   // 从右往左写的语言由各语言模块定（LangModule.rtl）

    /** 当前界面语言。Compose 里读到它的地方，换语言时会自动重画 */
    var lang: Lang by mutableStateOf(Lang.ZH)
        private set

    private var appContext: Context? = null
    private val tables = HashMap<Lang, Map<String, String>>()

    fun init(context: Context, uiLang: Lang) {
        appContext = context.applicationContext
        set(uiLang)
    }

    fun set(l: Lang) {
        val target = if (l in SUPPORTED) l else Lang.ZH
        if (target != Lang.ZH) table(target)   // 先加载好再切，避免切换那一帧闪中文
        lang = target
    }

    /** 测试用：直接给一张表（单元测试里没有 assets） */
    fun putTable(l: Lang, map: Map<String, String>) { synchronized(tables) { tables[l] = map } }

    private fun table(l: Lang): Map<String, String> = synchronized(tables) {
        tables.getOrPut(l) {
            val ctx = appContext ?: return@getOrPut emptyMap()
            runCatching {
                val json = JSONObject(ctx.assets.open("i18n/${l.code}.json").bufferedReader().use { it.readText() })
                val m = HashMap<String, String>(json.length() * 2)
                for (k in json.keys()) json.optString(k).takeIf { it.isNotEmpty() }?.let { m[k] = it }
                m
            }.getOrElse { emptyMap() }
        }
    }

    fun lookup(zh: String, l: Lang = lang): String = if (l == Lang.ZH) zh else table(l)[zh] ?: zh

    fun format(pattern: String, args: Array<out Any?>): String {
        if (args.isEmpty()) return pattern
        val sb = StringBuilder(pattern.length + 16)
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            if (c == '{') {
                val end = pattern.indexOf('}', i)
                val n = if (end > i) pattern.substring(i + 1, end).toIntOrNull() else null
                if (n != null && n in args.indices) { sb.append(args[n]); i = end + 1; continue }
            }
            sb.append(c); i++
        }
        return sb.toString()
    }

    /**
     * 这句出错说明是不是我们自己写给用户看的（而不是系统/库抛出的英文原文）。
     * 以前靠“含非 ASCII 字符”判断；界面换成英文后我们的说明也是纯 ASCII，所以再认一下英文译文表。
     */
    fun looksFriendly(msg: String): Boolean {
        if (msg.any { it.code > 127 }) return true
        if (lang == Lang.ZH) return false
        return friendlyPatterns(lang).any { it.matches(msg) }
    }

    private val patternCache = HashMap<Lang, List<Regex>>()
    private fun friendlyPatterns(l: Lang): List<Regex> = synchronized(patternCache) {
        patternCache.getOrPut(l) {
            table(l).values.filter { v -> v.none { it.code > 127 } }.map { v ->
                Regex(v.split(Regex("\\{\\d+\\}")).joinToString("[\\s\\S]*") { Regex.escape(it) })
            }
        }
    }

    /** 语言名称用界面语言写（“英语”/“English”/“Tiếng Anh”…） */
    fun langName(target: Lang, ui: Lang = lang): String = LangNames.name(target, ui)
}

/** 界面文字：按当前界面语言返回译文；zh 是中文原文（也是查表的键） */
fun tr(zh: String, vararg args: Any?): String = L10n.format(L10n.lookup(zh), args)

/** 只登记中文原文、不翻译（给对象初始化时就要存下来的文字用）；显示时再 tr(它) */
fun trKey(zh: String): String = zh
