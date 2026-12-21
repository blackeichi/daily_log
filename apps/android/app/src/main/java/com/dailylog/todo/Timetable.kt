package com.dailylog.todo

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.net.Uri
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Canvas
import android.view.View
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.graphics.Typeface
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.glance.appwidget.updateAll

/** Only timetable data is cached here. No credentials or personal tokens are stored. */
object TimetableStore {
 private const val PREFS = "daily_log_timetable_v1"
 private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
 internal fun plan(context: Context): TimetablePlan = runCatching {
  val saved = prefs(context).getString("plan", null)
  if (saved != null) TimetablePlan.fromJson(JSONObject(saved))
  else TimetablePlan(weekday = JSONArray(prefs(context).getString("entries", "[]") ?: "[]"))
 }.getOrDefault(TimetablePlan())
 fun read(context: Context): JSONArray = plan(context).entries(Calendar.getInstance())
 fun save(context: Context, result: JSONObject) {
  val fields = listOf("entries", "holidayEntries", "holidayOverrides", "holidayDates", "holidayYears")
  check(fields.all { result.optJSONArray(it) != null }) { "휴일 시간표를 지원하는 서버로 업데이트해 주세요." }
  val snapshot = JSONObject()
  fields.forEach { snapshot.put(it, result.getJSONArray(it)) }
  if (prefs(context).getString("plan", null) == snapshot.toString()) return
  check(prefs(context).edit().putString("plan", snapshot.toString()).remove("entries").commit())
  TimetableAlarms.reschedule(context)
  TimetableWidgetClock.schedule(context)
 }
 fun clear(context: Context) {
  prefs(context).edit().remove("plan").remove("entries").commit()
  TimetableAlarms.reschedule(context)
  TimetableWidgetClock.schedule(context)
 }
}

/** Use the authenticated repository's existing refresh logic, not a second token store. */
suspend fun TodoRepository.refreshTimetable(context: Context) {
 syncTimetable(context.applicationContext)
}

object TimetableAlarms {
 const val CHANNEL = "daily_timetable"
 private const val ACTION = "com.dailylog.todo.TIMETABLE_START"
 private fun alarmId(id: String) = id.hashCode() and 0x7fffffff
 private fun pending(context: Context, id: String, flags: Int, date: String? = null, start: String? = null): PendingIntent? {
  val intent = Intent(context, TimetableAlarmReceiver::class.java).setAction(ACTION)
   .setData(Uri.parse("dailylog://timetable/" + Uri.encode(id))).putExtra("id", id)
   .putExtra("date", date).putExtra("start", start)
  return PendingIntent.getBroadcast(context, alarmId(id), intent, flags or PendingIntent.FLAG_IMMUTABLE)
 }
 fun channel(context: Context) {
  val manager = context.getSystemService(NotificationManager::class.java)
  manager.createNotificationChannel(NotificationChannel(CHANNEL, "시간표 업무 시작", NotificationManager.IMPORTANCE_HIGH))
 }
 @Synchronized fun reschedule(context: Context, firedId: String? = null) {
  channel(context)
  val alarm = context.getSystemService(AlarmManager::class.java)
  // Cancel all previously registered IDs, including removed/disabled entries.
  val prefs = context.getSharedPreferences("daily_log_timetable_v1", Context.MODE_PRIVATE)
  val oldIds = prefs.getStringSet("alarm_ids", emptySet())?.toSet() ?: emptySet()
  for (id in oldIds) if (firedId == null || id == firedId) pending(context, id, PendingIntent.FLAG_NO_CREATE)?.let { alarm.cancel(it); it.cancel() }
  val plan = TimetableStore.plan(context)
  val now = Calendar.getInstance()
  val ids = mutableSetOf<String>()
  for (type in TimetableDay.entries) {
   val entries = plan.entries(type)
   for (i in 0 until entries.length()) {
    val e = entries.optJSONObject(i) ?: continue
    if (!e.optBoolean("notify")) continue
    val entryId = e.optString("id"); val start = e.optString("start")
    if (entryId.isEmpty() || (parseWidgetMinute(start) ?: 1440) >= 1440) continue
    val id = type.key + ":" + entryId
    ids.add(id)
    if (firedId != null && id != firedId) continue
    val target = nextTimetableAlarm(plan, type, start, now) ?: continue
    val pi = pending(context, id, PendingIntent.FLAG_UPDATE_CURRENT, dateKey(target), start) ?: continue
    try {
     if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarm.canScheduleExactAlarms()) alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target.timeInMillis, pi)
     else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target.timeInMillis, pi)
    } catch (_: SecurityException) { alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target.timeInMillis, pi) }
   }
  }
  prefs.edit().putStringSet("alarm_ids", ids).apply()
 }
}

class TimetableAlarmReceiver : BroadcastReceiver() {
 override fun onReceive(context: Context, intent: Intent) {
  if (intent.action != "com.dailylog.todo.TIMETABLE_START") return
  val id = intent.getStringExtra("id") ?: return
  val plan = TimetableStore.plan(context)
  val entry = matchingTimetableAlarm(plan, id, intent.getStringExtra("date"), intent.getStringExtra("start"), Calendar.getInstance())
  if (entry != null) {
   TimetableAlarms.channel(context)
   val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
   val notification = Notification.Builder(context, TimetableAlarms.CHANNEL)
    .setSmallIcon(R.drawable.ic_todo)
    .setContentTitle("지금 시작할 시간 · " + entry.optString("title"))
    .setContentText(entry.optString("start") + "–" + entry.optString("end"))
    .setContentIntent(open).setAutoCancel(true).build()
   if (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    context.getSystemService(NotificationManager::class.java).notify(id.hashCode(), notification)
  }
  TimetableAlarms.reschedule(context, if (id.contains(":")) id else null)
 }
}
class TimetableBootReceiver : BroadcastReceiver() {
 override fun onReceive(context: Context, intent: Intent) {
  if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_TIME_CHANGED || intent.action == Intent.ACTION_TIMEZONE_CHANGED || intent.action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
   TimetableAlarms.reschedule(context)
   TimetableWidgetClock.schedule(context)
   val result = goAsync()
   kotlinx.coroutines.CoroutineScope(Dispatchers.Default).launch { try { TodoWidget().updateAll(context.applicationContext) } finally { result.finish() } }
  }
 }
}

class TimetableDial(context: Context, private val entries: JSONArray) : View(context) {
 private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
 private val palette = Color.parseColor("#e7e5e4")
 private fun minutes(t: String): Int = runCatching { val p = t.split(":"); p[0].toInt() * 60 + p[1].toInt() }.getOrDefault(0)
 override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
  val size = MeasureSpec.getSize(widthMeasureSpec).coerceAtMost((320 * resources.displayMetrics.density).toInt())
  setMeasuredDimension(size, size)
 }
 override fun onDraw(canvas: Canvas) {
  super.onDraw(canvas)
  val side = width.toFloat()
  val center = side / 2f; val outer = side * .46f; val inner = side * .28f
  paint.color = palette; canvas.drawCircle(center, center, outer, paint)
  val rect = android.graphics.RectF(center - outer, center - outer, center + outer, center + outer)
  val items = (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }.sortedBy { minutes(it.optString("start")) }
  for (item in items) {
   val start = minutes(item.optString("start")); val end = minutes(item.optString("end"))
   paint.color = runCatching { Color.parseColor(item.optString("color")) }.getOrDefault(Color.GRAY)
   canvas.drawArc(rect, -90f + 360f * start / 1440f, 360f * (end - start) / 1440f, true, paint)
  }
  paint.color = Color.WHITE; canvas.drawCircle(center, center, inner, paint)
  paint.color = Color.parseColor("#292524"); paint.textAlign = Paint.Align.CENTER
  paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); paint.textSize = side * .105f
  val used = items.sumOf { minutes(it.optString("end")) - minutes(it.optString("start")) }
  canvas.drawText("${Math.round(used * 100f / 1440f)}%", center, center + side * .015f, paint)
  paint.typeface = Typeface.DEFAULT; paint.textSize = side * .042f; paint.color = Color.GRAY
  canvas.drawText("24시간 중 계획", center, center + side * .09f, paint)
  paint.textSize = side * .04f; paint.color = Color.DKGRAY
  canvas.drawText("00", center, side * .028f, paint)
  canvas.drawText("12", center, side * .99f, paint)
  canvas.drawText("06", side * .96f, center, paint)
  canvas.drawText("18", side * .04f, center, paint)
 }
}

fun renderTimetable(activity: MainActivity, root: LinearLayout, dp: (Int) -> Int) {
 val date = Calendar.getInstance()
 val plan = TimetableStore.plan(activity)
 val entries = plan.entries(date)
 val heading = TextView(activity).apply { text = "나의 하루 시간표"; textSize = 25f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#292524")) }
 root.addView(heading)
 val subtitle = TextView(activity).apply { text = "오늘은 " + plan.type(date).label + " · 시작 시간에 알림" + if (plan.calendarKnown(date)) "" else "\n공휴일 자료가 없거나 아직 동기화되지 않았어요."; textSize = 13f; setTextColor(Color.GRAY); setPadding(0,dp(5),0,dp(12)) }
 root.addView(subtitle)
 val chart = TimetableDial(activity, entries).apply { contentDescription = "24시간 원형 시간표" }
 root.addView(chart, LinearLayout.LayoutParams(-1, dp(320)).apply { gravity = Gravity.CENTER_HORIZONTAL })
 if (entries.length() == 0) {
  root.addView(TextView(activity).apply { text = "등록된 시간표가 없어요. 웹의 시간표 메뉴에서 추가해 주세요."; textSize=15f; setPadding(0,dp(20),0,dp(20)) })
 }
 val now = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY)*60 + it.get(Calendar.MINUTE) }
 fun minutes(s: String) = s.split(":").let { it[0].toInt()*60 + it[1].toInt() }
 val sorted = (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }.sortedBy { minutes(it.optString("start")) }
 for (e in sorted) {
  val current = now in minutes(e.optString("start")) until minutes(e.optString("end"))
  val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(dp(12),dp(14),dp(12),dp(14)); setBackgroundColor(if (current) Color.parseColor("#e7e5e4") else Color.WHITE) }
  row.addView(View(activity).apply { setBackgroundColor(runCatching { Color.parseColor(e.optString("color")) }.getOrDefault(Color.GRAY)) }, LinearLayout.LayoutParams(dp(5),dp(45)).apply { rightMargin=dp(12) })
  val texts = LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL }
  texts.addView(TextView(activity).apply { text=e.optString("title"); textSize=16f; setTypeface(null, Typeface.BOLD); setTextColor(Color.parseColor("#292524")) })
  texts.addView(TextView(activity).apply { text=e.optString("start")+"–"+e.optString("end")+(if (e.optBoolean("notify")) " · 알림 켜짐" else ""); textSize=12f; setTextColor(Color.GRAY) })
  row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
  root.addView(row, LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(8) })
 }
 val guidance = TextView(activity).apply {
  text = "ⓘ 시간표를 오래 유지하는 방법\n\n• 70~80%만 실천해도 성공이에요.\n• 휴식도 정식 일정으로 포함하세요.\n• 못 지킨 계획은 무조건 다음 날로 넘기지 마세요.\n• 실제 소요 시간을 기록하고 시간표를 조정하세요.\n• 시간표 작성 자체에 너무 오래 쓰지 마세요."
  textSize = 13f
  setTextColor(Color.parseColor("#57534e"))
  setPadding(dp(14), dp(20), dp(14), dp(20))
  setBackgroundColor(Color.parseColor("#e7e5e4"))
 }
 root.addView(guidance, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
}
