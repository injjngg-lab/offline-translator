package com.offlinetranslator.app.model

import com.offlinetranslator.app.i18n.tr
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * GitHub release 单个文件不能超过 2 GB，超过的模型文件（如阿拉伯语 Sirocco 编码器权重 2.x GB）在 release 里切成
 * `X.part00`、`X.part01`…；下载完按序拼回 `X`。
 *
 * 为了少占一份空间：把第一块改名当底，后面的块逐个接上、接完就删（连同它的“已下载”标记，
 * 这样中途被杀掉再装时会重下缺的块，不会拼出残缺文件）。
 */
object PartJoiner {
    private val PART = Regex("""^(.+)\.part(\d{2})$""")

    /** 文件名是不是切块（下载中的临时文件 `*.part` 不算） */
    fun isPart(name: String) = PART.matches(name)

    fun joinParts(dir: File) {
        val groups = dir.listFiles()?.filter { it.isFile && isPart(it.name) }
            ?.groupBy { PART.find(it.name)!!.groupValues[1] } ?: return
        for ((name, parts) in groups) {
            val sorted = parts.sortedBy { it.name }
            val target = File(dir, name)
            val tmp = File(dir, "$name.joining")
            tmp.delete()
            if (!sorted.first().renameTo(tmp)) throw IOException(tr("无法拼接 {0}", name))
            File(dir, sorted.first().name + ".got").delete()
            FileOutputStream(tmp, true).use { out ->
                for (p in sorted.drop(1)) {
                    p.inputStream().use { it.copyTo(out, 1 shl 20) }
                    File(dir, p.name + ".got").delete()
                    p.delete()
                }
            }
            target.delete()
            if (!tmp.renameTo(target)) throw IOException(tr("无法保存 {0}", name))
        }
    }
}
