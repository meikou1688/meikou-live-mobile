package com.meikou.live

import android.Manifest
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Rect
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 在真的 Android 上開 APP：手動對焦時畫面上有對焦條、點畫面不會跳回自動、關掉後對焦條消失 */
@RunWith(AndroidJUnit4::class)
class ManualFocusDeviceTest {
  private val inst = InstrumentationRegistry.getInstrumentation()
  private val app = inst.targetContext
  private val ui = inst.uiAutomation
  private lateinit var activity: MainActivity

  private fun waitFor(ms: Long, ok: () -> Boolean): Boolean {
    val end = System.currentTimeMillis() + ms
    while (System.currentTimeMillis() < end) { if (ok()) return true; Thread.sleep(150) }
    return ok()
  }

  private fun find(desc: String, n: AccessibilityNodeInfo? = ui.rootInActiveWindow): AccessibilityNodeInfo? {
    if (n == null) return null
    if (n.contentDescription?.toString() == desc) return n
    for (i in 0 until n.childCount) find(desc, n.getChild(i))?.let { return it }
    return null
  }

  @After fun restore() {
    ui.setRotation(UiAutomation.ROTATION_UNFREEZE)
    app.getSharedPreferences("meikou_controls", 0).edit().clear().commit()
    if (::activity.isInitialized) inst.runOnMainSync { activity.finish() }
  }

  @Test fun focusBarOnScreen() {
    for (p in listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
      ui.grantRuntimePermission(app.packageName, p)
    app.getSharedPreferences("meikou_controls", 0).edit().clear().commit()
    activity = inst.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
    lateinit var c: StreamController
    inst.runOnMainSync { c = ViewModelProvider(activity)[MainViewModel::class.java].controller }
    assumeTrue("這台模擬器的相機不能調焦距", waitFor(15000) { c.camInfo.minFocus > 0f })
    assertFalse(c.manualFocusOn)
    assertEquals(null, find(BAR))

    inst.runOnMainSync { c.setManualFocus(true) }
    assertTrue("切到手動對焦沒有生效", waitFor(3000) { c.manualFocusOn })
    for (rotation in listOf(UiAutomation.ROTATION_FREEZE_0, UiAutomation.ROTATION_FREEZE_90)) {
      ui.setRotation(rotation)
      Thread.sleep(2500)
      assertTrue("畫面上找不到對焦條", waitFor(8000) { find(BAR) != null })
      val r = Rect().also { find(BAR)!!.getBoundsInScreen(it) }
      val shot = ui.takeScreenshot()
      assertTrue("對焦條太短或超出畫面：$r／${shot.width}x${shot.height}",
        r.width() > 150 && r.left >= 0 && r.top >= 0 && r.right <= shot.width && r.bottom <= shot.height)
    }

    inst.runOnMainSync {
      c.previewFocus(0.5f); c.commitFocus()
      val v = c.previewView
      assertNotNull(v)
      val e = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, v!!.width * 0.25f, v.height * 0.25f, 0)
      c.tapToFocus(v, e)
      e.recycle()
      assertEquals(0.25f, c.focusPoint.first, 0.01f)
    }
    Thread.sleep(2000) // 放大鏡和邊緣上色跑一陣子，出錯 APP 會當掉
    assertTrue(c.manualFocusOn)
    assertEquals(0.5f, c.controls.focus, 0.001f)

    inst.runOnMainSync { c.setManualFocus(false) }
    assertTrue("回到自動對焦後對焦條還在", waitFor(5000) { find(BAR) == null })
  }

  private companion object { const val BAR = "手動對焦，左邊遠、右邊近" }
}
