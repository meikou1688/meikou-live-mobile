package com.meikou.live

import android.graphics.Overflow
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * 在電腦上真的把每種小工具、姓名標畫出來（用思源黑體粗體），擺到 1080p 畫面上存成 PNG，
 * 並自動檢查：有沒有畫出東西、文字有沒有超出自己的圖（手機上會被切掉）、擺好後有沒有超出直播畫面、
 * 打字機動畫中途大小會不會跳。圖片在 app/build/renders/。
 */
class RenderCheckTest {
  companion object {
    val out = File("build/renders").apply { deleteRecursively(); mkdirs() }

    @BeforeClass @JvmStatic fun font() {
      val f = Font.createFont(Font.TRUETYPE_FONT, File("src/main/assets/fonts/NotoSansTC-Bold.otf"))
      val field = Fonts::class.java.getDeclaredField("bold").apply { isAccessible = true }
      field.set(null, android.graphics.Typeface(f))
    }

    private val chat = listOf(
      ChatMessage("1", ChatSource.YOUTUBE, "小明", "哈囉大家好！"),
      ChatMessage("2", ChatSource.FACEBOOK, "Amy", "終於等到開播了，今天的主題是什麼呢？想聽更多手機直播的技巧"),
      ChatMessage("3", ChatSource.YOUTUBE, "阿洪", "讚讚讚👍"),
    )
  }

  private fun ink(b: BufferedImage): Float {
    var n = 0
    for (y in 0 until b.height step 2) for (x in 0 until b.width step 2) if ((b.getRGB(x, y) ushr 24) > 16) n++
    return n * 4f / (b.width * b.height)
  }

  /** 把圖層擺到輸出畫面上（和 StreamController.placeAt 一樣的換算） */
  private fun frame(items: List<Pair<BufferedImage, Placement>>, outW: Int, outH: Int, file: String) {
    val k = 0.5 // 存檔縮一半
    val img = BufferedImage((outW * k).toInt(), (outH * k).toInt(), BufferedImage.TYPE_INT_RGB)
    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    g.paint = java.awt.GradientPaint(0f, 0f, Color(58, 74, 92), img.width.toFloat(), img.height.toFloat(), Color(110, 90, 74))
    g.fillRect(0, 0, img.width, img.height)
    for ((b, p) in items) {
      val h = Fit.heightOf(p.w, b.width, b.height, outW, outH)
      g.drawImage(b, (p.x * outW * k).toInt(), (p.y * outH * k).toInt(), (p.w * outW * k).toInt(), (h * outH * k).toInt(), null)
    }
    g.dispose()
    ImageIO.write(img, "png", File(out, file))
  }

  @Test fun everyWidgetDrawsInsideItsBoxAndOnScreen() {
    val problems = ArrayList<String>()
    for (portrait in listOf(false, true)) {
      val outW = if (portrait) 1080 else 1920; val outH = if (portrait) 1920 else 1080
      val placed = ArrayList<Pair<String, Pair<BufferedImage, Placement>>>()
      for (t in WidgetType.entries) {
        val specs = buildList {
          add("預設" to WidgetSpec(t))
          if (t == WidgetType.CHAT) ChatTheme.entries.forEach { add(it.label to WidgetSpec(t, chatTheme = it)) }
          if (t.textLabel != null) add("長字" to WidgetSpec(t,
            text = if (t.multiline) "很長很長的一行文字測試看看會不會被切掉喔\n第二行" else if (t == WidgetType.QR) "https://www.youtube.com/@meikou/live" else "很長的標題文字測試會不會被切到邊緣",
            sub = if (t.subLabel != null) "副標題也放長一點看看會不會超出" else t.defSub))
        }
        for ((idx, pair) in specs.withIndex()) {
          val (label, spec) = pair
          val name = "${if (portrait) "直" else "橫"}_${t.name}_$label"
          val file = "${if (portrait) "P" else "L"}_${t.name}_$idx"
          Overflow.hits.clear()
          val ctx = WidgetCtx(scale = 1f, portrait = portrait, elapsedMs = 2500, chat = chat, nowRt = 100_000,
            chatSeen = chat.associate { it.id to 0L })
          val b = Widgets.render(spec, ctx)
          val img = b.image
          ImageIO.write(img, "png", File(out, "w_$file.png"))
          // 跑馬燈、新聞快訊本來就會從右邊捲進來、超出圖片；其他的文字超出＝被切掉
          if (t != WidgetType.TITLE_MARQUEE && t != WidgetType.NEWS_TICKER) Overflow.hits.forEach { problems += "$name：文字$it" }
          if (ink(img) < 0.003f) problems += "$name：幾乎是空白"
          if (Widgets.typeable(t)) {
            val half = Widgets.render(spec, ctx.copy(reveal = 0.5f))
            if (half.getWidth() != b.getWidth() || half.getHeight() != b.getHeight()) problems += "$name：打字機中途大小會跳"
          }
          val p = Fit.anchored(t.anchor, (b.getWidth()), (b.getHeight()), outW, outH)
          val ph = Fit.heightOf(p.w, b.getWidth(), b.getHeight(), outW, outH)
          if (p.x < -0.001f || p.y < -0.001f || p.x + p.w > 1.001f || p.y + ph > 1.001f) problems += "$name：擺好後超出直播畫面 $p"
          if (label == "預設" || (t == WidgetType.CHAT && label == ChatTheme.DARK.label)) placed += file to (img to p)
        }
      }
      // 720p、4K 的縮放也要畫得下
      for (sc in listOf(1280f / 1920f, 2f)) for (t in WidgetType.entries) {
        Overflow.hits.clear()
        val b = Widgets.render(WidgetSpec(t), WidgetCtx(scale = sc, portrait = portrait, elapsedMs = 2500, chat = chat, nowRt = 100_000,
          chatSeen = chat.associate { it.id to 0L }))
        if (t != WidgetType.TITLE_MARQUEE && t != WidgetType.NEWS_TICKER) Overflow.hits.forEach { problems += "${t.name} 縮放 $sc：文字$it" }
        if (ink(b.image) < 0.003f) problems += "${t.name} 縮放 $sc：幾乎是空白"
      }
      // 每個預設樣子各擺一張整個畫面，人工看比例、位置
      placed.forEach { (name, it) -> frame(listOf(it), outW, outH, "frame_$name.png") }
    }
    File(out, "problems_widgets.txt").writeText(problems.joinToString("\n"), Charsets.UTF_8)
    assertTrue(problems.joinToString("\n"), problems.isEmpty())
  }

  @Test fun everyLowerThirdDrawsInsideItsBox() {
    val problems = ArrayList<String>()
    val cases = listOf(
      "一般" to LowerThird("王小明", "Meikou Live 主持人"),
      "長標題" to LowerThird("非常長的節目名稱測試三十個字以內的標題會怎樣呢", ""),
      "只有副標" to LowerThird("", "只有副標題"),
      "英文下伸字母" to LowerThird("Meikou Live Studio gjpqy", "English subtitle gjpqy"),
    )
    for (style in LtStyle.entries) for ((idx, pair) in cases.withIndex()) {
      val (label, lt) = pair
      val name = "${style.label}_$label"
      val file = "${style.name}_$idx"
      Overflow.hits.clear()
      val b = OverlayBitmaps.lowerThird(lt.copy(style = style), 1f) ?: run { problems += "$name：畫不出來"; continue }
      ImageIO.write(b.image, "png", File(out, "lt_$file.png"))
      Overflow.hits.forEach { problems += "$name：文字$it" }
      if (ink(b.image) < 0.01f) problems += "$name：幾乎是空白"
      for (portrait in listOf(false, true)) {
        val outW = if (portrait) 1080 else 1920; val outH = if (portrait) 1920 else 1080
        val p = Fit.auto(LayerKind.TEXT, b.getWidth(), b.getHeight(), outW, outH)
        val ph = Fit.heightOf(p.w, b.getWidth(), b.getHeight(), outW, outH)
        if (p.x < 0f || p.y < 0f || p.x + p.w > 1.001f || p.y + ph > 1.001f) problems += "$name（${if (portrait) "直" else "橫"}）：擺好後超出畫面 $p"
        if (label == "一般" || label == "長標題") frame(listOf(b.image to p), outW, outH, "frame_lt_${if (portrait) "P" else "L"}_$file.png")
      }
    }
    File(out, "problems_lt.txt").writeText(problems.joinToString("\n"), Charsets.UTF_8)
    assertTrue(problems.joinToString("\n"), problems.isEmpty())
  }
}
