package com.dailylog.todo

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class TimetablePlanTest {
 private fun date(day: Int, hour: Int = 0, min: Int = 0) = Calendar.getInstance(TimeZone.getTimeZone("Asia/Seoul")).apply {
  clear(); set(2026, Calendar.DECEMBER, day, hour, min, 0)
 }
 private val weekday = JSONArray("""[{"id":"same","title":"업무","start":"09:00","end":"10:00","color":"#38bdf8","notify":true}]""")
 private val holiday = JSONArray("""[{"id":"same","title":"휴식","start":"10:00","end":"11:00","color":"#34d399","notify":true}]""")
 private val plan = TimetablePlan(weekday, holiday, setOf("2026-12-25"), setOf("2026-12-28"), setOf(2026))

 @Test fun selectsWeekendOfficialAndManualHolidays() {
  assertEquals(TimetableDay.WEEKDAY, plan.type(date(24)))
  for (day in 25..28) assertEquals(TimetableDay.HOLIDAY, plan.type(date(day)))
  assertEquals(TimetableDay.WEEKDAY, plan.type(date(29)))
  assertEquals("휴식", plan.entries(date(25)).getJSONObject(0).getString("title"))
  assertTrue(plan.calendarKnown(date(25)))
 }
 @Test fun alarmsSkipHolidayAndWeekendForWeekdayAndFindHolidayAfterWorkday() {
  assertEquals(date(29, 9).timeInMillis, nextTimetableAlarm(plan, TimetableDay.WEEKDAY, "09:00", date(24, 10))?.timeInMillis)
  assertEquals(date(25, 10).timeInMillis, nextTimetableAlarm(plan, TimetableDay.HOLIDAY, "10:00", date(24, 10))?.timeInMillis)
  assertEquals(date(26, 10).timeInMillis, nextTimetableAlarm(plan, TimetableDay.HOLIDAY, "10:00", date(25, 10))?.timeInMillis)
 }
 @Test fun rejectsStaleAlarmEvenIfTwoTemplatesShareEntryId() {
  assertNull(matchingTimetableAlarm(plan, "weekday:same", "2026-12-25", "09:00", date(25, 9)))
  assertNull(matchingTimetableAlarm(plan, "holiday:same", "2026-12-24", "10:00", date(25, 10)))
  assertNull(matchingTimetableAlarm(plan, "holiday:same", "2026-12-25", "09:00", date(25, 10)))
  assertNull(matchingTimetableAlarm(plan, "holiday:same", "2026-12-25", "10:00", date(25, 11)))
  assertEquals("휴식", matchingTimetableAlarm(plan, "holiday:same", "2026-12-25", "10:00", date(25, 10))?.optString("title"))
 }
 @Test fun widgetUsesTomorrowsActualPlanAndRefreshesAtMidnightEvenWhenTodayEmpty() {
  val raw = JSONObject().put("refreshToken", "session")
  val thursday = widgetSnapshot(raw, plan, date(24, 23))
  assertEquals("평일", thursday.dayLabel)
  assertEquals("휴식", remainingWidgetEntries(thursday.entries, thursday.minute, thursday.tomorrowEntries).single().entry.title)
  val blank = TimetablePlan(weekday = weekday, holidays = setOf("2026-12-25"))
  assertEquals(date(26).timeInMillis, nextPlanWidgetBoundary(blank, date(25, 12)))
  val emptyHoliday = widgetSnapshot(raw, blank, date(24, 23))
  assertTrue(remainingWidgetEntries(emptyHoliday.entries, emptyHoliday.minute, emptyHoliday.tomorrowEntries).isEmpty())
  val afterWeekend = widgetSnapshot(raw, blank, date(27, 23))
  assertEquals("업무", remainingWidgetEntries(afterWeekend.entries, afterWeekend.minute, afterWeekend.tomorrowEntries).single().entry.title)
 }
 @Test fun snapshotRestoresBothTemplatesWithoutNetwork() {
  val serialized = JSONObject().put("entries", weekday).put("holidayEntries", holiday)
   .put("holidayDates", JSONArray().put("2026-12-25")).put("holidayOverrides", JSONArray().put("2026-12-28"))
   .put("holidayYears", JSONArray().put(2026))
  val restored = TimetablePlan.fromJson(JSONObject(serialized.toString()))
  assertEquals(TimetableDay.HOLIDAY, restored.type(date(28)))
  assertEquals("휴식", restored.entries(date(25)).getJSONObject(0).optString("title"))
 }
}
