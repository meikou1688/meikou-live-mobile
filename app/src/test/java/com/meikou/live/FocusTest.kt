package com.meikou.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp

class FocusTest {
  private fun near(x: Float, y: Float, p: Pair<Float, Float>) {
    assertEquals(x, p.first, 0.001f); assertEquals(y, p.second, 0.001f)
  }

  /** 後鏡頭幾乎都是 90 度裝的；影像和感光元件同比例，先只看旋轉 */
  private fun back(u: Float, v: Float, deg: Int) = FocusMath.toSensor(u, v, 90, deg, false, false, 16f / 9, 16f / 9)

  @Test fun tapFollowsRotation() {
    near(0.2f, 0.3f, back(0.2f, 0.3f, 90))        // 橫拿：一樣
    near(0.8f, 0.7f, back(0.2f, 0.3f, 270))       // 橫式倒過來
    near(0.3f, 0.8f, back(0.2f, 0.3f, 0))         // 直拿：畫面上方＝感光元件左邊
    for (deg in listOf(0, 90, 180, 270)) near(0.5f, 0.5f, back(0.5f, 0.5f, deg))
  }

  @Test fun frontMirror() {
    // 前鏡頭通常 270 度裝；直拿時畫面上方＝感光元件右邊
    near(0.7f, 0.2f, FocusMath.toSensor(0.2f, 0.3f, 270, 0, true, false, 16f / 9, 16f / 9))
    near(0.7f, 0.8f, FocusMath.toSensor(0.2f, 0.3f, 270, 0, true, true, 16f / 9, 16f / 9))
  }

  @Test fun tapAllowsForCropAndZoom() {
    // 4:3 感光元件錄 16:9：上下各裁掉 12.5%
    near(0f, 0.125f, FocusMath.toSensor(0f, 0f, 90, 90, false, false, 4f / 3, 16f / 9))
    // 裁切放大 2 倍：只看中間一半
    near(0.25f, 0.25f, FocusMath.toSensor(0f, 0f, 90, 90, false, false, 16f / 9, 16f / 9, cropZoom = 2f))
  }

  @Test fun frameRectMatchesPreview() {
    assertEquals(FrameRect(0f, 200f, 1080f, 1920f), FocusMath.frameRect(1080, 2320, 1080, 1920, false))
    val f = FocusMath.frameRect(1080, 2320, 1080, 1920, true)
    assertEquals(2320f, f.h, 0.01f); assertTrue(f.x < 0f)
  }

  @Test fun distance() {
    assertEquals("最遠", FocusMath.distanceLabel(0f, 10f))
    assertEquals("約 1.0 公尺", FocusMath.distanceLabel(0.1f, 10f))
    assertEquals("約 10 公分", FocusMath.distanceLabel(1f, 10f))
    assertEquals(0.2f, FocusMath.keepDistance(0.1f, 10f, 5f), 0.0001f)
    assertEquals(0.1f, FocusMath.keepDistance(0.1f, 0f, 5f), 0f)
  }

  /** 一條直的明暗邊緣，soft 是邊緣要幾個像素才變完 */
  private fun edge(w: Int, h: Int, soft: Double) = IntArray(w * h) {
    val g = (60 + 130 / (1 + exp(-(it % w - w / 2) / soft))).toInt()
    (0xFF shl 24) or (g shl 16) or (g shl 8) or g
  }

  @Test fun onlySharpEdgesAreMarked() {
    val w = 64; val h = 40
    val out = IntArray(w / 2 * (h / 2))
    assertTrue(FocusPeaking.mark(edge(w, h, 0.4), w, h, out) >= h / 2 - 2)
    assertEquals(FocusPeaking.COLOR, out[10 * (w / 2) + w / 4])
    assertEquals(0, FocusPeaking.mark(edge(w, h, 4.0), w, h, out)) // 失焦：同樣的明暗差也不能上色
    assertTrue(out.all { it == 0 })
  }

  /** 點之前的結果不算，指令執行到之後才看 */
  @Test fun tapResultIgnoresOldFrames() {
    val w = AfWatch()
    w.tap()
    assertEquals(null, w.onResult(false, 4)) // 上一次點的，還留在相機裡
    assertEquals(null, w.onResult(true, 3))
    assertEquals(null, w.onResult(false, 3))
    assertEquals(AfResult.FOCUSED, w.onResult(false, 4))
  }

  @Test fun tapAgainOnlyLastCounts() {
    val w = AfWatch()
    w.tap(); w.tap()
    assertEquals(null, w.onResult(true, 3))
    assertEquals(null, w.onResult(false, 4)) // 第一次點的結果
    assertEquals(AfResult.MISSED, w.onResult(true, 5))
  }

  @Test fun tapTimeout() {
    assertEquals(null, AfWatch().apply { tap(); onResult(true, null) }.onTimeout()) // 手機不回報：不能說對到或沒對到
    assertEquals(AfResult.MISSED, AfWatch().apply { tap(); onResult(true, 3) }.onTimeout())
  }
}
