package com.offlinetranslator.app.asr

/**
 * 中文口语重复/口吃清理（R60，用户 12-21 电话录音截图：“钱交交交”“明明明明明天”“跟跟你”“明天上午明天上午”）。
 * 用在录音/视频文件翻译，和对话里送给翻译的文字（A7，12-27；屏幕原文不改，见 Translators.translateStreamingRaw）。参考口语转写的“顺滑”（disfluency removal）：只删明显的重复，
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
    /** 前一个字和这个字本来就是一个词时不算口吃（我们现在在一楼、其他他们、机会会来的），同 zh_disfluency.WORD_END */
    val WORD_END: Set<String> = ("现在 正在 实在 存在 所在 好在 自在 内在 外在 潜在 其他 吉他 机会 社会 开会 学会 协会 大会 宴会 约会 晚会 体会 误会 聚会 " +
        "不会 只会 才会 都会 也会 还会 就会 可能 功能 不能 才能 只能 本能 技能 性能 智能 体能 职能 无能 万能 潜能 首都 全都 大都 也都 " +
        "需要 主要 重要 想要 只要 不要 就要 还要 快要 必要 将要 也要 看到 得到 听到 想到 达到 遇到 收到 做到 感到 受到 直到 等到 找到 " +
        "来到 回到 迟到 报到 不到 交给 送给 带给 留给 嫁给 卖给 献给 供给 成就 也就 早就 本就 一把 刹那 温和 平和 柔和 缓和 共和 暖和 " +
        "随和 服从 顺从 跟从 自从 无从 盲从 归还 偿还 退还 自我 本我 忘我 脚跟 高跟 转让 出让 谦让 礼让 棉被").split(" ").toSet()

    private val PHRASE = Regex("([\\u4e00-\\u9fff]{3,8})[，,、]?\\1")
    private val RUN = Regex("([\\u4e00-\\u9fff])\\1+")

    fun clean(text: String): String {
        var t = text
        repeat(3) {
            val n = PHRASE.replace(t, "$1")
            if (n == t) return@repeat
            t = n
        }
        val src = t
        return RUN.replace(src) { m ->
            val ch = m.groupValues[1]
            val n = m.value.length
            val before = if (m.range.first > 0) src[m.range.first - 1].toString() else ""
            when {
                n >= 3 && ch in KEEP_RUN -> m.value
                n >= 3 -> if (ch in REDUP) ch + ch else ch
                ch in STUTTER2 && (before + ch) !in WORD_END -> ch
                else -> m.value
            }
        }
    }
}
