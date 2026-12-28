package com.offlinetranslator.app.pair

import org.json.JSONObject

/**
 * 双机对话（R105）传什么：主机（开二维码这台）把每个气泡换成“对方的语言在前”的样子发过去。
 *
 * 主机 → 对方：
 * - `hello`：{t, guest: 对方语言代码, host: 主机语言代码, v: 协议版本}
 * - `msg`：{t, id, who: "host"/"guest"（谁说的）, mine: 对方语言的那句, other: 另一种语言的那句, done: 定下来没有}
 * - `del`：{t, id}（没听清自动消失、出错）；`clear`：清空对话
 * 对方 → 主机：
 * - `text`：{t, text}（对方在页面里打字，主机按“对方说”翻译）
 * - `say`：{t, id, from, to, src, tr, done}（对方也装了 App：他用自己手机说、自己识别翻译好的一句）
 *
 * 只是一条条小 JSON，浏览器和 App 都能直接读；和界面、安卓类无关，单元测试直接测。
 */
object PairProtocol {
    const val VERSION = 1

    /** 一个气泡在对方手机上的样子 */
    data class Bubble(
        val id: Long,
        /** true = 主机这边的人说的；false = 对方说的 */
        val byHost: Boolean,
        val fromLang: String,
        val toLang: String,
        val source: String,
        val translation: String,
        val done: Boolean,
    )

    fun hello(guestLang: String, hostLang: String): String = JSONObject()
        .put("t", "hello").put("v", VERSION).put("guest", guestLang).put("host", hostLang).toString()

    /**
     * 对方手机上大字显示对方自己的语言：主机的人说的 → 大字是译文；对方说的 → 大字是原文。
     * 按语言判断而不是按谁说的：主机按错了按钮（用对方语言说），也还是对方看得懂的那句在前。
     */
    fun msg(b: Bubble, guestLang: String): String {
        val sourceIsGuests = b.fromLang == guestLang
        val mine = if (sourceIsGuests) b.source else b.translation
        val other = if (sourceIsGuests) b.translation else b.source
        return JSONObject().put("t", "msg").put("id", b.id).put("who", if (b.byHost) "host" else "guest")
            .put("mine", mine).put("other", other).put("done", b.done).toString()
    }

    fun del(id: Long): String = JSONObject().put("t", "del").put("id", id).toString()
    fun clear(): String = JSONObject().put("t", "clear").toString()

    /** 对方发来的打字；不是打字或是空的返回 null */
    fun parseTyped(raw: String): String? = try {
        val o = JSONObject(raw)
        if (o.optString("t") == "text") o.optString("text").trim().take(MAX_TYPED).ifEmpty { null } else null
    } catch (e: Exception) { null }

    const val MAX_TYPED = 500

    /** 对方 App 说的一句（他手机上识别翻译好的） */
    data class Said(val id: Long, val from: String, val to: String, val source: String, val translation: String, val done: Boolean)

    fun say(b: Said): String = JSONObject().put("t", "say").put("id", b.id).put("from", b.from).put("to", b.to)
        .put("src", b.source).put("tr", b.translation).put("done", b.done).toString()

    fun parseSay(raw: String): Said? = try {
        val o = JSONObject(raw)
        val from = o.optString("from"); val to = o.optString("to")
        // 语言代码只许“zh”“en”“zh-TW”这种短写法：别的一律不认，免得怪字符串流进设置和朗读
        if (o.optString("t") != "say" || !LANG_CODE.matches(from) || !LANG_CODE.matches(to)) null
        else Said(o.getLong("id"), from, to,
            o.optString("src").take(MAX_SAID), o.optString("tr").take(MAX_SAID), o.optBoolean("done"))
    } catch (e: Exception) { null }

    private val LANG_CODE = Regex("""^[a-z]{2,3}(-[A-Za-z]{2,4})?$""")

    /** 主机发来的删除（没听清自动消失等）：返回那句的 id；不是删除返回 null */
    fun parseDel(raw: String): Long? = try {
        val o = JSONObject(raw)
        if (o.optString("t") == "del") o.getLong("id") else null
    } catch (e: Exception) { null }

    fun isClear(raw: String): Boolean = try { JSONObject(raw).optString("t") == "clear" } catch (e: Exception) { false }

    /** 主机发来的（App 当对方时读）：hello 里的两种语言、msg 里的一句 */
    data class Hello(val guest: String, val host: String)
    data class Line(val id: Long, val byHost: Boolean, val mine: String, val other: String, val done: Boolean)

    fun parseHello(raw: String): Hello? = try {
        val o = JSONObject(raw)
        val g = o.optString("guest"); val h = o.optString("host")
        if (o.optString("t") == "hello" && LANG_CODE.matches(g) && LANG_CODE.matches(h)) Hello(g, h) else null
    } catch (e: Exception) { null }

    fun parseLine(raw: String): Line? = try {
        val o = JSONObject(raw)
        if (o.optString("t") == "msg") Line(o.getLong("id"), o.optString("who") == "host", o.optString("mine"), o.optString("other"), o.optBoolean("done"))
        else null
    } catch (e: Exception) { null }

    const val MAX_SAID = 4000

    /**
     * 诊断用回执（不带任何文字）：对方收到一句定稿后回 ack，主机据此记“这句从发出到对方收到用了多久”；
     * 对方页面切到后台/切回来时发 vis，断开时能看出是不是对方锁屏、切走了。
     */
    fun ack(id: Long): String = JSONObject().put("t", "ack").put("id", id).toString()

    fun parseAck(raw: String): Long? = try {
        val o = JSONObject(raw)
        if (o.optString("t") == "ack") o.getLong("id") else null
    } catch (e: Exception) { null }

    /** 对方页面是否在后台：返回 true=切到后台、false=回到前台；不是 vis 返回 null */
    fun parseVis(raw: String): Boolean? = try {
        val o = JSONObject(raw)
        if (o.optString("t") == "vis") o.optBoolean("hidden") else null
    } catch (e: Exception) { null }

    /** “用 App 说话”链接里的主机地址和口令：只认局域网地址，口令只许字母数字 */
    fun validJoin(h: String?, k: String?): Pair<String, String>? {
        if (h.isNullOrEmpty() || k.isNullOrEmpty() || k.length > 64 || !k.all { it.isLetterOrDigit() }) return null
        val m = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3}):(\d{2,5})$""").matchEntire(h) ?: return null
        val o = m.groupValues.drop(1).take(4).map { it.toInt() }
        if (o.any { it > 255 } || m.groupValues[5].toInt() > 65535) return null
        val lan = o[0] == 10 || (o[0] == 172 && o[1] in 16..31) || (o[0] == 192 && o[1] == 168)
        return if (lan) h to k else null
    }
}

/**
 * 只发变了的：每次对话状态变化时传入当前全部气泡，返回要发的消息（新的、改了的、没了的）。
 * 边说边出时同一个气泡会改很多次，一样的不重发，省流量也省电。
 */
class PairDiff(private val guestLang: () -> String) {
    private val sent = LinkedHashMap<Long, String>()
    /** 开双机之前就有的气泡：一概不发（对方只看连上之后说的话） */
    private val before = HashSet<Long>()

    /** 开双机时调：把屏幕上已有的这些气泡记成“之前的”，之后 [update] 不发它们 */
    @Synchronized
    fun startAfter(existing: Collection<Long>) { sent.clear(); before.clear(); before.addAll(existing) }

    @Synchronized
    fun update(bubbles: List<PairProtocol.Bubble>): List<String> {
        val out = ArrayList<String>()
        val now = HashSet<Long>(bubbles.size * 2)
        val g = guestLang()
        for (b in bubbles) {
            if (b.id in before) continue
            now += b.id
            if (b.source.isBlank() && b.translation.isBlank()) continue
            val m = PairProtocol.msg(b, g)
            if (sent[b.id] != m) { sent[b.id] = m; out += m }
        }
        val gone = sent.keys.filter { it !in now }
        if (gone.isNotEmpty() && now.isEmpty() && bubbles.none { it.id in before }) {
            gone.forEach { sent.remove(it) }
            out += PairProtocol.clear()
        } else for (id in gone) { sent.remove(id); out += PairProtocol.del(id) }
        return out
    }

    /** 新连上的对方：现有的全部发一遍 */
    @Synchronized
    fun snapshot(): List<String> = sent.values.toList()

    /** 换了语言：大字小字要对调，下一次 [update] 全部重发 */
    @Synchronized
    fun reset() = sent.clear()

    /** 开双机之前就有的气泡 id（不发、也不算进诊断） */
    val skipped: Set<Long> @Synchronized get() = before.toSet()

    /** 结束双机：连“之前的”记录也清掉 */
    @Synchronized
    fun forget() { sent.clear(); before.clear() }
}
