package com.meikou.live

import com.meikou.live.ui.meterDelay
import com.meikou.live.ui.meterStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 省電：畫面沒有變的時候就不要一直重畫 */
class PowerTest {
  @Test
  fun meterFallsToZeroAndThenRests() {
    var v = meterStep(0f, 1f)
    assertEquals(1f, v, 0f)
    var steps = 0
    while (v > 0f && steps < 1000) { v = meterStep(v, 0f); steps++ }
    assertEquals(0f, v, 0f)
    assertTrue("安靜後要在 2 秒內停止重畫，實際 ${steps * 40} ms", steps * 40 <= 2000)
    assertEquals(40L, meterDelay(fresh = true, level = 0f))
    assertEquals(40L, meterDelay(fresh = false, level = 0.5f))
    assertEquals(250L, meterDelay(fresh = false, level = 0f))
  }

  @Test
  fun chatRedrawsFastOnlyWhileMoving() {
    val spec = WidgetSpec(WidgetType.CHAT)
    val now = 100_000L
    assertEquals("沒有留言", 200L, Widgets.chatTickMs(spec, emptyList(), now))
    assertEquals("剛收到、還沒畫過", 40L, Widgets.chatTickMs(spec, listOf(now - 9000, null), now))
    assertEquals("正在滑入", 40L, Widgets.chatTickMs(spec, listOf(now - 9000, now - 100), now))
    assertEquals("都停好了", 200L, Widgets.chatTickMs(spec, listOf(now - 9000, now - 3000), now))
    assertEquals("霓虹一直在呼吸", 40L, Widgets.chatTickMs(spec.copy(chatTheme = ChatTheme.NEON), listOf(now - 9000), now))
    val fade = spec.copy(fadeSec = 5)
    assertEquals("還沒到淡出", 200L, Widgets.chatTickMs(fade, listOf(now - 3000), now))
    assertEquals("正在淡出", 40L, Widgets.chatTickMs(fade, listOf(now - 5200), now))
    assertEquals("已經消失", 200L, Widgets.chatTickMs(fade, listOf(now - 9000), now))
  }
}
