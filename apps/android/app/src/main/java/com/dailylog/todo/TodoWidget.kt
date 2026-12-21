package com.dailylog.todo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.*
import androidx.glance.appwidget.*
import androidx.glance.appwidget.action.*
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.layout.*
import androidx.glance.text.*
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

// Keep the receiver component stable so existing home-screen widgets survive an APK upgrade.
class TodoWidget : GlanceAppWidget() {
 override val sizeMode = SizeMode.Exact
 override suspend fun provideGlance(context: Context, id: GlanceId) {
  val repository = TodoRepository(context)
  fun snapshot(raw: JSONObject) = widgetSnapshot(raw, TimetableStore.plan(context), Calendar.getInstance())
  val raw = try { repository.read() }
   catch (e: CancellationException) { throw e } catch (_: Exception) { JSONObject() }
  val initial = snapshot(raw)
  TimetableWidgetClock.schedule(context)
  provideContent {
   // Re-render immediately for local check changes; the clock updates independently.
   // Boundary alarms and SyncWorker refresh widgets even when this session is inactive.
   val updates = remember {
    repository.observe().catch { emit(JSONObject()) }.combine(flow {
     while (true) { emit(Unit); delay(10_000) }
    }) { state, _ -> snapshot(state) }
   }
   val state by updates.collectAsState(initial)
   Content(state)
  }
 }

 @Composable private fun Content(state: WidgetSnapshot) {
  val compact = LocalSize.current.width < 240.dp || LocalSize.current.height < 170.dp
  val ink = ColorProvider(Color(0xFF292524))
  val muted = ColorProvider(Color(0xFF78716C))
  val accent = ColorProvider(Color(0xFF0F766E))
  val chartSize = if (compact) 64.dp else if (LocalSize.current.width >= 300.dp) 92.dp else 76.dp
  Column(GlanceModifier.fillMaxSize().background(Color(0xFFF5F5F4)).cornerRadius(20.dp).padding(if (compact) 8.dp else 12.dp)) {
   Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(if (state.loggedIn) "시간표 · " + state.dayLabel else "오늘의 시간표", GlanceModifier.defaultWeight().clickable(actionStartActivity<MainActivity>()),
     style = TextStyle(fontSize = if (compact) 14.sp else 17.sp, fontWeight = FontWeight.Bold, color = ink), maxLines = 1)
    Box(GlanceModifier.size(32.dp).cornerRadius(9.dp).background(Color(0xFFE7E5E4)).clickable(actionRunCallback<RefreshAction>()), contentAlignment = Alignment.Center) {
     Image(ImageProvider(R.drawable.ic_refresh), "시간표 및 할 일 새로고침", GlanceModifier.size(18.dp))
    }
   }
   if (!state.loggedIn) {
    Text("앱에서 로그인해 주세요.", GlanceModifier.fillMaxWidth().padding(top = 8.dp).clickable(actionStartActivity<MainActivity>()), style = TextStyle(fontSize = 13.sp, color = muted))
   } else {
    // A single collection uses all remaining widget height. The hero, every schedule,
    // and every todo (including children) are reachable on even a small widget.
    LazyColumn(GlanceModifier.fillMaxWidth().defaultWeight()) {
     item {
      val current = state.entries.firstOrNull { state.minute in it.start until it.end }
      Row(GlanceModifier.fillMaxWidth().padding(vertical = 4.dp).clickable(actionStartActivity<MainActivity>()), verticalAlignment = Alignment.CenterVertically) {
       val dial = remember(state.entries, state.minute, compact) { renderWidgetDial(state.entries, state.minute, !compact) }
       Image(ImageProvider(dial), "24시간 원형 그래프, 현재 시각 " + minuteLabel(state.minute), GlanceModifier.size(chartSize))
       Spacer(GlanceModifier.width(8.dp))
       Column(GlanceModifier.defaultWeight()) {
        Text(if (current == null) "현재" else "진행 중", style = TextStyle(fontSize = 10.sp, color = accent, fontWeight = FontWeight.Bold), maxLines = 1)
        Text(current?.title ?: if (state.entries.isEmpty()) "등록된 일정이 없어요" else "비어 있는 시간", style = TextStyle(fontSize = if (compact) 12.sp else 15.sp, fontWeight = FontWeight.Bold, color = ink), maxLines = 2)
        if (current != null) {
         Text(current.range, style = TextStyle(fontSize = 11.sp, color = muted), maxLines = 1)
         if (!compact) Text("종료까지 ${current.end - state.minute}분", style = TextStyle(fontSize = 11.sp, color = muted), maxLines = 1)
        }
       }
      }
     }
     val upcoming = remainingWidgetEntries(state.entries, state.minute, state.tomorrowEntries)
     item {
      Text("예정된 일정", GlanceModifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp), style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = muted), maxLines = 1)
     }
     if (upcoming.isEmpty()) item {
      Text("예정된 일정이 없어요.", GlanceModifier.fillMaxWidth().padding(vertical = 6.dp), style = TextStyle(fontSize = 12.sp, color = muted))
     }
     items(upcoming.size) { index ->
      val next = upcoming[index]
      Row(GlanceModifier.fillMaxWidth().padding(vertical = 5.dp).clickable(actionStartActivity<MainActivity>()), verticalAlignment = Alignment.CenterVertically) {
       Box(GlanceModifier.size(8.dp).cornerRadius(4.dp).background(Color(next.entry.colorInt))) {}
       Spacer(GlanceModifier.width(6.dp))
       Text((if (next.tomorrow) "내일 " else "") + minuteLabel(next.entry.start), style = TextStyle(fontSize = 11.sp, color = muted), maxLines = 1)
       Spacer(GlanceModifier.width(8.dp))
       Text(next.entry.title, GlanceModifier.defaultWeight(), style = TextStyle(fontSize = if (compact) 12.sp else 13.sp, color = ink, fontWeight = FontWeight.Normal), maxLines = 2)
      }
     }
     item {
      Column(GlanceModifier.fillMaxWidth().padding(top = 8.dp)) {
       Box(GlanceModifier.fillMaxWidth().height(1.dp).background(Color(0xFFE7E5E4))) {}
       Row(GlanceModifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("오늘의 할 일", GlanceModifier.defaultWeight(), style = TextStyle(fontSize = if (compact) 13.sp else 15.sp, fontWeight = FontWeight.Bold, color = ink), maxLines = 1)
        if (state.todoLoaded) {
         Text("${state.doneCount}/${state.todoCount}", style = TextStyle(fontSize = 11.sp, color = muted), maxLines = 1)
         Spacer(GlanceModifier.width(6.dp))
         Box(GlanceModifier.size(32.dp).cornerRadius(8.dp).background(Color(0xFFE7E5E4)).clickable(actionRunCallback<ResetChecksAction>()), contentAlignment = Alignment.Center) {
          Image(ImageProvider(R.drawable.ic_reset_checks), "전체 체크 해제", GlanceModifier.size(18.dp))
         }
        }
       }
      }
     }
     if (!state.todoLoaded || state.todoCount == 0) item {
      Text(if (state.todoLoaded) "오늘의 할 일이 없어요." else "새로고침하여 할 일을 불러오세요.", GlanceModifier.fillMaxWidth().padding(vertical = 6.dp), style = TextStyle(fontSize = 12.sp, color = muted))
     }
     items(state.todos.size) { index ->
      val row = state.todos[index]
      if (row.section) {
       Text(row.text, GlanceModifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp), style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = muted), maxLines = 2)
      } else {
       Row(GlanceModifier.fillMaxWidth().clickable(actionRunCallback<CompleteAction>(actionParametersOf(ItemId to row.id, ParentId to row.parentId))).padding(start = if (row.parentId != 0L) 18.dp else 0.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(GlanceModifier.size(32.dp), contentAlignment = Alignment.Center) {
         Image(ImageProvider(if (row.done) R.drawable.ic_checked else R.drawable.ic_unchecked), row.text + if (row.done) " · 완료 취소" else " · 완료하기", GlanceModifier.size(if (row.parentId == 0L) 20.dp else 18.dp))
        }
        Text(row.text, GlanceModifier.defaultWeight(), style = TextStyle(fontSize = if (compact || row.parentId != 0L) 12.sp else 14.sp, color = if (row.done) muted else ink), maxLines = 2)
       }
      }
     }
    }
   }
  }
 }
}

internal data class WidgetTodoRow(val id: Long, val parentId: Long, val text: String, val done: Boolean, val section: Boolean)
internal data class WidgetSnapshot(val loggedIn: Boolean, val entries: List<WidgetEntry>, val minute: Int, val todos: List<WidgetTodoRow>, val todoLoaded: Boolean, val dayLabel: String = "", val tomorrowEntries: List<WidgetEntry> = entries) {
 val todoCount get() = todos.count { !it.section && it.parentId == 0L }
 val doneCount get() = todos.count { !it.section && it.parentId == 0L && it.done }
}
internal fun widgetSnapshot(raw: JSONObject, timetable: JSONArray, minute: Int): WidgetSnapshot {
 val loggedIn = raw.optString("refreshToken").isNotEmpty()
 val todos = if (!loggedIn) emptyList() else todoDisplayRows(raw).map { row ->
  WidgetTodoRow(row.item.getLong("id"), row.parentId ?: 0L, row.item.optString("text"), row.item.optBoolean("isDone"), row.item.optString("type") == "section")
 }
 return WidgetSnapshot(loggedIn, if (loggedIn) widgetEntries(timetable) else emptyList(), minute, todos,
  loggedIn && raw.optJSONObject("snapshot")?.optJSONArray("todayList") != null)
}
internal fun widgetSnapshot(raw: JSONObject, plan: TimetablePlan, date: Calendar): WidgetSnapshot {
 val snapshot = widgetSnapshot(raw, plan.entries(date), localMinute(date))
 return snapshot.copy(dayLabel = plan.type(date).label,
  tomorrowEntries = if (snapshot.loggedIn) widgetEntries(plan.entries(tomorrow(date))) else emptyList())
}
internal data class WidgetEntry(val title: String, val start: Int, val end: Int, val color: String) {
 val range get() = minuteLabel(start) + "–" + minuteLabel(end)
 val colorInt get() = runCatching { android.graphics.Color.parseColor(color) }.getOrDefault(0xFF64748B.toInt())
}
internal data class UpcomingEntry(val entry: WidgetEntry, val tomorrow: Boolean)
internal fun localMinute(calendar: Calendar = Calendar.getInstance()) = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
internal fun minuteLabel(minute: Int) = String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)
internal fun parseWidgetMinute(value: String): Int? {
 if (value == "24:00") return 1440
 if (!Regex("^([01][0-9]|2[0-3]):[0-5][0-9]$").matches(value)) return null
 return value.substring(0, 2).toInt() * 60 + value.substring(3).toInt()
}
internal fun widgetEntries(entries: JSONArray): List<WidgetEntry> = (0 until entries.length()).mapNotNull { i ->
 val item = entries.optJSONObject(i) ?: return@mapNotNull null
 val start = parseWidgetMinute(item.optString("start")) ?: return@mapNotNull null
 val end = parseWidgetMinute(item.optString("end")) ?: return@mapNotNull null
 val title = item.optString("title").trim()
 if (start >= end || title.isEmpty()) return@mapNotNull null
 WidgetEntry(title, start, end, item.optString("color"))
}.sortedBy { it.start }
internal fun upcomingEntries(entries: List<WidgetEntry>, minute: Int): List<UpcomingEntry> =
 entries.filter { it.start > minute }.map { UpcomingEntry(it, false) } +
 entries.filter { it.start <= minute }.map { UpcomingEntry(it, true) }

/** All remaining entries today, or the first entry tomorrow when today's schedule is over. */
internal fun remainingWidgetEntries(entries: List<WidgetEntry>, minute: Int, tomorrowEntries: List<WidgetEntry> = entries): List<UpcomingEntry> {
 val remaining = entries.filter { it.start > minute }.map { UpcomingEntry(it, false) }
 return remaining.ifEmpty { tomorrowEntries.firstOrNull()?.let { listOf(UpcomingEntry(it, true)) } ?: emptyList() }
}

/** Bitmap is supported by RemoteViews/Glance and does not require a custom launcher view. */
internal fun renderWidgetDial(entries: List<WidgetEntry>, minute: Int, showHours: Boolean): Bitmap {
 val size = 360
 val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
 val canvas = Canvas(bitmap)
 val p = Paint(Paint.ANTI_ALIAS_FLAG)
 val center = size / 2f
 val radius = if (showHours) 119f else 140f
 val thickness = if (showHours) 42f else 52f
 val arc = RectF(center-radius, center-radius, center+radius, center+radius)
 p.style = Paint.Style.STROKE; p.strokeWidth = thickness; p.strokeCap = Paint.Cap.BUTT
 p.color = 0xFFE7E5E4.toInt(); canvas.drawCircle(center, center, radius, p)
 entries.forEach { entry ->
  p.color = entry.colorInt
  canvas.drawArc(arc, -90f + entry.start / 4f, (entry.end-entry.start) / 4f, false, p)
 }
 p.style = Paint.Style.FILL
 // Current time pointer overlays the ring, independent of whether a reminder is enabled.
 val angle = Math.toRadians(minute / 4.0 - 90.0)
 val x = center + radius * cos(angle).toFloat()
 val y = center + radius * sin(angle).toFloat()
 p.color = android.graphics.Color.WHITE; canvas.drawCircle(x, y, 12f, p)
 p.color = 0xFF292524.toInt(); canvas.drawCircle(x, y, 8f, p)
 p.textAlign = Paint.Align.CENTER; p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
 p.textSize = if (showHours) 47f else 56f
 canvas.drawText(minuteLabel(minute), center, center + 8f, p)
 p.typeface = Typeface.DEFAULT; p.textSize = 26f; p.color = 0xFF78716C.toInt()
 canvas.drawText("현재", center, center + 43f, p)
 if (showHours) {
  p.textSize = 26f; p.color = 0xFF57534E.toInt()
  canvas.drawText("00", center, 29f, p)
  canvas.drawText("06", 338f, center+9f, p)
  canvas.drawText("12", center, 353f, p)
  canvas.drawText("18", 22f, center+9f, p)
 }
 return bitmap
}

class TodoWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = TodoWidget() }
class RefreshAction : ActionCallback {
 override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
  SyncWorker.enqueue(context)
  TodoWidget().updateAll(context)
 }
}

val ItemId = ActionParameters.Key<Long>("itemId")
val ParentId = ActionParameters.Key<Long>("parentId")
private suspend fun performLocalCheck(context: Context, block: suspend () -> Unit) {
 try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) {
  kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
   android.widget.Toast.makeText(context, e.message ?: "앱에서 할 일 목록을 확인해 주세요.", android.widget.Toast.LENGTH_SHORT).show()
  }
 }
 TodoWidget().updateAll(context)
}
class CompleteAction : ActionCallback {
 override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
  val id = parameters[ItemId] ?: return
  performLocalCheck(context) { TodoRepository(context).toggle(id, parameters[ParentId] ?: 0L) }
 }
}
class ResetChecksAction : ActionCallback {
 override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
  performLocalCheck(context) { TodoRepository(context).resetChecks() }
 }
}
