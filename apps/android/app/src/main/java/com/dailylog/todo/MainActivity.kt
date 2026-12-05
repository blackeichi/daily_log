package com.dailylog.todo
import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.widget.*
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.*
import org.json.JSONObject

open class TaskActivity : Activity() {
 protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
 protected val repo by lazy { TodoRepository(this) }
 protected fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
 internal val passwords = mutableListOf<PasswordField>()
 protected fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(24), dp(20), dp(24)); setBackgroundColor(AppStyle.canvas) }
 protected fun label(text: String, size: Float = 16f) = AppStyle.text(this, text, size)
 protected fun button(text: String, action: () -> Unit) = AppStyle.button(this, text, text == "+ 할 일 추가" || text == "추가", action)
 protected fun input(hint: String, type: Int = InputType.TYPE_CLASS_TEXT) = AppStyle.input(this, hint, type)
 override fun onPause() { passwords.forEach { it.mask() }; super.onPause() }
 protected fun task(block: suspend () -> Unit) { scope.launch { try { block() } catch (e: Exception) { if (e is CancellationException) throw e; Toast.makeText(this@TaskActivity, userFacingError(e), Toast.LENGTH_LONG).show() } } }
 override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
class MainActivity : TaskActivity() {
 private var rendered = ""
 private var timetableRendered = ""
 private var poll: Job? = null
 private var scroll: ScrollView? = null
 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  SyncWorker.schedule(this)
  if (android.os.Build.VERSION.SDK_INT >= 33 &&
      checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
   requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 103)
  }
 }
 override fun onResume() {
  super.onResume(); SyncWorker.enqueue(this)
  poll = scope.launch {
   while (isActive) {
    try { val state = repo.read(); val timetable = if (state.optString("refreshToken").isNotEmpty()) TimetableStore.read(this@MainActivity).toString() + (System.currentTimeMillis() / 60_000) else ""; if (state.toString() != rendered || timetable != timetableRendered) { rendered = state.toString(); timetableRendered = timetable; render(state) } }
    catch (e: Exception) { if (e is CancellationException) throw e; Toast.makeText(this@MainActivity, "저장소를 열 수 없습니다. 앱 설정에서 데이터를 초기화한 뒤 로그인해 주세요.", Toast.LENGTH_LONG).show(); break }
    delay(1000)
   }
  }
 }
 override fun onPause() { poll?.cancel(); super.onPause() }
 internal fun render(state: JSONObject) {
  passwords.clear()
  val previousY = scroll?.scrollY ?: 0
  val root = column().apply { setPadding(dp(16), dp(8), dp(16), dp(24)) }
  val host = SafeAreaLayout(this)
  val toolbar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), 0, dp(12), 0) }
  toolbar.addView(label("daily-log", 20f).apply { setTypeface(null, Typeface.BOLD); letterSpacing = -0.04f }, LinearLayout.LayoutParams(0, dp(56), 1f))
  if (state.optString("refreshToken").isNotEmpty()) {
   val menuButton = AppStyle.iconButton(this, R.drawable.ic_more, "더 보기") {}
   menuButton.setOnClickListener { showMenu(menuButton) }
   toolbar.addView(menuButton)
  }
  host.addView(toolbar)
  scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = true; addView(root); isVerticalScrollBarEnabled = false }
  host.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
  setContentView(host)
  window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
  host.requestApplyInsets()
  scroll?.post { scroll?.scrollTo(0, previousY) }
  if (state.optString("refreshToken").isEmpty()) {
   root.addView(label("기록하는 하루, 나만의 시간표", 14f).apply { setTextColor(AppStyle.muted) })
   lateinit var panel: LoginPanel
   panel = LoginPanel(this) { email, password ->
    panel.busy(true)
    scope.launch {
     try { repo.login(email, password); panel.password.input.text.clear(); SyncWorker.enqueue(this@MainActivity); rendered = "" }
     catch (e: Exception) { if (e is CancellationException) throw e; panel.showError(userFacingError(e)) }
     finally { panel.busy(false) }
    }
   }
   passwords.add(panel.password)
   root.addView(panel, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(32); bottomMargin = dp(24) })
   root.addView(label("웹에서 만든 시간표를 확인하고 매일 시작 알림을 받아보세요.", 13f).apply { gravity = Gravity.CENTER; setTextColor(AppStyle.muted) })
   return
  }
  val actions = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(16)) }
  actions.addView(button("시간표 동기화") { SyncWorker.enqueue(this) }, LinearLayout.LayoutParams(-1, dp(48)))
  root.addView(actions)
  val alarm = getSystemService(android.app.AlarmManager::class.java)
  if (android.os.Build.VERSION.SDK_INT >= 31 && !alarm.canScheduleExactAlarms()) {
   root.addView(label("정확한 알림 권한이 꺼져 있어 시작 알림이 늦어질 수 있어요.", 13f))
   root.addView(button("정확한 알림 허용") { startActivity(Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + packageName))) })
  }
  if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
   root.addView(button("알림 권한 설정") { startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)) })
  }
  renderTimetable(this, root, ::dp)

 }
 private fun saveEdit(item: JSONObject, parentId: Long, action: String, text: String = "", description: String = "") {
  task { repo.edit(item.getLong("id"), parentId, action, text, description); val local = repo.read(); rendered = local.toString(); render(local); TodoWidget().updateAll(this@MainActivity); SyncWorker.enqueue(this@MainActivity) }
 }
 private fun showDetails(item: JSONObject, parentId: Long) {
  val root = column()
  val title = input("할 일").apply { setText(item.optString("text")) }
  val description = input("설명", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE).apply { setText(item.optString("description")); minLines = 3 }
  root.addView(title); root.addView(description)
  lateinit var dialog: AlertDialog
  root.addView(button("수정 저장") { saveEdit(item, parentId, "edit", title.text.toString(), description.text.toString()); dialog.dismiss() })
  root.addView(button("위로 이동") { saveEdit(item, parentId, "up"); dialog.dismiss() })
  root.addView(button("아래로 이동") { saveEdit(item, parentId, "down"); dialog.dismiss() })
  if (parentId == 0L && item.optString("type") != "section") root.addView(button("하위 할 일 추가") {
   val field = input("하위 할 일")
   AlertDialog.Builder(this).setTitle("하위 할 일 추가").setView(field).setNegativeButton("취소", null).setPositiveButton("추가") { _, _ ->
    val child = JSONObject().put("id", java.security.SecureRandom().nextLong().ushr(11).coerceAtLeast(1))
    saveEdit(child, item.getLong("id"), "addChild", field.text.toString()); dialog.dismiss()
   }.show()
  })
  if (TodoState.canDelete(item)) root.addView(button("삭제") {
   AlertDialog.Builder(this).setTitle("이 할 일을 삭제할까요?").setNegativeButton("취소", null).setPositiveButton("삭제") { _, _ -> saveEdit(item, parentId, "delete"); dialog.dismiss() }.show()
  })
  dialog = AlertDialog.Builder(this).setTitle("할 일 상세").setView(ScrollView(this).apply { addView(root) }).setNegativeButton("닫기", null).create(); dialog.show()
 }
 private fun showMenu(anchor: android.view.View) {
  PopupMenu(this, anchor).apply {
   menu.add("홈 화면에 위젯 추가").setOnMenuItemClickListener {
    val manager = getSystemService(AppWidgetManager::class.java)
    if (manager.isRequestPinAppWidgetSupported) manager.requestPinAppWidget(ComponentName(this@MainActivity, TodoWidgetReceiver::class.java), null, null)
    else Toast.makeText(this@MainActivity, "홈 화면을 길게 누르고 위젯에서 Daily Log Todo를 선택하세요.", Toast.LENGTH_LONG).show()
    true
   }
   menu.add("로그아웃").setOnMenuItemClickListener {
    task { repo.logout(); TodoWidget().updateAll(this@MainActivity); rendered = "" }; true
   }
   show()
  }
 }
}
class QuickAddActivity : TaskActivity() {
 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  val root = column(); root.addView(label("오늘 할 일 추가", 22f))
  val text = input("무엇을 할까요?"); root.addView(text)
  val save = button("추가") {}
  save.setOnClickListener {
   save.isEnabled = false
   task {
    try { val id = java.security.SecureRandom().nextLong().ushr(11).coerceAtLeast(1); repo.change("add", id, text.text.toString()); TodoWidget().updateAll(this@QuickAddActivity); SyncWorker.enqueue(this@QuickAddActivity); finish() }
    finally { save.isEnabled = true }
   }
  }
  root.addView(save); root.addView(button("취소") { finish() }); setContentView(root); text.requestFocus()
 }
}

