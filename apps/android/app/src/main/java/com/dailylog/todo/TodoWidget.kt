package com.dailylog.todo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.*
import androidx.glance.appwidget.*
import androidx.glance.appwidget.action.*
import androidx.glance.layout.*
import androidx.glance.text.*
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONArray
import java.util.Calendar
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

// Keep the receiver component stable so existing home-screen widgets survive an APK upgrade.
class TodoWidget : GlanceAppWidget() {
 override val sizeMode = SizeMode.Responsive(setOf(
  DpSize(180.dp, 120.dp), DpSize(240.dp, 170.dp), DpSize(300.dp, 260.dp), DpSize(360.dp, 340.dp)
 ))
 override suspend fun provideGlance(context: Context, id: GlanceId) {
  val repository = TodoRepository(context)
  suspend fun snapshot(): WidgetSnapshot {
   val loggedIn = try { repository.read().optString("refreshToken").isNotEmpty() }
    catch (e: CancellationException) { throw e } catch (_: Exception) { false }
   return WidgetSnapshot(loggedIn, if (loggedIn) widgetEntries(TimetableStore.read(context)) else emptyList(), localMinute())
  }
  val initial = snapshot()
  TimetableWidgetClock.schedule(context)
  provideContent {
   var state by remember { mutableStateOf(initial) }
   // Glance sessions are short-lived. Poll only while a session is alive;
   // the separate boundary alarm also wakes an inactive widget without network access.
   LaunchedEffect(Unit) {
    while (true) { state = snapshot(); delay(10_000) }
   }
   Content(state)
  }
 }

 @Composable private fun Content(state: WidgetSnapshot) {
  val compact = LocalSize.current.width < 240.dp || LocalSize.current.height < 170.dp
  val expanded = LocalSize.current.width >= 300.dp && LocalSize.current.height >= 260.dp
  val ink = ColorProvider(Color(0xFF292524))
  val muted = ColorProvider(Color(0xFF78716C))
  val accent = ColorProvider(Color(0xFF0F766E))
  val current = state.entries.firstOrNull { state.minute in it.start until it.end }
  val upcoming = upcomingEntries(state.entries, state.minute)
  val chartSize = if (compact) 64.dp else if (expanded) 112.dp else 100.dp
  Column(GlanceModifier.fillMaxSize().background(Color(0xFFF5F5F4)).cornerRadius(20.dp).padding(if (compact) 8.dp else 12.dp)) {
   Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text("오늘의 시간표", GlanceModifier.defaultWeight().clickable(actionStartActivity<MainActivity>()),
     style = TextStyle(fontSize = if (compact) 13.sp else 17.sp, fontWeight = FontWeight.Bold, color = ink), maxLines = 1)
    Box(GlanceModifier.size(32.dp).cornerRadius(9.dp).background(Color(0xFFE7E5E4)).clickable(actionRunCallback<RefreshAction>()), contentAlignment = Alignment.Center) {
     Image(ImageProvider(R.drawable.ic_refresh), "시간표 새로고침", GlanceModifier.size(18.dp))
    }
   }
   Spacer(GlanceModifier.height(4.dp))
   if (!state.loggedIn) {
    Text("앱에서 로그인해 주세요.", GlanceModifier.fillMaxWidth().padding(top = 8.dp).clickable(actionStartActivity<MainActivity>()), style = TextStyle(fontSize = 13.sp, color = muted))
   } else if (state.entries.isEmpty()) {
    Row(GlanceModifier.fillMaxWidth().clickable(actionStartActivity<MainActivity>()), verticalAlignment = Alignment.CenterVertically) {
     Image(ImageProvider(renderWidgetDial(emptyList(), state.minute, !compact)), "비어 있는 24시간 시간표", GlanceModifier.size(chartSize))
     Spacer(GlanceModifier.width(8.dp))
     Text("등록된 일정이 없어요. 웹에서 시간표를 추가해 주세요.", GlanceModifier.defaultWeight(), style = TextStyle(fontSize = 12.sp, color = muted), maxLines = 3)
    }
   } else {
    Row(GlanceModifier.fillMaxWidth().clickable(actionStartActivity<MainActivity>()), verticalAlignment = Alignment.CenterVertically) {
     val dial = remember(state.entries, state.minute, compact) { renderWidgetDial(state.entries, state.minute, !compact) }
     Image(ImageProvider(dial), "24시간 원형 그래프, 현재 시각 " + minuteLabel(state.minute), GlanceModifier.size(chartSize))
     Spacer(GlanceModifier.width(if (compact) 6.dp else 10.dp))
     Column(GlanceModifier.defaultWeight()) {
      Text(if (current == null) "현재" else "진행 중", style = TextStyle(fontSize = 10.sp, color = accent, fontWeight = FontWeight.Bold), maxLines = 1)
      Text(current?.title ?: "비어 있는 시간", style = TextStyle(fontSize = if (compact) 12.sp else 16.sp, fontWeight = FontWeight.Bold, color = ink), maxLines = if (compact) 1 else 2)
      if (current != null && !compact) Text(current.range, style = TextStyle(fontSize = 11.sp, color = muted), maxLines = 1)
      if (!expanded) {
       Spacer(GlanceModifier.height(if (compact) 2.dp else 8.dp))
       val next = upcoming.firstOrNull()
       if (next != null) {
        Text((if (next.tomorrow) "내일 " else "다음 ") + minuteLabel(next.entry.start), style = TextStyle(fontSize = 10.sp, color = muted), maxLines = 1)
        Text(next.entry.title, style = TextStyle(fontSize = if (compact) 12.sp else 14.sp, fontWeight = FontWeight.Bold, color = ink), maxLines = 1)
       }
      } else {
       Spacer(GlanceModifier.height(6.dp))
       Text(if (current != null) "종료까지 ${current.end - state.minute}분" else "다음 일정을 확인하세요", style = TextStyle(fontSize = 11.sp, color = muted), maxLines = 2)
      }
     }
    }
    if (expanded) {
     Spacer(GlanceModifier.height(8.dp))
     Text("예정된 일정", style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = muted), maxLines = 1)
     val limit = if (LocalSize.current.height >= 340.dp) 4 else 2
     for (next in upcoming.take(limit)) {
      Row(GlanceModifier.fillMaxWidth().height(28.dp).clickable(actionStartActivity<MainActivity>()), verticalAlignment = Alignment.CenterVertically) {
       Box(GlanceModifier.size(9.dp).cornerRadius(5.dp).background(Color(next.entry.colorInt))) {}
       Spacer(GlanceModifier.width(8.dp))
       Text((if (next.tomorrow) "내일 " else "") + minuteLabel(next.entry.start), style = TextStyle(fontSize = 11.sp, color = muted), maxLines = 1)
       Spacer(GlanceModifier.width(8.dp))
       Text(next.entry.title, GlanceModifier.defaultWeight(), style = TextStyle(fontSize = 13.sp, color = ink, fontWeight = FontWeight.Bold), maxLines = 1)
      }
     }
    }
   }
  }
 }
}

internal data class WidgetSnapshot(val loggedIn: Boolean, val entries: List<WidgetEntry>, val minute: Int)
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
