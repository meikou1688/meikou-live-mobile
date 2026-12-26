package com.meikou.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 相機中斷時的備用影片：計時、設定存讀、擺放 */
class BackupMediaTest {
  @Test
  fun waitsFromTheMomentTheCameraWasLost() {
    val o = CameraOutage()
    assertNull("相機正常時不播", o.waitMs(0, 15))
    o.onLost(1_000)
    assertEquals(15_000L, o.waitMs(1_000, 15))
    assertEquals(5_000L, o.waitMs(11_000, 15))
    assertEquals(0L, o.waitMs(60_000, 15))
    o.onBack(61_000)
    assertNull(o.waitMs(61_000, 15))
  }

  @Test
  fun aShortRecoveryDoesNotRestartTheClock() {
    val o = CameraOutage()
    o.onLost(0); o.onBack(9_000); o.onLost(10_000)
    assertEquals("只恢復 1 秒：照原本的起點算", 5_000L, o.waitMs(10_000, 15))
    o.onBack(20_000); o.onLost(30_000)
    assertEquals("穩定恢復後再斷：重新算", 15_000L, o.waitMs(30_000, 15))
  }

  @Test
  fun settingsSurviveARestart() {
    val b = BackupMedia(true, "content://media/1", "休息一下", false, 0, 0, 30)
    assertEquals(b, Controls.fromJson(Controls(backup = b).toJson()).backup)
    assertEquals("舊設定檔沒有這一項", BackupMedia(), Controls.fromJson("{}").backup)
  }

  @Test
  fun layerLoopsAndNeedsAFile() {
    assertNull(BackupMedia(on = true).toLayer())
    val l = BackupMedia(on = true, uri = "content://media/1", w = 1280, h = 720).toLayer()!!
    assertEquals(LayerKind.VIDEO, l.kind)
    assertEquals(true, l.loop)
  }

  @Test
  fun videoFillsTheFrameWithoutStretching() {
    assertEquals(Placement(0f, 0f, 1f), Fit.contain(1280, 720, 1920, 1080))
    // 直式影片放進橫式直播：高度剛好，左右置中
    val p = Fit.contain(1080, 1920, 1920, 1080)
    assertEquals(0.316f, p.w, 0.001f)
    assertEquals(0.342f, p.x, 0.001f)
    assertEquals(0f, p.y, 0.001f)
  }
}
