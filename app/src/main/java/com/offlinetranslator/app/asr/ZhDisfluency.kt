package com.offlinetranslator.app.asr

/**
 * 中文口语重复/口吃清理（R60，用户 12-21 电话录音截图：“钱交交交”“明明明明明天”“跟跟你”“明天上午明天上午”）。
 * 只用在录音/视频文件翻译（识别之后、翻译之前）。参考口语转写的“顺滑”（disfluency removal）：只删明显的重复，
 * 不改字、不删语气词；正常叠词（谢谢、妈妈、看看、天天）和笑声、附和连发（哈哈哈、对对对）保留。
 * 和 tests/bench/zh_disfluency.py 逐字一致（ZhDisfluencyTest 用 zh_disfluency_expected.json 核对）。
 */
object ZhDisfluency {
    /** 连发三遍以上也照原样留着的字（笑声、语气、附和） */
    const val KEEP_RUN = "哈呵嘿嘻啊嗯哦噢呜啦喂嘛哇呀哎唉诶欸对是好行嗯"
    /** 会组成正常叠词的字：连发三遍以上时留两个（谢谢谢谢→谢谢） */
    const val REDUP = "谢妈爸哥姐弟妹爷奶宝星天刚常慢看想试等走聊说轻偷渐拜叔姨舅婆公快人家年爱拉"
    /** 口吃常见的虚词/代词：正好说了两遍时去掉一遍（跟跟你→跟你、到到了→到了） */
    const val STUTTER2 = "跟我你他她就在那这到要把被给也都还会能让和从再又"

    private val PHRASE = Regex("([\\u4e00-\\u9fff]{3,8})[，,、]?\\1")
    private val RUN = Regex("([\\u4e00-\\u9fff])\\1+")

    fun clean(text: String): String {
        var t = text
        repeat(3) {
            val n = PHRASE.replace(t, "$1")
            if (n == t) return@repeat
            t = n
        }
        return RUN.replace(t) { m ->
            val ch = m.groupValues[1]
            val n = m.value.length
            when {
                n >= 3 && ch in KEEP_RUN -> m.value
                n >= 3 -> if (ch in REDUP) ch + ch else ch
                ch in STUTTER2 -> ch
                else -> m.value
            }
        }
    }
}
