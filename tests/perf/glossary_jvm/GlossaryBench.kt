// 词表匹配耗时（D-017 起每轮可量）：App 每句话在翻译前要多次查成人词表（判断是不是成人话、数证据、数上下文命中、
// 给提示词查术语，带上文时每句上文再查一遍），这里在电脑的 JVM 上用 App 同一份 TermGlossary.kt 量每句平均耗时。
// 输入：词表 JSON、句子目录（<语言>.txt 每行一句）；输出 perf-results 格式（metrics.gloss_<语言>_us）和逐句结果（核对改前改后一致）。
import com.offlinetranslator.app.core.Lang
import com.offlinetranslator.app.mt.TermGlossary
import java.io.File

fun main(args: Array<String>) {
    val g = TermGlossary.parse(File(args[0]).readText())
    val dir = File(args[1])
    val res = StringBuilder()
    val metrics = ArrayList<String>()
    for (code in listOf("en", "zh", "vi", "th", "lo", "ja", "ko", "hi")) {
        val f = File(dir, "$code.txt")
        if (!f.exists()) continue
        val lang = Lang.values().first { it.code == code }
        val to = if (lang == Lang.ZH) Lang.EN else Lang.ZH
        val lines = f.readLines().filter { it.isNotBlank() }
        var best = Double.MAX_VALUE
        repeat(5) { rep ->
            val t0 = System.nanoTime()
            for (s in lines) {
                val a = g.isAdult(s, lang)
                val e = g.evidence(s, lang)
                val c = g.contextHits(s, lang)
                val l1 = g.lookup(s, lang, to, true)
                val l2 = g.lookup(s, lang, to, false)
                if (rep == 4) res.append(code).append('\t').append("$a|$e|$c|$l1|$l2").append('\n')
            }
            best = minOf(best, (System.nanoTime() - t0) / 1000.0 / lines.size)
        }
        metrics += "\"gloss_${code}_us\": {\"value\": ${"%.1f".format(best)}, \"unit\": \"us\", \"samples\": [${lines.size}]}"
    }
    File(args[2]).writeText("{\"metrics\": {" + metrics.joinToString(", ") + "}}\n")
    File(args[3]).writeText(res.toString())
}
