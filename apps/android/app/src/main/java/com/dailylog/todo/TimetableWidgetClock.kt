package com.dailylog.todo

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

/** Widget clock refreshes at every start/end boundary, even for silent entries. */
object TimetableWidgetClock {
 const val ACTION = "com.dailylog.todo.TIMETABLE_WIDGET_BOUNDARY"
 @Synchronized fun schedule(context: Context) {
  val alarm = context.getSystemService(AlarmManager::class.java)
  val intent = Intent(context, TimetableWidgetClockReceiver::class.java).setAction(ACTION)
  val pending = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  val widgets = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, TodoWidgetReceiver::class.java))
  val target = nextPlanWidgetBoundary(TimetableStore.plan(context), Calendar.getInstance())
  if (widgets.isEmpty()) { alarm.cancel(pending); return }
  try {
   if (Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms()) alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pending)
   else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pending)
  } catch (_: SecurityException) { alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pending) }
 }
}

/** Always include midnight, even if today's holiday plan is empty. */
internal fun nextPlanWidgetBoundary(plan: TimetablePlan, now: Calendar): Long {
 val midnight = tomorrow(now).apply {
  set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
 }.timeInMillis
 return minOf(midnight, nextWidgetBoundary(widgetEntries(plan.entries(now)), now) ?: midnight)
}

internal fun nextWidgetBoundary(entries: List<WidgetEntry>, now: Calendar): Long? {
 val minutes = entries.flatMap { listOf(it.start, it.end % 1440) }.distinct()
 return minutes.map { minute ->
  (now.clone() as Calendar).apply {
   set(Calendar.HOUR_OF_DAY, minute / 60); set(Calendar.MINUTE, minute % 60)
   set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
   if (timeInMillis <= now.timeInMillis) add(Calendar.DAY_OF_YEAR, 1)
  }.timeInMillis
 }.minOrNull()
}
class TimetableWidgetClockReceiver : BroadcastReceiver() {
 override fun onReceive(context: Context, intent: Intent) {
  if (intent.action != TimetableWidgetClock.ACTION) return
  TimetableWidgetClock.schedule(context)
  val result = goAsync()
  CoroutineScope(Dispatchers.Default).launch {
   try { TodoWidget().updateAll(context.applicationContext) } finally { result.finish() }
  }
 }
}
