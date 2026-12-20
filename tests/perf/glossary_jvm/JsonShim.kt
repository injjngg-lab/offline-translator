// 电脑上跑 GlossaryBench 用：App 用安卓自带的 org.json，这里用 kotlinx.serialization 做一个同名的最小替身（只实现 TermGlossary.parse 用到的几个方法）
package org.json
import kotlinx.serialization.json.*
class JSONArray(val a: kotlinx.serialization.json.JsonArray) {
    fun length() = a.size
    fun getString(i: Int) = a[i].jsonPrimitive.content
    fun getJSONObject(i: Int) = JSONObject(a[i].jsonObject)
    fun getDouble(i: Int) = a[i].jsonPrimitive.double
}
class JSONObject(val o: kotlinx.serialization.json.JsonObject) {
    constructor(s: String) : this(Json.parseToJsonElement(s).jsonObject)
    fun optJSONObject(k: String) = (o[k] as? kotlinx.serialization.json.JsonObject)?.let { JSONObject(it) }
    fun getJSONObject(k: String) = JSONObject(o[k]!!.jsonObject)
    fun getJSONArray(k: String) = JSONArray(o[k]!!.jsonArray)
    fun getString(k: String) = o[k]!!.jsonPrimitive.content
    fun keys(): Iterator<String> = o.keys.iterator()
}
