@file:Suppress("unused", "UNUSED_PARAMETER", "PackageDirectoryMismatch")
package android.graphics

/*
 * 只給電腦上的單元測試用：用 Java2D 模擬 Android 的 Canvas／Paint／Bitmap，
 * 讓小工具、姓名標的繪圖程式在沒有手機的情況下也能真的畫出來、存成 PNG 檢查。
 * 只實作 APP 畫圖用到的那些方法（方法名稱、參數、回傳型別和 Android 完全一樣）。
 */

import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.font.FontRenderContext
import java.awt.font.TextAttribute
import java.awt.font.TextLayout
import java.awt.geom.AffineTransform
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage

class Bitmap private constructor(val image: BufferedImage) {
  enum class Config { ALPHA_8, RGB_565, ARGB_4444, ARGB_8888, RGBA_F16, HARDWARE, RGBA_1010102 }
  private var recycled = false
  fun getWidth(): Int = image.width
  fun getHeight(): Int = image.height
  fun isRecycled(): Boolean = recycled
  fun recycle() { recycled = true }
  fun eraseColor(c: Int) {
    val g = image.createGraphics(); g.composite = AlphaComposite.Src; g.color = java.awt.Color(c, true)
    g.fillRect(0, 0, image.width, image.height); g.dispose()
  }
  fun getPixel(x: Int, y: Int): Int = image.getRGB(x, y)
  companion object {
    @JvmStatic fun createBitmap(w: Int, h: Int, c: Config): Bitmap = Bitmap(BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB))
  }
}

open class Shader { enum class TileMode { CLAMP, REPEAT, MIRROR, DECAL } }

class LinearGradient(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val c0: Int, val c1: Int, val tile: Shader.TileMode) : Shader()

class PorterDuff { enum class Mode { CLEAR, SRC, DST, SRC_OVER, DST_OVER, SRC_IN, DST_IN, SRC_OUT, DST_OUT, SRC_ATOP, DST_ATOP, XOR, DARKEN, LIGHTEN, MULTIPLY, SCREEN, ADD, OVERLAY } }

class Typeface(val font: Font) {
  companion object {
    @JvmField val DEFAULT_BOLD = Typeface(Font(Font.SANS_SERIF, Font.BOLD, 12))
    @JvmStatic fun createFromAsset(am: android.content.res.AssetManager, path: String): Typeface = DEFAULT_BOLD
  }
}

class RectF(@JvmField var left: Float, @JvmField var top: Float, @JvmField var right: Float, @JvmField var bottom: Float) {
  fun height(): Float = bottom - top
  fun width(): Float = right - left
}

class Path {
  val p = Path2D.Float()
  fun moveTo(x: Float, y: Float) { p.moveTo(x, y) }
  fun lineTo(x: Float, y: Float) { p.lineTo(x, y) }
  fun close() { p.closePath() }
}

class Paint(flags: Int) {
  enum class Align { LEFT, CENTER, RIGHT }
  enum class Style { FILL, STROKE, FILL_AND_STROKE }
  enum class Cap { BUTT, ROUND, SQUARE }
  class FontMetrics { @JvmField var top = 0f; @JvmField var ascent = 0f; @JvmField var descent = 0f; @JvmField var bottom = 0f; @JvmField var leading = 0f }

  var col = 0xFF000000.toInt(); var size = 12f; var tf: Typeface = Typeface.DEFAULT_BOLD
  var align = Align.LEFT; var spacing = 0f; var shaderV: Shader? = null; var sty = Style.FILL; var stroke = 0f
  var shadowColor = 0; var shadowDy = 0f; var shadowR = 0f; var cap = Cap.BUTT

  fun setColor(c: Int) { col = c }
  fun setAlpha(a: Int) { col = (col and 0x00FFFFFF) or ((a.coerceIn(0, 255)) shl 24) }
  fun setTextSize(s: Float) { size = s }
  fun getTextSize(): Float = size
  fun setTypeface(t: Typeface?): Typeface? { if (t != null) tf = t; return t }
  fun setTextAlign(a: Align) { align = a }
  fun getTextAlign(): Align = align
  fun setLetterSpacing(v: Float) { spacing = v }
  fun setShader(s: Shader?): Shader? { shaderV = s; return s }
  fun setStyle(s: Style) { sty = s }
  fun setStrokeWidth(w: Float) { stroke = w }
  fun setStrokeCap(c: Cap) { cap = c }
  fun setShadowLayer(r: Float, dx: Float, dy: Float, c: Int) { shadowR = r; shadowDy = dy; shadowColor = c }

  // ----- 文字：主字型沒有的字（emoji、符號）改用系統字型，和手機一樣會退回其他字型 -----
  private fun fontFor(cp: Int): Font {
    val f = tf.font.deriveFont(size)
    if (f.canDisplay(cp)) return f
    return FALLBACKS.firstOrNull { it.canDisplay(cp) }?.deriveFont(Font.BOLD, size) ?: f
  }
  fun runs(t: String): List<Pair<String, Font>> {
    val out = ArrayList<Pair<String, Font>>(); val sb = StringBuilder(); var cur: Font? = null
    t.codePoints().forEach { cp ->
      val f = fontFor(cp)
      if (cur != null && f != cur) { out += sb.toString() to cur!!; sb.clear() }
      cur = f; sb.appendCodePoint(cp)
    }
    if (sb.isNotEmpty()) out += sb.toString() to cur!!
    return out
  }
  fun layout(s: String, f: Font): TextLayout? {
    if (s.isEmpty()) return null
    val attrs = HashMap<TextAttribute, Any>(); attrs[TextAttribute.FONT] = f
    if (spacing != 0f) attrs[TextAttribute.TRACKING] = spacing
    return TextLayout(java.text.AttributedString(s, attrs).iterator, FRC)
  }
  fun measureText(t: String): Float = runs(t).sumOf { (s, f) -> (layout(s, f)?.advance ?: 0f).toDouble() }.toFloat()
  fun getFontMetrics(): FontMetrics {
    val lm = tf.font.deriveFont(size).getLineMetrics("Ag國", FRC)
    return FontMetrics().apply { ascent = -lm.ascent; descent = lm.descent; top = -lm.ascent * 1.1f; bottom = lm.descent * 1.1f; leading = lm.leading }
  }

  companion object {
    const val ANTI_ALIAS_FLAG = 1
    val FRC = FontRenderContext(null, true, true)
    val FALLBACKS: List<Font> by lazy {
      val names = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.toSet()
      listOf("Noto Color Emoji", "Noto Emoji", "Symbola", "DejaVu Sans", "Noto Sans CJK TC", Font.SANS_SERIF)
        .filter { it in names || it == Font.SANS_SERIF }.map { Font(it, Font.PLAIN, 12) }
    }
  }
}

class Canvas(private val bitmap: Bitmap) {
  private val g: Graphics2D = bitmap.image.createGraphics().apply {
    setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
  }
  private val stack = ArrayList<Pair<AffineTransform, java.awt.Shape?>>()

  private fun apply(p: Paint?) {
    if (p == null) { g.paint = java.awt.Color.BLACK; return }
    val s = p.shaderV
    g.paint = if (s is LinearGradient) GradientPaint(s.x0, s.y0, java.awt.Color(s.c0, true), s.x1, s.y1, java.awt.Color(s.c1, true)) else java.awt.Color(p.col, true)
    g.stroke = BasicStroke(if (p.stroke <= 0f) 1f else p.stroke,
      when (p.cap) { Paint.Cap.ROUND -> BasicStroke.CAP_ROUND; Paint.Cap.SQUARE -> BasicStroke.CAP_SQUARE; else -> BasicStroke.CAP_BUTT }, BasicStroke.JOIN_MITER)
  }
  private fun shape(sh: java.awt.Shape, p: Paint) { apply(p); if (p.sty == Paint.Style.STROKE) g.draw(sh) else g.fill(sh) }

  fun drawColor(c: Int, m: PorterDuff.Mode) {
    val old = g.composite; g.composite = if (m == PorterDuff.Mode.CLEAR) AlphaComposite.Clear else AlphaComposite.SrcOver
    g.color = java.awt.Color(c, true); g.fill(Rectangle2D.Float(0f, 0f, bitmap.getWidth().toFloat(), bitmap.getHeight().toFloat())); g.composite = old
  }
  fun drawColor(c: Int) = drawColor(c, PorterDuff.Mode.SRC_OVER)
  fun drawRect(l: Float, t: Float, r: Float, b: Float, p: Paint) = shape(Rectangle2D.Float(l, t, r - l, b - t), p)
  fun drawRect(r: RectF, p: Paint) = drawRect(r.left, r.top, r.right, r.bottom, p)
  fun drawRoundRect(r: RectF, rx: Float, ry: Float, p: Paint) = shape(RoundRectangle2D.Float(r.left, r.top, r.width(), r.height(), rx * 2, ry * 2), p)
  fun drawCircle(cx: Float, cy: Float, r: Float, p: Paint) = shape(java.awt.geom.Ellipse2D.Float(cx - r, cy - r, r * 2, r * 2), p)
  fun drawLine(x0: Float, y0: Float, x1: Float, y1: Float, p: Paint) { apply(p); g.draw(java.awt.geom.Line2D.Float(x0, y0, x1, y1)) }
  fun drawPath(path: Path, p: Paint) = shape(path.p, p)
  // Android：0 度在 3 點鐘方向、順時針；Java2D：逆時針，所以角度取負
  fun drawArc(oval: RectF, start: Float, sweep: Float, useCenter: Boolean, p: Paint) =
    shape(java.awt.geom.Arc2D.Float(oval.left, oval.top, oval.width(), oval.height(), -start, -sweep,
      if (useCenter) java.awt.geom.Arc2D.PIE else java.awt.geom.Arc2D.OPEN), p)
  fun drawBitmap(b: Bitmap, x: Float, y: Float, p: Paint?) { g.drawImage(b.image, x.toInt(), y.toInt(), null) }
  fun save(): Int { stack += g.transform to g.clip; return stack.size }
  fun restore() { val (t, c) = stack.removeAt(stack.size - 1); g.transform = t; g.clip = c }
  fun clipRect(l: Float, t: Float, r: Float, b: Float): Boolean { g.clip(Rectangle2D.Float(l, t, r - l, b - t)); return true }
  fun rotate(deg: Float, px: Float, py: Float) { g.rotate(Math.toRadians(deg.toDouble()), px.toDouble(), py.toDouble()) }

  fun drawText(text: String, x: Float, y: Float, p: Paint) {
    val w = p.measureText(text)
    var cx = when (p.align) { Paint.Align.CENTER -> x - w / 2; Paint.Align.RIGHT -> x - w; else -> x }
    // 記錄字的筆畫（實際墨跡範圍）有沒有超出圖片＝在手機上會被切掉
    var ink: Rectangle2D? = null
    var ix = cx
    for ((s, f) in p.runs(text)) {
      val tl = p.layout(s, f) ?: continue
      val r = tl.bounds.let { Rectangle2D.Float((it.x + ix).toFloat(), (it.y + y).toFloat(), it.width.toFloat(), it.height.toFloat()) }
      ink = ink?.createUnion(r) ?: r; ix += tl.advance
    }
    ink?.let { r ->
      val box = g.transform.createTransformedShape(r).bounds2D
      if (text.isNotBlank() && (box.minX < -1.5 || box.minY < -1.5 || box.maxX > bitmap.getWidth() + 1.5 || box.maxY > bitmap.getHeight() + 1.5))
        Overflow.hits += "「${text.take(24)}」超出 ${bitmap.getWidth()}×${bitmap.getHeight()}：x %.0f–%.0f y %.0f–%.0f".format(box.minX, box.maxX, box.minY, box.maxY)
    }
    for ((s, f) in p.runs(text)) {
      val tl = p.layout(s, f) ?: continue
      if ((p.shadowColor ushr 24) != 0 && p.shadowR > 0f) { g.paint = java.awt.Color(p.shadowColor, true); tl.draw(g, cx, y + p.shadowDy) }
      apply(p); tl.draw(g, cx, y); cx += tl.advance
    }
  }
}

/** 文字超出圖片範圍的紀錄（測試會清空、讀取） */
object Overflow { val hits = ArrayList<String>() }
