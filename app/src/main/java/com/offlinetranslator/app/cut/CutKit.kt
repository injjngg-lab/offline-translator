package com.offlinetranslator.app.cut

/**
 * 一种说话语言切段要用的全套东西：词表规则 + 句末小模型 + 停顿打分 + 说话检测，都在安装包里（assets/cut，约 3.4 MB），不用下载。
 * 只有回放验证过的语言才有（现在是英语、中文），其他语言返回 null，照旧按停顿切。
 */
class CutKit private constructor(val lang: String, val rule: CutRule, val scorer: PauseScorer, private val vadBytes: ByteArray) {
    fun newVad(): TenVad = TenVad.read(vadBytes)

    /** 说话检测的门槛：小声录音（自动放大 4 倍以上）放低。中文正常音量 0.42 等得最短、字错最少，英语 0.5 */
    fun threshold(quiet: Boolean): Float = if (quiet) QUIET_THRESHOLD else if (lang == "zh") 0.42f else 0.5f

    companion object {
        /** 官方版 0.42 对应手机版的 0.36：手机版没有音高那一项，小声录音上概率整体偏低 */
        const val QUIET_THRESHOLD = 0.36f
        private val LANGS = setOf("en", "zh")
        private val kits = HashMap<String, CutKit>()

        fun supports(lang: String) = lang in LANGS

        /** [asset] 按文件名读 assets/cut 里的文件。读过的留着，下次直接用 */
        @Synchronized
        fun of(lang: String, asset: (String) -> ByteArray): CutKit? {
            if (lang !in LANGS) return null
            return kits.getOrPut(lang) {
                val rule = CutRule.of(lang, SentenceEnd.read(asset("end-$lang.bin"))) ?: return null
                val trees = if (lang == "en") PauseScorer.Trees.read(asset("pause-en.txt").toString(Charsets.UTF_8)) else null
                CutKit(lang, rule, PauseScorer(rule, trees), asset("ten-vad.bin"))
            }
        }
    }
}
