package com.meikou.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveGuardTest {
  @Test fun heatOnlyActsWhenSevere() {
    for (s in 0..2) assertEquals(HeatPlan.NORMAL, HeatPlan.of(s))
    val severe = HeatPlan.of(3); val critical = HeatPlan.of(4)
    assertTrue(severe.bitrateFactor < 1f && critical.bitrateFactor < severe.bitrateFactor)
    assertTrue(critical.maxFps < severe.maxFps)
    assertEquals(critical, HeatPlan.of(6))
  }

  @Test fun newSwitchesAreSavedWithSafeDefaults() {
    val old = Controls.fromJson("{}") // 從舊版升級
    assertTrue(old.quietLive); assertFalse("拒接電話一定要使用者自己打開", old.declineCalls)
    val k = Controls.fromJson(Controls(quietLive = false, declineCalls = true).toJson())
    assertFalse(k.quietLive); assertTrue(k.declineCalls)
  }
}
