package com.meikou.live

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.meikou.live.ui.MeikouTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 每一個畫面，直式、橫式，三種手機大小：東西不能疊在一起、超出畫面、被切掉或小到按不到。畫面清單在 Screens.kt */
@RunWith(AndroidJUnit4::class)
class ScreenLayoutDeviceTest {
  @get:Rule val rule = createComposeRule()

  private class Phone(val name: String, val w: Int, val h: Int, val font: Float, val cutout: Int)
  private class Case(val phone: Phone, val land: Boolean, val screen: Screen)

  private fun count(n: SemanticsNode): Int = 1 + n.children.sumOf { count(it) }

  @Test fun nothingOverlaps() {
    val c = StreamController(ApplicationProvider.getApplicationContext<Application>())
    val before = c.layers.map { it.id }.toSet()
    rule.runOnUiThread { repeat(7) { c.addLogo() }; c.resetScreen() }
    val phones = listOf(
      Phone("vivo X300 Ultra（顯示放大）", 329, 724, 1.15f, 28), Phone("一般手機", 411, 915, 1f, 30), Phone("小手機大字", 360, 640, 1.3f, 24),
    )
    var case by mutableStateOf(Case(phones[0], false, SCREENS[0]))
    rule.mainClock.autoAdvance = false // 音量標會一直重畫，自己控制時間
    rule.setContent {
      val k = case
      val w = if (k.land) k.phone.h else k.phone.w
      val h = if (k.land) k.phone.w else k.phone.h
      DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(w.dp, h.dp))) {
        val d = LocalDensity.current
        val cut = (k.phone.cutout * d.density).toInt()
        val insets = WindowInsetsCompat.Builder()
          .setInsets(WindowInsetsCompat.Type.displayCutout(), if (k.land) Insets.of(cut, 0, 0, 0) else Insets.of(0, cut, 0, 0)).build()
        DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(insets)) {
          CompositionLocalProvider(LocalDensity provides Density(d.density, k.phone.font)) {
            MeikouTheme { key(k) { Box(Modifier.fillMaxSize().background(Color.Gray)) { k.screen.ui(c, k.land) } } }
          }
        }
      }
    }
    val bad = StringBuilder()
    for (p in phones) for (land in listOf(false, true)) for (s in SCREENS) {
      rule.runOnUiThread { c.resetScreen(); s.set(c); case = Case(p, land, s) }
      rule.mainClock.advanceTimeBy(1500)
      val root = rule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().maxBy { count(it) }
      val d = root.layoutInfo.density.density
      val o = root.boundsInRoot
      val cut = p.cutout * d
      val safe = if (land) Rect(o.left + cut, o.top, o.right, o.bottom) else Rect(o.left, o.top + cut, o.right, o.bottom)
      val found = layoutProblems(root, safe, d)
      if (found.isNotEmpty()) bad.append("\n${p.name} ${if (land) "橫式" else "直式"} ${s.name}\n  ").append(found.joinToString("\n  "))
    }
    rule.runOnUiThread { c.layers.filter { it.id !in before }.forEach { c.removeLayer(it.id) }; c.release() }
    assertTrue("版面有問題：$bad", bad.isEmpty())
  }
}
