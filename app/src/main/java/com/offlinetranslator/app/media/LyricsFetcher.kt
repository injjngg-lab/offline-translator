package com.offlinetranslator.app.media

import android.util.Log
import com.offlinetranslator.app.core.Lyrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 有网时按歌名/歌手/时长去公开歌词库 LRCLIB（lrclib.net，免费、不要密钥）查带时间的歌词（R55 V3a）。
 * 只发歌名、歌手、时长；结果只放内存（最近 20 首），不落盘。没网、查不到、只有不带时间的歌词：返回 null，字幕照旧听声音识别。
 */
object LyricsFetcher {
    private const val TAG = "LyricsFetcher"
    private const val API = "https://lrclib.net/api"
    private const val TIMEOUT_MS = 5000

    private val cache = object : LinkedHashMap<String, List<Lyrics.LrcLine>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Lyrics.LrcLine>>?) = size > 20
    }

    /** 查到返回逐行时间歌词（空表 = 查过、没有） */
    suspend fun fetch(title: String, artist: String, durationS: Double?): List<Lyrics.LrcLine> = withContext(Dispatchers.IO) {
        val key = "$title|$artist|${durationS?.toInt()}"
        synchronized(cache) { cache[key] }?.let { return@withContext it }
        val t0 = System.currentTimeMillis()
        val clean = Lyrics.cleanTitle(title)
        val first = Lyrics.firstArtist(artist)
        var best: Lyrics.Cand? = null
        // 1) 精确查（带时长，库里 ±2 秒）  2) 歌名+歌手搜  3) 只按歌名搜（库里歌手常是拼音/英文名，靠时长核对）
        if (durationS != null && first.isNotEmpty()) {
            get("$API/get?" + q("track_name" to clean, "artist_name" to first, "duration" to durationS.toInt().toString()))
                ?.let { runCatching { cand(JSONObject(it)) }.getOrNull() }
                ?.let { c -> best = Lyrics.pick(listOf(c), title, artist, durationS) }
        }
        if (best?.syncedLyrics.isNullOrEmpty() && first.isNotEmpty()) best = search(title, artist, durationS, "track_name" to clean, "artist_name" to first) ?: best
        if (best?.syncedLyrics.isNullOrEmpty()) best = search(title, artist, durationS, "track_name" to clean) ?: best
        val lines = Lyrics.parseLrc(best?.syncedLyrics)
        Log.i(TAG, "歌词 ${if (lines.isEmpty()) "没找到带时间的" else "${lines.size} 行"}，${System.currentTimeMillis() - t0} ms")
        synchronized(cache) { cache[key] = lines }
        lines
    }

    private fun search(title: String, artist: String, durationS: Double?, vararg params: Pair<String, String>): Lyrics.Cand? {
        val body = get("$API/search?" + q(*params)) ?: return null
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return null
        val cands = (0 until arr.length()).mapNotNull { runCatching { cand(arr.getJSONObject(it)) }.getOrNull() }
        return Lyrics.pick(cands, title, artist, durationS)?.takeIf { !it.syncedLyrics.isNullOrEmpty() }
    }

    private fun cand(o: JSONObject) = Lyrics.Cand(
        trackName = o.optString("trackName"),
        artistName = o.optString("artistName"),
        duration = if (o.isNull("duration")) null else o.optDouble("duration"),
        syncedLyrics = if (o.isNull("syncedLyrics")) null else o.optString("syncedLyrics"),
        plainLyrics = if (o.isNull("plainLyrics")) null else o.optString("plainLyrics"),
        instrumental = o.optBoolean("instrumental"),
    )

    private fun q(vararg p: Pair<String, String>) =
        p.filter { it.second.isNotEmpty() }.joinToString("&") { "${it.first}=${URLEncoder.encode(it.second, "UTF-8")}" }

    private fun get(url: String): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = TIMEOUT_MS
        c.readTimeout = TIMEOUT_MS
        // 歌词库要求写明是哪个软件在查；不带任何用户或设备信息
        c.setRequestProperty("User-Agent", "OfflineTranslator/0.1 (Android)")
        try {
            if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            c.disconnect()
        }
    } catch (e: Exception) {
        Log.i(TAG, "歌词库连不上：${e.javaClass.simpleName}")
        null
    }
}
