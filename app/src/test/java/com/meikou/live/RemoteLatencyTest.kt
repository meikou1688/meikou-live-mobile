package com.meikou.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteLatencyTest {
  private fun run(seconds: Int, l: RemoteLatency = RemoteLatency(), f: (Int) -> Pair<Int, Float>): Int? {
    var r: Int? = null
    for (i in 0 until seconds) f(i).let { r = l.onSecond(it.first, it.second) }
    return r
  }

  @Test fun shortSessionDecidesNothing() = assertNull(run(29) { 114 to 0.2f })

  @Test fun goodLineGetsTheShorterBuffer() = assertEquals(700, run(60) { 114 to 0.2f })

  @Test fun fewSpikesDoNotMatter() = assertEquals(700, run(60) { (if (it % 20 == 0) 600 else 114) to 0.5f })

  @Test fun relayedOrLossyLineKeepsOneSecond() {
    assertEquals(1000, run(60) { 240 to 0f })
    assertEquals(1000, run(60) { 90 to 5f })
    assertEquals(1000, run(60) { (if (it % 4 == 0) 400 else 110) to 0f })
  }

  @Test fun goesBackToOneSecondWhenTheLineGetsWorse() {
    val l = RemoteLatency()
    assertEquals(700, run(60, l) { 114 to 0f })
    assertEquals(1000, run(60, l) { 300 to 0f })
  }

  @Test fun unknownRttIsIgnored() = assertNull(run(60) { 0 to 0f })
}
