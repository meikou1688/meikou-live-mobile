package com.meikou.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import kotlin.math.max
import kotlin.math.roundToInt

enum class FilterPreset(val label: String, val swatch: Long) {
  NONE("原圖", 0xFF3A3E46),
  CLEAR("清透", 0xFF5D6B78),
  WARM("暖陽", 0xFF7A6450),
  COOL("冷調", 0xFF4D6680),
  MONO("黑白", 0xFF6B6B6B),
}

enum class Corner(val label: String) { TOP_LEFT("左上"), TOP_RIGHT("右上"), BOTTOM_LEFT("左下"), BOTTOM_RIGHT("右下") }

data class Effects(
  val smooth: Boolean = false,
  /** 美白 0–1 */
  val whiten: Float = 0f,
  val preset: FilterPreset = FilterPreset.NONE,
  val lowerThirdOn: Boolean = false,
  val title: String = "",
  val subtitle: String = "",
  val logoOn: Boolean = false,
  val logoCorner: Corner = Corner.TOP_RIGHT,
  val imageUri: Uri? = null,
  val imageOn: Boolean = false,
  val imageCorner: Corner = Corner.TOP_LEFT,
)

object OverlayBitmaps {
  private const val RED = 0xFFE0263A.toInt()
  private const val INK = 0xFF0E0F12.toInt()
  private const val PAPER = 0xFFF5F6F8.toInt()

  /** 下標：白底主標題 + 紅底副標題，跟設計稿一樣 */
  fun lowerThird(title: String, subtitle: String): Bitmap? {
    if (title.isBlank() && subtitle.isBlank()) return null
    val tPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = INK; textSize = 52f; typeface = Typeface.DEFAULT_BOLD
    }
    val sPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.WHITE; textSize = 34f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val padX = 28f
    val tH = if (title.isNotBlank()) 84f else 0f
    val sH = if (subtitle.isNotBlank()) 58f else 0f
    val tW = if (title.isNotBlank()) tPaint.measureText(title) + padX * 2 else 0f
    val sW = if (subtitle.isNotBlank()) sPaint.measureText(subtitle) + padX * 2 else 0f
    val w = max(tW, sW).roundToInt().coerceAtLeast(10)
    val h = (tH + sH).roundToInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    if (tH > 0) {
      bg.color = PAPER
      c.drawRoundRect(RectF(0f, 0f, tW, tH), 16f, 16f, bg)
      if (sH > 0) c.drawRect(RectF(0f, tH - 16f, 16f, tH), bg)
      val fm = tPaint.fontMetrics
      c.drawText(title, padX, tH / 2 - (fm.ascent + fm.descent) / 2, tPaint)
    }
    if (sH > 0) {
      bg.color = RED
      c.drawRoundRect(RectF(0f, tH, sW, tH + sH), 14f, 14f, bg)
      if (tH > 0) c.drawRect(RectF(0f, tH, sW, tH + 14f), bg)
      val fm = sPaint.fontMetrics
      c.drawText(subtitle, padX, tH + sH / 2 - (fm.ascent + fm.descent) / 2, sPaint)
    }
    return bmp
  }

  fun logo(context: Context): Bitmap =
    BitmapFactory.decodeResource(context.resources, R.drawable.logo_round)

  /** 讀取使用者選的圖片，最長邊縮到 1024px */
  fun fromUri(context: Context, uri: Uri): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > 1024) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
  }.getOrNull()
}
