package com.offlinetranslator.app.diag

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.system.Os
import android.system.OsConstants
import com.offlinetranslator.app.audio.AudioCapture
import com.offlinetranslator.app.core.ConversationController
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.core.PowerStats
import com.offlinetranslator.app.core.Settings
import com.offlinetranslator.app.core.Side
import com.offlinetranslator.app.core.ThermalGuard
import com.offlinetranslator.app.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext

/**
 * 一键真机自测（排查清单第十节 M1，R103）：用内置录音（assets/selftest，FLEURS 真人朗读）当麦克风，
 * 按当前这对语言、当前档位，你一句我一句按住说话约 1 分半，量这台手机上的真实速度、发热、耗电：
 * - 每句耗时（识别、翻译各段，取诊断记录里的耗时行）和各环节平均耗时（[PowerStats]）；
 * - 空闲 20 秒 vs 说话时：每分钟处理器秒数、电池电流（毫安，充电时不准会标出来）、电池温度、系统发热档位；
 * - 内存 PSS、线程数。
 * 不动用户的对话：开始前另起一段，测完把自测那段记录删掉；朗读先关、测完恢复。结果存 files/selftest/last.json。
 * 上传（[buildPackage]）只带这份结果和机型、系统版本、芯片、内存，不带对话、录音、设置、日志。
 */
object SelfTest {
    /** 空闲、对话各量几秒（整机测试改短） */
    @Volatile var IDLE_SEC = 20
    @Volatile var TALK_SEC = 90

    /** 界面状态：离开设置页也接着跑（自己的协程，不跟页面走） */
    sealed class State {
        object Idle : State()
        class Running(val text: String, val frac: Float) : State()
        class Done(val result: JSONObject, val upload: String? = null, val uploadFailed: Boolean = false) : State()
        class Failed(val reason: String) : State()
    }

    val state = kotlinx.coroutines.flow.MutableStateFlow<State>(State.Idle)
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)
    private var job: kotlinx.coroutines.Job? = null

    fun start(ctx: Context, c: ConversationController, s: Settings) {
        if (job?.isActive == true) return
        state.value = State.Running(tr("准备中…"), 0f)
        job = scope.launch {
            state.value = runCatching { run(ctx.applicationContext, c, s) { t, f -> state.value = State.Running(t, f) } }
                .fold({ State.Done(it) }, { if (it is kotlinx.coroutines.CancellationException) State.Idle else State.Failed(tr("自测没跑完，请再试一次")) })
        }
    }

    fun cancel() { job?.cancel() }

    fun upload(ctx: Context) {
        val d = state.value as? State.Done ?: return
        state.value = State.Done(d.result, tr("正在上传…"))
        scope.launch {
            val r = runCatching { DiagUploader.upload(buildPackage(ctx.applicationContext, d.result)) }.getOrNull()
            state.value = when (r) {
                is DiagUploader.Result.Uploaded -> State.Done(d.result, tr("已上传，开发者能看到这次的结果"))
                is DiagUploader.Result.Failed -> State.Done(d.result, r.reason, true)
                else -> State.Done(d.result, tr("这个安装包没有上传通道，请用“上传诊断数据”旁的分享发过来"), true)
            }
        }
    }

    fun clipFor(ctx: Context, lang: Lang): ShortArray? = runCatching {
        ctx.assets.open("selftest/${lang.code}.wav").use { pcm16(it.readBytes()) }
    }.getOrNull()

    /** 这对语言能不能自测：至少一边有内置录音 */
    fun available(ctx: Context, a: Lang, b: Lang): Boolean = clipFor(ctx, a) != null || clipFor(ctx, b) != null

    fun lastFile(ctx: Context) = File(File(ctx.filesDir, "selftest").apply { mkdirs() }, "last.json")

    private fun pcm16(bytes: ByteArray): ShortArray {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = bb.getInt(pos + 4)
            if (id == "data") return ShortArray(minOf(size, bytes.size - pos - 8) / 2) { bb.getShort(pos + 8 + it * 2) }
            pos += 8 + size
        }
        error("bad wav")
    }

    private val tick by lazy { Os.sysconf(OsConstants._SC_CLK_TCK).toDouble().coerceAtLeast(1.0) }

    private fun processCpu(): Double = runCatching {
        val line = File("/proc/self/stat").readText()
        val f = line.substring(line.lastIndexOf(')') + 2).trim().split(' ')
        (f[11].toLong() + f[12].toLong()) / tick
    }.getOrDefault(0.0)

    /** 电池：电流毫安（取绝对值，不同手机正负号不同）、温度 ℃、是否在充电 */
    private class Battery(val mA: Double?, val tempC: Double?, val charging: Boolean)

    private fun battery(ctx: Context): Battery {
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val ua = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        // 有的手机报微安、有的报毫安：绝对值超过 20000 按微安算
        val mA = ua?.takeIf { it != Int.MIN_VALUE && it != 0 }?.let { kotlin.math.abs(it).toDouble() }?.let { if (it > 20000) it / 1000 else it }
        val sticky = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val t = sticky?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }?.let { it / 10.0 }
        val plugged = (sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        return Battery(mA, t, plugged)
    }

    private class Sampler {
        val mA = ArrayList<Double>()
        var charging = false
        var cpu0 = 0.0; var t0 = 0L
    }

    private suspend fun sample(ctx: Context, sec: Int, s: Sampler, onTick: suspend (Int) -> Unit) {
        s.cpu0 = processCpu(); s.t0 = System.nanoTime()
        for (i in 0 until sec) {
            if (!coroutineContext.isActive) return
            delay(1000)
            val b = battery(ctx)
            b.mA?.let { s.mA += it }
            if (b.charging) s.charging = true
            onTick(i + 1)
        }
    }

    private fun phase(s: Sampler): JSONObject {
        val minutes = (System.nanoTime() - s.t0) / 6e10
        return JSONObject()
            .put("cpu_s_per_min", "%.1f".format(Locale.US, (processCpu() - s.cpu0) / minutes.coerceAtLeast(1e-3)).toDouble())
            .put("battery_mA_avg", s.mA.takeIf { it.isNotEmpty() }?.average()?.let { "%.0f".format(Locale.US, it).toDouble() } ?: JSONObject.NULL)
            .put("charging", s.charging)
    }

    /** 诊断记录里 [since] 之后记下的“一句话处理完”条数 */
    private fun turnsDone(since: Long): Int = DiagJournal.snapshot().count { line ->
        runCatching { JSONObject(line).let { it.optLong("t") >= since && it.optString("kind") == "turn" } }.getOrDefault(false)
    }

    /**
     * 跑一遍（约 2 分钟）。[onProgress] 给界面：一句话说明 + 0..1。要在协程里调；取消协程就停下并收尾。
     */
    suspend fun run(ctx: Context, c: ConversationController, s: Settings, onProgress: (String, Float) -> Unit): JSONObject {
        val my = s.myLang; val partner = s.partnerLang
        val myClip = clipFor(ctx, my); val partnerClip = clipFor(ctx, partner)
        require(myClip != null || partnerClip != null) { "no clip" }
        val total = (IDLE_SEC + TALK_SEC).toFloat()
        val speakWas = s.speakEnabled
        val started = System.currentTimeMillis()
        val bat0 = battery(ctx)
        val thermal0 = ThermalGuard.status
        val out = JSONObject()
        try {
            withContext(Dispatchers.Main) { c.stopListening(); c.clear() }
            s.speakEnabled = false
            // 1）空闲 20 秒：App 开着、不听
            onProgress(tr("先量空闲时的耗电（20 秒）…"), 0f)
            val idle = Sampler()
            sample(ctx, IDLE_SEC, idle) { onProgress(tr("先量空闲时的耗电（20 秒）…"), it / total) }
            out.put("idle", phase(idle))
            // 2）一来一回按住说话
            PowerStats.reset()
            var turnSide = if (myClip != null) Side.ME else Side.PARTNER
            var clip: ShortArray = myClip ?: partnerClip!!
            var pos = 0
            var t0 = 0L; var fed = 0L
            AudioCapture.testFeed = { buf, n ->
                if (t0 == 0L) t0 = System.nanoTime()
                val cur = clip
                for (i in 0 until n) buf[i] = if (pos + i < cur.size) cur[pos + i] else 0
                pos += n; fed += n
                val wait = t0 + fed * 1_000_000_000L / AudioCapture.SAMPLE_RATE - System.nanoTime()
                if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
                n
            }
            val talk = Sampler()
            talk.cpu0 = processCpu(); talk.t0 = System.nanoTime()
            var turns = 0
            val talkEnd = System.nanoTime() + TALK_SEC * 1_000_000_000L
            while (coroutineContext.isActive && System.nanoTime() < talkEnd) {
                clip = (if (turnSide == Side.ME) myClip else partnerClip) ?: myClip ?: partnerClip!!
                pos = 0
                withContext(Dispatchers.Main) { c.pressStart(turnSide) }
                // 放完这句再多 0.6 秒静音才松手，和真人按住说话一样（松手后照设置再多录一点）
                val holdMs = clip.size * 1000L / AudioCapture.SAMPLE_RATE + 600
                var waited = 0L
                while (waited < holdMs && coroutineContext.isActive) {
                    val step = minOf(1000L, holdMs - waited)
                    delay(step); waited += step
                    battery(ctx).let { b -> b.mA?.let { talk.mA += it }; if (b.charging) talk.charging = true }
                    onProgress(tr("用内置录音对话中…"), (IDLE_SEC + (TALK_SEC - (talkEnd - System.nanoTime()) / 1e9).toFloat()) / total)
                }
                withContext(Dispatchers.Main) { c.pressEnd(turnSide, holdMs) }
                turns++
                delay(1500)
                if (myClip != null && partnerClip != null) turnSide = if (turnSide == Side.ME) Side.PARTNER else Side.ME
            }
            out.put("talk", phase(talk).put("turns", turns))
            onProgress(tr("等最后一句译完…"), 0.98f)
            // 等每一轮都译完记下（慢手机、刚换语言模型还在加载时，一句可能要十几秒）；最多等 60 秒
            val waitEnd = System.nanoTime() + 60_000_000_000L
            delay(1500)
            while (coroutineContext.isActive && turnsDone(started) < turns && System.nanoTime() < waitEnd) delay(1000)
        } finally {
            AudioCapture.testFeed = null
            s.speakEnabled = speakWas
            withContext(Dispatchers.Main) { runCatching { c.stopListening() } }
        }
        // 发热下一批第 1 条：正式识别开几个线程最划算，真机上量（每种语言的内置录音各认一遍，1～4 个线程各认两遍）
        onProgress(tr("量识别用几个线程最省电…"), 0.99f)
        val sweep = JSONArray()
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val counts = listOf(1, 2, 3, 4).filter { it <= cores }
        for ((lang, pcm) in listOf(my to myClip, partner to partnerClip)) {
            if (pcm == null || !coroutineContext.isActive) continue
            val x = FloatArray(pcm.size) { pcm[it] / 32768f }
            runCatching { withContext(Dispatchers.Default) { c.asrThreadSweep(lang, x, counts) } }.getOrNull()?.forEach { row ->
                sweep.put(JSONObject(row).put("lang", lang.code))
            }
        }
        out.put("asr_threads", sweep)
        // 12-29 真机中文包收音极小（放大前 −64～−70 dBFS）：轮流比几种收音源，扬声器放同一段内置录音，看哪个收得响、底噪低
        onProgress(tr("比较几种收音方式的音量（会放一小段录音）…"), 0.995f)
        val probeClip = myClip ?: partnerClip
        if (probeClip != null && coroutineContext.isActive) {
            val rows = runCatching { withContext(Dispatchers.IO) { MicSourceProbe.run(ctx, probeClip) } }
                .getOrElse { listOf(mapOf("error" to (it.message ?: it.javaClass.simpleName))) }
            out.put("mic_sources", JSONArray().apply { rows.forEach { put(JSONObject(it)) } })
        }
        // 各环节平均耗时
        val stages = JSONObject()
        for ((k, v) in PowerStats.snapshot()) stages.put(k, JSONObject().put("calls", v[0]).put("avg_ms", if (v[0] > 0) v[1] / v[0] else 0).put("cpu_ms", v[2]))
        out.put("stages", stages)
        // 每句耗时行（只取耗时，不带说的内容）
        val timings = JSONArray()
        var done = 0
        for (line in DiagJournal.snapshot()) runCatching {
            val o = JSONObject(line)
            if (o.optLong("t") >= started && o.optString("kind") == "turn") {
                done++
                timings.put(JSONObject().put("from", o.optString("from")).put("to", o.optString("to")).put("model", o.optString("model")).put("timing", o.optString("timing")).put("audioSec", o.optDouble("audioSec")))
            }
        }
        out.put("sentences_done", done).put("sentence_timings", timings)
        val bat1 = battery(ctx)
        out.put("battery_temp_c", JSONObject().put("start", bat0.tempC ?: JSONObject.NULL).put("end", bat1.tempC ?: JSONObject.NULL))
            .put("thermal_status", JSONObject().put("start", thermal0).put("end", ThermalGuard.status))
            .put("pss_mb", android.os.Debug.getPss() / 1024)
            .put("threads", File("/proc/self/task").list()?.size ?: 0)
            .put("loaded_models", runCatching { c.loadedModels() }.getOrDefault(""))
            // 快速翻译小模型运算库能不能用（N3 新芯片版在 arm 机器上反而慢约 10%，只留通用 dotprod 版）
            .put("mt_fast_lib", if (runCatching { com.offlinetranslator.app.mt.VnxBridge.available }.getOrDefault(false)) "dotprod" else "")
        // 测完把自测这段对话记录删掉，屏幕清空
        withContext(Dispatchers.Main) { c.clear() }
        runCatching {
            c.historyStore.listSessions().filter { it.startedAt >= started }.forEach { c.historyStore.deleteSession(it.id) }
        }
        val result = JSONObject()
            .put("schema", 1)
            .put("when", SimpleDateFormat("yyyy-MM-dd HH:mm Z", Locale.US).format(Date(started)))
            .put("app", runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "")
            .put("pair", "${my.code}-${partner.code}")
            .put("tier", s.qualityTier.name)
            .put("clips", JSONArray().apply { if (myClip != null) put(my.code); if (partnerClip != null) put(partner.code) })
            .put("result", out)
        runCatching { lastFile(ctx).writeText(result.toString(1)) }
        DiagJournal.record("selftest", mapOf("pair" to result.optString("pair"), "tier" to result.optString("tier"),
            "done" to done, "talkCpu" to out.optJSONObject("talk")?.opt("cpu_s_per_min"), "talkmA" to out.optJSONObject("talk")?.opt("battery_mA_avg")))
        return result
    }

    /** 给人看的几行概况（界面显示） */
    fun summary(r: JSONObject): List<String> {
        val o = r.optJSONObject("result") ?: return emptyList()
        val idle = o.optJSONObject("idle"); val talk = o.optJSONObject("talk")
        val lines = ArrayList<String>()
        lines += tr("译完 {0} 句", o.optInt("sentences_done"))
        o.optJSONObject("stages")?.let { st ->
            fun avg(k: String) = st.optJSONObject(k)?.optLong("avg_ms")?.takeIf { it > 0 }
            avg("识别（每次解码）")?.let { lines += tr("识别每次约 {0} 毫秒", it) }
            (avg("翻译（快速档小模型）") ?: avg("翻译（混元等大模型）"))?.let { lines += tr("翻译每次约 {0} 毫秒", it) }
        }
        if (idle != null && talk != null) {
            lines += tr("处理器：空闲每分钟 {0} 秒，说话时 {1} 秒", idle.opt("cpu_s_per_min"), talk.opt("cpu_s_per_min"))
            val a = idle.opt("battery_mA_avg"); val b = talk.opt("battery_mA_avg")
            if (a != JSONObject.NULL && b != JSONObject.NULL) lines += tr("电流：空闲约 {0} 毫安，说话时约 {1} 毫安", a, b)
            if (idle.optBoolean("charging") || talk.optBoolean("charging")) lines += tr("正在充电，耗电数字不准，拔掉充电器再测更准")
        }
        o.optJSONObject("battery_temp_c")?.let { t ->
            if (t.opt("start") != JSONObject.NULL && t.opt("end") != JSONObject.NULL) lines += tr("电池温度 {0}℃ → {1}℃", t.opt("start"), t.opt("end"))
        }
        lines += tr("内存约 {0} MB", o.optInt("pss_mb"))
        return lines
    }

    /** 上传用的加密包：只有自测结果和不涉及个人的机器信息（机型、系统版本、芯片、内存、核数） */
    fun buildPackage(ctx: Context, r: JSONObject): DiagPackage.Built {
        val am = ctx.getSystemService(android.app.ActivityManager::class.java)
        val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val info = StringBuilder()
            .append("一键自测（M1）\n")
            .append("机型：").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
            .append("系统：Android ").append(Build.VERSION.RELEASE).append(" / API ").append(Build.VERSION.SDK_INT).append('\n')
            .append("芯片：").append(if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else Build.HARDWARE).append("，").append(Runtime.getRuntime().availableProcessors()).append(" 核\n")
            .append("内存：总 ").append(mi.totalMem / 1048576).append(" MB\n")
            .toString()
        val zip = DiagPackage.zip(linkedMapOf("info.txt" to info.toByteArray(), "selftest.json" to r.toString(1).toByteArray()))
        val name = "mtest-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + "-" +
            (r.optString("app").substringAfterLast('-').ifBlank { "x" }) + ".otdiag"
        return DiagPackage.Built(DiagPackage.encrypt(zip, DiagPackage.publicKey(ctx)), name, "自测结果 ${(zip.size + 1023) / 1024} KB")
    }
}
