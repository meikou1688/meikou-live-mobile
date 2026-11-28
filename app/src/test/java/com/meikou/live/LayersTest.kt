package com.meikou.live

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class LayersTest {
  private fun near(a: Float, b: Float, eps: Float = 0.002f) = assertTrue("$a ≠ $b", abs(a - b) < eps)

  @Test fun fullHdImageFillsFullHdLandscape() {
    val p = Fit.auto(LayerKind.IMAGE, 1920, 1080, 1920, 1080)
    assertEquals(Placement(0f, 0f, 1f), p)
  }

  @Test fun sameAspectFillsAtAnyResolution() {
    // 720p 的封面放在 1080p、4K 直播也是滿版
    assertEquals(Placement(0f, 0f, 1f), Fit.auto(LayerKind.IMAGE, 1280, 720, 1920, 1080))
    assertEquals(Placement(0f, 0f, 1f), Fit.auto(LayerKind.IMAGE, 1920, 1080, 3840, 2160))
    // 直式 1080×1920 放直式畫面也滿版
    assertEquals(Placement(0f, 0f, 1f), Fit.auto(LayerKind.VIDEO, 1080, 1920, 1080, 1920))
  }

  @Test fun bannerKeepsNativeSizeCentered() {
    // 1920×200 的橫幅：寬度剛好滿，高度 200/1080，置中
    val p = Fit.auto(LayerKind.IMAGE, 1920, 200, 1920, 1080)
    near(p.w, 1f); near(p.x, 0f)
    near(Fit.heightOf(p.w, 1920, 200, 1920, 1080), 200f / 1080f)
    near(p.y, (1f - 200f / 1080f) / 2f)
  }

  @Test fun smallLogoImageKeepsPixelSizeOn1080pBasis() {
    // 480×270 的圖在 4K 輸出時，大小跟 1080p 一樣（1/4 寬）
    val p = Fit.auto(LayerKind.IMAGE, 480, 480, 3840, 2160)
    near(p.w, 0.25f)
  }

  @Test fun portraitImageOnLandscapeFitsHeight() {
    val p = Fit.auto(LayerKind.IMAGE, 1080, 1920, 1920, 1080)
    near(Fit.heightOf(p.w, 1080, 1920, 1920, 1080), 1f)
    near(p.y, 0f)
    near(p.x, (1f - p.w) / 2f)
  }

  @Test fun textGoesBottomLeftAndStickerCenter() {
    val t = Fit.auto(LayerKind.TEXT, 600, 142, 1920, 1080)
    near(t.x, 0.04f)
    assertTrue(t.y > 0.6f)
    val s = Fit.auto(LayerKind.STICKER, 512, 512, 1920, 1080)
    near(s.x + s.w / 2, 0.5f)
  }

  @Test fun fillUsesWholeWidthOrHeight() {
    val wide = Fit.fill(2000, 500, 1920, 1080)
    near(wide.w, 1f)
    val tall = Fit.fill(500, 1000, 1920, 1080)
    near(Fit.heightOf(tall.w, 500, 1000, 1920, 1080), 1f)
  }

  @Test fun clampKeepsLayerReachable() {
    val c = Fit.clamp(Placement(5f, -5f, 10f), 0.2f)
    near(c.w, 3f)
    assertTrue(c.x <= 0.96f)
    assertTrue(c.y + 0.2f >= 0.04f)
  }

  @Test fun layerJsonRoundTrip() {
    val list = listOf(
      Layer("a", LayerKind.IMAGE, "封面", source = "/x/a.png", srcW = 1920, srcH = 1080, land = Placement(0.1f, 0.2f, 0.5f)),
      Layer("b", LayerKind.TEXT, "主持人", visible = false, text = LowerThird("王小明", "主持人", LtStyle.NEWS, 0xFF112233.toInt(), null)),
      Layer("c", LayerKind.VIDEO, "片頭", source = "content://m/1", loop = true, volume = 0.6f, port = Placement(0f, 0f, 1f), flipV = true),
      Layer("d", LayerKind.STICKER, "煙火", source = "asset:stickers/anim/fireworks_color.gif", gif = true, srcW = 400, srcH = 400),
    )
    val back = LayerStore.fromJson(LayerStore.toJson(list))
    assertEquals(list, back)
  }

  @Test fun brokenJsonEntriesAreSkipped() {
    val back = LayerStore.fromJson("""[{"id":"x","kind":"NOPE"},{"id":"y","kind":"LOGO","name":"L"}]""")
    assertEquals(1, back.size)
    assertEquals("y", back[0].id)
  }

  @Test fun mixAddsAndClips() {
    val dst = ByteArray(6)
    fun put(i: Int, v: Int) { dst[2 * i] = (v and 0xFF).toByte(); dst[2 * i + 1] = (v shr 8).toByte() }
    fun get(i: Int) = ((dst[2 * i + 1].toInt()) shl 8) or (dst[2 * i].toInt() and 0xFF)
    put(0, 1000); put(1, 30000); put(2, -30000)
    Pcm.mixInto(dst, shortArrayOf(500, 10000, -10000), 3, 1f)
    assertEquals(1500, get(0))
    assertEquals(32767, get(1))
    assertEquals(-32768, get(2))
    Pcm.mixInto(dst, shortArrayOf(1000, 0, 0), 1, 0.5f)
    assertEquals(2000, get(0))
  }

  @Test fun resamplerConvertsRateAndChannels() {
    // 48kHz 單聲道 → 44.1kHz 立體聲：樣本數比例正確、左右相同、數值連續
    val rs = LinearResampler(48_000, 44_100, 1)
    val out = ArrayList<Short>()
    val ramp = ShortArray(4800) { (it * 5).toShort() }
    rs.process(ramp, 2400) { l, r -> assertEquals(l, r); out.add(l) }
    rs.process(ShortArray(2400) { ((it + 2400) * 5).toShort() }, 2400) { l, r -> out.add(l) }
    val expected = 4800 * 44_100 / 48_000
    assertTrue("${out.size} vs $expected", abs(out.size - expected) <= 2)
    // 線性上升，不應該有跳動（接縫處也是）
    for (i in 1 until out.size) {
      val d = out[i] - out[i - 1]
      assertTrue("step $d at $i", d in 4..7)
    }
  }

  @Test fun resamplerStereoPassThrough() {
    val rs = LinearResampler(44_100, 44_100, 2)
    val out = ArrayList<Pair<Short, Short>>()
    rs.process(shortArrayOf(1, -1, 2, -2, 3, -3, 4, -4), 8) { l, r -> out.add(l to r) }
    assertEquals(listOf<Pair<Short, Short>>(1.toShort() to (-1).toShort(), 2.toShort() to (-2).toShort(), 3.toShort() to (-3).toShort()), out)
  }

  @Test fun colorMatrixChainMatchesManual() {
    // 先放大紅色再去飽和＝灰色加權不同；identity 串接不變
    assertArrayEquals(Cm.identity(), Cm.chain(Cm.identity(), Cm.identity()), 1e-6f)
    val m = Cm.chain(Cm.scale(2f, 1f, 1f), Cm.saturation(0f))
    near(m[0], 0.2126f * 2f, 1e-4f)
    near(m[1], 0.7152f, 1e-4f)
  }

  @Test fun reorderMovesOnlyTheDraggedLayer() {
    // 把最下面的 A 拖到最上面：B、C、D 都不用動
    assertEquals(setOf("B", "C", "D"), LayerOrder.stable(listOf("A", "B", "C", "D"), listOf("B", "C", "D", "A")))
    // 把 D 拖到中間
    assertEquals(setOf("A", "B", "C"), LayerOrder.stable(listOf("A", "B", "C", "D"), listOf("A", "D", "B", "C")))
    // 沒變
    assertEquals(setOf("A", "B"), LayerOrder.stable(listOf("A", "B"), listOf("A", "B")))
    assertEquals(emptySet<String>(), LayerOrder.stable(emptyList(), listOf("A")))
  }

  @Test fun stickerIndexIsValid() {
    val root = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.exists() }
    val cats = StickerCatalog.parse(File(root, "stickers/index.json").readText())
    val names = cats.map { it.name }
    assertTrue(names.containsAll(listOf("動畫", "慶祝", "車子", "帽子圍巾", "表情", "國旗")))
    cats.flatMap { it.items }.forEach {
      assertTrue(it.file, File(root, it.file).exists())
      assertTrue(it.thumb, File(root, it.thumb).exists())
      assertTrue(it.w > 0 && it.h > 0)
    }
    val flags = cats.first { it.id == "flags" }.items
    assertEquals("台灣", flags.first().name)
    assertTrue(flags.size > 200)
  }
}
