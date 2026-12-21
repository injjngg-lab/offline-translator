package com.offlinetranslator.app.core

import java.text.Normalizer
import java.util.regex.Pattern
import kotlin.math.abs

/**
 * 歌曲字幕走歌词库（R55 V3a）的纯逻辑；和 tests/media_cap/lyrics.py 逐条一致（G-mirror，镜像 lyrics）。
 *
 * - [parseLrc]：带时间的 LRC 歌词 → (毫秒, 行)；一行多个时间戳、[offset:]、空行、[ar:] 这类标签都处理
 * - [lineAt]：播放位置 → 该显示第几行（提前 [LEAD_MS] 出，人眼读要时间）
 * - [pick]：歌词库候选里挑一首：时长差 ≤ [DUR_TOL_S]、歌名对得上（含括号里的别名）、歌手对得上或有时长核对，有逐行时间的优先
 * - [guessLang]：歌词是什么语言，决定翻不翻、从哪种语言翻
 */
object Lyrics {
    const val LEAD_MS = 300L
    const val DUR_TOL_S = 3.0

    data class LrcLine(val ms: Long, val text: String)

    /** 歌词库返回的一条 */
    data class Cand(
        val trackName: String,
        val artistName: String,
        val duration: Double?,
        val syncedLyrics: String?,
        val plainLyrics: String?,
        val instrumental: Boolean = false,
    )

    private val TS = Pattern.compile("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?\]""")
    private val OFFSET = Regex("""\[offset:\s*([+-]?\d+)\]""", RegexOption.IGNORE_CASE)
    private val TAG = Regex("""^\[[a-zA-Z]+:.*\]$""")
    private val WORD_TS = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")

    fun parseLrc(text: String?): List<LrcLine> {
        if (text.isNullOrEmpty()) return emptyList()
        val offset = OFFSET.find(text)?.groupValues?.get(1)?.toLong() ?: 0L
        val out = ArrayList<LrcLine>()
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val m = TS.matcher(line)
            if (TAG.matches(line) && !m.lookingAt()) continue
            val stamps = ArrayList<Long>()
            var pos = 0
            while (true) {
                m.region(pos, line.length)
                if (!m.lookingAt()) break
                val mm = m.group(1).toLong()
                val ss = m.group(2).toLong()
                val frac = (m.group(3) ?: "0").padEnd(3, '0').take(3).toLong()
                stamps.add((mm * 60 + ss) * 1000 + frac)
                pos = m.end()
            }
            if (stamps.isEmpty()) continue
            val words = WORD_TS.replace(line.substring(pos).trim(), "").trim()
            for (t in stamps) out.add(LrcLine(maxOf(0L, t - offset), words))
        }
        return out.sortedBy { it.ms }
    }

    /** 当前该显示的行号；还没到第一行返回 -1。空行（间奏）也算一行，显示时当作没字幕。 */
    fun lineAt(lines: List<LrcLine>, posMs: Long, leadMs: Long = LEAD_MS): Int {
        var lo = 0
        var hi = lines.size - 1
        var ans = -1
        val p = posMs + leadMs
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (lines[mid].ms <= p) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }

    private val BRACKET = Regex("""\s*[\(（\[【][^\)）\]】]*[\)）\]】]""")
    private val SUFFIX = Regex("""\s+-\s+.*$""")
    private val FEAT = Regex("""\s+(?:feat\.?|ft\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE)
    private val INNER = Regex("""[\(（\[【]([^\)）\]】]*)[\)）\]】]""")
    private val NOT_ALIAS = Regex("""^(live|remaster|feat|ft\.|with |prod|伴奏|现场|official|mv|ver|version|\d{4})""", RegexOption.IGNORE_CASE)

    fun cleanTitle(title: String?): String {
        var t = title.orEmpty().trim()
        t = FEAT.replace(t, "")
        BRACKET.replace(t, "").trim().let { if (it.isNotEmpty()) t = it }
        SUFFIX.replace(t, "").trim().let { if (it.isNotEmpty()) t = it }
        return t
    }

    /** 歌名可比的几种写法：主名 + 括号里的别名（“Through the Night (밤편지)”两种都算） */
    fun titleKeys(title: String?): Set<String> {
        val keys = linkedSetOf(norm(cleanTitle(title)))
        for (m in INNER.findAll(title.orEmpty())) {
            val inner = m.groupValues[1].trim()
            if (!NOT_ALIAS.containsMatchIn(inner)) keys.add(norm(cleanTitle(inner)))
        }
        return keys.filter { it.isNotEmpty() && !it.all { c -> c.isDigit() } }.toSet()
    }

    fun norm(s: String?): String {
        val t = Normalizer.normalize(s.orEmpty(), Normalizer.Form.NFKC).lowercase()
        val sb = StringBuilder()
        for (c in t) if (c.isLetter() || Character.getType(c) == Character.DECIMAL_DIGIT_NUMBER.toInt()) sb.append(c)
        return sb.toString()
    }

    private val ARTIST_SEPS = listOf("、", "/", ",", "，", "&", ";", " x ", " X ", " feat", " ft.")

    fun firstArtist(artist: String?): String {
        var a = artist.orEmpty().trim()
        for (sep in ARTIST_SEPS) {
            val i = a.indexOf(sep)
            if (i > 0) a = a.substring(0, i)
        }
        return a.trim()
    }

    /** 候选得分；null = 不要 */
    fun score(c: Cand, title: String, artist: String, durationS: Double?): Double? {
        if (c.instrumental) return null
        val synced = !c.syncedLyrics.isNullOrEmpty()
        if (!synced && c.plainLyrics.isNullOrEmpty()) return null
        val d = c.duration?.takeIf { it != 0.0 }
        val dur = durationS?.takeIf { it > 0 }
        if (dur != null && d != null && abs(d - dur) > DUR_TOL_S) return null
        if (titleKeys(title).intersect(titleKeys(c.trackName)).isEmpty()) return null
        var s = 2.0
        val na = norm(firstArtist(artist))
        val ca = norm(c.artistName)
        if (na.isNotEmpty() && ca.isNotEmpty()) {
            if (na in ca || ca in na) s += 2
            else if (dur == null || d == null) return null // 歌手对不上又没时长核对：同名歌太多，不要
            else s -= 1
        }
        if (synced) s += 3
        if (dur != null && d != null) s += 1 - abs(d - dur) / DUR_TOL_S
        return s
    }

    fun pick(cands: List<Cand>, title: String, artist: String, durationS: Double?): Cand? {
        var best: Cand? = null
        var bestS: Double? = null
        for (c in cands) {
            val s = score(c, title, artist, durationS) ?: continue
            if (bestS == null || s > bestS) { best = c; bestS = s }
        }
        return best
    }

    private const val VI = "ăâđêôơưĂÂĐÊÔƠƯ"

    /** 歌词语言代码（zh/ja/ko/th/lo/vi/en）；没字返回 null */
    fun guessLang(text: String?): String? {
        var han = 0; var kana = 0; var hangul = 0; var thai = 0; var lao = 0; var latin = 0; var vi = 0
        for (c in text.orEmpty()) {
            val o = c.code
            when {
                o in 0xAC00..0xD7AF || o in 0x1100..0x11FF || o in 0x3130..0x318F -> hangul++
                o in 0x3040..0x30FF -> kana++
                o in 0x4E00..0x9FFF || o in 0x3400..0x4DBF -> han++
                o in 0x0E00..0x0E7F -> thai++
                o in 0x0E80..0x0EFF -> lao++
                c in 'a'..'z' || c in 'A'..'Z' || o in 0x00C0..0x024F || o in 0x1E00..0x1EFF -> {
                    latin++
                    if (c in VI || o in 0x1EA0..0x1EF9) vi++
                }
            }
        }
        val total = han + kana + hangul + thai + lao + latin
        if (total == 0) return null
        if (kana > 0 && kana + han >= 0.3 * total) return "ja"
        val (best, n) = listOf("ko" to hangul, "th" to thai, "lo" to lao, "zh" to han).maxByOrNull { it.second }!!
        if (n >= 0.3 * total) return best
        return if (vi > 0) "vi" else "en"
    }
}
