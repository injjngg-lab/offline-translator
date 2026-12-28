package com.offlinetranslator.app.tts

import com.offlinetranslator.app.i18n.tr
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.Network
import com.offlinetranslator.app.core.OnlineVoices
import com.offlinetranslator.app.core.Settings
import com.offlinetranslator.app.mt.OnlineErrors
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 联网朗读：小米 MiMo-V2.5-TTS（2026-12 限时免费；OpenAI 兼容 chat/completions，低延迟流式，24kHz 16 位 PCM）。
 * 只有中文、英文音色，所以只给中、英两种语言用；其余语言、没网、没填密钥、出错或规定时间内没出声时，
 * [speak] 返回 false，由 [Speaker] 照旧用离线模型念。
 */
class OnlineVoice(private val settings: Settings, private val context: Context) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
    private val watchdog = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "online-tts-watchdog").apply { isDaemon = true } }

    /** 最近一次失败原因（设置页“测试朗读”显示） */
    @Volatile var lastError: String? = null
        private set

    /** 正在用的网络请求：打断时直接断开，不等读超时（审查：断网时朗读线程最多卡 10 秒，后面的句子都出不了声） */
    @Volatile private var current: okhttp3.Call? = null

    /** 插话、点停止时调用：断开正在读的网络请求，让 [speak] 马上返回 */
    fun cancelCurrent() { current?.let { c -> runCatching { c.cancel() } } }

    fun canSpeak(lang: Lang): Boolean =
        settings.onlineTtsEnabled && settings.mimoKey.isNotBlank() && voiceFor(lang) != null && Network.isOnline(context)

    private fun voiceFor(lang: Lang): String? = when (lang) {
        Lang.ZH -> settings.mimoVoiceZh
        Lang.EN -> settings.mimoVoiceEn
        else -> null
    }

    /**
     * 念一句（阻塞到念完）。返回 true = 出过声（这句算念了）；false = 一点声音都没出（调用方改用离线）。
     * [stopped] 为 true 时尽快停下；[register] 把正在用的 AudioTrack 交给 Speaker，插话时由它暂停清空。
     */
    fun speak(
        text: String, lang: Lang, speed: Float, stopped: () -> Boolean,
        echo: com.offlinetranslator.app.audio.EchoReference? = null, register: (AudioTrack?) -> Unit,
    ): Boolean {
        val echoStream = echo?.open(SAMPLE_RATE)
        val voice = voiceFor(lang) ?: return false
        val req = Request.Builder()
            .url(OnlineVoices.BASE_URL + "/chat/completions")
            .header("Authorization", "Bearer ${settings.mimoKey}")
            .header("Accept", "text/event-stream")
            .post(buildBody(text, voice, speed).toString().toRequestBody("application/json".toMediaType()))
            .build()
        val call = http.newCall(req)
        current = call
        if (stopped()) { current = null; return false }
        val gotAudio = AtomicBoolean(false)
        val timer = watchdog.schedule({ if (!gotAudio.get()) call.cancel() }, settings.onlineTtsWaitMs, TimeUnit.MILLISECONDS)
        var track: AudioTrack? = null
        var writtenFrames = 0L
        try {
            call.execute().use { resp ->
                val body = resp.body ?: throw IOException(tr("朗读接口没有返回内容"))
                if (!resp.isSuccessful) throw IOException(OnlineErrors.describe(resp.code, body.string()))
                val src = body.source()
                val plain = StringBuilder()
                var odd: Byte? = null
                fun play(chunk: ByteArray) {
                    if (chunk.isEmpty() || stopped()) return
                    // 16 位声音两个字节一个采样点：这一块是奇数字节就把最后一个留给下一块，免得后面整段错位成噪音
                    var pcm = odd?.let { byteArrayOf(it) + chunk } ?: chunk
                    odd = null
                    if (pcm.size % 2 == 1) { odd = pcm[pcm.size - 1]; pcm = pcm.copyOf(pcm.size - 1) }
                    if (pcm.isEmpty()) return
                    val t = track ?: newTrack().also {
                        track = it
                        register(it)
                        it.play()
                        gotAudio.set(true)
                        // 念到一半网络断了：最多再等 [STALL_S] 秒就放弃，别让后面的句子跟着等
                        src.timeout().timeout(STALL_S, TimeUnit.SECONDS)
                    }
                    var off = 0
                    // 朗读声记一份给收音那边消回声（J1）
                    echoStream?.let { es -> es.write(FloatArray(pcm.size / 2) { i -> ((pcm[2 * i].toInt() and 0xFF) or (pcm[2 * i + 1].toInt() shl 8)).toShort() / 32768f }) }
                    while (off < pcm.size && !stopped()) {
                        val n = t.write(pcm, off, minOf(4800, pcm.size - off), AudioTrack.WRITE_BLOCKING)
                        if (n <= 0) break
                        off += n
                    }
                    writtenFrames += off / 2
                }
                while (!stopped()) {
                    val line = src.readUtf8Line() ?: break
                    if (line.startsWith("data:")) {
                        if (line.removePrefix("data:").trim() == "[DONE]") break
                        parseAudioLine(line)?.let { play(it) }
                    } else if (!line.startsWith(":") && !line.startsWith("event:")) {
                        plain.append(line)
                    }
                }
                // 服务端没按流式返回：整段 JSON
                if (track == null && plain.isNotBlank()) play(parseWhole(plain.toString()))
                // 等缓冲里的声音播完（上限 = 剩余时长 + 2 秒）
                track?.let { t ->
                    val deadline = System.currentTimeMillis() + 2000 + writtenFrames * 1000 / SAMPLE_RATE
                    while (!stopped() && t.playbackHeadPosition < writtenFrames && System.currentTimeMillis() < deadline) {
                        Thread.sleep(20)
                    }
                }
            }
            if (!gotAudio.get()) lastError = tr("联网朗读没有返回声音")
        } catch (e: Exception) {
            if (!stopped()) lastError = if (call.isCanceled() && !gotAudio.get()) tr("联网朗读超过 {0} 毫秒没出声", settings.onlineTtsWaitMs) else e.message
            android.util.Log.w("OnlineVoice", "联网朗读失败，改用离线：${lastError}")
        } finally {
            timer.cancel(false)
            if (current === call) current = null
            track?.let { t ->
                runCatching { t.pause(); t.flush(); t.stop() }
                t.release()
                register(null)
            }
        }
        return gotAudio.get()
    }

    private fun newTrack(): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    /** 设置页“测试朗读”：念一句，返回出错原因（null = 成功） */
    fun test(lang: Lang): String? {
        val ok = speak(if (lang == Lang.ZH) "你好，很高兴认识你。" else "Hi, nice to meet you.", lang, 1f, { false }) {}
        return if (ok) null else (lastError ?: tr("联网朗读失败，请检查网络和密钥；没网时会自动用离线朗读"))
    }

    companion object {
        const val SAMPLE_RATE = 24000
        /** 出声以后，网络多久没有新数据就放弃这一句 */
        private const val STALL_S = 3L

        fun buildBody(text: String, voice: String, speed: Float): JSONObject {
            val messages = JSONArray()
            // user 消息是风格要求（不会被念出来）；assistant 消息里的文字才会被合成
            styleFor(speed)?.let { messages.put(JSONObject().put("role", "user").put("content", it)) }
            messages.put(JSONObject().put("role", "assistant").put("content", text))
            return JSONObject()
                .put("model", OnlineVoices.MODEL)
                .put("messages", messages)
                .put("audio", JSONObject().put("format", "pcm16").put("voice", voice))
                .put("stream", true)
        }

        private fun styleFor(speed: Float): String? = when {
            speed >= 1.25f -> tr("自然口语，语速快一些。")
            speed >= 1.1f -> tr("自然口语，语速稍快。")
            speed <= 0.8f -> tr("自然口语，语速慢一些，吐字清楚。")
            speed <= 0.9f -> tr("自然口语，语速稍慢。")
            else -> null
        }

        /** 解析一行 SSE，返回这一块 PCM（16 位小端单声道）；没有音频返回 null；接口错误抛 IOException */
        fun parseAudioLine(line: String): ByteArray? {
            if (!line.startsWith("data:")) return null
            val data = line.removePrefix("data:").trim()
            if (data.isEmpty() || data == "[DONE]") return null
            val obj = JSONObject(data)
            obj.optJSONObject("error")?.let { throw IOException(OnlineErrors.describe(it.optInt("code"), it.toString())) }
            val choices = obj.optJSONArray("choices") ?: return null
            if (choices.length() == 0) return null
            val c = choices.getJSONObject(0)
            val audio = (c.optJSONObject("delta") ?: c.optJSONObject("message"))?.optJSONObject("audio") ?: return null
            if (audio.isNull("data")) return null
            val b64 = audio.optString("data")
            if (b64.isEmpty()) return null
            return Base64.getDecoder().decode(b64)
        }

        /** 非流式整段结果：message.audio.data；是 WAV 就去掉文件头 */
        fun parseWhole(raw: String): ByteArray {
            val obj = JSONObject(raw)
            obj.optJSONObject("error")?.let { throw IOException(OnlineErrors.describe(it.optInt("code"), it.toString())) }
            val b64 = obj.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
                .getJSONObject("audio").getString("data")
            return stripWav(Base64.getDecoder().decode(b64))
        }

        fun stripWav(b: ByteArray): ByteArray {
            if (b.size < 44 || String(b, 0, 4, Charsets.US_ASCII) != "RIFF") return b
            // 找 "data" 块
            var i = 12
            while (i + 8 <= b.size) {
                val id = String(b, i, 4, Charsets.US_ASCII)
                val len = (b[i + 4].toInt() and 0xff) or ((b[i + 5].toInt() and 0xff) shl 8) or
                    ((b[i + 6].toInt() and 0xff) shl 16) or ((b[i + 7].toInt() and 0xff) shl 24)
                if (id == "data") return b.copyOfRange(i + 8, minOf(b.size, i + 8 + len.coerceAtLeast(0)))
                i += 8 + len.coerceAtLeast(0)
            }
            return b.copyOfRange(44, b.size)
        }
    }
}
