package com.meikou.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LossRateControllerTest {
  @Test
  fun remoteStartsConservative() {
    assertEquals(2_500_000, LossRateController.remoteStart(4_500_000))
    assertEquals(2_500_000, LossRateController.remoteStart(6_000_000))
    assertEquals(2_000_000, LossRateController.remoteStart(2_000_000))
  }

  @Test
  fun dropsOnLossAndRecoversSlowly() {
    val c = LossRateController(4_500_000, 2_500_000)
    assertNull(c.onSecond(0, 0)) // 第一秒只記錄
    // 一秒送 200 個掉 40 個（20%）：要明顯降
    val down = c.onSecond(200, 40)
    assertTrue("要降：$down", down != null && down < 2_500_000 * 0.8)
    assertEquals(20f, c.lossPercent, 0.01f)
    // 降完先停 3 秒，就算還在掉也不再降（避免一路掉到底）
    assertNull(c.onSecond(400, 80))
    // 網路恢復：連續 5 秒好才升一次
    var sent = 400L
    var ups = 0
    repeat(4) { sent += 200; if (c.onSecond(sent, 80) != null) ups++ }
    assertEquals(0, ups)
    sent += 200
    val up = c.onSecond(sent, 80)
    assertTrue("要升：$up", up != null && up > down!!)
  }

  @Test
  fun neverBelowFloorOrAboveMax() {
    val c = LossRateController(4_500_000, 2_500_000, floor = 400_000)
    var sent = 0L
    var lost = 0L
    c.onSecond(sent, lost)
    repeat(60) {
      sent += 100; lost += 90
      c.onSecond(sent, lost)
    }
    assertEquals(400_000, c.bitrate)
    repeat(600) { sent += 100; c.onSecond(sent, lost) }
    assertEquals(4_500_000, c.bitrate)
  }

  @Test
  fun reconnectResetsCounters() {
    val c = LossRateController(4_500_000, 2_500_000)
    c.onSecond(1000, 10)
    // 重新連線，計數歸零：不能算成負的
    assertNull(c.onSecond(5, 0))
    assertEquals(0f, c.lossPercent, 0.01f)
  }

  @Test
  fun healthText() {
    val h = LinkHealth(85, 2.5f, 1800, 2500, "經中繼 tok")
    assertEquals("經中繼 tok · 延遲 85 ms · 掉包 2.5% · 送出 1800 kbps（目標 2500）", h.text)
  }
}
