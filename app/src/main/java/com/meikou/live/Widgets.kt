package com.meikou.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** 小工具分類（照 PRISM 的分法） */
enum class WidgetCat(val label: String) {
  TITLE("標題"), SCREEN("螢幕保護"), CLOCK("時鐘/計時器"), SOCIAL("社交"), CAPTION("字幕"), STICKER("貼紙"), TOOL("工具"),
}

/** 預設擺放位置 */
enum class Anchor { CENTER, TOP_CENTER, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT, BOTTOM_FULL, LEFT_MIDDLE, FULL }

/**
 * 小工具種類。tickMs > 0 的會一直更新畫面（跑馬燈、時鐘、倒數、聊天室）。
 * textLabel／subLabel 是編輯畫面上兩個欄位的名稱，null 代表沒有這個欄位。
 */
enum class WidgetType(
  val cat: WidgetCat, val label: String, val anchor: Anchor, val tickMs: Long,
  val textLabel: String?, val subLabel: String?, val defText: String, val defSub: String,
  val hasColor: Boolean = false, val hasSeconds: Boolean = false, val multiline: Boolean = false,
) {
  TITLE_MARQUEE(WidgetCat.TITLE, "跑馬燈", Anchor.BOTTOM_FULL, 33, "跑馬燈文字", null, "歡迎來到直播間！記得訂閱、按讚、分享", "", hasColor = true),
  TITLE_SIMPLE(WidgetCat.TITLE, "簡潔標題", Anchor.TOP_CENTER, 0, "標題", null, "簡潔標題", ""),
  TITLE_TWO_LINE(WidgetCat.TITLE, "兩行標題", Anchor.TOP_CENTER, 0, "第一行", "第二行", "兩行", "簡潔標題"),
  TITLE_BOXED(WidgetCat.TITLE, "優雅標題", Anchor.TOP_CENTER, 0, "標題", null, "優雅標題", "", hasColor = true),
  TITLE_BIG(WidgetCat.TITLE, "大標題", Anchor.CENTER, 0, "大標題", "下方小字（例如集數）", "大標題", "EPISODE #3"),

  SCREEN_SOON(WidgetCat.SCREEN, "即將開始", Anchor.FULL, 500, "主文字", "副文字", "直播即將開始", "STARTING SOON", hasColor = true, hasSeconds = true),
  SCREEN_BRB(WidgetCat.SCREEN, "稍後回來", Anchor.FULL, 500, "主文字", "副文字", "馬上回來", "BE RIGHT BACK", hasColor = true, hasSeconds = true),
  SCREEN_BREAK(WidgetCat.SCREEN, "中場休息", Anchor.FULL, 500, "主文字", "副文字", "中場休息", "BREAK TIME", hasColor = true, hasSeconds = true),
  SCREEN_END(WidgetCat.SCREEN, "感謝收看", Anchor.FULL, 0, "主文字", "副文字", "感謝收看", "下次見！", hasColor = true),

  CLOCK_PLAIN(WidgetCat.CLOCK, "時鐘", Anchor.TOP_RIGHT, 1000, null, null, "", ""),
  CLOCK_PILL(WidgetCat.CLOCK, "膠囊時鐘", Anchor.TOP_RIGHT, 1000, null, null, "", "", hasColor = true),
  COUNTDOWN_BIG(WidgetCat.CLOCK, "大倒數", Anchor.CENTER, 200, null, null, "", "", hasColor = true, hasSeconds = true),
  COUNTDOWN_CARD(WidgetCat.CLOCK, "倒數計時卡", Anchor.TOP_RIGHT, 200, "標題", null, "TIMER", "", hasSeconds = true),
  STOPWATCH(WidgetCat.CLOCK, "碼錶", Anchor.TOP_RIGHT, 100, null, null, "", ""),

  SOCIAL_YOUTUBE(WidgetCat.SOCIAL, "YouTube", Anchor.BOTTOM_LEFT, 0, "頻道／帳號", null, "@meikou", ""),
  SOCIAL_FACEBOOK(WidgetCat.SOCIAL, "Facebook", Anchor.BOTTOM_LEFT, 0, "粉專／帳號", null, "Meikou Live", ""),
  SOCIAL_INSTAGRAM(WidgetCat.SOCIAL, "Instagram", Anchor.BOTTOM_LEFT, 0, "帳號", null, "@meikou", ""),
  SOCIAL_TWITCH(WidgetCat.SOCIAL, "Twitch", Anchor.BOTTOM_LEFT, 0, "帳號", null, "meikou", ""),
  SOCIAL_TIKTOK(WidgetCat.SOCIAL, "TikTok", Anchor.BOTTOM_LEFT, 0, "帳號", null, "@meikou", ""),
  SOCIAL_THREADS(WidgetCat.SOCIAL, "Threads", Anchor.BOTTOM_LEFT, 0, "帳號", null, "@meikou", ""),
  SOCIAL_LINE(WidgetCat.SOCIAL, "LINE", Anchor.BOTTOM_LEFT, 0, "LINE ID", null, "@meikou", ""),

  CAPTION_LINE(WidgetCat.CAPTION, "直線字幕", Anchor.BOTTOM_LEFT, 0, "標題", "附加資訊", "副標題", "請輸入附加資訊"),
  CAPTION_BLOCK(WidgetCat.CAPTION, "方塊字幕", Anchor.BOTTOM_LEFT, 0, "標題", "附加資訊", "簡潔副標題", "輸入附加資訊"),
  CAPTION_PLAIN(WidgetCat.CAPTION, "說明文字", Anchor.BOTTOM_CENTER, 0, "內容（可以換行）", null, "請在這裡輸入\n說明文字", "", multiline = true),
  CAPTION_HIGHLIGHT(WidgetCat.CAPTION, "重點標色", Anchor.BOTTOM_CENTER, 0, "內容（可以換行）", "要標色的重點", "說明文字可以\n提升觀眾的理解度，\n並將文字中的", "重要部分標色", hasColor = true, multiline = true),
  CAPTION_BOXES(WidgetCat.CAPTION, "逐行白底", Anchor.BOTTOM_LEFT, 0, "內容（可以換行）", null, "利用標色說明\n提高觀眾對重點的\n關注程度", "", hasColor = true, multiline = true),

  STICKER_SUBSCRIBE(WidgetCat.STICKER, "訂閱卡", Anchor.BOTTOM_RIGHT, 0, "頻道名稱", null, "Meikou Live", "", hasColor = true),
  STICKER_PILL(WidgetCat.STICKER, "雙色膠囊", Anchor.CENTER, 0, "左邊", "右邊", "NAME", "000cm", hasColor = true),
  STICKER_STAMP(WidgetCat.STICKER, "斜貼標籤", Anchor.CENTER, 0, "文字", null, "限時優惠", "", hasColor = true),
  STICKER_TILES(WidgetCat.STICKER, "方塊字", Anchor.CENTER, 0, "文字", null, "神智不清", "", hasColor = true),

  QR(WidgetCat.TOOL, "QR 碼", Anchor.BOTTOM_RIGHT, 0, "網址或文字", "下方說明", "https://", "掃我加入"),
  SCOREBOARD(WidgetCat.TOOL, "記分板", Anchor.TOP_CENTER, 0, "左邊隊名", "右邊隊名", "主隊", "客隊"),
  CHAT(WidgetCat.TOOL, "聊天室", Anchor.LEFT_MIDDLE, 1000, null, null, "", ""),
}

data class WidgetSpec(
  val type: WidgetType,
  val text: String = type.defText,
  val sub: String = type.defSub,
  val color: Int? = null,
  /** 倒數秒數（倒數計時、螢幕保護的倒數；0＝不倒數） */
  val seconds: Int = if (type.cat == WidgetCat.SCREEN) 0 else 300,
  /** 倒數到 0 自動隱藏（「動作完成後隱藏」） */
  val hideWhenDone: Boolean = false,
  val scoreA: Int = 0,
  val scoreB: Int = 0,
)

/** 畫小工具需要的狀態 */
data class WidgetCtx(
  val scale: Float = 1f,
  val portrait: Boolean = false,
  /** 顯示後經過的時間（倒數、跑馬燈用） */
  val elapsedMs: Long = 0,
  val now: Calendar = Calendar.getInstance(),
  val chat: List<ChatMessage> = emptyList(),
)

object Widgets {
  private val BOLD = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
  private val SERIF = Typeface.create(Typeface.SERIF, Typeface.BOLD)
  private val MONO = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
  private const val INK = 0xFF0E0F12.toInt()
  private const val MINT = 0xFF2FD1A4.toInt()

  fun isDone(spec: WidgetSpec, elapsedMs: Long) =
    spec.seconds > 0 && elapsedMs >= spec.seconds * 1000L &&
      (spec.type == WidgetType.COUNTDOWN_BIG || spec.type == WidgetType.COUNTDOWN_CARD || spec.type.cat == WidgetCat.SCREEN)

  private fun p(size: Float, color: Int, tf: Typeface = BOLD) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = size; this.color = color; typeface = tf
  }
  private fun Paint.tnum() = apply { fontFeatureSettings = "tnum" }
  private fun Paint.shadow(s: Float) = apply { setShadowLayer(6f * s, 0f, 2f * s, 0xCC000000.toInt()) }
  private fun baseline(top: Float, h: Float, p: Paint): Float { val fm = p.fontMetrics; return top + h / 2 - (fm.ascent + fm.descent) / 2 }
  private fun bmp(w: Float, h: Float, reuse: Bitmap?): Pair<Bitmap, Canvas> {
    val iw = ceil(w).toInt().coerceAtLeast(4); val ih = ceil(h).toInt().coerceAtLeast(4)
    val b = if (reuse != null && !reuse.isRecycled && reuse.width == iw && reuse.height == ih) reuse.also { it.eraseColor(Color.TRANSPARENT) }
            else Bitmap.createBitmap(iw, ih, Bitmap.Config.ARGB_8888)
    val c = Canvas(b); c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
    return b to c
  }
  private fun lines(t: String) = t.split('\n').map { it.trimEnd() }.filter { it.isNotEmpty() }.ifEmpty { listOf(" ") }

  /** 以 1080p 為基準畫；scale＝輸出長邊/1920 */
  fun render(spec: WidgetSpec, ctx: WidgetCtx, reuse: Bitmap? = null): Bitmap {
    val s = ctx.scale
    return when (spec.type) {
      WidgetType.TITLE_MARQUEE -> marquee(spec, ctx, reuse)
      WidgetType.TITLE_SIMPLE -> {
        val tp = p(64f * s, Color.WHITE).shadow(s); val w = tp.measureText(spec.text) + 40f * s; val h = 100f * s
        val (b, c) = bmp(w, h, reuse); c.drawText(spec.text, 20f * s, baseline(0f, h, tp), tp); b
      }
      WidgetType.TITLE_TWO_LINE -> {
        val tp = p(60f * s, Color.WHITE).shadow(s); tp.textAlign = Paint.Align.CENTER
        val w = max(tp.measureText(spec.text), tp.measureText(spec.sub)) + 40f * s; val lh = 78f * s
        val (b, c) = bmp(w, lh * 2 + 20f * s, reuse)
        c.drawText(spec.text, w / 2, baseline(10f * s, lh, tp), tp); c.drawText(spec.sub, w / 2, baseline(10f * s + lh, lh, tp), tp); b
      }
      WidgetType.TITLE_BOXED -> {
        val bg = spec.color ?: Color.WHITE
        val tp = p(52f * s, OverlayBitmaps.textOn(bg), SERIF); val w = tp.measureText(spec.text) + 96f * s; val h = 108f * s
        val (b, c) = bmp(w, h, reuse); c.drawRect(0f, 0f, w, h, p(1f, bg)); c.drawText(spec.text, 48f * s, baseline(0f, h, tp), tp); b
      }
      WidgetType.TITLE_BIG -> {
        val tp = p(120f * s, 0xFFE9EAEE.toInt()).shadow(s); tp.textAlign = Paint.Align.CENTER
        val sp = p(30f * s, 0xFFC9CDD4.toInt()).shadow(s); sp.textAlign = Paint.Align.CENTER; sp.letterSpacing = 0.25f
        val ls = lines(spec.text); val lh = 140f * s
        val w = max(ls.maxOf { tp.measureText(it) }, sp.measureText(spec.sub)) + 60f * s
        val h = lh * ls.size + 110f * s
        val (b, c) = bmp(w, h, reuse)
        ls.forEachIndexed { i, t -> c.drawText(t, w / 2, baseline(i * lh, lh, tp), tp) }
        val y = lh * ls.size
        val line = p(1f, 0xFFC9CDD4.toInt()).apply { strokeWidth = 3f * s }
        c.drawLine(w / 2 + 16f * s, y + 6f * s, w / 2 - 16f * s, y + 42f * s, line)
        if (spec.sub.isNotBlank()) c.drawText(spec.sub, w / 2, baseline(y + 52f * s, 50f * s, sp), sp)
        b
      }
      WidgetType.SCREEN_SOON, WidgetType.SCREEN_BRB, WidgetType.SCREEN_BREAK, WidgetType.SCREEN_END -> screen(spec, ctx, reuse)
      WidgetType.CLOCK_PLAIN, WidgetType.CLOCK_PILL -> clock(spec, ctx, reuse)
      WidgetType.COUNTDOWN_BIG -> {
        val rem = remaining(spec, ctx)
        val tp = p(200f * s, spec.color ?: 0xFFF2A33A.toInt()).tnum().shadow(s); tp.textAlign = Paint.Align.CENTER
        val w = tp.measureText("88:88") + 40f * s; val h = 240f * s
        val (b, c) = bmp(w, h, reuse)
        val txt = if (rem >= 60) "%d:%02d".format(rem / 60, rem % 60) else "$rem"
        c.drawText(txt, w / 2, baseline(0f, h, tp), tp); b
      }
      WidgetType.COUNTDOWN_CARD -> {
        val rem = remaining(spec, ctx)
        val w = 420f * s; val h = 190f * s
        val (b, c) = bmp(w, h, reuse)
        val bg = p(1f, 0).apply { shader = LinearGradient(0f, h, w, 0f, 0xFF8EC5FC.toInt(), 0xFFC38FE8.toInt(), Shader.TileMode.CLAMP) }
        c.drawRoundRect(RectF(0f, 0f, w, h), 14f * s, 14f * s, bg)
        val lp = p(26f * s, Color.WHITE); c.drawText(spec.text, 26f * s, 46f * s, lp)
        val parts = listOf(rem / 3600, rem / 60 % 60, rem % 60); val names = listOf("HOUR", "MINUTES", "SECONDS")
        val box = 100f * s; val gap = (w - 52f * s - box * 3) / 2
        val np = p(58f * s, Color.WHITE).tnum(); np.textAlign = Paint.Align.CENTER
        val sp = p(14f * s, 0xCCFFFFFF.toInt()); sp.textAlign = Paint.Align.CENTER
        parts.forEachIndexed { i, v ->
          val x = 26f * s + i * (box + gap)
          c.drawRoundRect(RectF(x, 64f * s, x + box, 64f * s + 86f * s), 10f * s, 10f * s, p(1f, 0x40FFFFFF))
          c.drawText("%02d".format(v), x + box / 2, baseline(64f * s, 86f * s, np), np)
          c.drawText(names[i], x + box / 2, 176f * s, sp)
        }
        b
      }
      WidgetType.STOPWATCH -> {
        val ms = ctx.elapsedMs
        val tp = p(54f * s, Color.WHITE, MONO).tnum(); val w = tp.measureText("00:00:00.0") + 64f * s; val h = 96f * s
        val (b, c) = bmp(w, h, reuse)
        c.drawRoundRect(RectF(0f, 0f, w, h), h / 2, h / 2, p(1f, 0xD9101114.toInt()))
        val t = "%02d:%02d:%02d.%d".format(ms / 3600000, ms / 60000 % 60, ms / 1000 % 60, ms / 100 % 10)
        c.drawText(t, 32f * s, baseline(0f, h, tp), tp); b
      }
      WidgetType.SOCIAL_YOUTUBE, WidgetType.SOCIAL_FACEBOOK, WidgetType.SOCIAL_INSTAGRAM, WidgetType.SOCIAL_TWITCH,
      WidgetType.SOCIAL_TIKTOK, WidgetType.SOCIAL_THREADS, WidgetType.SOCIAL_LINE -> social(spec, s, reuse)
      WidgetType.CAPTION_LINE -> {
        val tp = p(52f * s, Color.WHITE).shadow(s); val sp = p(32f * s, 0xFFE9EAEE.toInt()).shadow(s)
        val w = max(tp.measureText(spec.text), sp.measureText(spec.sub)) + 50f * s; val h = 140f * s
        val (b, c) = bmp(w, h, reuse)
        c.drawRect(6f * s, 12f * s, 12f * s, h - 12f * s, p(1f, Color.WHITE))
        c.drawText(spec.text, 34f * s, 72f * s, tp); c.drawText(spec.sub, 34f * s, 120f * s, sp); b
      }
      WidgetType.CAPTION_BLOCK -> {
        val tp = p(52f * s, INK); val sp = p(30f * s, Color.WHITE)
        val tw = tp.measureText(spec.text) + 40f * s; val sw = sp.measureText(spec.sub) + 36f * s
        val (b, c) = bmp(max(tw, sw), 150f * s, reuse)
        c.drawRect(0f, 0f, tw, 84f * s, p(1f, Color.WHITE)); c.drawText(spec.text, 20f * s, baseline(0f, 84f * s, tp), tp)
        if (spec.sub.isNotBlank()) { c.drawRect(0f, 88f * s, sw, 150f * s, p(1f, INK)); c.drawText(spec.sub, 18f * s, baseline(88f * s, 62f * s, sp), sp) }
        b
      }
      WidgetType.CAPTION_PLAIN, WidgetType.CAPTION_HIGHLIGHT -> {
        val tp = p(46f * s, Color.WHITE, Typeface.DEFAULT).shadow(s)
        val ls = lines(spec.text); val lh = 64f * s
        val hl = if (spec.type == WidgetType.CAPTION_HIGHLIGHT && spec.sub.isNotBlank()) spec.sub else null
        val hp = p(46f * s, Color.WHITE)
        val w = max(ls.maxOf { tp.measureText(it) }, hl?.let { hp.measureText(it) + 24f * s } ?: 0f) + 40f * s
        val h = lh * (ls.size + if (hl != null) 1 else 0) + 24f * s
        val (b, c) = bmp(w, h, reuse)
        ls.forEachIndexed { i, t -> c.drawText(t, 20f * s, baseline(12f * s + i * lh, lh, tp), tp) }
        if (hl != null) {
          val top = 12f * s + ls.size * lh
          c.drawRect(20f * s, top + 4f * s, 20f * s + hp.measureText(hl) + 24f * s, top + lh - 4f * s, p(1f, spec.color ?: 0xFF8E2DE2.toInt()))
          c.drawText(hl, 32f * s, baseline(top, lh, hp), hp)
        }
        b
      }
      WidgetType.CAPTION_BOXES -> {
        val bg = spec.color ?: Color.WHITE
        val tp = p(44f * s, OverlayBitmaps.textOn(bg)); val ls = lines(spec.text); val lh = 66f * s
        val w = ls.maxOf { tp.measureText(it) } + 24f * s
        val (b, c) = bmp(w, lh * ls.size, reuse)
        ls.forEachIndexed { i, t ->
          c.drawRect(0f, i * lh + 3f * s, tp.measureText(t) + 24f * s, (i + 1) * lh - 3f * s, p(1f, bg))
          c.drawText(t, 12f * s, baseline(i * lh, lh, tp), tp)
        }
        b
      }
      WidgetType.STICKER_SUBSCRIBE -> {
        val bg = spec.color ?: 0xFFF2B8C0.toInt()
        val w = 400f * s; val h = 400f * s
        val (b, c) = bmp(w, h, reuse)
        c.drawRect(0f, 0f, w, h, p(1f, bg))
        val dark = darker(bg)
        val fold = android.graphics.Path().apply { moveTo(w - 40f * s, h); lineTo(w, h - 40f * s); lineTo(w, h); close() }
        c.drawPath(fold, p(1f, dark))
        c.drawRect(36f * s, 44f * s, w - 36f * s, 124f * s, p(1f, dark))
        val tp = p(46f * s, Color.WHITE); tp.textSize = fitSize(tp, spec.text, w - 100f * s, 46f * s)
        c.drawText(spec.text, 52f * s, baseline(44f * s, 80f * s, tp), tp)
        val lp = p(42f * s, dark); c.drawText("訂閱 Subscribe", 44f * s, 196f * s, lp); c.drawText("按讚 & 留言！", 44f * s, 262f * s, lp)
        val ep = p(54f * s, dark, Typeface.DEFAULT); ep.textAlign = Paint.Align.CENTER
        listOf("🔔", "❤", "💬").forEachIndexed { i, e -> c.drawText(e, w * (0.22f + i * 0.28f), 352f * s, ep) }
        b
      }
      WidgetType.STICKER_PILL -> {
        val col = spec.color ?: 0xFFE3955A.toInt()
        val tp = p(64f * s, col); val sp = p(64f * s, Color.WHITE)
        val lw = tp.measureText(spec.text) + 70f * s; val rw = sp.measureText(spec.sub) + 70f * s; val h = 120f * s
        val (b, c) = bmp(lw + rw + 12f * s, h + 12f * s, reuse)
        val o = 6f * s
        c.drawRoundRect(RectF(o, o, o + lw + rw, o + h), h / 2, h / 2, p(1f, col))
        c.save(); c.clipRect(o, o, o + lw, o + h)
        c.drawRoundRect(RectF(o + 8f * s, o + 8f * s, o + lw + h, o + h - 8f * s), h / 2, h / 2, p(1f, Color.WHITE)); c.restore()
        c.drawText(spec.text, o + 40f * s, baseline(o, h, tp), tp); c.drawText(spec.sub, o + lw + 30f * s, baseline(o, h, sp), sp)
        b
      }
      WidgetType.STICKER_STAMP -> {
        val col = spec.color ?: 0xFFE8554E.toInt()
        val tp = p(64f * s, OverlayBitmaps.textOn(col)); val tw = tp.measureText(spec.text) + 80f * s; val th = 110f * s
        val d = kotlin.math.hypot(tw, th)
        val (b, c) = bmp(d, d * 0.6f, reuse)
        c.save(); c.rotate(-8f, d / 2, d * 0.3f)
        val r = RectF(d / 2 - tw / 2, d * 0.3f - th / 2, d / 2 + tw / 2, d * 0.3f + th / 2)
        c.drawRect(r, p(1f, col)); tp.textAlign = Paint.Align.CENTER; c.drawText(spec.text, d / 2, baseline(r.top, th, tp), tp)
        c.restore(); b
      }
      WidgetType.STICKER_TILES -> {
        val col = spec.color ?: 0xFF7EE0C3.toInt()
        val chars = spec.text.codePoints().toArray().map { String(Character.toChars(it)) }.ifEmpty { listOf(" ") }
        val tile = 120f * s; val gap = 12f * s
        val tp = p(96f * s, INK, Typeface.DEFAULT); tp.textAlign = Paint.Align.CENTER
        val (b, c) = bmp(chars.size * (tile + gap), tile, reuse)
        chars.forEachIndexed { i, ch ->
          val x = i * (tile + gap)
          c.drawRect(x, 0f, x + tile, tile, p(1f, col)); c.drawText(ch, x + tile / 2, baseline(0f, tile, tp), tp)
        }
        b
      }
      WidgetType.QR -> qr(spec, s, reuse)
      WidgetType.SCOREBOARD -> {
        val w = 820f * s; val h = 104f * s
        val (b, c) = bmp(w, h, reuse)
        c.drawRoundRect(RectF(0f, 0f, w, h), 14f * s, 14f * s, p(1f, 0xE6101114.toInt()))
        val np = p(40f * s, Color.WHITE); val sp = p(64f * s, Color.WHITE).tnum(); sp.textAlign = Paint.Align.CENTER
        np.textSize = minOf(fitSize(np, spec.text, 250f * s, 40f * s), fitSize(np, spec.sub, 250f * s, 40f * s))
        c.drawRect(0f, 0f, 16f * s, h, p(1f, 0xFFE0263A.toInt())); c.drawRect(w - 16f * s, 0f, w, h, p(1f, 0xFF2F6FEB.toInt()))
        c.drawText(spec.text, 36f * s, baseline(0f, h, np), np)
        np.textAlign = Paint.Align.RIGHT; c.drawText(spec.sub, w - 36f * s, baseline(0f, h, np), np)
        c.drawRoundRect(RectF(w / 2 - 130f * s, 10f * s, w / 2 + 130f * s, h - 10f * s), 10f * s, 10f * s, p(1f, 0x33FFFFFF))
        c.drawText("${spec.scoreA}", w / 2 - 70f * s, baseline(0f, h, sp), sp)
        c.drawText(":", w / 2, baseline(0f, h, sp), sp)
        c.drawText("${spec.scoreB}", w / 2 + 70f * s, baseline(0f, h, sp), sp)
        b
      }
      WidgetType.CHAT -> chat(ctx, reuse)
    }
  }

  private fun remaining(spec: WidgetSpec, ctx: WidgetCtx): Int =
    max(0L, spec.seconds - ctx.elapsedMs / 1000).toInt()

  private fun fitSize(p: Paint, text: String, maxW: Float, start: Float): Float {
    var size = start; p.textSize = size
    while (size > 10f && p.measureText(text) > maxW) { size *= 0.92f; p.textSize = size }
    return size
  }

  private fun darker(c: Int): Int {
    val r = (c shr 16 and 0xFF) * 0.72f; val g = (c shr 8 and 0xFF) * 0.62f; val b = (c and 0xFF) * 0.66f
    return (0xFF shl 24) or (r.toInt() shl 16) or (g.toInt() shl 8) or b.toInt()
  }

  private fun marquee(spec: WidgetSpec, ctx: WidgetCtx, reuse: Bitmap?): Bitmap {
    val s = ctx.scale
    val w = (if (ctx.portrait) 1080f else 1920f) * s; val h = 84f * s
    val bg = spec.color ?: Color.WHITE
    val tp = p(42f * s, OverlayBitmaps.textOn(bg))
    val (b, c) = bmp(w, h, reuse)
    c.drawRect(0f, 0f, w, h, p(1f, bg))
    val unit = tp.measureText(spec.text) + 140f * s
    val speed = 150f * s // 每秒移動的像素
    var x = w - (ctx.elapsedMs / 1000f * speed) % unit
    while (x > 0) x -= unit
    val y = baseline(0f, h, tp)
    while (x < w) { c.drawText(spec.text, x, y, tp); x += unit }
    return b
  }

  private fun screen(spec: WidgetSpec, ctx: WidgetCtx, reuse: Bitmap?): Bitmap {
    val s = ctx.scale
    val w = (if (ctx.portrait) 1080f else 1920f) * s; val h = (if (ctx.portrait) 1920f else 1080f) * s
    val (b, c) = bmp(w, h, reuse)
    val accent = spec.color ?: MINT
    c.drawRect(0f, 0f, w, h, p(1f, 0).apply { shader = LinearGradient(0f, 0f, w, h, 0xFF0E0F12.toInt(), 0xFF1D2636.toInt(), Shader.TileMode.CLAMP) })
    // 斜線裝飾
    val deco = p(1f, accent).apply { alpha = 40; strokeWidth = 3f * s }
    for (i in -6..12) { val x = i * 160f * s; c.drawLine(x, h, x + h * 0.6f, 0f, deco) }
    val big = if (ctx.portrait) 110f else 128f
    val tp = p(big * s, Color.WHITE); tp.textAlign = Paint.Align.CENTER
    tp.textSize = fitSize(tp, spec.text, w * 0.86f, big * s)
    val sp = p(40f * s, accent); sp.textAlign = Paint.Align.CENTER; sp.letterSpacing = 0.3f
    val cy = h / 2
    c.drawText(spec.text, w / 2, cy, tp)
    c.drawText(spec.sub, w / 2, cy + 80f * s, sp)
    var y = cy + 170f * s
    if (spec.seconds > 0) {
      val rem = remaining(spec, ctx)
      val np = p(72f * s, Color.WHITE).tnum(); np.textAlign = Paint.Align.CENTER
      c.drawText("%02d:%02d".format(rem / 60, rem % 60), w / 2, y + 20f * s, np); y += 90f * s
    }
    if (spec.type != WidgetType.SCREEN_END) {
      // 三個會呼吸的點
      val t = ctx.elapsedMs / 1000f
      for (i in 0..2) {
        val a = (0.35f + 0.65f * ((sin((t * 2.4f - i * 0.5f) * PI.toFloat()) + 1f) / 2f))
        c.drawCircle(w / 2 + (i - 1) * 46f * s, y + 10f * s, 11f * s, p(1f, accent).apply { alpha = (a * 255).roundToInt() })
      }
    }
    return b
  }

  private fun clock(spec: WidgetSpec, ctx: WidgetCtx, reuse: Bitmap?): Bitmap {
    val s = ctx.scale
    val cal = ctx.now
    val h12 = cal.get(Calendar.HOUR).let { if (it == 0) 12 else it }
    val ampm = if (cal.get(Calendar.AM_PM) == Calendar.AM) "am" else "pm"
    val t = "%02d : %02d : %02d".format(h12, cal.get(Calendar.MINUTE), cal.get(Calendar.SECOND))
    return if (spec.type == WidgetType.CLOCK_PLAIN) {
      val tp = p(60f * s, Color.WHITE).tnum().shadow(s); val ap = p(44f * s, Color.WHITE).shadow(s)
      val w = tp.measureText("88 : 88 : 88") + ap.measureText(" pm") + 40f * s; val h = 96f * s
      val (b, c) = bmp(w, h, reuse)
      c.drawText(t, 20f * s, baseline(0f, h, tp), tp); c.drawText(" $ampm", 20f * s + tp.measureText(t), baseline(0f, h, tp), ap); b
    } else {
      val bg = spec.color ?: 0xFF4A5BF0.toInt()
      val tp = p(50f * s, OverlayBitmaps.textOn(bg), MONO).tnum(); val ap = p(34f * s, OverlayBitmaps.textOn(bg), MONO)
      val tt = t.replace(" ", "")
      val w = tp.measureText("88:88:88") + ap.measureText("pm") + 70f * s; val h = 88f * s
      val (b, c) = bmp(w, h, reuse)
      c.drawRoundRect(RectF(0f, 0f, w, h), h / 2, h / 2, p(1f, bg))
      c.drawText(tt, 34f * s, baseline(0f, h, tp), tp); c.drawText(ampm, 34f * s + tp.measureText(tt) + 4f * s, baseline(0f, h, tp), ap); b
    }
  }

  private fun social(spec: WidgetSpec, s: Float, reuse: Bitmap?): Bitmap {
    // 品牌色＋平台名稱文字（不放官方商標圖）
    data class Look(val bg: Int, val fg: Int, val badge: Int, val badgeFg: Int, val glyph: String, val grad: Int? = null)
    val look = when (spec.type) {
      WidgetType.SOCIAL_YOUTUBE -> Look(Color.WHITE, INK, 0xFFFF0033.toInt(), Color.WHITE, "▶")
      WidgetType.SOCIAL_FACEBOOK -> Look(0xFF1877F2.toInt(), Color.WHITE, Color.WHITE, 0xFF1877F2.toInt(), "f")
      WidgetType.SOCIAL_INSTAGRAM -> Look(0xFFC13584.toInt(), Color.WHITE, Color.WHITE, 0xFFC13584.toInt(), "◎", 0xFFF77737.toInt())
      WidgetType.SOCIAL_TWITCH -> Look(0xFF9146FF.toInt(), Color.WHITE, Color.WHITE, 0xFF9146FF.toInt(), "▮▮")
      WidgetType.SOCIAL_TIKTOK -> Look(0xFF111111.toInt(), Color.WHITE, 0xFF25F4EE.toInt(), 0xFF111111.toInt(), "♪")
      WidgetType.SOCIAL_THREADS -> Look(0xFF111111.toInt(), Color.WHITE, Color.WHITE, 0xFF111111.toInt(), "@")
      else -> Look(0xFF06C755.toInt(), Color.WHITE, Color.WHITE, 0xFF06C755.toInt(), "L")
    }
    val h = 84f * s
    val np = p(24f * s, look.fg); np.alpha = 200
    val tp = p(38f * s, look.fg)
    val w = h + max(np.measureText(spec.type.label), tp.measureText(spec.text)) + 50f * s
    val (b, c) = bmp(w, h, reuse)
    val bg = p(1f, look.bg)
    look.grad?.let { bg.shader = LinearGradient(0f, 0f, w, 0f, look.bg, it, Shader.TileMode.CLAMP) }
    c.drawRoundRect(RectF(0f, 0f, w, h), 10f * s, 10f * s, bg)
    c.drawCircle(h / 2, h / 2, h * 0.32f, p(1f, look.badge))
    val gp = p(30f * s, look.badgeFg); gp.textAlign = Paint.Align.CENTER
    c.drawText(look.glyph, h / 2, baseline(0f, h, gp), gp)
    c.drawText(spec.type.label, h + 6f * s, 30f * s, np)
    c.drawText(spec.text, h + 6f * s, 70f * s, tp)
    return b
  }

  private fun qr(spec: WidgetSpec, s: Float, reuse: Bitmap?): Bitmap {
    val size = 360f * s; val pad = 22f * s; val capH = if (spec.sub.isBlank()) 0f else 64f * s
    val (b, c) = bmp(size, size + capH, reuse)
    c.drawRoundRect(RectF(0f, 0f, size, size + capH), 18f * s, 18f * s, p(1f, Color.WHITE))
    runCatching {
      val m = com.google.zxing.qrcode.QRCodeWriter().encode(spec.text.ifBlank { " " }, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0,
        mapOf(com.google.zxing.EncodeHintType.MARGIN to 0, com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8"))
      val cell = (size - pad * 2) / m.width
      val ink = p(1f, INK)
      for (y in 0 until m.height) for (x in 0 until m.width) if (m.get(x, y)) {
        c.drawRect(pad + x * cell, pad + y * cell, pad + (x + 1) * cell + 0.5f, pad + (y + 1) * cell + 0.5f, ink)
      }
    }
    if (capH > 0) {
      val tp = p(34f * s, INK); tp.textAlign = Paint.Align.CENTER; tp.textSize = fitSize(tp, spec.sub, size - 30f * s, 34f * s)
      c.drawText(spec.sub, size / 2, baseline(size - 8f * s, capH, tp), tp)
    }
    return b
  }

  private fun chat(ctx: WidgetCtx, reuse: Bitmap?): Bitmap {
    val s = ctx.scale
    val w = 560f * s; val h = 460f * s
    val (b, c) = bmp(w, h, reuse)
    c.drawRoundRect(RectF(0f, 0f, w, h), 18f * s, 18f * s, p(1f, 0xB3101114.toInt()))
    val ap = p(26f * s, MINT); val tp = p(28f * s, Color.WHITE, Typeface.DEFAULT)
    val pad = 20f * s; val maxW = w - pad * 2
    if (ctx.chat.isEmpty()) {
      val ep = p(28f * s, 0xFF9AA0A8.toInt(), Typeface.DEFAULT); c.drawText("留言會顯示在這裡", pad, 56f * s, ep); return b
    }
    // 從下往上排，放得下幾則就放幾則
    var y = h - pad
    for (m in ctx.chat.asReversed()) {
      val wrapped = wrap("${m.text}", tp, maxW).take(3)
      val need = 34f * s + wrapped.size * 36f * s + 10f * s
      if (y - need < pad) break
      var ly = y - wrapped.size * 36f * s
      wrapped.forEach { line -> c.drawText(line, pad, ly + 28f * s, tp); ly += 36f * s }
      ap.color = if (m.source == ChatSource.YOUTUBE) 0xFFFF6B6B.toInt() else 0xFF6FA8FF.toInt()
      c.drawText(m.author, pad, y - wrapped.size * 36f * s - 8f * s, ap)
      y -= need
    }
    return b
  }

  private fun wrap(t: String, p: Paint, maxW: Float): List<String> {
    val out = ArrayList<String>(); var cur = StringBuilder()
    t.codePoints().forEach { cp ->
      val ch = String(Character.toChars(cp))
      if (p.measureText(cur.toString() + ch) > maxW && cur.isNotEmpty()) { out += cur.toString(); cur = StringBuilder() }
      cur.append(ch)
    }
    if (cur.isNotEmpty()) out += cur.toString()
    return out
  }
}
