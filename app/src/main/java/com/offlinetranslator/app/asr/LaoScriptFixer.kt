package com.offlinetranslator.app.asr

/**
 * 泰文字母 → 老挝文字母。老挝语识别模型（Dolphin 等）常把一部分字写成泰文，换写回老挝文再显示和翻译。
 * 必须与 tests/bench/th2lo.py 逐条一致（LaoScriptFixerTest 核对）。
 *
 * 只做字母层面的换写，不改词：ร 按老挝语本族词最常见的对应写成 ຮ；复辅音里的 ร 去掉（กระจาย→ກະຈາຍ）；
 * เ-ีย → -ຽ，็ → ັ，-ัว → -ົວ，์ 去掉；泰文数字换成老挝文数字。
 */
object LaoScriptFixer {
    private const val TH_CONS = "กขฃคฅฆงจฉชซฌญฎฏฐฑฒณดตถทธนบปผฝพฟภมยรลวศษสหฬอฮ"
    private const val LO_CONS = "ກຂຂຄຄຄງຈຊຊຊຊຍດຕຖທທນດຕຖທທນບປຜຝພຟພມຍຮລວສສສຫລອຮ"
    private const val TH_MARKS = "ะัาำิีึืุูเแโใไ็่้๊๋ๆฯ๐๑๒๓๔๕๖๗๘๙"
    private const val LO_MARKS = "ະັາຳິີຶືຸູເແໂໃໄັ່້໊໋ໆຯ໐໑໒໓໔໕໖໗໘໙"

    private val table: Map<Char, String> = HashMap<Char, String>().apply {
        TH_CONS.forEachIndexed { i, c -> put(c, LO_CONS[i].toString()) }
        TH_MARKS.forEachIndexed { i, c -> put(c, LO_MARKS[i].toString()) }
        put('์', "")
        put('ฤ', "ລຶ")
        put('ฦ', "ລຶ")
    }

    private val CLUSTER = Regex("([กขคตปพบผฟ])ร(?=[ะ-ฺ็-๋])")
    private val IA = Regex("เ([ก-ฮ])([่-๋]?)ีย")
    private val UA = Regex("([ก-ฮ])ั([่-๋]?)ว")

    fun hasThai(s: String) = s.any { it in '฀'..'๿' }

    fun fix(text: String): String {
        if (!hasThai(text)) return text
        var t = CLUSTER.replace(text) { it.groupValues[1] }
        t = IA.replace(t) { it.groupValues[1] + it.groupValues[2] + "ຽ" }
        t = UA.replace(t) { it.groupValues[1] + "ົ" + it.groupValues[2] + "ວ" }
        val sb = StringBuilder(t.length)
        for (c in t) sb.append(table[c] ?: c.toString())
        return sb.toString()
    }
}
