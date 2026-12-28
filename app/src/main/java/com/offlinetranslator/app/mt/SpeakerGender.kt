package com.offlinetranslator.app.mt

import com.offlinetranslator.app.core.Lang

/**
 * 说话人性别（优化清单 C1 / 调研 J3，用户 12-27 同意“我的性别”，默认不填 = 和以前一样）：
 * 中文译成泰语、越南语后，按设置里的“我的性别”“对方性别”改句末礼貌词和称呼。
 * 和 tests/bench/speaker_gender.py 逐条一致（镜像 spkgender，SpeakerGenderTest 用 speaker_gender_expected.json 核对），规则说明见那边。
 *
 * 为什么译完再改：混元 1.8B 不理提示词里的性别（D-011L J3），快速档小模型（VoxNexus）没有提示词；
 * 小模型中→泰 2/3 的句子自己加 ครับ/ค่ะ，男女随手挑、一句里还会混着用。
 */
object SpeakerGender {
    const val MALE = "m"
    const val FEMALE = "f"

    private const val TH_BOUND = "(?=[\\s.,!?…\"'”)]|$)"
    private val TH_SOFT_F = Regex("คะ$TH_BOUND")
    private val TH_Q = Regex("(ไหม|มั้ย|หรือเปล่า|หรือยัง|หรือไม่|อะไร|ที่ไหน|ไหน|เมื่อไร|เมื่อไหร่|ยังไง|อย่างไร|ใคร|ทำไม|กี่|ล่ะ|บ้าง|เหรอ|หรอ(?!ก))")
    private val TH_CHAN = Regex("ฉัน(?!ท)")
    private val HAIR_BEFORE = listOf("ทรง", "สระ", "ตัด", "ย้อม", "หวี", "เส้น", "ไดร์", "ดัด", "ทำ", "สี", "ยาสระ", "ร้านทำ")
    private val HAIR_AFTER = listOf("ยาว", "สั้น", "ร่วง", "หงอก", "ดำ", "หยิก", "ตรง", "เปีย", "ม้า", "ทอง", "บลอนด์", "เส้น", "แห้ง", "มัน")
    private val ZH_HAIR = Regex("头发|发型|理发|剪发|烫发|染发|洗头|刘海|辫子")

    private const val VI_NOT_YOU_ME = "(?![A-Za-zÀ-ỹ])(?!\\s+(?:ấy|ta|kia|trai|gái|họ|em|cả|rể|dâu)(?![A-Za-zÀ-ỹ]))(?!\\s+[A-ZĐ])"
    private const val VI_PL = "(?<![A-Za-zÀ-ỹ])(?<!các )(?<!Các )(?<!những )(?<!Những )(?<!mấy )(?<!Mấy )"
    private val VI_ANH = Regex(VI_PL + "([Aa])nh" + VI_NOT_YOU_ME)
    private val VI_CHI = Regex(VI_PL + "([Cc])hị" + VI_NOT_YOU_ME)
    private val ZH_KIN = Regex("姐|哥|叔|阿姨|妹|弟|嫂|舅|伯")
    private val ZH_I = Regex("我|咱")
    private val ZH_YOU = Regex("你|您")

    private fun clauseStart(s: String, i: Int): Int {
        var j = -1
        for (c in " .,!?…\n") j = maxOf(j, s.lastIndexOf(c, i - 1))
        return j + 1
    }

    private fun thMale(text: String, src: String): String {
        var s = text.replace("นะคะ", "นะครับ").replace("ค่ะ", "ครับ")
        s = TH_SOFT_F.replace(s, "ครับ")
        s = s.replace("ดิฉัน", "ผม")
        if ('我' in src) s = TH_CHAN.replace(s, "ผม")
        return s
    }

    private fun thFemale(text: String, src: String): String {
        var s = text.replace("ครับผม", "ครับ").replace("นะครับ", "นะคะ")
        val sb = StringBuilder()
        var i = 0
        var k = s.indexOf("ครับ")
        while (k >= 0) {
            sb.append(s, i, k)
            val clause = s.substring(clauseStart(s, k), k)
            val nxt = s.substring(k + 4, minOf(s.length, k + 6)).trimStart()
            val q = nxt.startsWith("?") || TH_Q.containsMatchIn(clause)
            sb.append(if (q) "คะ" else "ค่ะ")
            i = k + 4
            k = s.indexOf("ครับ", i)
        }
        sb.append(s, i, s.length)
        s = sb.toString()
        if ('我' in src && !ZH_HAIR.containsMatchIn(src)) {
            val out = StringBuilder()
            i = 0
            k = s.indexOf("ผม")
            while (k >= 0) {
                val before = s.substring(maxOf(0, k - 6), k)
                val after = s.substring(k + 2, minOf(s.length, k + 8))
                val hair = HAIR_BEFORE.any { before.endsWith(it) } || HAIR_AFTER.any { after.startsWith(it) }
                out.append(s, i, k).append(if (hair) "ผม" else "ฉัน")
                i = k + 2
                k = s.indexOf("ผม", i)
            }
            out.append(s, i, s.length)
            s = out.toString()
        }
        return s
    }

    private fun viTo(s: String, g: String): String =
        if (g == MALE) VI_CHI.replace(s) { m -> (if (m.groupValues[1] == "C") "A" else "a") + "nh" }
        else VI_ANH.replace(s) { m -> (if (m.groupValues[1] == "A") "C" else "c") + "hị" }

    /** 译文 [text]（原文 [src]，[from]→[to]）按性别改称呼；[me]/[other] 为 [MALE]/[FEMALE]，空 = 没填 */
    fun apply(text: String, src: String, from: Lang, to: Lang, me: String, other: String): String {
        if (from != Lang.ZH || text.isEmpty()) return text
        if (to == Lang.TH && (me == MALE || me == FEMALE)) return if (me == MALE) thMale(text, src) else thFemale(text, src)
        if (to == Lang.VI && !ZH_KIN.containsMatchIn(src)) {
            val i = ZH_I.containsMatchIn(src)
            val you = ZH_YOU.containsMatchIn(src)
            val g = if (i && !you) me else if (you && !i) other else ""
            if (g == MALE || g == FEMALE) return viTo(text, g)
        }
        return text
    }

    /** 这对语言、这两个设置下会不会改（不会就不用包流式回调） */
    fun active(from: Lang, to: Lang, me: String, other: String): Boolean =
        from == Lang.ZH && ((to == Lang.TH && me.isNotEmpty()) || (to == Lang.VI && (me.isNotEmpty() || other.isNotEmpty())))
}
