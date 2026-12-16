package com.dailylog.todo

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class TimetableWidgetTest {
 private val entries = widgetEntries(JSONArray("""[
  {"title":"업무","start":"09:00","end":"12:00","color":"#38bdf8","notify":false},
  {"title":"수면","start":"23:00","end":"24:00","color":"#64748b"},
  {"title":"아침","start":"07:00","end":"08:00","color":"#34d399"},
  {"title":"invalid","start":"09:99","end":"10:00"},
  {"title":"invalid","start":"24:00","end":"24:00"}
 ]"""))
 private fun time(hour: Int, minute: Int) = Calendar.getInstance(TimeZone.getTimeZone("Asia/Seoul")).apply {
  clear(); set(2026, Calendar.DECEMBER, 6, hour, minute, 0)
 }
 @Test fun sortsEntriesAndRejectsMalformedTimes() {
  assertEquals(listOf("아침", "업무", "수면"), entries.map { it.title })
  assertEquals("23:00–24:00", entries.last().range)
  assertNull(parseWidgetMinute("09:99"))
 }
 @Test fun currentEntryAndUpcomingRespectExactBoundaries() {
  assertEquals("업무", entries.firstOrNull { 540 in it.start until it.end }?.title)
  assertNull(entries.firstOrNull { 720 in it.start until it.end })
  assertEquals("수면", upcomingEntries(entries, 540).first().entry.title)
  assertTrue(upcomingEntries(entries, 1380).first().tomorrow)
  assertEquals("아침", upcomingEntries(entries, 1380).first().entry.title)
 }
 @Test fun boundaryRefreshIncludesSilentEntriesAndMidnight() {
  assertEquals(time(9, 0).timeInMillis, nextWidgetBoundary(entries, time(8, 0)))
  assertEquals(time(12, 0).timeInMillis, nextWidgetBoundary(entries, time(9, 0)))
  val tomorrow = time(0, 0).apply { add(Calendar.DAY_OF_YEAR, 1) }
  assertEquals(tomorrow.timeInMillis, nextWidgetBoundary(entries, time(23, 30)))
  assertNull(nextWidgetBoundary(emptyList(), time(10, 0)))
 }
 @Test fun scrollableScheduleIncludesEveryRemainingTodayEntry() {
  val many = (1..12).map { WidgetEntry("일정 $it", it * 60, it * 60 + 30, "#64748b") }
  val remaining = remainingWidgetEntries(many, 6 * 60)
  assertEquals((7..12).map { "일정 $it" }, remaining.map { it.entry.title })
  assertTrue(remaining.none { it.tomorrow })
  val nextDay = remainingWidgetEntries(many, 23 * 60)
  assertEquals(listOf(UpcomingEntry(many.first(), true)), nextDay)
  assertTrue(remainingWidgetEntries(emptyList(), 0).isEmpty())
 }
 @Test fun widgetIncludesSectionsAndEveryTodoAndChildInOrder() {
  val list = JSONArray().put(JSONObject().put("id", 1).put("type", "section").put("text", "공부"))
  for (id in 2..15) list.put(JSONObject().put("id", id).put("text", "할 일 $id").put("isDone", id == 2))
  list.getJSONObject(1).put("children", JSONArray().put(JSONObject().put("id", 100).put("text", "하위 항목").put("isDone", false)))
  val raw = JSONObject().put("refreshToken", "session").put("snapshot", JSONObject().put("todayList", list))
  val snapshot = widgetSnapshot(raw, JSONArray(), 540)
  assertTrue(snapshot.todoLoaded)
  assertEquals(16, snapshot.todos.size)
  assertTrue(snapshot.todos.first().section)
  assertEquals(WidgetTodoRow(100, 2, "하위 항목", false, false), snapshot.todos[2])
  assertEquals(15L, snapshot.todos.last().id)
  assertEquals(14, snapshot.todoCount)
  assertEquals(1, snapshot.doneCount)
  raw.remove("refreshToken")
  val loggedOut = widgetSnapshot(raw, JSONArray(), 540)
  assertFalse(loggedOut.todoLoaded)
  assertTrue(loggedOut.todos.isEmpty())
  assertTrue(loggedOut.entries.isEmpty())
 }

}
