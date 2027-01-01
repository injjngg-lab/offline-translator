package com.offlinetranslator.app.diag

import android.content.Context
import java.io.File

/**
 * 清理用完就没用、但以前不会自己删的临时文件（12-22 用户问“每次用完会不会不停产生新文件占空间”）：
 * - 拍照翻译用系统相机拍的照片（缓存目录 photos/，每张几 MB）：离开拍照翻译页就删；启动时再把漏掉的删掉。
 * - App 内更新下载的安装包（缓存目录 updates/，约 40 MB）：装上之后就没用了，启动时删掉版本号不比当前新的。
 * 对话记录、已下载的模型、设置不在这里动（那是用户要留的）。
 */
object StorageJanitor {
    const val PHOTO_DIR = "photos"
    /** 分享出去的翻译后图片（12-31）：别的 App 读完就没用了，和拍的照片同样清 */
    const val SHARED_DIR = "shared"
    const val UPDATE_DIR = "updates"

    /** 启动时只删 10 分钟前的照片：相机还开着时进程被系统杀掉重来，刚拍的那张不能删 */
    const val PHOTO_KEEP_MS = 10 * 60 * 1000L

    private val UPDATE_NAME = Regex("""^offline-translator-(\d+)\.apk(\.part)?$""")

    /** 下了一半就没再管的模型文件留多久：一周内回来还能断点续传，再久就删掉腾空间 */
    const val PART_KEEP_MS = 7 * 24 * 60 * 60 * 1000L

    /**
     * 模型目录里下了一半的文件（.part 及其旁边的 .len、导入到一半的 .import），超过 [keepMs] 没动过就删。
     * 装好的模型、用户导入的模型不动。返回删了几个。
     */
    fun cleanStaleParts(modelsRoot: File, now: Long, keepMs: Long = PART_KEEP_MS): Int {
        var n = 0
        modelsRoot.listFiles()?.filter { it.isDirectory }?.forEach { dir ->
            dir.listFiles()?.forEach { f ->
                val half = f.name.endsWith(".part") || f.name.endsWith(".part.len") || f.name.endsWith(".import")
                if (f.isFile && half && f.lastModified() <= now - keepMs && f.delete()) n++
            }
        }
        return n
    }

    /** 启动时调用（后台线程） */
    fun runAtStartup(ctx: Context, installedCode: Long) {
        runCatching { cleanStaleParts(File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "models"), System.currentTimeMillis()) }
        // D-001R：中文朗读换成小雅后，旧版解压出来的英文发音词典（约 2 MB）没用了
        runCatching { File(ctx.filesDir, "tts").deleteRecursively() }
        runCatching { cleanPhotos(File(ctx.cacheDir, PHOTO_DIR), System.currentTimeMillis(), PHOTO_KEEP_MS) }
        runCatching { cleanPhotos(File(ctx.cacheDir, SHARED_DIR), System.currentTimeMillis(), PHOTO_KEEP_MS) }
        runCatching { cleanUpdates(File(ctx.cacheDir, UPDATE_DIR), installedCode) }
    }

    /** 离开拍照翻译页时调用：这一页拍的照片都不再用了 */
    fun clearPhotos(ctx: Context) {
        runCatching { cleanPhotos(File(ctx.cacheDir, PHOTO_DIR), System.currentTimeMillis(), 0L) }
        // 分享的图片：别的 App 可能还在读（发微信要几秒），只删 10 分钟前的
        runCatching { cleanPhotos(File(ctx.cacheDir, SHARED_DIR), System.currentTimeMillis(), PHOTO_KEEP_MS) }
    }

    /** 删掉 [dir] 里修改时间早于 now-keepMs 的文件，返回删了几个 */
    fun cleanPhotos(dir: File, now: Long, keepMs: Long): Int {
        var n = 0
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.lastModified() <= now - keepMs && f.delete()) n++
        }
        return n
    }

    /**
     * 删掉已经装上的（版本号 ≤ 当前）更新安装包和下了一半的旧包，以及认不出的残留文件；
     * 比当前新、还没装的留着（用户可能点了“稍后”，下次直接装不用重下）。
     */
    fun cleanUpdates(dir: File, installedCode: Long): Int {
        var n = 0
        dir.listFiles()?.forEach { f ->
            if (!f.isFile) return@forEach
            val code = updateCode(f.name)
            if ((code == null || code <= installedCode) && f.delete()) n++
        }
        return n
    }

    /** 安装包文件名里的版本号，认不出返回 null */
    fun updateCode(name: String): Long? = UPDATE_NAME.find(name)?.groupValues?.get(1)?.toLongOrNull()
}
