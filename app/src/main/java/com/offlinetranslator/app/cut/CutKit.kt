package com.offlinetranslator.app.cut

/**
 * 一种说话语言切段要用的全套东西：词表规则 + 句末小模型 + 停顿打分 + 说话检测，都在安装包里（assets/cut，约 3.4 MB），不用下载。
 * 只有回放验证过的语言才有（现在是英语、中文），其他语言返回 null，照旧按停顿切。
 */
class CutKit private constructor(val lang: String, val rule: CutRule, val scorer: PauseScorer, private val vadBytes: ByteArray) {
    fun newVad(): TenVad = TenVad.read(vadBytes)

    /**
     * 说话检测的门槛：中文 0.42 等得最短、字错最少；英语正常音量 0.5，小声录音（自动放大 4 倍以上）0.42。
     * 小声再放低到 0.36 试过：外放英文视频词错一样（24.4%），等待反而从 4.7 秒变 5.5 秒；0.42 时有人说话的部分盖住 99.8% 以上。
     */
    fun threshold(quiet: Boolean, faint: Boolean = false): Float = if (faint) FAINT else if (quiet || lang == "zh") LOW else 0.5f

    companion object {
        private const val LOW = 0.42f
        /**
         * 很小声（说话那么响的窗要放大 [AutoGain.FAINT_NEED] 倍以上才够，约 −60 dBFS 以下）时的门槛（D-001D 12-26）：
         * 团播 10 分钟真机通道模拟，0.42→0.3 时 −61 dB 盖住 86→96%、词错 32.8→25.5%，−64 dB 58→86%、59.1→41.7%；
         * −45/−55 dB 时降到 0.3 词错不变、等待多 0.5 秒，所以只在很小声时降；没人说话的安静房间另由 [FaintGate] 挡住
         */
        const val FAINT = 0.3f
        private val LANGS = setOf("en", "zh")
        private val kits = HashMap<String, CutKit>()
        private var vadBytes: ByteArray? = null

        /** 只要说话检测（实时字幕、文件翻译；和语言无关）。[asset] 同 [of] */
        @Synchronized
        fun vad(asset: (String) -> ByteArray): TenVad = TenVad.read(vadBytes ?: asset("ten-vad.bin").also { vadBytes = it })

        fun supports(lang: String) = lang in LANGS

        /** [asset] 按文件名读 assets/cut 里的文件。读过的留着，下次直接用 */
        @Synchronized
        fun of(lang: String, asset: (String) -> ByteArray): CutKit? {
            if (lang !in LANGS) return null
            return kits.getOrPut(lang) {
                val rule = CutRule.of(lang, SentenceEnd.read(asset("end-$lang.bin"))) ?: return null
                val trees = if (lang == "en") PauseScorer.Trees.read(asset("pause-en.txt").toString(Charsets.UTF_8)) else null
                CutKit(lang, rule, PauseScorer(rule, trees), vadBytes ?: asset("ten-vad.bin").also { vadBytes = it })
            }
        }
    }
}
