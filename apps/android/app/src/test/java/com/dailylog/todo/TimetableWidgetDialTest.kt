package com.dailylog.todo

import android.graphics.Bitmap
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TimetableWidgetDialTest {
 @Test fun rendersFourQuadrantsAndCurrentTimePointer() {
  val entries = listOf(
   WidgetEntry("수면", 0, 360, "#64748b"),
   WidgetEntry("집중 업무", 360, 720, "#38bdf8"),
   WidgetEntry("운동", 720, 1080, "#34d399"),
   WidgetEntry("휴식", 1080, 1440, "#f59e0b")
  )
  val bitmap = renderWidgetDial(entries, 360, true)
  assertEquals(360, bitmap.width)
  assertEquals(360, bitmap.height)
  assertEquals(0xFF64748B.toInt(), bitmap.getPixel(264, 96))
  assertEquals(0xFF38BDF8.toInt(), bitmap.getPixel(264, 264))
  assertEquals(0xFF34D399.toInt(), bitmap.getPixel(96, 264))
  assertEquals(0xFFF59E0B.toInt(), bitmap.getPixel(96, 96))
  assertEquals(0xFF292524.toInt(), bitmap.getPixel(299, 180))
  val output = File("build/ui-review/timetable-widget-dial.png")
  output.parentFile?.mkdirs()
  output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
 }
 @Test fun rendersCompactEmptyDial() {
  val bitmap = renderWidgetDial(emptyList(), 600, false)
  assertEquals(0xFFE7E5E4.toInt(), bitmap.getPixel(180, 40))
  assertEquals(360, bitmap.height)
 }
}
