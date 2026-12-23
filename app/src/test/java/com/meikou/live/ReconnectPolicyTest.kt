package com.meikou.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 斷線重連的規則（整段流程的模擬在 tools/srt-sim/outage.sh、rtmp-outage.sh） */
class ReconnectPolicyTest {
  @Test
  fun oneOutageSchedulesOneReconnect() {
    val g = RetryGate()
    g.onStarted(); g.onConnected()
    assertEquals(1_000L, g.onFailed())
    assertNull("同一次斷線的第二個失敗不要再排重連", g.onFailed())
    g.onStarted()
    assertEquals("重連又失敗，要再排一次", 1_000L, g.onFailed())
  }

  @Test
  fun backsOffButNeverMoreThanFiveSeconds() {
    val g = RetryGate()
    val waits = List(100) { g.onStarted(); g.onFailed()!! }
    assertEquals(1_000L, waits.first())
    assertEquals(5_000L, waits.max())
    assertTrue(waits.zipWithNext().all { (a, b) -> b >= a })
    g.onStarted(); g.onConnected()
    assertEquals("連上後再斷，要從最快的間隔開始", 1_000L, g.onFailed())
  }

  @Test
  fun keepsTryingForAboutAnHourOnceLive() {
    val g = RetryGate()
    // SRT 每次嘗試最多等 5 秒才知道失敗
    val ms = (0 until ReconnectPolicy.RETRIES_AFTER_LIVE).sumOf { g.onStarted(); g.onFailed()!! + 5_000L }
    assertTrue("實際 ${ms / 60_000} 分鐘", ms >= 60 * 60_000L)
  }

  @Test
  fun stallNeedsEightSecondsWithNothingSent() {
    val s = StallDetector()
    assertFalse(s.onSecond(1000))
    repeat(7) { assertFalse("第 ${it + 1} 秒", s.onSecond(1000)) }
    assertTrue(s.onSecond(1000))
    assertFalse("只回一次", s.onSecond(1000))
  }

  @Test
  fun slowNetworkIsNotAStall() {
    val s = StallDetector()
    var bytes = 0L
    repeat(120) { if (it % 5 == 0) bytes += 1300; assertFalse(s.onSecond(bytes)) }
  }
}
