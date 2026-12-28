package com.offlinetranslator.app.asr

/**
 * 背景人声被编成通顺英文（I3，12-27 用户同意清单第五轮“分下去”；3f091bd 真机第 9 条）：英语快速档吵时用 Cohere（Nano / 2B）识别，
 * 它是“会写句子”的模型，听不清时也写出一句通顺的英文（“Wikipedia promising new world in vain.”）。这样的段让 VoxNexus 小模型
 * （24M，一段几十毫秒）再听一遍：两边听出来的词对不上（最长公共子序列占主模型词数 < [MIN_AGREE]），就当没听清、不翻译。
 * 本机试点（tests/bench/en_ghost.py --eval）：只有中文背景、Nano 却出了字的段认出 97%，正常英语 Nano 听对的句子误标 0/144（带噪 1–2%）。
 * 对照实现 tests/bench/en_ghost.py（镜像 enghost，EnGhostTest 逐条比 en_ghost_expected.json）。
 */
object EnGhost {
    const val MIN_AGREE = 0.3
    private val WORD = Regex("[a-z0-9']+")

    /** 小写英文词；连着重复的只留一个（“No, no, no.”和“No.”算对上） */
    fun words(s: String): List<String> {
        val out = ArrayList<String>()
        for (m in WORD.findAll(s.lowercase())) if (out.isEmpty() || out.last() != m.value) out += m.value
        return out
    }

    fun lcs(a: List<String>, b: List<String>): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        var prev = IntArray(b.size + 1)
        for (x in a) {
            val cur = IntArray(b.size + 1)
            for (j in b.indices) cur[j + 1] = if (x == b[j]) prev[j] + 1 else maxOf(prev[j + 1], cur[j])
            prev = cur
        }
        return prev[b.size]
    }

    /** 主模型 [main] 的词有多少比例也出现在复核模型 [check] 里（按顺序）；主模型没出字算 1 */
    fun agree(main: String, check: String): Double {
        val a = words(main)
        if (a.isEmpty()) return 1.0
        return lcs(a, words(check)).toDouble() / a.size
    }

    fun ghost(main: String, check: String): Boolean = agree(main, check) < MIN_AGREE

    /** 诊断包里的计数：复核了几段、当没听清几段、最近一次的两边文字 */
    @Volatile var checked = 0
    @Volatile var flagged = 0
    @Volatile var last: String? = null
        private set

    fun note(main: String, check: String, isGhost: Boolean) {
        checked++
        if (isGhost) { flagged++; last = "${main.take(60)} ｜ 小模型：${check.take(60)}" }
    }

    /** 清除历史和诊断数据（R92）时一起清 */
    fun clear() { checked = 0; flagged = 0; last = null }
}
