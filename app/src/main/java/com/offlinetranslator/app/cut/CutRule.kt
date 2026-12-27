package com.offlinetranslator.app.cut

/** 各语言切段用的词怎么分、看多少个词、哪些词结尾说明话没说完。只有回放验证过的语言才有（[of]），其他语言照旧按停顿切 */
class CutRule(
    val lang: String, val model: SentenceEnd,
    /** 看切点左、右各多少个词（左边另含切点那个词） */
    val leftWords: Int, val rightWords: Int,
    /** 切点后面至少已经又说了几个词 */
    val wordsAfter: Int,
    /** 一段至少多长（秒） */
    val minSeconds: Double,
    /** 逗号处算几成句末 */
    val comma: Double,
    /** 识别给的词时刻比真实晚多少（秒） */
    val lag: Double,
) {
    fun units(text: String): List<String> = split(text, lang == "zh")

    /** 单独识别左半截得到的 [text] 像不像一句说完的话 */
    fun finished(text: String): Boolean {
        if (lang == "zh") {
            val t = units(text).joinToString("")
            return t.isNotEmpty() && ZH_OPEN.none { t.endsWith(it) } && !zhPronounOpen(text)
        }
        val t = text.trim()
        if (t.isEmpty() || listOf("...", "…", ",", "-", "—").any { t.endsWith(it) }) return false
        val last = t.split(SPACE).map { w -> w.lowercase().filter { it in 'a'..'z' || it == '\'' } }.lastOrNull { it.isNotEmpty() } ?: return false
        return last !in EN_OPEN
    }

    companion object {
        /**
         * 中文停在“我/你/他/这/那”上：真机里常见“…两款车型我。｜觉得…”——说话人在主语后顿一下，识别又补了句号（12-27 真机包 23 刀错 7 刀）。
         * “这/那”结尾一律算没说完；人称代词只有前一个字是常带宾语的动词（谢谢你、告诉我、爱你）才算说完，
         * 前面是标点、句首、名词、连词（“那我”“，你”“车型我”）都算没说完。动词表按 5.9 万句中文对话里代词结尾和句中出现的比例挑（句末占 ≥15%、出现 ≥10 次）
         */
        fun zhPronounOpen(text: String): Boolean {
            val raw = text.trimEnd { !it.isLetterOrDigit() }
            val p = ZH_PRONOUNS.firstOrNull { raw.endsWith(it) } ?: return false
            if (p == "这" || p == "那") return true
            val b = raw.dropLast(p.length).lastOrNull() ?: return true
            return b !in '\u4e00'..'\u9fff' || b !in ZH_OBJ_VERBS
        }

        private val ZH_PRONOUNS = listOf("我们", "你们", "他们", "她们", "它们", "咱们", "我", "你", "他", "她", "它", "您", "咱", "这", "那")
        private const val ZH_OBJ_VERBS = "上乎了于交亲令任住信偿入击动助励勾厌发受吃合吸吻告呼哄喜复夸如嫌害尝干应开弃弄引归待心怪恨想惹成打托扰找护抱拜拽拾掉接插摸撩操救教有杀楚欢止死求满烦爱理疼看着睡瞧碰磨笑等答管系紧约绑罚舔著要见解讪记识诉谅谢走起蹭迎近还迷逼醒重问闻陪随顶顾骂骑骗"

        /** 比对用的词：英语按空格分、去标点变小写；[byChar] = 中文按字（连着的字母数字算一个） */
        fun split(text: String, byChar: Boolean): List<String> = if (byChar) ZH.findAll(text.lowercase()).map { it.value }.toList()
        else text.split(SPACE).map { w -> w.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '\'' } }.filter { it.isNotEmpty() }

        private val SPACE = Regex("\\s+")
        private val ZH = Regex("[a-z0-9']+|[\\u4e00-\\u9fff]")

        fun of(lang: String, model: SentenceEnd): CutRule? = when (lang) {
            "en" -> CutRule("en", model, 15, 3, 2, 2.5, 0.3, 0.4)
            "zh" -> CutRule("zh", model, 23, 5, 4, 2.0, 0.8, 0.0)
            else -> null
        }

        /** 英语：停在这些词上说明后面还有话 */
        val EN_OPEN = ("a an the and but or nor so because if that which who whose where when while as than of to in on at by for from with into about like is are was were am be been " +
            "isn't aren't wasn't weren't don't doesn't didn't won't can't couldn't wouldn't shouldn't i'm you're we're they're he's she's it's that's there's i've you've we've " +
            "my your his her our their its very really actually just basically not no").split(" ").toSet()

        /** 中文：停在这些字词上说明后面还有话 */
        val ZH_OPEN = ("和 跟 把 被 在 就 也 都 很 因为 所以 但是 如果 而且 或者 以及 对于 关于 然后 那个 这个 就是 不 没 一个 比如 比如说 可能 还 又 再 最 太 更 从 向 给 让 与 而 并 且 " +
            "虽然 不过 只 才 每 其实 的话 的话呢 就是说 呃 嗯 同时 同时呢 的时候 一般来讲 一般来说 什么什么 代表着是 是因为").split(" ")
    }
}
