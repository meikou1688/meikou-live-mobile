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
  fun dropsOnHeavyLossThenRecovers() {
    val c = LossRateController(4_500_000, 2_500_000)
    assertNull(c.onSecond(0, 0)) // 第一秒只記錄
    // 一秒送 200 個掉 40 個（20%）：要明顯降
    val down = c.onSecond(200, 40)
    assertTrue("要降：$down", down != null && down < 2_500_000 * 0.8)
    assertEquals(20f, c.lossPercent, 0.01f)
    // 降完先停 3 秒，就算還在掉也不再降（避免一路掉到底）
    var sent = 200L
    var lost = 40L
    repeat(3) { sent += 200; lost += 40; assertNull(c.onSecond(sent, lost)) }
    // 網路恢復：連續 3 秒好就升
    var ups = 0
    repeat(2) { sent += 200; if (c.onSecond(sent, lost) != null) ups++ }
    assertEquals(0, ups)
    sent += 200
    val up = c.onSecond(sent, lost)
    assertTrue("要升：$up", up != null && up > down!!)
  }

  @Test
  fun ordinary4gLossKeepsQuality() {
    // 4G 常見的零星掉包 5%，延遲穩定：SRT 補得回來，不能降畫質，還要往上升
    val c = LossRateController(4_500_000, 2_500_000)
    var sent = 0L
    var lost = 0L
    c.onSecond(sent, lost, 120)
    repeat(30) { i ->
      sent += 300; lost += 15
      val r = c.onSecond(sent, lost, 120 + (i % 3) * 20)
      assertTrue("第 $i 秒不該降：$r", r == null || r > 2_500_000)
    }
    assertEquals(4_500_000, c.bitrate)
  }

  @Test
  fun dropsWhenDelayRisesEvenWithoutLoss() {
    // 網路頻寬不夠、手機端排隊：不掉包但延遲一直變大，一定要降
    val c = LossRateController(4_500_000, 4_000_000)
    var sent = 0L
    c.onSecond(sent, 0, 120)
    repeat(2) { sent += 400; assertNull(c.onSecond(sent, 0, 120)) }
    sent += 400; assertNull(c.onSecond(sent, 0, 300))
    sent += 400
    val down = c.onSecond(sent, 0, 320)
    assertEquals(3_000_000, down)
    // 延遲多出兩倍以上：一秒就降
    val d = LossRateController(4_500_000, 4_000_000)
    d.onSecond(0, 0, 100)
    d.onSecond(400, 0, 100)
    assertEquals(3_000_000, d.onSecond(800, 0, 450))
  }

  @Test
  fun staysBelowCongestionPointForAWhile() {
    val c = LossRateController(4_500_000, 4_000_000)
    var sent = 0L
    c.onSecond(sent, 0, 100)
    sent += 400; c.onSecond(sent, 0, 100)
    sent += 400; assertEquals(3_000_000, c.onSecond(sent, 0, 500))
    // 之後網路一直很順：最多升到塞住時（4 Mbps）的 85%，不會馬上又衝上去
    repeat(50) { sent += 400; c.onSecond(sent, 0, 100) }
    assertEquals(3_400_000, c.bitrate)
    // 超過 60 秒沒再塞，才往上試
    repeat(20) { sent += 400; c.onSecond(sent, 0, 100) }
    assertTrue(c.bitrate > 3_400_000)
  }

  @Test
  fun fewPacketsLostDoNotDrop() {
    // 0.9 Mbps 一秒只有約 80 個封包：偶爾掉 2 個（2.5%）不能降畫質
    val c = LossRateController(4_500_000, 2_500_000)
    var sent = 0L
    var lost = 0L
    c.onSecond(sent, lost)
    repeat(30) { i ->
      sent += 40; if (i % 3 == 0) lost += 2
      assertNull("第 $i 秒不該降", c.onSecond(sent, lost)?.takeIf { it < 2_500_000 })
    }
  }

  @Test
  fun lossIsAveragedOverThreeSeconds() {
    val c = LossRateController(4_500_000, 2_500_000)
    c.onSecond(0, 0)
    c.onSecond(100, 0)
    c.onSecond(200, 0)
    c.onSecond(300, 6) // 最近 3 秒 300 個掉 6 個
    assertEquals(2f, c.lossPercent, 0.01f)
  }

  @Test
  fun shortText() {
    assertEquals("直連 · 掉包 0.5% · 延遲 85 ms", LinkHealth(85, 0.5f, 1800, 2500, "直連").short)
    assertEquals("掉包 3.0% · 延遲 120 ms", LinkHealth(120, 3f, 900, 1000, null).short)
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
