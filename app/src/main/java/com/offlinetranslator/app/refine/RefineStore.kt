package com.offlinetranslator.app.refine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * 精确记录存储：[dir] 下每段对话一个 <对话id>.json（先写临时文件再改名）。只依赖 java.io + org.json，单元测试直接用临时目录。
 * [changes] 每次写入/删除加一，界面据此刷新。
 */
class RefineStore(private val dir: File) {
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes

    private fun fileOf(id: String) = File(dir, safe(id) + ".json")

    private fun safe(id: String) = id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }

    @Synchronized
    fun load(id: String): RefinedRecord? = fileOf(id).takeIf { it.isFile }?.let { runCatching { RefinedJson.decode(it.readText()) }.getOrNull() }

    fun has(id: String): Boolean = fileOf(id).isFile

    @Synchronized
    fun save(r: RefinedRecord) {
        dir.mkdirs()
        val f = fileOf(r.sessionId)
        val tmp = File(dir, f.name + ".tmp")
        tmp.writeText(RefinedJson.encode(r))
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        _changes.value++
    }

    @Synchronized
    fun delete(id: String) { if (fileOf(id).delete()) _changes.value++ }

    @Synchronized
    fun ids(): List<String> = dir.listFiles()?.filter { it.name.endsWith(".json") }?.map { it.name.removeSuffix(".json") }.orEmpty()

    /** 对话已经删掉的精确记录一起删（只在对话记录读完之后调用） */
    @Synchronized
    fun prune(existing: Set<String>): Int {
        var n = 0
        dir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".tmp") || (f.name.endsWith(".json") && f.name.removeSuffix(".json") !in existing.map(::safe).toSet())) {
                if (f.delete()) n++
            }
        }
        if (n > 0) _changes.value++
        return n
    }

    @Synchronized
    fun clear() { dir.listFiles()?.forEach { it.delete() }; _changes.value++ }

    companion object {
        const val DIR = "history-refined"
        @Volatile private var instance: RefineStore? = null
        fun get(context: android.content.Context): RefineStore =
            instance ?: synchronized(this) {
                instance ?: RefineStore(File(context.applicationContext.filesDir, DIR)).also { instance = it }
            }
    }
}
