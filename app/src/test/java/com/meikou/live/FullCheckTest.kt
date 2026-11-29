package com.meikou.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** v0.6.3 全面檢測補的測試：狀態列設定、所有小工具的擺放與存檔、圖層排序、動畫邊界 */
class FullCheckTest {

  @Test fun statsSettingSavedAndDefaultsOn() {
    assertEquals(true, Controls().showStats)
    assertEquals(false, Controls.fromJson(Controls(showStats = false).toJson()).showStats)
    // 舊版存檔沒有 stats 欄位：預設打開
    assertEquals(true, Controls.fromJson("{}").showStats)
  }

  @Test fun everyWidgetAnchorStaysOnScreen() {
    // 常見的小工具大小（以 1080p 為基準），直式、橫式、4K 都要在畫面裡
    val sizes = listOf(420 to 190, 820 to 104, 600 to 520, 1920 to 84, 360 to 424, 1200 to 300)
    val outs = listOf(1920 to 1080, 1080 to 1920, 3840 to 2160, 1280 to 720)
    for (a in Anchor.entries) for ((w, h) in sizes) for ((ow, oh) in outs) {
      val p = Fit.anchored(a, w, h, ow, oh)
      val ph = Fit.heightOf(p.w, w, h, ow, oh)
      val tag = "$a ${w}x$h in ${ow}x$oh → $p"
      assertTrue(tag, p.w in 0f..1.0001f)
      assertTrue(tag, p.x >= -0.0001f && p.x + p.w <= 1.0001f)
      assertTrue(tag, p.y >= -0.0001f && p.y + ph <= 1.0001f)
    }
  }

  @Test fun everyWidgetTypeSurvivesSaveAndLoad() {
    val layers = WidgetType.entries.mapIndexed { i, t ->
      Layer("w$i", LayerKind.WIDGET, t.label, widget = WidgetSpec(t, color = if (i % 2 == 0) 0xFF112233.toInt() else null,
        scoreA = i, scoreB = i * 2, chatTheme = ChatTheme.entries[i % ChatTheme.entries.size], fadeSec = i % 3, opacity = 0.5f),
        autoHide = i % 4, anim = LayerAnim.entries[i % LayerAnim.entries.size])
    }
    assertEquals(layers, LayerStore.fromJson(LayerStore.toJson(layers)))
  }

  @Test fun brokenLayerEntryIsSkippedNotFatal() {
    val ok = Layer("a", LayerKind.LOGO, "Logo", source = "res:logo")
    val json = LayerStore.toJson(listOf(ok)).dropLast(1) + ",{\"id\":\"x\",\"kind\":\"NOPE\"}]"
    assertEquals(listOf(ok), LayerStore.fromJson(json))
  }

  @Test fun layerOrderKeepsLongestCorrectRun() {
    val rnd = Random(7)
    repeat(300) {
      val n = rnd.nextInt(1, 9)
      val cur = (0 until n).map { "L$it" }
      val want = cur.shuffled(rnd).let { if (rnd.nextBoolean()) it.drop(1) else it }
      val keep = LayerOrder.stable(cur, want)
      // 留下來的在兩邊順序一樣
      assertEquals(cur.filter { it in keep }, want.filter { it in keep })
      // 而且是最長的：用暴力法比較長度
      val seq = want.filter { it in cur }.map { cur.indexOf(it) }
      val best = IntArray(seq.size) { 1 }.also { l -> for (i in seq.indices) for (j in 0 until i) if (seq[j] < seq[i]) l[i] = maxOf(l[i], l[j] + 1) }
      assertEquals(best.maxOrNull() ?: 0, keep.size)
    }
  }

  @Test fun animationsStartHiddenAndEndInPlace() {
    val p = Placement(0.1f, 0.7f, 0.4f)
    for (a in LayerAnim.entries) {
      assertEquals(0f, Anim.visibility(true, 0f), 1e-4f)
      assertEquals(1f, Anim.visibility(true, 1f), 1e-4f)
      assertEquals(0f, Anim.visibility(false, 1f), 1e-4f)
      val end = Anim.place(a, p, 0.2f, 1f, true, 1f)
      assertEquals("$a", p.x, end.x, 1e-4f); assertEquals("$a", p.y, end.y, 1e-4f); assertEquals("$a", p.w, end.w, 1e-4f)
    }
    // 滑入的起點要在畫面外
    assertTrue(Anim.place(LayerAnim.SLIDE_LEFT, p, 0.2f, 0f, true, 0f).let { it.x + it.w <= 0f })
    assertTrue(Anim.place(LayerAnim.SLIDE_RIGHT, p, 0.2f, 0f, true, 0f).x >= 1f)
  }

  @Test fun typewriterAndCountdownRules() {
    val t = WidgetSpec(WidgetType.TITLE_SIMPLE, text = "")
    assertEquals(400L, Widgets.typeDuration(t))
    assertEquals(2500L, Widgets.typeDuration(t.copy(text = "字".repeat(200))))
    // 會一直重畫的、QR、記分板不做打字機
    assertTrue(WidgetType.entries.filter { Widgets.typeable(it) }.none { it.tickMs > 0 || it == WidgetType.QR || it == WidgetType.SCOREBOARD })
    val cd = WidgetSpec(WidgetType.COUNTDOWN_BIG, seconds = 10)
    assertEquals(false, Widgets.isDone(cd, 9_999))
    assertEquals(true, Widgets.isDone(cd, 10_000))
    // 時鐘沒有「完成」
    assertEquals(false, Widgets.isDone(WidgetSpec(WidgetType.CLOCK_PLAIN, seconds = 1), 99_000))
  }

  @Test fun meterScale() {
    assertEquals(0f, Pcm.meter(0f), 0f)
    assertEquals(1f, Pcm.meter(1f), 1e-4f)
    assertEquals(0.5f, Pcm.meter(0.001f * 31.6228f), 0.01f) // -30 dB 在中間
  }
}

class SrtUrlTest {
  @Test fun passphraseJoinsWithQuestionMarkWhenNeeded() {
    // 有路徑、沒有 ?：密碼要用 ? 接，不然整個網址會壞掉
    assertEquals("srt://10.0.0.2:9001/cam1?passphrase=abc12345", srtWithStreamId("srt://10.0.0.2:9001/cam1", "x", "abc12345"))
    assertEquals("srt://10.0.0.2:9001?streamid=CAM+1&passphrase=abc12345", srtWithStreamId("srt://10.0.0.2:9001", "CAM 1", "abc12345"))
    assertEquals("srt://h:1?streamid=a&passphrase=p", srtWithStreamId("srt://h:1?streamid=a", "x", "p"))
    assertEquals("rtmp://h/app/key", srtWithStreamId("rtmp://h/app/key", "x", "p"))
  }
}

class StereoGainTest {
  @Test fun gainKeepsLeftAndRightSeparate() {
    // 左聲道有聲音、右聲道安靜（例如 USB 接收器只開一支麥克風）
    val b = ByteArray(400)
    for (i in 0 until 100) { VoiceFx.put(b, 2 * i, 8000); VoiceFx.put(b, 2 * i + 1, 0) }
    VoiceFx().apply { gain = 1.5f }.process(b)
    assertEquals(12000f / 32768f, VoiceFx.sample(b, 0), 0.001f)
    assertEquals(0f, VoiceFx.sample(b, 1), 0.0001f)
  }
}

class OrientationTest {
  @Test fun cameraAngleMatchesLibraryMapping() {
    // 和 RootEncoder 內部一致：ROTATION_0→0、90→270、180→180、270→90
    assertEquals(0, OrientationMath.glCameraOrientation(0))
    assertEquals(270, OrientationMath.glCameraOrientation(90))
    assertEquals(180, OrientationMath.glCameraOrientation(180))
    assertEquals(90, OrientationMath.glCameraOrientation(270))
  }

  @Test fun ignoresOtherAppsInOtherOrientation() {
    // 橫式直播中打開直式相簿：螢幕變直的，不能動推流畫面
    assertEquals(false, OrientationMath.shouldApply(0, outputPortrait = false))
    assertEquals(false, OrientationMath.shouldApply(180, outputPortrait = false))
    // 橫式倒過來拿：要跟著轉，畫面才不會顛倒
    assertEquals(true, OrientationMath.shouldApply(90, outputPortrait = false))
    assertEquals(true, OrientationMath.shouldApply(270, outputPortrait = false))
    assertEquals(true, OrientationMath.shouldApply(0, outputPortrait = true))
    assertEquals(false, OrientationMath.shouldApply(90, outputPortrait = true))
  }
}
