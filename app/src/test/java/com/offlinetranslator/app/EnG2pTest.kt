package com.offlinetranslator.app

import com.offlinetranslator.app.tts.EnG2p
import com.offlinetranslator.app.tts.EnGuesser
import com.offlinetranslator.app.tts.EnHash
import com.offlinetranslator.app.tts.EnNumbers
import com.offlinetranslator.app.tts.EnTagger
import com.offlinetranslator.app.tts.EnTokenizer
import com.offlinetranslator.app.tts.NanoEdgeVoice
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.regex.Pattern

/**
 * 英语朗读 nano-edge 的“文字 → 读音符号”（D-002R）里不需要模型数据的部分。
 * 需要词典和小模型的整句核对在整机测试 OnDeviceTest.d1_englishNanoEdgeVoice（期望值由 tests/bench/en_g2p.py 生成）；
 * 交付前在电脑上拿 6637 句和原版逐句比过，见 test-records/tts-compare/。
 */
class EnG2pTest {
    @Test fun numbersInWords() {
        assertEquals("zero", EnNumbers.cardinal("0"))
        assertEquals("forty-five", EnNumbers.cardinal("45"))
        assertEquals("one hundred and one", EnNumbers.cardinal("101"))
        assertEquals("one thousand, two hundred and fifty", EnNumbers.cardinal("1250"))
        assertEquals("two thousand and twenty-four", EnNumbers.cardinal("2024"))
        assertEquals("one hundred and twenty-three thousand, four hundred and fifty-six", EnNumbers.cardinal("123456"))
        assertEquals("one million and one", EnNumbers.cardinal("1000001"))
        assertEquals("third", EnNumbers.ordinal("3"))
        assertEquals("twelfth", EnNumbers.ordinal("12"))
        assertEquals("twenty-first", EnNumbers.ordinal("21"))
        assertEquals("one hundred and first", EnNumbers.ordinal("101"))
        assertEquals("nineteen hundred", EnNumbers.year(1900))
        assertEquals("nineteen oh-five", EnNumbers.year(1905))
        assertEquals("nineteen ninety-eight", EnNumbers.year(1998))
        assertEquals("two thousand and five", EnNumbers.year(2005))
        assertEquals("twenty twenty-four", EnNumbers.year(2024))
        assertEquals("three point one four", EnNumbers.decimal("3.14"))
        assertEquals("twelve point five", EnNumbers.decimal("12.50"))
    }

    @Test fun taggerFeatures() {
        assertEquals("Xxxxx", EnTagger.shape("Hello"))
        assertEquals("xXxxxx", EnTagger.shape("iPhone"))
        assertEquals("XXddd", EnTagger.shape("CA123"))
        assertEquals("X.X.", EnTagger.shape("U.S."))
        assertEquals("dd:dd", EnTagger.shape("12:30"))
        assertEquals("xxxx", EnTagger.shape("abcdefg"))
        // 词性小模型按这两个哈希查表，算错一位整张表就对不上
        val h = EnHash.murmur64a("hello".toByteArray())
        assertEquals(5983625672228268878uL, h)
        assertEquals(14313749767032693980uL, EnHash.murmur64a(ByteArray(0)))
        assertArrayEquals(longArrayOf(1815702683, 3147051269, 3111724143, 659781546), EnHash.thinc(h, 1uL))
    }

    @Test fun unknownWordSounds() {
        assertEquals("bˈʌʔn", EnGuesser.toMisaki(listOf("B", "AH1", "T", "AH0", "N"), "button"))
        assertEquals("wˈɔɾəɹ", EnGuesser.toMisaki(listOf("W", "AO1", "T", "ER0"), "water"))
        assertEquals("tˈAbᵊl", EnGuesser.toMisaki(listOf("T", "EY1", "B", "AH0", "L"), "table"))
        assertEquals("wˈɑntᵻd", EnGuesser.toMisaki(listOf("W", "AA1", "N", "T", "IH0", "D"), "wanted"))
        assertEquals("cafe naive", EnGuesser.foldAccents("café naïve"))
    }

    @Test fun stressMarks() {
        assertEquals("həlˌO", EnG2p.applyStress("həlˈO", -0.5))
        assertEquals("həlO", EnG2p.applyStress("həlˈO", -2.0))
        assertEquals("ðˈə", EnG2p.applyStress("ðə", 2.0))
        assertEquals("ˌɪt", EnG2p.applyStress("ɪt", 0.5))
        assertEquals("ɪt", EnG2p.applyStress("ɪt", null))
    }

    /** 切词规则是从 Python 正则转过来的：转完不能再有安卓正则不认或者两边含义不同的写法 */
    @Test fun regexConvertedForAndroid() {
        val r = EnTokenizer.javaRegex("(?u)\\w+\\d\\S[\\w\\d]\\U0001F600")
        assertEquals("[\\p{L}\\p{N}_]+[0-9].[\\p{L}\\p{N}_0-9]\\x{1F600}", r)
        Pattern.compile(r)
        assertTrue(Pattern.compile(r).matcher("ab1x_\uD83D\uDE00").matches())
    }

    @Test fun splitIntoSentences() {
        assertEquals(
            listOf("Dr. Smith moved to the U.S. in 1998.", "He paid \$3.50 for coffee. Then he left! OK."),
            NanoEdgeVoice.pieces("Dr. Smith moved to the U.S. in 1998. He paid \$3.50 for coffee. Then he left! OK."),
        )
        assertEquals(listOf("Hello there."), NanoEdgeVoice.pieces("Hello there."))
        assertEquals(emptyList<String>(), NanoEdgeVoice.pieces("  "))
    }

    @Test fun slowJitterCurve() {
        val j = NanoEdgeVoice.creakJitter(24000)
        assertEquals(24000, j.size)
        assertTrue(j.all { it.isFinite() && kotlin.math.abs(it) < 1f })
        // 25 Hz 以下的慢曲线：相邻两点几乎不变
        assertTrue((1 until j.size).all { kotlin.math.abs(j[it] - j[it - 1]) < 0.01f })
        assertEquals(0, NanoEdgeVoice.creakJitter(0).size)
    }
}
