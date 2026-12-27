package com.offlinetranslator.app.history

import com.offlinetranslator.app.i18n.tr
import com.offlinetranslator.app.core.Side
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** 对话记录里用到的日期、时间文字（纯函数，时区可注入，便于测试）。 */
object HistoryFormat {
    private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)
    private val DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA)
    private val WEEKDAYS get() = arrayOf(tr("周一"), tr("周二"), tr("周三"), tr("周四"), tr("周五"), tr("周六"), tr("周日"))

    fun localDate(ts: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(ts).atZone(zone).toLocalDate()

    /** 分组标题：今天 / 昨天 / 12月10日 周四 / 2025年12月10日 */
    fun dayLabel(ts: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val d = localDate(ts, zone)
        val today = localDate(now, zone)
        return when (ChronoUnit.DAYS.between(d, today)) {
            0L -> tr("今天")
            1L -> tr("昨天")
            else -> if (d.year == today.year) {
                tr("{0}月{1}日 {2}", d.monthValue, d.dayOfMonth, WEEKDAYS[d.dayOfWeek.value - 1])
            } else {
                tr("{0}年{1}月{2}日", d.year, d.monthValue, d.dayOfMonth)
            }
        }
    }

    fun time(ts: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(ts).atZone(zone).format(TIME)

    fun dateTime(ts: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(ts).atZone(zone).format(DATE_TIME)

    /** 时间段：同一天显示 14:02–14:35，跨天显示完整日期 */
    fun timeRange(start: Long, end: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        when {
            end <= start || time(start, zone) == time(end, zone) && localDate(start, zone) == localDate(end, zone) -> time(start, zone)
            localDate(start, zone) == localDate(end, zone) -> "${time(start, zone)}–${time(end, zone)}"
            else -> "${dateTime(start, zone)} – ${dateTime(end, zone)}"
        }

    fun sideLabel(side: Side): String = if (side == Side.ME) tr("我") else tr("对方")

    /** 按日期分组，保持传入顺序（列表本身已是新的在前） */
    fun <T> groupByDay(items: List<T>, now: Long, zone: ZoneId = ZoneId.systemDefault(), timeOf: (T) -> Long): List<Pair<String, List<T>>> {
        val out = ArrayList<Pair<String, MutableList<T>>>()
        var lastDate: LocalDate? = null
        for (item in items) {
            val ts = timeOf(item)
            val d = localDate(ts, zone)
            if (d != lastDate) {
                out += dayLabel(ts, now, zone) to mutableListOf()
                lastDate = d
            }
            out.last().second += item
        }
        return out
    }
}
