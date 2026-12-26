package com.meikou.live

import android.Manifest
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.meikou.live.ui.LayerStrip
import com.meikou.live.ui.LiveOverlay
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 橫式錄影、直播時，左上的時間和狀態列不能蓋到圖層快捷列（圖層很多、系統字放大時也一樣） */
@RunWith(AndroidJUnit4::class)
class LandscapeTimeDeviceTest {
  private val inst = InstrumentationRegistry.getInstrumentation()
  private val app = inst.targetContext
  private val ui = inst.uiAutomation
  private lateinit var activity: MainActivity
  private lateinit var c: StreamController
  private val added = mutableListOf<String>()

  private fun shell(cmd: String) =
    ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(cmd)).use { it.readBytes() }

  private fun waitFor(ms: Long, ok: () -> Boolean): Boolean {
    val end = System.currentTimeMillis() + ms
    while (System.currentTimeMillis() < end) { if (ok()) return true; Thread.sleep(150) }
    return ok()
  }

  /** 畫面上符合條件的東西的位置；key 是文字或說明 */
  private fun bounds(match: (String) -> Boolean): Map<String, Rect> {
    val out = LinkedHashMap<String, Rect>()
    fun walk(n: AccessibilityNodeInfo?) {
      if (n == null) return
      for (s in listOfNotNull(n.text?.toString(), n.contentDescription?.toString())) if (match(s)) {
        val r = Rect().also { n.getBoundsInScreen(it) }
        if (!r.isEmpty) out["$s@${r.left}"] = r
      }
      for (i in 0 until n.childCount) walk(n.getChild(i))
    }
    walk(ui.rootInActiveWindow)
    return out
  }

  private fun strip() = bounds { it == "收起" || it == "清畫面" || it == "新增" || it.contains("長按拖曳可調整上下層") }
  private fun time() = bounds { TIME.matches(it) }
  private fun stats() = bounds { it == "關閉狀態列" }

  private fun check(where: String) {
    assertTrue("$where：找不到時間", waitFor(8000) { time().isNotEmpty() })
    assertTrue("$where：找不到圖層快捷列", waitFor(8000) { strip().size >= 4 })
    assertTrue("$where：找不到狀態列", waitFor(8000) { stats().isNotEmpty() })
    val s = strip()
    for ((a, ra) in time() + stats()) for ((b, rb) in s)
      assertFalse("$where：「$a」$ra 蓋到「$b」$rb", Rect.intersects(ra, rb))
  }

  @Before fun open() {
    shell("settings put system font_scale 1.3")
    for (p in listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
      ui.grantRuntimePermission(app.packageName, p)
    ui.setRotation(UiAutomation.ROTATION_FREEZE_90)
    activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    inst.runOnMainSync {
      c = ViewModelProvider(activity)[MainViewModel::class.java].controller
      val before = c.layers.map { it.id }.toSet()
      repeat(8) { c.addLogo() }
      added += c.layers.map { it.id }.filter { it !in before }
      c.stripOpen = true
      c.updateControls(c.controls.copy(showStats = true))
    }
    assertTrue("沒有轉成橫式", waitFor(8000) { activity.resources.displayMetrics.run { widthPixels > heightPixels } })
  }

  @After fun restore() {
    if (::c.isInitialized) inst.runOnMainSync {
      if (c.isRecording) c.toggleRecord()
      c.chat.messages.clear()
      added.forEach { c.removeLayer(it) }
    }
    shell("settings put system font_scale 1.0")
    ui.setRotation(UiAutomation.ROTATION_UNFREEZE)
    app.getSharedPreferences("meikou_controls", 0).edit().clear().commit()
    if (::activity.isInitialized) inst.runOnMainSync { activity.finish() }
  }

  @Test fun recordingTimeDoesNotCoverLayers() {
    Thread.sleep(2500) // 等相機和方向穩定
    inst.runOnMainSync { c.toggleRecord() }
    assertTrue("沒有開始錄影：${c.message}", waitFor(5000) { c.isRecording })
    check("橫式錄影")
  }

  /** 不用真的連到平台，直接把直播畫面放上來；留言塞滿時也不能擠掉圖層 */
  @Test fun liveTimeDoesNotCoverLayers() {
    inst.runOnMainSync {
      repeat(6) { c.chat.messages.add(ChatMessage("t$it", ChatSource.YOUTUBE, "觀眾$it", "很長的留言".repeat(20))) }
      activity.setContent {
        LiveOverlay(c, landscape = true, onEffects = {}, onEnd = {},
          strip = { m -> LayerStrip(c, onEditLayer = {}, onOpenLayers = { _, _ -> }, modifier = m) })
      }
    }
    check("橫式直播")
  }

  private companion object { val TIME = Regex("(REC )?\\d\\d:\\d\\d:\\d\\d") }
}
