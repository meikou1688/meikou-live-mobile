package com.meikou.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 濾鏡。實際效果用 RootEncoder 內建的 OpenGL 濾鏡（StreamController.applyEffects）；
 * preview 是給縮圖用的近似色彩矩陣（4×5，Android ColorMatrix 格式）。
 */
enum class FilterPreset(val label: String, val preview: FloatArray) {
  NONE("原圖", Cm.identity()),
  CLEAR("清透", Cm.chain(Cm.saturation(1.25f), Cm.contrast(1.08f))),
  VIVID("鮮豔", Cm.chain(Cm.saturation(1.55f), Cm.contrast(1.12f))),
  SOFT("柔和", Cm.chain(Cm.saturation(0.75f), Cm.contrast(0.9f), Cm.lift(0.05f))),
  WARM("暖陽", Cm.scale(1.12f, 1.02f, 0.82f)),
  COOL("冷調", Cm.scale(0.86f, 1.0f, 1.16f)),
  RETRO("復古", Cm.chain(Cm.saturation(0.7f), Cm.scale(1.1f, 1.0f, 0.78f), Cm.contrast(0.88f), Cm.lift(0.07f))),
  EARLY("晨光", Cm.chain(Cm.saturation(0.85f), Cm.scale(1.14f, 1.04f, 0.84f), Cm.lift(0.05f))),
  LOMO("LOMO", Cm.chain(Cm.saturation(1.35f), Cm.contrast(1.3f), Cm.scale(1.0f, 1.06f, 0.9f))),
  SEPIA("懷舊", Cm.sepia()),
  MONO("黑白", Cm.saturation(0f)),
}

/** 色彩矩陣小工具（只給濾鏡縮圖用） */
object Cm {
  fun identity() = floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
  fun scale(r: Float, g: Float, b: Float) = floatArrayOf(r, 0f, 0f, 0f, 0f, 0f, g, 0f, 0f, 0f, 0f, 0f, b, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
  fun saturation(s: Float): FloatArray {
    val lr = 0.2126f * (1 - s); val lg = 0.7152f * (1 - s); val lb = 0.0722f * (1 - s)
    return floatArrayOf(lr + s, lg, lb, 0f, 0f, lr, lg + s, lb, 0f, 0f, lr, lg, lb + s, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
  }
  fun contrast(c: Float): FloatArray { val t = 128f * (1 - c); return floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f) }
  fun lift(a: Float): FloatArray { val t = 255f * a; return floatArrayOf(1 - a, 0f, 0f, 0f, t, 0f, 1 - a, 0f, 0f, t, 0f, 0f, 1 - a, 0f, t, 0f, 0f, 0f, 1f, 0f) }
  fun sepia() = floatArrayOf(0.393f, 0.769f, 0.189f, 0f, 0f, 0.349f, 0.686f, 0.168f, 0f, 0f, 0.272f, 0.534f, 0.131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)
  /** 依序套用：先 a 再 b … */
  fun chain(vararg ms: FloatArray): FloatArray = ms.reduce { acc, m -> mul(m, acc) }
  private fun mul(a: FloatArray, b: FloatArray): FloatArray {
    val r = FloatArray(20)
    for (i in 0 until 4) {
      for (j in 0 until 5) {
        var v = if (j == 4) a[i * 5 + 4] else 0f
        for (k in 0 until 4) v += a[i * 5 + k] * b[k * 5 + j]
        r[i * 5 + j] = v
      }
    }
    return r
  }
}

enum class Corner(val label: String) { TOP_LEFT("左上"), TOP_RIGHT("右上"), BOTTOM_LEFT("左下"), BOTTOM_RIGHT("右下") }

/** 美顏與濾鏡（疊加的圖片、文字都在圖層裡） */
data class Effects(
  val smooth: Boolean = false,
  /** 美白 0–1 */
  val whiten: Float = 0f,
  val preset: FilterPreset = FilterPreset.NONE,
)

/** 姓名標可以選的顏色 */
val LT_COLORS: List<Int> = listOf(
  0xFFF5F6F8, 0xFF0E0F12, 0xFFE0263A, 0xFFF26B1D, 0xFFF5C518, 0xFF2FD1A4,
  0xFF1FA37A, 0xFF2F6FEB, 0xFF0B2A5B, 0xFF7C4DFF, 0xFFE84393, 0xFF8B5E34,
).map { it.toInt() }

object OverlayBitmaps {
  private const val RED = 0xFFE0263A.toInt()
  private const val INK = 0xFF0E0F12.toInt()
  private const val PAPER = 0xFFF5F6F8.toInt()
  private const val NAVY = 0xFF0B2A5B.toInt()
  private const val SKY = 0xFFE8EEF7.toInt()
  private const val MINT = 0xFF2FD1A4.toInt()
  private const val GOLD = 0xFFE8C468.toInt()

  /** 各樣式的預設主標底色、副標底色 */
  fun defaults(style: LtStyle): Pair<Int, Int> = when (style) {
    LtStyle.CLASSIC -> PAPER to RED
    LtStyle.NEWS -> NAVY to SKY
    LtStyle.BRAND -> MINT to INK
    LtStyle.MINIMAL -> 0xC0101114.toInt() to RED
    LtStyle.GOLD -> 0xFF121212.toInt() to GOLD
    LtStyle.PILL -> PAPER to RED
    LtStyle.PLAIN -> android.graphics.Color.WHITE to 0xFFF5C518.toInt()
  }

  /** 底色夠亮就用深色字，否則白字 */
  fun textOn(bg: Int): Int {
    val r = (bg shr 16 and 0xFF) / 255f; val g = (bg shr 8 and 0xFF) / 255f; val b = (bg and 0xFF) / 255f
    val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
    return if (lum > 0.6f) INK else android.graphics.Color.WHITE
  }

  /**
   * 下標（姓名標）。以 1080p 為基準畫，scale＝輸出長邊/1920（4K 時是 2，字一樣清楚）。
   */
  fun lowerThird(lt: LowerThird, scale: Float = 1f): Bitmap? {
    val title = lt.title.trim(); val sub = lt.subtitle.trim()
    if (title.isEmpty() && sub.isEmpty()) return null
    val (dMain, dSub) = defaults(lt.style)
    val main = lt.mainColor ?: dMain
    val subBg = lt.subColor ?: dSub
    val s = scale
    val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    val tPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 52f * s; typeface = bold }
    val sPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 34f * s; typeface = bold }
    val padX = 28f * s
    val accentW = if (lt.style == LtStyle.NEWS || lt.style == LtStyle.MINIMAL) 12f * s else 0f
    val dot = if (lt.style == LtStyle.PILL) 26f * s else 0f
    val tH = if (title.isNotEmpty()) 84f * s else 0f
    val sH = if (sub.isNotEmpty()) 58f * s else 0f
    val tW = if (title.isNotEmpty()) tPaint.measureText(title) + padX * 2 + accentW + dot else 0f
    val sW = if (sub.isNotEmpty()) sPaint.measureText(sub) + padX * 2 + accentW else 0f
    val gap = if (lt.style == LtStyle.PILL && tH > 0 && sH > 0) 10f * s else 0f
    val shadowPad = if (lt.style == LtStyle.PLAIN) 8f * s else 0f
    val w = (max(tW, sW) + shadowPad * 2).roundToInt().coerceAtLeast(10)
    val h = (tH + gap + sH + shadowPad * 2).roundToInt().coerceAtLeast(10)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    fun centerY(top: Float, height: Float, p: Paint): Float {
      val fm = p.fontMetrics; return top + height / 2 - (fm.ascent + fm.descent) / 2
    }
    val subTop = tH + gap

    when (lt.style) {
      LtStyle.CLASSIC, LtStyle.BRAND -> {
        val r = (if (lt.style == LtStyle.CLASSIC) 16f else 10f) * s
        if (tH > 0) {
          bg.color = main; c.drawRoundRect(RectF(0f, 0f, tW, tH), r, r, bg)
          if (sH > 0) c.drawRect(RectF(0f, tH - r, r, tH), bg)
          tPaint.color = textOn(main); c.drawText(title, padX, centerY(0f, tH, tPaint), tPaint)
        }
        if (sH > 0) {
          bg.color = subBg; c.drawRoundRect(RectF(0f, subTop, sW, subTop + sH), r * 0.85f, r * 0.85f, bg)
          if (tH > 0) c.drawRect(RectF(0f, subTop, sW, subTop + r), bg)
          sPaint.color = textOn(subBg); c.drawText(sub, padX, centerY(subTop, sH, sPaint), sPaint)
        }
      }
      LtStyle.NEWS -> {
        if (tH > 0) {
          bg.color = main; c.drawRect(RectF(0f, 0f, tW, tH), bg)
          bg.color = RED; c.drawRect(RectF(0f, 0f, accentW, tH), bg)
          tPaint.color = textOn(main); c.drawText(title, accentW + padX, centerY(0f, tH, tPaint), tPaint)
        }
        if (sH > 0) {
          bg.color = subBg; c.drawRect(RectF(0f, subTop, sW, subTop + sH), bg)
          sPaint.color = textOn(subBg); c.drawText(sub, accentW + padX, centerY(subTop, sH, sPaint), sPaint)
        }
      }
      LtStyle.MINIMAL -> {
        val boxW = max(tW, sW)
        bg.color = main; c.drawRect(RectF(0f, 0f, boxW, tH + sH), bg)
        bg.color = subBg; c.drawRect(RectF(0f, 0f, accentW * 0.5f, tH + sH), bg)
        tPaint.color = textOn(main or 0xFF000000.toInt())
        if (tH > 0) c.drawText(title, accentW + padX, centerY(0f, tH, tPaint), tPaint)
        sPaint.color = 0xFFC9CDD4.toInt()
        if (sH > 0) c.drawText(sub, accentW + padX, centerY(subTop - 6f * s, sH, sPaint), sPaint)
      }
      LtStyle.GOLD -> {
        val boxW = max(tW, sW)
        bg.color = main; c.drawRect(RectF(0f, 0f, boxW, tH + sH), bg)
        bg.shader = LinearGradient(0f, 0f, boxW, 0f, subBg, subBg and 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(RectF(0f, tH - 4f * s, boxW, tH), bg); bg.shader = null
        tPaint.color = subBg
        if (tH > 0) c.drawText(title, padX, centerY(0f, tH - 4f * s, tPaint), tPaint)
        sPaint.color = textOn(main)
        if (sH > 0) c.drawText(sub, padX, centerY(subTop, sH, sPaint), sPaint)
      }
      LtStyle.PILL -> {
        if (tH > 0) {
          bg.color = main; c.drawRoundRect(RectF(0f, 0f, tW, tH), tH / 2, tH / 2, bg)
          bg.color = subBg; c.drawCircle(padX + dot / 2 - 4f * s, tH / 2, dot / 2 - 4f * s, bg)
          tPaint.color = textOn(main); c.drawText(title, padX + dot, centerY(0f, tH, tPaint), tPaint)
        }
        if (sH > 0) {
          bg.color = subBg; c.drawRoundRect(RectF(0f, subTop, sW, subTop + sH), sH / 2, sH / 2, bg)
          sPaint.color = textOn(subBg); c.drawText(sub, padX, centerY(subTop, sH, sPaint), sPaint)
        }
      }
      LtStyle.PLAIN -> {
        val shadow = 0xCC000000.toInt()
        tPaint.color = main; tPaint.setShadowLayer(6f * s, 0f, 2f * s, shadow)
        sPaint.color = subBg; sPaint.setShadowLayer(5f * s, 0f, 2f * s, shadow)
        if (tH > 0) c.drawText(title, shadowPad + padX * 0.4f, shadowPad + centerY(0f, tH, tPaint), tPaint)
        if (sH > 0) c.drawText(sub, shadowPad + padX * 0.4f, shadowPad + centerY(subTop - 8f * s, sH, sPaint), sPaint)
      }
    }
    return bmp
  }

  fun logo(context: Context): Bitmap = BitmapFactory.decodeResource(context.resources, R.drawable.logo_round)

  /** 讀 APP 裡的貼圖 */
  fun fromAsset(context: Context, path: String): Bitmap? =
    runCatching { context.assets.open(path).use { BitmapFactory.decodeStream(it) } }.getOrNull()

  /**
   * 讀圖片檔（自動轉正手機照片的方向），最長邊不超過 maxSide。
   */
  fun fromFile(context: Context, uri: Uri, maxSide: Int): Bitmap? = runCatching {
    if (Build.VERSION.SDK_INT >= 28) {
      val src = ImageDecoder.createSource(context.contentResolver, uri)
      ImageDecoder.decodeBitmap(src) { dec, info, _ ->
        val big = max(info.size.width, info.size.height)
        if (big > maxSide) {
          val k = maxSide.toFloat() / big
          dec.setTargetSize((info.size.width * k).roundToInt().coerceAtLeast(1), (info.size.height * k).roundToInt().coerceAtLeast(1))
        }
        dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
      }
    } else {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
      var sample = 1
      while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
      val opts = BitmapFactory.Options().apply { inSampleSize = sample }
      context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }
  }.getOrNull()
}
