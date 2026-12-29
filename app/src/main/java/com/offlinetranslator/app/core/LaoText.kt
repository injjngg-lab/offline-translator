package com.offlinetranslator.app.core

/**
 * 老挝文写法统一成标准的合写（D-001LO）。
 *
 * 识别模型（TinyASR）出的老挝文几乎全是拆开写的：ສໍາຄັນ（ໍ + າ）、ຫນຶ່ງ（ຫ + ນ）、ຫມູ່（ຫ + ມ）、ຫລາຍ（ຫ + ລ）；
 * 词表、口语数字规则、专名表、测试参考写的都是标准写法 ສຳຄັນ、ໜຶ່ງ、ໝູ່、ຫຼາຍ。两种写法看着一样、字符不同，
 * 对不上就漏（“ຊັ້ນຫນຶ່ງ”数字规则不认、“ແມ່ນ້ໍາຂອງ”专名表查不到）。识别结果一出来先统一，后面各步只面对一种写法。
 *
 * 对照实现：tests/speech_e2e/app_chain.py 的 lo_norm。
 */
object LaoText {
    /** 拆开写时声调符号可能在 ໍ 前也可能夹在 ໍ 和 າ 中间：ນ້ໍາ、ນໍ້າ → ນ້ຳ */
    private val AM = Regex("\u0ecd([\u0ec8-\u0ecb]?)\u0eb2")
    private val PAIRS = listOf("\u0eab\u0e99" to "\u0edc", "\u0eab\u0ea1" to "\u0edd", "\u0eab\u0ea5" to "\u0eab\u0ebc")

    fun norm(text: String): String {
        if (text.none { it in '\u0e80'..'\u0eff' }) return text
        var t = AM.replace(text, "$1\u0eb3")
        for ((a, b) in PAIRS) t = t.replace(a, b)
        return t
    }

    // ---- 泰文字母 → 老挝文字母（对照 tests/bench/th2lo.py，逐条一致） ----
    // 中文译老挝语时模型偶尔夹几个泰文词（“8 โมงเช้า”）或单个泰文符号（“ຫืม”）：朗读模型不认泰文，按字母对应换写成老挝文。
    private const val TH_CONS = "กขฃคฅฆงจฉชซฌญฎฏฐฑฒณดตถทธนบปผฝพฟภมยรลวศษสหฬอฮ"
    private const val LO_CONS = "ກຂຂຄຄຄງຈຊຊຊຊຍດຕຖທທນດຕຖທທນບປຜຝພຟພມຍຮລວສສສຫລອຮ"
    private const val TH_MARKS = "ะัาำิีึืุูเแโใไ็่้๊๋ๆฯ๐๑๒๓๔๕๖๗๘๙"
    private const val LO_MARKS = "ະັາຳິີຶືຸູເແໂໃໄັ່້໊໋ໆຯ໐໑໒໓໔໕໖໗໘໙"
    private val TABLE: Map<Char, String> = HashMap<Char, String>().apply {
        for (i in TH_CONS.indices) put(TH_CONS[i], LO_CONS[i].toString())
        for (i in TH_MARKS.indices) put(TH_MARKS[i], LO_MARKS[i].toString())
        put('์', ""); put('ฤ', "ລຶ"); put('ฦ', "ລຶ")
    }
    private val IA = Regex("เ([ก-ฮ])([่-๋]?)ีย")
    private val CL = Regex("([กขคตปพบผฟ])ร(?=[\u0E30-\u0E3A\u0E47-\u0E4B])")
    private val UA = Regex("([ก-ฮ])ั([่-๋]?)ว")
    private val AO = Regex("เ([ก-ฮ])([่-๋]?)า(?!ะ)")
    private val RN = Regex("าร(?![\u0E30-\u0E3A\u0E40-\u0E4C])")

    fun hasThai(text: String): Boolean = text.any { it in '\u0e00'..'\u0e7f' }

    fun thaiToLao(text: String): String {
        if (!hasThai(text)) return text
        var t = CL.replace(text, "$1")
        t = IA.replace(t) { it.groupValues[1] + it.groupValues[2] + "ຽ" }
        t = UA.replace(t) { it.groupValues[1] + "ົ" + it.groupValues[2] + "ວ" }
        t = RN.replace(t, "าน")
        t = AO.replace(t) { "เ" + it.groupValues[1] + "ົ" + it.groupValues[2] + "າ" }
        return buildString(t.length) { for (c in t) append(TABLE[c] ?: c) }
    }

    /** 老挝语译文收尾：夹着的泰文换写成老挝文，再统一写法（[com.offlinetranslator.app.mt.ZhOut.finish] 调） */
    fun out(text: String): String = if (hasThai(text)) norm(thaiToLao(text)) else text
}
