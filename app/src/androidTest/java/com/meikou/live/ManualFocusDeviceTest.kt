package com.meikou.live

import android.Manifest
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.meikou.live.ui.CameraLiveOverlay
import com.meikou.live.ui.LayerStrip
import com.meikou.live.ui.LiveOverlay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

/**
 * 在真的 Android 上開 APP，直式和橫式都檢查：手動對焦條、放大鏡在畫面內，
 * 而且不蓋到其他按鈕、文字（一般手機大小，以及小螢幕＋系統字放大）。
 */
@RunWith(AndroidJUnit4::class)
class ManualFocusDeviceTest {
  private val inst = InstrumentationRegistry.getInstrumentation()
  private val app = inst.targetContext
  private val ui = inst.uiAutomation
  private lateinit var activity: MainActivity
  private lateinit var c: StreamController

  private fun shell(cmd: String) =
    ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(cmd)).use { it.readBytes().decodeToString() }

  private fun waitFor(ms: Long, ok: () -> Boolean): Boolean {
    val end = System.currentTimeMillis() + ms
    while (System.currentTimeMillis() < end) { if (ok()) return true; Thread.sleep(150) }
    return ok()
  }

  /**
   * 畫面上有文字或說明的東西和它的位置。
   * 直接讀 Compose 現在的畫面，不經過無障礙服務：模擬器忙的時候，那邊會一直給舊的內容（新的按鈕讀不到、消失的還在）。
   */
  private fun nodes(): List<Pair<String, Rect>> {
    val out = mutableListOf<Pair<String, Rect>>()
    fun names(n: SemanticsNode): String? =
      (n.config.getOrNull(SemanticsProperties.ContentDescription) ?: n.config.getOrNull(SemanticsProperties.Text)?.map { it.text })
        ?.joinToString(" ")?.takeIf { it.isNotBlank() }
    fun walk(n: SemanticsNode, dx: Int, dy: Int) {
      val button = n.config.contains(SemanticsActions.OnClick)
      (names(n) ?: if (button) "沒有名字的按鈕" else null)?.let { s ->
        val b = n.boundsInWindow
        val r = Rect(b.left.roundToInt() + dx, b.top.roundToInt() + dy, b.right.roundToInt() + dx, b.bottom.roundToInt() + dy)
        if (!r.isEmpty) out += s to r
      }
      if (button) return // 按鈕裡的字和圖示是按鈕的一部分，不另外算
      n.children.forEach { walk(it, dx, dy) }
    }
    fun find(v: View) {
      if (v is RootForTest) {
        val screen = IntArray(2).also { v.getLocationOnScreen(it) }
        val window = IntArray(2).also { v.getLocationInWindow(it) }
        walk(v.semanticsOwner.rootSemanticsNode, screen[0] - window[0], screen[1] - window[1])
      }
      if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))
    }
    inst.runOnMainSync { find(activity.window.decorView) }
    return out
  }

  private fun shown(desc: String) = nodes().any { it.first == desc }

  private fun isMine(s: String) = s in MINE || s.startsWith("手動對焦 · ") || s.startsWith("綠色＝清楚")

  /** 對焦條的每一塊都在螢幕內、不和其他東西重疊 */
  private fun check(where: String, must: List<String>) {
    for (m in must) if (!waitFor(8000) { focusable(); shown(m) })
      fail("$where：找不到「$m」（focusOpen=${c.focusOpen}、manualFocusOn=${c.manualFocusOn}），畫面上有 ${nodes().map { it.first }}")
    val shot = ui.takeScreenshot()
    val screen = Rect(0, 0, shot.width, shot.height)
    // 小按鈕的可按範圍會比看得到的大一點（最多 48dp），相鄰時容許這個差
    val slack = (14 * activity.resources.displayMetrics.density).toInt()
    val all = nodes()
    val mine = all.filter { isMine(it.first) }
    for ((a, ra) in mine) {
      assertTrue("$where：「$a」$ra 超出螢幕 $screen", screen.contains(ra))
      for ((b, rb) in all) if (!isMine(b)) {
        val x = Rect()
        if (x.setIntersect(ra, rb)) assertTrue("$where：「$a」$ra 和「$b」$rb 重疊", minOf(x.width(), x.height()) <= slack)
      }
    }
    val bar = mine.firstOrNull { it.first == BAR } ?: return
    assertTrue("$where：對焦滑桿太短 ${bar.second}", bar.second.width() >= 100 * activity.resources.displayMetrics.density)
  }

  private fun screen(size: String, density: Int, font: String) {
    shell("wm size $size"); shell("wm density $density"); shell("settings put system font_scale $font")
    Thread.sleep(1500)
  }

  private fun rotate(landscape: Boolean) {
    ui.setRotation(if (landscape) UiAutomation.ROTATION_FREEZE_90 else UiAutomation.ROTATION_FREEZE_0)
    assertTrue("螢幕沒有轉向", waitFor(8000) { activity.resources.displayMetrics.run { (widthPixels > heightPixels) == landscape } })
    Thread.sleep(2000)
  }

  private fun open() {
    for (p in listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
      ui.grantRuntimePermission(app.packageName, p)
    activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    inst.runOnMainSync { c = ViewModelProvider(activity)[MainViewModel::class.java].controller }
    Thread.sleep(3000)
  }

  /** 模擬器的相機是定焦，檢查版面時當成可以調。相機一重開（例如轉向後）就會重讀成定焦，所以等待時要一直補設 */
  private fun focusable() = inst.runOnMainSync {
    if (c.camInfo.minFocus <= 0f) c.camInfo = c.camInfo.copy(minFocus = 10f)
  }

  private fun manualOn() {
    focusable()
    inst.runOnMainSync { c.setManualFocus(true) }
    assertTrue("切到手動對焦沒有生效", waitFor(3000) { focusable(); c.manualFocusOn })
    inst.runOnMainSync { c.focusOpen = true; c.showFocusAssist() }
  }

  @After fun restore() {
    if (::activity.isInitialized) inst.runOnMainSync {
      c.chat.messages.clear()
      c.setManualFocus(false)
      activity.finish()
    }
    ui.setRotation(UiAutomation.ROTATION_UNFREEZE)
    shell("settings put system font_scale 1.0"); shell("wm density reset"); shell("wm size reset")
  }

  private fun everyScreen() {
    open()
    for (landscape in listOf(false, true)) {
      val o = if (landscape) "橫式" else "直式"
      rotate(landscape)
      manualOn()
      check("待機$o", listOf(BAR, CLOSE))
      inst.runOnMainSync { c.focusOpen = false }
      check("待機$o（收起）", listOf(OPEN))
      assertTrue("收起後對焦條還在", waitFor(3000) { !shown(BAR) })
    }
    inst.runOnMainSync {
      repeat(6) { c.chat.messages.add(ChatMessage("t$it", ChatSource.YOUTUBE, "觀眾$it", "很長的留言".repeat(8))) }
    }
    for (landscape in listOf(false, true)) {
      val o = if (landscape) "橫式" else "直式"
      rotate(landscape)
      inst.runOnMainSync {
        activity.setContent {
          Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            LiveOverlay(c, landscape, onEffects = {}, onEnd = {},
              strip = { m -> LayerStrip(c, onEditLayer = {}, onOpenLayers = { _, _ -> }, modifier = m) })
          }
        }
      }
      manualOn()
      check("直播$o", listOf(BAR, CLOSE))
      inst.runOnMainSync {
        activity.setContent {
          Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) { CameraLiveOverlay(c, landscape, {}, {}) }
        }
      }
      manualOn()
      check("導播機$o", listOf(BAR, CLOSE, "連線設定"))
    }
  }

  @Test fun normalPhone() { screen("1080x2340", 420, "1.0"); everyScreen() }

  @Test fun smallPhoneBigText() { screen("1080x2160", 480, "1.3"); everyScreen() }

  @Test fun assistRunsAndKeepsManual() {
    open()
    manualOn()
    inst.runOnMainSync {
      c.previewFocus(0.5f); c.commitFocus()
      val v = c.previewView
      assertNotNull(v)
      val e = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, v!!.width * 0.25f, v.height * 0.25f, 0)
      c.tapToFocus(v, e)
      e.recycle()
      assertEquals(0.25f, c.focusPoint.first, 0.01f)
    }
    assertTrue("讀不到預覽畫面，放大鏡沒有出現", waitFor(5000) { focusable(); c.focusLoupe != null })
    assertTrue(c.manualFocusOn)
    assertEquals(0.5f, c.controls.focus, 0.001f)
    assertTrue("停止調整後放大鏡沒有關掉", waitFor(9000) { c.focusLoupe == null })
    inst.runOnMainSync { c.setManualFocus(false) }
    assertTrue("回到自動對焦後對焦條還在", waitFor(5000) { !shown(BAR) })
  }

  /** 自動對焦點畫面：方框在點的位置，有結果後會自己消失（模擬器的相機可能是定焦，那就不該有方框） */
  @Test fun tapShowsBoxAndGoesAway() {
    open()
    inst.runOnMainSync {
      c.setManualFocus(false)
      val v = c.previewView!!
      val e = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, v.width * 0.5f, v.height * 0.4f, 0)
      c.tapToFocus(v, e)
      e.recycle()
      c.afBox?.let { assertEquals(0.4f, it.y, 0.01f) }
    }
    assertTrue("方框沒有消失：${c.afBox}", waitFor(8000) { c.afBox == null })
  }

  private companion object {
    const val BAR = "手動對焦，左邊遠、右邊近"
    const val CLOSE = "收起對焦條"
    const val OPEN = "手動對焦中，點一下打開對焦條"
    val MINE = setOf(BAR, CLOSE, OPEN, "對焦放大鏡", "回到自動對焦", "對焦往遠一點", "對焦往近一點")
  }
}
