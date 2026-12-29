package com.offlinetranslator.app.diag

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 诊断记录（R71，D-001G）：开发阶段用户在设置里点“上传诊断数据”，一次把下面这些交给开发者分析，不用再一张张截图：
 * - 每句话的方向、原文、译文、各步耗时（不管“显示每句耗时”开没开都记）、用的模型、出错原因；
 * - 最近几句的录音（设置里可关），用来查听错；
 * 只存在本机、有上限（最近 [MAX_LINES] 句、[MAX_CLIPS] 段录音），不会越用越大；上传时由 [DiagPackage] 打包加密。
 */
object DiagJournal {
    const val DIR = "diag"
    const val AUDIO_DIR = "diag-audio"
    const val MAX_LINES = 24000
    const val MAX_CLIPS = 30
    /** 一段录音最多留多少秒（更长的只留最后这么多） */
    const val MAX_CLIP_SEC = 30
    const val SAMPLE_RATE = 16000

    @Volatile private var root: File? = null
    @Volatile private var audioRoot: File? = null
    private val lock = Any()
    private var lines: ArrayDeque<String>? = null

    fun init(ctx: Context) {
        root = File(ctx.filesDir, DIR).apply { mkdirs() }
        audioRoot = File(ctx.cacheDir, AUDIO_DIR)
    }

    fun journalFile(): File? = root?.let { File(it, "journal.jsonl") }
    fun audioDir(): File? = audioRoot

    /** 记一条（每句话结束、出错、或别的值得记的事件）。[kind] 如 turn / fail / text / event */
    fun record(kind: String, fields: Map<String, Any?>) {
        val o = JSONObject()
        o.put("t", System.currentTimeMillis())
        o.put("kind", kind)
        // M6：亲密模式下原话、译文只留字数，上传诊断数据不带出亲密内容
        for ((k, v) in com.offlinetranslator.app.core.IntimatePrivacy.scrub(fields)) if (v != null) o.put(k, v)
        append(o.toString())
    }

    /** 写盘放到单独一个后台线程，不拖慢识别/翻译 */
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "diag-journal").apply { isDaemon = true } }

    private fun append(line: String) {
        runCatching { writer.execute { appendNow(line) } }
    }

    private fun appendNow(line: String) {
        val f = journalFile() ?: return
        synchronized(lock) {
            val q = lines ?: ArrayDeque<String>().also { d ->
                runCatching { if (f.exists()) f.readLines().takeLast(MAX_LINES).forEach { if (it.isNotBlank()) d.addLast(it) } }
                lines = d
            }
            q.addLast(line)
            var trimmed = false
            // 超出上限时一次删掉 10%，免得每条都整文件重写
            if (q.size > MAX_LINES) { repeat(MAX_LINES / 10) { q.removeFirst() }; trimmed = true }
            runCatching {
                if (trimmed) f.writeText(q.joinToString("\n", postfix = "\n")) else f.appendText(line + "\n")
            }
        }
    }

    /** 当前所有记录（打包用；先等排队的写完） */
    fun snapshot(): List<String> {
        runCatching { writer.submit {}.get(3, java.util.concurrent.TimeUnit.SECONDS) }
        return snapshotNow()
    }

    private fun snapshotNow(): List<String> = synchronized(lock) {
        lines?.toList() ?: journalFile()?.takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() }?.takeLast(MAX_LINES).orEmpty()
    }

    /**
     * 存这一句的录音（16 kHz 单声道 16 位 WAV），返回文件名；只保留最近 [MAX_CLIPS] 段。
     * 调用处只拷一份采样（几毫秒），转 WAV、写盘、删旧的都在后台线程做，不耽误下一句识别。
     */
    fun saveClip(id: String, samples: FloatArray, more: List<FloatArray> = emptyList()): String? {
        val dir = audioRoot ?: return null
        if (com.offlinetranslator.app.core.IntimatePrivacy.diagOff) return null   // M6：亲密模式下不留录音
        val total = samples.size + more.sumOf { it.size }
        if (total < SAMPLE_RATE / 5) return null
        val keep = minOf(total, MAX_CLIP_SEC * SAMPLE_RATE)
        // 只拷最后 keep 个采样
        val tail = FloatArray(keep)
        var skip = total - keep
        var p = 0
        for (a in listOf(samples) + more) {
            if (skip >= a.size) { skip -= a.size; continue }
            val n = a.size - skip
            System.arraycopy(a, skip, tail, p, n); p += n; skip = 0
        }
        val name = safeName(id) + ".wav"
        runCatching {
            writer.execute {
                runCatching {
                    dir.mkdirs()
                    File(dir, name).writeBytes(wav(tail))
                    pruneClips(dir, MAX_CLIPS)
                }
            }
        }
        return name
    }

    /** 全部清掉。排在写盘线程里做：之前交代要写的先写完再一起删，不会清完又冒出旧的 */
    fun clear() {
        runCatching {
            writer.submit {
                synchronized(lock) {
                    lines = ArrayDeque()
                    runCatching { journalFile()?.delete() }
                }
                runCatching { audioRoot?.listFiles()?.forEach { it.delete() } }
            }.get(10, java.util.concurrent.TimeUnit.SECONDS)
        }
    }

    /** 只留最新的 [max] 个文件，返回删了几个 */
    fun pruneClips(dir: File, max: Int): Int {
        val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: return 0
        var n = 0
        files.drop(max).forEach { if (it.delete()) n++ }
        return n
    }

    fun safeName(id: String) = id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(60)

    /** 浮点采样 → 16 位 WAV 字节 */
    fun wav(s: FloatArray, from: Int = 0, count: Int = s.size, rate: Int = SAMPLE_RATE): ByteArray {
        val bb = ByteBuffer.allocate(44 + count * 2).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()); bb.putInt(36 + count * 2); bb.put("WAVE".toByteArray())
        bb.put("fmt ".toByteArray()); bb.putInt(16); bb.putShort(1); bb.putShort(1)
        bb.putInt(rate); bb.putInt(rate * 2); bb.putShort(2); bb.putShort(16)
        bb.put("data".toByteArray()); bb.putInt(count * 2)
        for (i in from until from + count) {
            val v = (s[i].coerceIn(-1f, 1f) * 32767f).toInt()
            bb.putShort(v.toShort())
        }
        return bb.array()
    }
}
