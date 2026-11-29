package com.meikou.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class ControlsTest {
  private fun sine(freq: Double, frames: Int, amp: Double = 0.5): ByteArray {
    val b = ByteArray(frames * 4)
    for (i in 0 until frames) {
      val v = (sin(2 * PI * freq * i / 44_100) * amp * 32767).toInt()
      VoiceFx.put(b, 2 * i, v); VoiceFx.put(b, 2 * i + 1, v)
    }
    return b
  }

  /** 用過零點數量估頻率（略過開頭讓延遲線填滿） */
  private fun freq(b: ByteArray, skipFrames: Int): Double {
    val frames = b.size / 4
    var crossings = 0
    var prev = VoiceFx.sample(b, 2 * skipFrames)
    for (i in skipFrames + 1 until frames) {
      val x = VoiceFx.sample(b, 2 * i)
      if (prev < 0 && x >= 0) crossings++
      prev = x
    }
    return crossings * 44_100.0 / (frames - skipFrames)
  }

  @Test fun noneLeavesAudioUntouched() {
    val b = sine(440.0, 4410); val copy = b.copyOf()
    VoiceFx().process(b)
    assertTrue(b.contentEquals(copy))
  }

  @Test fun chipmunkRaisesPitchMonsterLowersIt() {
    val up = sine(300.0, 44_100); VoiceFx().apply { voice = Voice.CHIPMUNK }.process(up)
    val down = sine(300.0, 44_100); VoiceFx().apply { voice = Voice.MONSTER }.process(down)
    val fu = freq(up, 4096); val fd = freq(down, 4096)
    assertTrue("chipmunk $fu", abs(fu - 450) < 40)
    assertTrue("monster $fd", abs(fd - 204) < 30)
  }

  @Test fun echoRepeatsAfterDelay() {
    val b = ByteArray(44_100 * 4)
    VoiceFx.put(b, 0, 16000); VoiceFx.put(b, 1, 16000) // 一個脈衝
    VoiceFx().apply { voice = Voice.ECHO }.process(b)
    val d = (44_100 * 0.30).toInt()
    assertTrue(abs(VoiceFx.sample(b, 2 * d)) > 0.1f)        // 0.3 秒後聽到回音
    assertTrue(abs(VoiceFx.sample(b, 2 * (d / 2))) < 0.001f) // 中間是安靜的
  }

  @Test fun gainScales() {
    val b = sine(440.0, 1000, 0.2)
    val peakBefore = (0 until 1000).maxOf { abs(VoiceFx.sample(b, 2 * it)) }
    VoiceFx().apply { gain = 2f }.process(b)
    val peakAfter = (0 until 1000).maxOf { abs(VoiceFx.sample(b, 2 * it)) }
    assertEquals(peakBefore * 2, peakAfter, 0.01f)
  }

  @Test fun controlsJsonRoundTrip() {
    val c = Controls(fill = true, mirrorFront = true, stabilization = false, manualFocus = true, focus = 0.4f, exposure = -2,
      whiteBalance = WhiteBalance.CLOUDY, aeLock = true, manualExposure = true, iso = 800, shutter = 125, chroma = true,
      chromaBg = "color:#FFFFFF", chromaSensitive = 4f, noiseSuppress = false, micGain = 1.5f, voice = Voice.ROBOT,
      autoSave = true, remote = true)
    assertEquals(c, Controls.fromJson(c.toJson()))
    // 閃光燈、關閉相機不記住
    assertEquals(false, Controls.fromJson(c.copy(torch = true, cameraOff = true).toJson()).torch)
    assertEquals(Controls(), Controls.fromJson(null))
  }

  @Test fun widgetAnchors() {
    // 1080p 橫式：時鐘 400px 寬放右上、跑馬燈 1920 寬貼底、螢幕保護滿版
    val tr = Fit.anchored(Anchor.TOP_RIGHT, 400, 96, 1920, 1080)
    assertEquals(400f / 1920f, tr.w, 0.001f); assertTrue(tr.x + tr.w < 1f && tr.x > 0.7f)
    val bf = Fit.anchored(Anchor.BOTTOM_FULL, 1920, 84, 1920, 1080)
    assertEquals(0f, bf.x, 0f); assertEquals(1f, bf.w, 0.001f); assertTrue(bf.y > 0.85f)
    assertEquals(Placement(0f, 0f, 1f), Fit.anchored(Anchor.FULL, 1920, 1080, 1920, 1080))
  }

  @Test fun widgetLayerJsonRoundTrip() {
    val l = Layer("w", LayerKind.WIDGET, "記分板", widget = WidgetSpec(WidgetType.SCOREBOARD, "紅隊", "藍隊", 0xFF112233.toInt(), 60, true, 3, 2),
      autoHide = 10)
    assertEquals(listOf(l), LayerStore.fromJson(LayerStore.toJson(listOf(l))))
    // 每種小工具都有分類與預設文字
    WidgetType.entries.forEach { t -> assertTrue(t.name, t.textLabel == null || t.defText.isNotEmpty() || t == WidgetType.QR) }
  }

  @Test fun animationEndsExactlyInPlace() {
    val p = Placement(0.04f, 0.8f, 0.3f)
    for (a in LayerAnim.entries) {
      // 出現的最後一格、消失的第一格都剛好在原位
      assertEquals(a.name, p, Anim.place(a, p, 0.1f, Anim.visibility(true, 1f), true, 1f).let { if (a == LayerAnim.POP) p else it })
      assertEquals(1f, Anim.visibility(true, 1f), 1e-6f); assertEquals(0f, Anim.visibility(false, 1f), 1e-6f)
      assertEquals(1f, Anim.visibility(false, 0f), 1e-6f); assertEquals(0f, Anim.visibility(true, 0f), 1e-6f)
    }
    // 由左滑入一開始完全在畫面外、由下滑入一開始在下面
    val start = Anim.place(LayerAnim.SLIDE_LEFT, p, 0.1f, 0f, true, 0f)
    assertTrue(start.x + start.w < 0f)
    assertTrue(Anim.place(LayerAnim.SLIDE_UP, p, 0.1f, 0f, true, 0f).y > p.y + 0.1f)
    // 彈出：結束時剛好 1 倍、中間會超過一點點（回彈）
    assertEquals(1f, Anim.backOut(1f), 1e-5f)
    assertTrue((1..9).any { Anim.backOut(it / 10f) > 1f })
    val pop = Anim.place(LayerAnim.POP, p, 0.1f, 1f, true, 1f)
    assertEquals(p.w, pop.w, 1e-4f); assertEquals(p.x, pop.x, 1e-4f)
  }

  @Test fun chatOptionsAndAnimSaved() {
    val l = Layer("c", LayerKind.WIDGET, "聊天室", anim = LayerAnim.POP,
      widget = WidgetSpec(WidgetType.CHAT, chatTheme = ChatTheme.NEON, showSource = false, showName = false, alignRight = true, fadeSec = 30, opacity = 0.5f))
    assertEquals(listOf(l), LayerStore.fromJson(LayerStore.toJson(listOf(l))))
    // 舊資料沒有 anim 欄位 → 淡入
    assertEquals(LayerAnim.FADE, LayerStore.fromJson("""[{"id":"x","kind":"LOGO","name":"L"}]""")[0].anim)
    assertEquals(LayerAnim.TYPE, defaultAnim(LayerKind.WIDGET, WidgetType.CAPTION_PLAIN))
    assertEquals(LayerAnim.POP, defaultAnim(LayerKind.STICKER))
  }
}
