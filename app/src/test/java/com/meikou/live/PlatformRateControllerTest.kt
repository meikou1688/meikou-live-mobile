package com.meikou.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 直接推平台的自動畫質 */
class PlatformRateControllerTest {
  private val max = 4_500_000

  /** 簡單的網路：每秒送得出 linkBps，送不完的積在佇列；過時就清掉。回傳每秒的畫質 */
  private fun run(c: PlatformRateController, seconds: Int, link: (Int) -> Int): Pair<List<Int>, Double> {
    var queue = 0L; var worst = 0.0
    val rates = (0 until seconds).map { t ->
      val can = link(t) / 8L
      queue += (c.bitrate + 128_000) / 8L
      val out = minOf(queue, can)
      queue -= out
      worst = maxOf(worst, queue.toDouble() / can)
      c.onSecond(queue, out)
      if (c.stale) queue = 0
      c.bitrate
    }
    return rates to worst
  }

  @Test fun goodNetworkNeverTouchesQuality() {
    val c = PlatformRateController(max)
    assertTrue(run(c, 120) { 8_000_000 }.first.all { it == max })
  }

  @Test fun slowNetworkDropsAndComesBack() {
    val c = PlatformRateController(max)
    val (rates, worst) = run(c, 100) { if (it in 20 until 45) 1_000_000 else 8_000_000 }
    assertTrue("變慢 5 秒內要降到送得出去：${rates[25]}", rates[25] <= 1_000_000)
    assertTrue("積著的資料最多 8 秒：$worst", worst < 8)
    assertEquals("恢復 45 秒內回到最高畫質", max, rates[89])
  }

  @Test fun steadyLimitIsNotHammered() {
    val c = PlatformRateController(max)
    val rates = run(c, 300) { 2_500_000 }.first
    val drops = rates.zipWithNext().count { (a, b) -> b < a }
    assertTrue("一直在上限附近就少試：降了 $drops 次", drops <= 14)
    assertTrue("平均畫質不能太低：${rates.average()}", rates.drop(20).average() > 1_500_000)
  }

  @Test fun deadNetworkStopsAtFloor() {
    val c = PlatformRateController(max)
    repeat(60) { c.onSecond(3_000_000, 0) }
    assertEquals(PlatformRateController.FLOOR, c.bitrate)
    assertTrue(c.stale)
  }

  @Test fun heatLowersTheCeilingAndReleasesIt() {
    val c = PlatformRateController(max)
    assertEquals(1_800_000, c.heatLimit(0.4f))
    assertTrue(run(c, 60) { 8_000_000 }.first.all { it == 1_800_000 })
    assertNull(c.heatLimit(1f))
    assertEquals(max, run(c, 60) { 8_000_000 }.first.last())
  }
}
