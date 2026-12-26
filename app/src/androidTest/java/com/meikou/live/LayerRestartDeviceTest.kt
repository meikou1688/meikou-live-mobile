package com.meikou.live

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.UiAutomation
import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pedro.library.view.GlStreamInterface
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 畫面重新開始時（轉方向、切到別的 APP 再回來）圖層要還在，也不能當機 */
@RunWith(AndroidJUnit4::class)
class LayerRestartDeviceTest {
  private val inst = InstrumentationRegistry.getInstrumentation()
  private val app = inst.targetContext
  private val ui = inst.uiAutomation
  private lateinit var activity: MainActivity
  private lateinit var c: StreamController
  private lateinit var gl: GlStreamInterface
  private val added = mutableListOf<String>()

  private fun waitFor(ms: Long, ok: () -> Boolean): Boolean {
    val end = System.currentTimeMillis() + ms
    while (System.currentTimeMillis() < end) { if (ok()) return true; Thread.sleep(100) }
    return ok()
  }

  private fun main(block: () -> Unit) = inst.runOnMainSync(block)

  private fun addLogos(n: Int) {
    val before = c.layers.map { it.id }.toSet()
    repeat(n) { c.addLogo() }
    added += c.layers.map { it.id }.filter { it !in before }
  }

  /** 真正畫在畫面上的數量 */
  private fun checkDrawn(where: String, n: Int) =
    assertTrue("$where：應該有 $n 個圖層，畫面上有 ${gl.filtersCount()} 個", waitFor(15000) { gl.filtersCount() == n })

  private fun open() =
    // 和點桌面圖示一樣的開法，之後再「點圖示」才會回到同一個畫面，不會另開一個
    inst.startActivitySync(
      Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClass(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    ) as MainActivity

  @Before fun start() {
    for (p in listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
      ui.grantRuntimePermission(app.packageName, p)
    ui.setRotation(UiAutomation.ROTATION_FREEZE_0)
    activity = open()
    main {
      c = ViewModelProvider(activity)[MainViewModel::class.java].controller
      c.layers.map { it.id }.forEach { c.removeLayer(it) }
      c.updateEffects(Effects())
    }
    val f = StreamController::class.java.getDeclaredField("stream").apply { isAccessible = true }
    gl = (f.get(c) as com.pedro.library.base.StreamBase).getGlInterface()
    assertTrue("預覽沒有開始", waitFor(10000) { gl.isRunning })
    checkDrawn("開始", 0)
  }

  @After fun restore() {
    if (::c.isInitialized) main {
      added.forEach { c.removeLayer(it) }
      c.updateQuality(c.quality.copy(orientation = OrientationMode.AUTO))
    }
    ui.setRotation(UiAutomation.ROTATION_UNFREEZE)
    if (::activity.isInitialized) main { activity.finish() }
  }

  /** 圖層還沒全部放上去就轉方向 */
  @Test fun rotateWhileAddingLayers() {
    for (o in listOf(OrientationMode.LANDSCAPE, OrientationMode.PORTRAIT, OrientationMode.LANDSCAPE)) {
      main { addLogos(3); c.updateQuality(c.quality.copy(orientation = o)) }
      Thread.sleep(300)
    }
    checkDrawn("轉方向後", 9)
  }

  /** 去選圖片或看別的 APP 再回來 */
  @Test fun leaveAndComeBack() {
    main { addLogos(3) }
    checkDrawn("離開前", 3)
    ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
    assertTrue("預覽沒有停下來", waitFor(10000) { !gl.isRunning })
    // 用系統指令開，不受「背景不能開畫面」的限制；和點桌面圖示一樣會回到原本的畫面
    ui.executeShellCommand("am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n ${activity.componentName.flattenToShortString()}").close()
    assertTrue("預覽沒有回來", waitFor(15000) { gl.isRunning })
    checkDrawn("回來後", 3)
    main { addLogos(1) }
    checkDrawn("回來後再加一個", 4)
  }
}
