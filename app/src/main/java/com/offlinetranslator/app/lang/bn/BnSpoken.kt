package com.offlinetranslator.app.lang.bn

import com.offlinetranslator.app.lang.shared.SpokenRules

/**
 * 孟加拉语朗读前把数字写成读法（12-30）。和电脑上的对照实现 tests/lang/bn/bn_spoken.py 逐字一样（期望值 lang/bn/spoken_expected.json，BnModuleTest 核对）。
 * MMS 孟加拉语朗读模型只认字母，数字整个跳过。0–99 每个数各有说法（查表）；百 শত（একশত、দুইশত），按南亚习惯分 হাজার（千）、লাখ（十万）、কোটি（千万）；
 * 钟点 7:40 → সাতটা চল্লিশ মিনিট；小数 দশমিক；10% → দশ শতাংশ。
 */
object BnSpoken : SpokenRules() {
    /** 0–99 */
    private val BN = arrayOf(
        "শূন্য", "এক", "দুই", "তিন", "চার", "পাঁচ", "ছয়", "সাত", "আট", "নয়",
        "দশ", "এগারো", "বারো", "তেরো", "চৌদ্দ", "পনেরো", "ষোলো", "সতেরো", "আঠারো", "উনিশ",
        "বিশ", "একুশ", "বাইশ", "তেইশ", "চব্বিশ", "পঁচিশ", "ছাব্বিশ", "সাতাশ", "আটাশ", "ঊনত্রিশ",
        "ত্রিশ", "একত্রিশ", "বত্রিশ", "তেত্রিশ", "চৌত্রিশ", "পঁয়ত্রিশ", "ছত্রিশ", "সাঁইত্রিশ", "আটত্রিশ", "ঊনচল্লিশ",
        "চল্লিশ", "একচল্লিশ", "বিয়াল্লিশ", "তেতাল্লিশ", "চুয়াল্লিশ", "পঁয়তাল্লিশ", "ছেচল্লিশ", "সাতচল্লিশ", "আটচল্লিশ", "ঊনপঞ্চাশ",
        "পঞ্চাশ", "একান্ন", "বাহান্ন", "তিপ্পান্ন", "চুয়ান্ন", "পঞ্চান্ন", "ছাপ্পান্ন", "সাতান্ন", "আটান্ন", "ঊনষাট",
        "ষাট", "একষট্টি", "বাষট্টি", "তেষট্টি", "চৌষট্টি", "পঁয়ষট্টি", "ছেষট্টি", "সাতষট্টি", "আটষট্টি", "ঊনসত্তর",
        "সত্তর", "একাত্তর", "বাহাত্তর", "তিয়াত্তর", "চুয়াত্তর", "পঁচাত্তর", "ছিয়াত্তর", "সাতাত্তর", "আটাত্তর", "ঊনআশি",
        "আশি", "একাশি", "বিরাশি", "তিরাশি", "চুরাশি", "পঁচাশি", "ছিয়াশি", "সাতাশি", "আটাশি", "ঊননব্বই",
        "নব্বই", "একানব্বই", "বিরানব্বই", "তিরানব্বই", "চুরানব্বই", "পঁচানব্বই", "ছিয়ানব্বই", "সাতানব্বই", "আটানব্বই", "নিরানব্বই",
    )
    override val digitWords = BN.copyOfRange(0, 10)
    override val pointWord = "দশমিক"
    override val percentWord = "শতাংশ"

    private fun below1000(n: Int): String {
        val out = ArrayList<String>()
        val h = n / 100
        val r = n % 100
        if (h > 0) out.add(BN[h] + "শত")
        if (r > 0) out.add(BN[r])
        return out.joinToString(" ")
    }

    override fun number(n: Long): String {
        if (n == 0L) return BN[0]
        if (n > 999_999_999_999L) return digits(n.toString())
        val out = ArrayList<String>()
        val crore = n / 10_000_000L
        if (crore > 0) out.add(number(crore) + " কোটি")
        for ((div, name) in listOf(100_000L to "লাখ", 1000L to "হাজার")) {
            val q = (n / div % 100).toInt()
            if (q > 0) out.add(BN[q] + " " + name)
        }
        if (n % 1000 > 0) out.add(below1000((n % 1000).toInt()))
        return out.joinToString(" ")
    }

    override fun clock(h: Int, m: Int): String {
        val head = BN[h] + "টা"
        return if (m == 0) head else head + " " + BN[m] + " মিনিট"
    }
}
