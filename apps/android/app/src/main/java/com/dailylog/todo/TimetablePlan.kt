package com.dailylog.todo

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.Calendar
import java.util.Locale

internal enum class TimetableDay(val key: String, val label: String) {
 WEEKDAY("weekday", "평일"), HOLIDAY("holiday", "휴일")
}

internal fun dateKey(date: Calendar): String = String.format(
 Locale.ROOT, "%04d-%02d-%02d", date.get(Calendar.YEAR), date.get(Calendar.MONTH) + 1, date.get(Calendar.DAY_OF_MONTH)
)

internal fun tomorrow(date: Calendar): Calendar = (date.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }

private fun JSONArray.dateSet(): Set<String> = (0 until length()).mapNotNull { i ->
 val date = optString(i)
 date.takeIf { runCatching { LocalDate.parse(it).toString() == it }.getOrDefault(false) }
}.toSet()

/** API and offline snapshot use the same fields. Old cached entries become weekdays only. */
internal data class TimetablePlan(
 val weekday: JSONArray = JSONArray(),
 val holiday: JSONArray = JSONArray(),
 val holidays: Set<String> = emptySet(),
 val overrides: Set<String> = emptySet(),
 val holidayYears: Set<Int> = emptySet(),
) {
 fun type(date: Calendar): TimetableDay = if (
  date.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY ||
  date.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY ||
  dateKey(date) in holidays || dateKey(date) in overrides
 ) TimetableDay.HOLIDAY else TimetableDay.WEEKDAY
 fun entries(type: TimetableDay): JSONArray = if (type == TimetableDay.HOLIDAY) holiday else weekday
 fun entries(date: Calendar): JSONArray = entries(type(date))
 fun calendarKnown(date: Calendar): Boolean = date.get(Calendar.YEAR) in holidayYears

 companion object {
  fun fromJson(json: JSONObject): TimetablePlan = TimetablePlan(
   json.optJSONArray("entries") ?: JSONArray(),
   json.optJSONArray("holidayEntries") ?: JSONArray(),
   (json.optJSONArray("holidayDates") ?: JSONArray()).dateSet(),
   (json.optJSONArray("holidayOverrides") ?: JSONArray()).dateSet(),
   (json.optJSONArray("holidayYears") ?: JSONArray()).let { years ->
    (0 until years.length()).map { years.optInt(it) }.filter { it > 0 }.toSet()
   }
  )
 }
}

/** Next eligible occurrence, not simply tomorrow. Manual holidays may span many days. */
internal fun nextTimetableAlarm(plan: TimetablePlan, type: TimetableDay, start: String, now: Calendar): Calendar? {
 val minute = parseWidgetMinute(start)?.takeIf { it < 1440 } ?: return null
 val candidate = (now.clone() as Calendar).apply {
  set(Calendar.HOUR_OF_DAY, minute / 60); set(Calendar.MINUTE, minute % 60)
  set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
 }
 repeat(740) {
  if (candidate.timeInMillis > now.timeInMillis && plan.type(candidate) == type) return candidate
  candidate.add(Calendar.DAY_OF_YEAR, 1)
  candidate.set(Calendar.HOUR_OF_DAY, minute / 60); candidate.set(Calendar.MINUTE, minute % 60)
 }
 return null
}

/** Avoid delivering a delayed or stale alarm for the wrong date/type or an edited entry. */
internal fun matchingTimetableAlarm(plan: TimetablePlan, alarmId: String, scheduledDate: String?, scheduledStart: String?, now: Calendar): JSONObject? {
 val type = plan.type(now)
 if (scheduledDate != dateKey(now) || !alarmId.startsWith(type.key + ":")) return null
 val id = alarmId.substringAfter(':')
 val entries = plan.entries(type)
 return (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }.firstOrNull {
  it.optString("id") == id && it.optBoolean("notify") && it.optString("start") == scheduledStart &&
   (parseWidgetMinute(it.optString("start")) ?: Int.MAX_VALUE) <= localMinute(now) &&
   localMinute(now) < (parseWidgetMinute(it.optString("end")) ?: 0)
 }
}
