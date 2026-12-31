package com.offlinetranslator.app.core

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 汇率（用户 12-31：“价格应该加上货币”，译文价格后附“约合人民币”）。
 * 离线用内置的参考汇率；联网时最多每天在后台查一次最新汇率存下（普通 GET，不带任何用户内容、设备信息）。
 * 数值都是“1 元人民币 = 多少该货币”。
 */
object FxRates {
    /** 内置参考汇率（2026 年底的大致水平；联网后自动换成当天的） */
    val BUILT_IN: Map<String, Double> = mapOf(
        "USD" to 0.140, "EUR" to 0.120, "GBP" to 0.104, "JPY" to 21.0, "KRW" to 195.0, "THB" to 4.6,
        "VND" to 3600.0, "LAK" to 3000.0, "MYR" to 0.60, "IDR" to 2300.0, "PHP" to 8.1, "INR" to 12.2,
        "RUB" to 11.5, "AED" to 0.515, "SAR" to 0.525, "TRY" to 5.8, "HKD" to 1.09, "TWD" to 4.4,
        "SGD" to 0.18, "AUD" to 0.21, "CAD" to 0.19, "CHF" to 0.112, "KHR" to 560.0, "MMK" to 295.0,
        "BDT" to 17.0, "PKR" to 39.0, "BRL" to 0.77, "MXN" to 2.6, "EGP" to 6.9,
    )

    /** 两个免费、不要密钥的汇率源，第一个不通就试第二个 */
    private val SOURCES = listOf(
        "https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1/currencies/cny.json",
        "https://open.er-api.com/v6/latest/CNY",
    )
    const val INTERVAL_MS = 24L * 3600 * 1000
    private const val PREFS = "fx"

    @Volatile private var live: Map<String, Double> = emptyMap()
    /** “价格附约合人民币”开关（设置→翻译，默认开） */
    @Volatile var enabled: Boolean = true

    /** 1 元人民币 = 多少 [code]；不认识的货币返回 null */
    fun perCny(code: String): Double? = (live[code] ?: BUILT_IN[code])?.takeIf { it > 0 }

    /** [amount] 个 [code] 约合多少元人民币 */
    fun toCny(amount: Double, code: String): Double? = perCny(code)?.let { amount / it }

    /** 启动时读上次存下的汇率 */
    fun load(context: Context) {
        val s = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("rates", null) ?: return
        live = runCatching { parseStored(s) }.getOrDefault(emptyMap())
    }

    internal fun parseStored(s: String): Map<String, Double> {
        val o = org.json.JSONObject(s)
        return o.keys().asSequence().associateWith { o.getDouble(it) }.filterValues { it > 0 }
    }

    /** 两种源的格式：{"cny":{"usd":0.14,…}} 或 {"rates":{"USD":0.14,…}}；只留认识的货币，太离谱的（和内置差 5 倍以上）不要 */
    internal fun parseOnline(json: String): Map<String, Double> {
        val o = org.json.JSONObject(json)
        val r = o.optJSONObject("cny") ?: o.optJSONObject("rates") ?: return emptyMap()
        val out = HashMap<String, Double>()
        for (code in BUILT_IN.keys) {
            val v = r.optDouble(code.lowercase(), Double.NaN).takeIf { !it.isNaN() } ?: r.optDouble(code, Double.NaN)
            if (v.isNaN() || v <= 0) continue
            val ref = BUILT_IN.getValue(code)
            if (v / ref in 0.2..5.0) out[code] = v
        }
        return out
    }

    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).followRedirects(true).build()
    }

    /** 有网且离上次满一天就在当前（后台）线程查一次；任何失败都静默，照常用已有的 */
    fun refreshInBackground(context: Context) {
        if (!enabled) return
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - p.getLong("last", 0L) < INTERVAL_MS) return
        if (!Network.isOnline(context)) return
        for (url in SOURCES) {
            val got = runCatching {
                http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    if (!r.isSuccessful) null else r.body?.string()?.takeIf { it.length < 200_000 }?.let { parseOnline(it) }
                }
            }.getOrNull()
            if (got != null && got.size >= 10) {
                live = got
                p.edit().putLong("last", now).putString("rates", org.json.JSONObject(got as Map<*, *>).toString()).apply()
                return
            }
        }
    }
}
