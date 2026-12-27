package com.offlinetranslator.app.refine

/**
 * 对话录音（R110，D-001R）的文件规则，纯计算（单元测试直接测）。
 *
 * 每次开麦录成若干个 m4a，每个最长 [ConvAudio.FILE_SEC] 秒（App 被杀时最多丢最后这几分钟），文件名
 * `conv-<开麦时刻毫秒>-<这个文件从开麦后第几毫秒开始>-<时长毫秒>.m4a`；收音时先写未压缩的 `.pcm.part`，满一个文件或停麦改成 `.pcm`，停麦后后台压成 `.m4a`（压的时候是 `.m4a.part`）。
 * 录音和对话记录不互相记 id：按时间对上——一段对话的范围是 [第一句时间 − [LEAD_MS], 最后一句时间 + [TAIL_MS]]
 * （记录里一句的时间是翻译完成的时刻，比开口晚，所以前面多留一些），和这个范围有重叠的录音文件就属于这段对话。
 */
object RecordPlan {
    const val PREFIX = "conv-"
    const val EXT = ".m4a"
    const val PART = ".part"
    /** 对话进行中先存未压缩的声音（收音时不压缩，不和识别翻译抢处理器），停麦后再在后台压成 m4a */
    const val PCM = ".pcm"
    const val LEAD_MS = 120_000L
    const val TAIL_MS = 30_000L

    /** 只留最近几段对话的录音（用户 12-27 同意“默认存最近几次对话”） */
    const val KEEP_SESSIONS = 10
    /** 总共最多留多少秒（32 kbps 约每小时 14 MB，8 小时约 115 MB） */
    const val KEEP_TOTAL_SEC = 8 * 3600L
    /** 不属于任何一段对话的录音（开了麦没说出一句、或对话已经删了），录完这么久就删 */
    const val ORPHAN_MS = 2 * 3600_000L

    data class Chunk(val name: String, val micWall: Long, val offsetMs: Long, val durMs: Long) {
        val start: Long get() = micWall + offsetMs
        val end: Long get() = start + durMs
    }

    /** 对话的时间范围（只要开始、最后活动时间） */
    data class Span(val id: String, val startedAt: Long, val lastActiveAt: Long) {
        val from: Long get() = startedAt - LEAD_MS
        val to: Long get() = lastActiveAt + TAIL_MS
    }

    fun name(micWall: Long, offsetMs: Long, durMs: Long) = "$PREFIX$micWall-$offsetMs-$durMs$EXT"

    fun parse(name: String): Chunk? {
        if (!name.startsWith(PREFIX) || !name.endsWith(EXT)) return null
        val p = name.removePrefix(PREFIX).removeSuffix(EXT).split('-')
        if (p.size != 3) return null
        val a = p[0].toLongOrNull() ?: return null
        val b = p[1].toLongOrNull() ?: return null
        val c = p[2].toLongOrNull() ?: return null
        if (a <= 0 || b < 0 || c <= 0) return null
        return Chunk(name, a, b, c)
    }

    /** 还没压缩的录音：`conv-<开麦时刻>-<偏移毫秒>.pcm`（时长由文件大小算，调用方给 [durMs]） */
    fun pcmName(micWall: Long, offsetMs: Long) = "$PREFIX$micWall-$offsetMs$PCM"

    fun parsePcm(name: String, durMs: Long): Chunk? {
        if (!name.startsWith(PREFIX) || !name.endsWith(PCM) || durMs <= 0) return null
        val p = name.removePrefix(PREFIX).removeSuffix(PCM).split('-')
        if (p.size != 2) return null
        val a = p[0].toLongOrNull() ?: return null
        val b = p[1].toLongOrNull() ?: return null
        if (a <= 0 || b < 0) return null
        return Chunk(name, a, b, durMs)
    }

    fun overlaps(c: Chunk, s: Span): Boolean = c.end > s.from && c.start < s.to

    /** 属于这段对话的录音，按时间先后 */
    fun forSession(chunks: List<Chunk>, s: Span): List<Chunk> =
        chunks.filter { overlaps(it, s) }.sortedWith(compareBy({ it.micWall }, { it.offsetMs }))

    /** 这段对话录了多少毫秒 */
    fun durationMs(chunks: List<Chunk>, s: Span): Long = forSession(chunks, s).sumOf { it.durMs }

    /**
     * 该删哪些录音：
     * - 属于最近 [KEEP_SESSIONS] 段有录音的对话（按最后活动时间从新到旧），且从新到旧累计不超过 [KEEP_TOTAL_SEC] 秒的，留下；
     * - 不属于任何对话的：录完不到 [ORPHAN_MS] 的先留着（可能是正在进行、还没说出第一句的对话），否则删；
     * - 其余删掉。
     */
    fun toDelete(chunks: List<Chunk>, spans: List<Span>, now: Long): List<Chunk> {
        val newest = spans.sortedByDescending { it.lastActiveAt }
        val keep = HashSet<String>()
        var sessions = 0
        var total = 0L
        val owned = HashSet<String>()
        for (s in newest) {
            val mine = forSession(chunks, s)
            if (mine.isEmpty()) continue
            mine.forEach { owned += it.name }
            if (sessions >= KEEP_SESSIONS) continue
            sessions++
            for (c in mine.sortedByDescending { it.end }) {
                if (c.name in keep) continue
                if (total + c.durMs > KEEP_TOTAL_SEC * 1000) continue
                total += c.durMs
                keep += c.name
            }
        }
        return chunks.filter { c ->
            when {
                c.name in keep -> false
                c.name in owned -> true
                else -> now - c.end > ORPHAN_MS
            }
        }
    }
}
