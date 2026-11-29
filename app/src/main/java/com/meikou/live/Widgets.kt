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

/** 思源黑體粗體（Noto Sans TC Bold，SIL OFL），APP 啟動時載入；沒載到就用系統粗體 */
object Fonts {
  @Volatile var bold: Typeface = Typeface.DEFAULT_BOLD
    private set
  fun init(context: android.content.Context) {
    runCatching { bold = Typeface.createFromAsset(context.assets, "fonts/NotoSansTC-Bold.otf") }
  }
}

/** 圖層出現／消失的動畫 */
enum class LayerAnim(val label: String) {
  FADE("淡入"), SLIDE_UP("由下滑入"), SLIDE_LEFT("由左滑入"), SLIDE_RIGHT("由右滑入"), POP("彈出"), TYPE("打字機"),
}

/** 聊天室主題（照 PRISM：文字、黑框、氣泡、霓虹） */
enum class ChatTheme(val label: String) { TEXT("文字"), DARK("黑框"), BUBBLE("氣泡"), NEON("霓虹") }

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
  CHAT(WidgetCat.TOOL, "聊天室", Anchor.LEFT_MIDDLE, 40, null, null, "", ""),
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
  /** 聊天室：主題、顯示平台標誌、顯示名字、靠右對齊、幾秒後消失（0＝不消失）、底色透明度 */
  val chatTheme: ChatTheme = ChatTheme.DARK,
  val showSource: Boolean = true,
  val showName: Boolean = true,
  val alignRight: Boolean = false,
  val fadeSec: Int = 0,
  val opacity: Float = 1f,
)

/** 畫小工具需要的狀態 */
data class WidgetCtx(
  val scale: Float = 1f,
  val portrait: Boolean = false,
  /** 顯示後經過的時間（倒數、跑馬燈用） */
  val elapsedMs: Long = 0,
  val now: Calendar = Calendar.getInstance(),
  val chat: List<ChatMessage> = emptyList(),
  /** 每則留言出現的時間（elapsedRealtime），做滑入、消失動畫 */
  val chatSeen: Map<String, Long> = emptyMap(),
  val nowRt: Long = 0,
  /** 打字機效果：0–1，1＝全部顯示 */
  val reveal: Float = 1f,
)

object Widgets {
  private val BOLD get() = Fonts.bold
  private val SERIF get() = Fonts.bold
  private val MONO get() = Fonts.bold
  private const val INK = 0xFF0E0F12.toInt()
  private const val MINT = 0xFF2FD1A4.toInt()

  fun isDone(spec: WidgetSpec, elapsedMs: Long) =
    spec.seconds > 0 && elapsedMs >= spec.seconds * 1000L &&
      (spec.type == WidgetType.COUNTDOWN_BIG || spec.type == WidgetType.COUNTDOWN_CARD || spec.type.cat == WidgetCat.SCREEN)

  private fun p(size: Float, color: Int, tf: Typeface = Fonts.bold) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = size; this.color = color; typeface = tf
  }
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

  /** 數字等寬（思源黑體沒有等寬數字，自己排，時鐘才不會跳動） */
  private fun tabW(t: String, p: Paint): Float {
    val cell = (0..9).maxOf { p.measureText(it.toString()) }
    return t.sumOf { ch -> (if (ch.isDigit()) cell else p.measureText(ch.toString())).toDouble() }.toFloat()
  }
  private fun drawTab(c: Canvas, t: String, x0: Float, y: Float, p: Paint) {
    val cell = (0..9).maxOf { p.measureText(it.toString()) }
    val align = p.textAlign
    var x = when (align) { Paint.Align.CENTER -> x0 - tabW(t, p) / 2; Paint.Align.RIGHT -> x0 - tabW(t, p); else -> x0 }
    p.textAlign = Paint.Align.LEFT
    for (ch in t) {
      val s = ch.toString()
      if (ch.isDigit()) { c.drawText(s, x + (cell - p.measureText(s)) / 2, y, p); x += cell }
      else { c.drawText(s, x, y, p); x += p.measureText(s) }
    }
    p.textAlign = align
  }

  /** 有文字的小工具才有打字機效果 */
  fun typeable(t: WidgetType) = t.textLabel != null && t.tickMs == 0L && t != WidgetType.QR && t != WidgetType.SCOREBOARD

  /** 打字機要多久打完（毫秒） */
  fun typeDuration(spec: WidgetSpec) = ((spec.text.length + spec.sub.length) * 55L).coerceIn(400L, 2500L)

  /** 畫小工具（含打字機效果：大小照完整文字，字一個一個出現） */
  fun render(spec: WidgetSpec, ctx: WidgetCtx, reuse: Bitmap? = null): Bitmap {
    if (ctx.reveal >= 1f || !typeable(spec.type)) return renderFull(spec, ctx, reuse)
    val full = renderFull(spec, ctx.copy(reveal = 1f), null)
    val total = spec.text.length + spec.sub.length
    val n = (total * ctx.reveal).toInt()
    val part = spec.copy(text = spec.text.take(n), sub = if (n > spec.text.length) spec.sub.take(n - spec.text.length) else "")
    val (b, c) = bmp(full.width.toFloat(), full.height.toFloat(), reuse)
    if (n > 0) {
      val pb = renderFull(part, ctx.copy(reveal = 1f), null)
      val centered = spec.type == WidgetType.TITLE_TWO_LINE || spec.type == WidgetType.TITLE_BIG || spec.type == WidgetType.STICKER_STAMP
      val dx = if (centered) (b.width - pb.width) / 2f else 0f
      val dy = if (spec.type == WidgetType.STICKER_STAMP) (b.height - pb.height) / 2f else 0f
      c.drawBitmap(pb, dx, dy, null)
      pb.recycle()
    }
    full.recycle()
    return b
  }

  /** 以 1080p 為基準畫；scale＝輸出長邊/1920 */
  private fun renderFull(spec: WidgetSpec, ctx: WidgetCtx, reuse: Bitmap? = null): Bitmap {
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
        val tp = p(200f * s, spec.color ?: 0xFFF2A33A.toInt()).shadow(s); tp.textAlign = Paint.Align.CENTER
        val w = tabW("88:88", tp) + 40f * s; val h = 240f * s
        val (b, c) = bmp(w, h, reuse)
        val txt = if (rem >= 60) "%d:%02d".format(rem / 60, rem % 60) else "$rem"
        drawTab(c, txt, w / 2, baseline(0f, h, tp), tp); b
      }
      WidgetType.COUNTDOWN_CARD -> {
        val rem = remaining(spec, ctx)
        val w = 420f * s; val h = 190f * s
        val (b, c) = bmp(w, h, reuse)
        val bg = p(1f, 0).apply { shader = LinearGradient(0f, h, w, 0f, 0xFF8EC5FC.toInt(), 0xFFC38FE8.toInt(), Shader.TileMode.CLAMP) }
        c.drawRoundRect(RectF(0f, 0f, w, h), 14f * s, 14f * s, bg)
        val lp = p(26f * s, Color.WHITE); c.drawText(fitText(lp, spec.text, w - 52f * s, 26f * s, 18f * s), 26f * s, 46f * s, lp)
        val parts = listOf(rem / 3600, rem / 60 % 60, rem % 60); val names = listOf("HOUR", "MINUTES", "SECONDS")
        val box = 100f * s; val gap = (w - 52f * s - box * 3) / 2
        val np = p(58f * s, Color.WHITE); np.textAlign = Paint.Align.CENTER
        val sp = p(14f * s, 0xCCFFFFFF.toInt()); sp.textAlign = Paint.Align.CENTER
        parts.forEachIndexed { i, v ->
          val x = 26f * s + i * (box + gap)
          c.drawRoundRect(RectF(x, 64f * s, x + box, 64f * s + 86f * s), 10f * s, 10f * s, p(1f, 0x40FFFFFF))
          drawTab(c, "%02d".format(v), x + box / 2, baseline(64f * s, 86f * s, np), np)
          c.drawText(names[i], x + box / 2, 176f * s, sp)
        }
        b
      }
      WidgetType.STOPWATCH -> {
        val ms = ctx.elapsedMs
        val tp = p(54f * s, Color.WHITE, MONO); val w = tabW("00:00:00.0", tp) + 64f * s; val h = 96f * s
        val (b, c) = bmp(w, h, reuse)
        c.drawRoundRect(RectF(0f, 0f, w, h), h / 2, h / 2, p(1f, 0xD9101114.toInt()))
        val t = "%02d:%02d:%02d.%d".format(ms / 3600000, ms / 60000 % 60, ms / 1000 % 60, ms / 100 % 10)
        drawTab(c, t, 32f * s, baseline(0f, h, tp), tp); b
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
        val tp = p(46f * s, Color.WHITE, BOLD).shadow(s)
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
        val tp = p(46f * s, Color.WHITE); val ch = fitText(tp, spec.text, w - 100f * s, 46f * s, 30f * s)
        c.drawText(ch, 52f * s, baseline(44f * s, 80f * s, tp), tp)
        val lp = p(42f * s, dark); c.drawText("訂閱 Subscribe", 44f * s, 196f * s, lp); c.drawText("按讚 & 留言！", 44f * s, 262f * s, lp)
        val ep = p(54f * s, dark, BOLD); ep.textAlign = Paint.Align.CENTER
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
        // 轉 8 度後剛好包住的大小（不留一大塊透明，拖曳時的框才會貼著標籤）
        val rad = Math.toRadians(8.0); val cs = kotlin.math.cos(rad).toFloat(); val sn = kotlin.math.sin(rad).toFloat()
        val bw = tw * cs + th * sn + 8f * s; val bh = tw * sn + th * cs + 8f * s
        val (b, c) = bmp(bw, bh, reuse)
        c.save(); c.rotate(-8f, bw / 2, bh / 2)
        val r = RectF(bw / 2 - tw / 2, bh / 2 - th / 2, bw / 2 + tw / 2, bh / 2 + th / 2)
        c.drawRect(r, p(1f, col)); tp.textAlign = Paint.Align.CENTER; c.drawText(spec.text, bw / 2, baseline(r.top, th, tp), tp)
        c.restore(); b
      }
      WidgetType.STICKER_TILES -> {
        val col = spec.color ?: 0xFF7EE0C3.toInt()
        val chars = spec.text.codePoints().toArray().map { String(Character.toChars(it)) }.ifEmpty { listOf(" ") }
        val tile = 120f * s; val gap = 12f * s
        val tp = p(96f * s, INK, BOLD); tp.textAlign = Paint.Align.CENTER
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
        val np = p(40f * s, Color.WHITE); val sp = p(64f * s, Color.WHITE); sp.textAlign = Paint.Align.CENTER
        // 隊名太長：先縮小到 26，再放不下就截斷（不會小到看不清楚）
        val home = fitText(np, spec.text, 250f * s, 40f * s, 26f * s); val homeSize = np.textSize
        val away = fitText(np, spec.sub, 250f * s, 40f * s, 26f * s)
        np.textSize = minOf(homeSize, np.textSize)
        c.drawRect(0f, 0f, 16f * s, h, p(1f, 0xFFE0263A.toInt())); c.drawRect(w - 16f * s, 0f, w, h, p(1f, 0xFF2F6FEB.toInt()))
        c.drawText(home, 36f * s, baseline(0f, h, np), np)
        np.textAlign = Paint.Align.RIGHT; c.drawText(away, w - 36f * s, baseline(0f, h, np), np)
        c.drawRoundRect(RectF(w / 2 - 130f * s, 10f * s, w / 2 + 130f * s, h - 10f * s), 10f * s, 10f * s, p(1f, 0x33FFFFFF))
        drawTab(c, "${spec.scoreA}", w / 2 - 70f * s, baseline(0f, h, sp), sp)
        c.drawText(":", w / 2, baseline(0f, h, sp), sp)
        drawTab(c, "${spec.scoreB}", w / 2 + 70f * s, baseline(0f, h, sp), sp)
        b
      }
      WidgetType.CHAT -> chat(spec, ctx, reuse)
    }
  }

  private fun remaining(spec: WidgetSpec, ctx: WidgetCtx): Int =
    max(0L, spec.seconds - ctx.elapsedMs / 1000).toInt()

  /** 先縮小字（最小 min），還放不下就截斷加「…」，回傳要畫的文字 */
  private fun fitText(p: Paint, text: String, maxW: Float, start: Float, min: Float): String {
    p.textSize = start
    while (p.textSize > min && p.measureText(text) > maxW) p.textSize = maxOf(min, p.textSize * 0.92f)
    if (p.measureText(text) <= maxW) return text
    var t = text
    while (t.isNotEmpty() && p.measureText("$t…") > maxW) t = t.dropLast(1)
    return "$t…"
  }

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
      val np = p(72f * s, Color.WHITE); np.textAlign = Paint.Align.CENTER
      drawTab(c, "%02d:%02d".format(rem / 60, rem % 60), w / 2, y + 20f * s, np); y += 90f * s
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
      val tp = p(60f * s, Color.WHITE).shadow(s); val ap = p(44f * s, Color.WHITE).shadow(s)
      val w = tabW("88 : 88 : 88", tp) + ap.measureText(" pm") + 40f * s; val h = 96f * s
      val (b, c) = bmp(w, h, reuse)
      drawTab(c, t, 20f * s, baseline(0f, h, tp), tp); c.drawText(" $ampm", 20f * s + tabW(t, tp), baseline(0f, h, tp), ap); b
    } else {
      val bg = spec.color ?: 0xFF4A5BF0.toInt()
      val tp = p(50f * s, OverlayBitmaps.textOn(bg), MONO); val ap = p(34f * s, OverlayBitmaps.textOn(bg), MONO)
      val tt = t.replace(" ", "")
      val w = tabW("88:88:88", tp) + ap.measureText("pm") + 74f * s; val h = 88f * s
      val (b, c) = bmp(w, h, reuse)
      c.drawRoundRect(RectF(0f, 0f, w, h), h / 2, h / 2, p(1f, bg))
      drawTab(c, tt, 34f * s, baseline(0f, h, tp), tp); c.drawText(ampm, 38f * s + tabW(tt, tp), baseline(0f, h, tp), ap); b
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
      val tp = p(34f * s, INK); tp.textAlign = Paint.Align.CENTER; val cap = fitText(tp, spec.sub, size - 30f * s, 34f * s, 22f * s)
      c.drawText(cap, size / 2, baseline(size - 8f * s, capH, tp), tp)
    }
    return b
  }

  /**
   * 聊天室：照 PRISM 的四種主題。新留言從下面滑進來、舊的往上推；可設定幾秒後淡出。
   */
  private fun chat(spec: WidgetSpec, ctx: WidgetCtx, reuse: Bitmap?): Bitmap {
    val s = ctx.scale
    val w = 600f * s; val h = 520f * s
    val (b, c) = bmp(w, h, reuse)
    val theme = spec.chatTheme
    val pad = 14f * s
    val np = p(28f * s, Color.WHITE); val tp = p(28f * s, Color.WHITE)
    val lineH = 38f * s
    val inner = 18f * s // 框內左右留白
    val badge = if (spec.showSource) 30f * s else 0f
    val maxText = w - pad * 2 - inner * 2 - badge
    val now = ctx.nowRt
    val list = ctx.chat.filter { m ->
      spec.fadeSec <= 0 || now - (ctx.chatSeen[m.id] ?: now) < spec.fadeSec * 1000L + 400
    }
    if (list.isEmpty()) {
      if (ctx.chat.isEmpty()) {
        val ep = p(26f * s, 0xFF9AA0A8.toInt()); ep.textAlign = if (spec.alignRight) Paint.Align.RIGHT else Paint.Align.LEFT
        c.drawText("留言會顯示在這裡", if (spec.alignRight) w - pad else pad, h - 40f * s, ep)
      }
      return b
    }
    // 由下往上排；最新一則從下面滑入
    data class Item(val m: ChatMessage, val lines: List<String>, val boxH: Float, val boxW: Float)
    val items = list.takeLast(10).map { m ->
      val name = if (spec.showName) m.author + "  " else ""
      val all = wrap(name + m.text, tp, maxText).take(4)
      val bw = (all.maxOf { tp.measureText(it) } + badge + inner * 2).coerceAtMost(w - pad * 2)
      Item(m, all, all.size * lineH + 20f * s, bw)
    }
    val gap = 10f * s
    val newest = items.last()
    val since = now - (ctx.chatSeen[newest.m.id] ?: (now - 1000))
    val slide = (1f - (since / 320f).coerceIn(0f, 1f)).let { it * it } * (newest.boxH + gap)
    var y = h - pad + slide
    for (it in items.asReversed()) {
      val top = y - it.boxH
      if (top < -it.boxH) break
      val seen = ctx.chatSeen[it.m.id] ?: now
      var alpha = 1f
      if (it === newest) alpha = (since / 250f).coerceIn(0f, 1f)
      if (spec.fadeSec > 0) alpha *= (1f - ((now - seen - spec.fadeSec * 1000L) / 400f)).coerceIn(0f, 1f)
      if (top < 40f * s) alpha *= (top / (40f * s)).coerceIn(0f, 1f) // 最上面淡出
      val left = if (spec.alignRight) w - pad - it.boxW else pad
      val r = RectF(left, top, left + it.boxW, top + it.boxH)
      val a = (alpha * 255).roundToInt()
      val srcCol = if (it.m.source == ChatSource.YOUTUBE) 0xFFFF0033.toInt() else 0xFF1877F2.toInt()
      val neon = neonColor(it.m.author)
      when (theme) {
        ChatTheme.TEXT -> Unit
        ChatTheme.DARK -> c.drawRoundRect(r, 10f * s, 10f * s, p(1f, 0xFF101114.toInt()).apply { this.alpha = (a * 0.85f * spec.opacity).roundToInt() })
        ChatTheme.BUBBLE -> c.drawRoundRect(r, r.height() / 2, r.height() / 2, p(1f, Color.WHITE).apply { this.alpha = (a * spec.opacity).roundToInt() })
        ChatTheme.NEON -> {
          // 霓虹：外發光（呼吸）＋細框
          val pulse = 0.75f + 0.25f * sin((now % 2000) / 2000f * 2 * PI.toFloat())
          val glow = p(1f, neon).apply { style = Paint.Style.STROKE; strokeWidth = 3f * s; this.alpha = a
            setShadowLayer(14f * s * pulse, 0f, 0f, neon) }
          c.drawRoundRect(r, 12f * s, 12f * s, p(1f, 0xFF0B0C10.toInt()).apply { this.alpha = (a * 0.7f * spec.opacity).roundToInt() })
          c.drawRoundRect(r, 12f * s, 12f * s, glow)
        }
      }
      val textCol = if (theme == ChatTheme.BUBBLE) 0xFF101114.toInt() else Color.WHITE
      var tx = left + inner
      if (spec.showSource) {
        val cy = top + 10f * s + lineH / 2
        c.drawRoundRect(RectF(tx, cy - 11f * s, tx + 22f * s, cy + 11f * s), 5f * s, 5f * s, p(1f, srcCol).apply { this.alpha = a })
        val gp = p(15f * s, Color.WHITE); gp.textAlign = Paint.Align.CENTER; gp.alpha = a
        c.drawText(if (it.m.source == ChatSource.YOUTUBE) "▶" else "f", tx + 11f * s, cy + 5.5f * s, gp)
        tx += badge
      }
      val nameLen = if (spec.showName) it.m.author.length + 2 else 0
      var consumed = 0
      it.lines.forEachIndexed { i, line ->
        val by = top + 10f * s + i * lineH + 28f * s
        var x = tx
        // 第一行前面的名字用平台色（霓虹用框的顏色）
        val nameHere = (nameLen - consumed).coerceIn(0, line.length)
        if (nameHere > 0) {
          val nm = line.take(nameHere)
          np.color = if (theme == ChatTheme.NEON) neon else if (theme == ChatTheme.BUBBLE) srcCol else lighter(srcCol)
          np.alpha = a
          if (theme == ChatTheme.TEXT) np.setShadowLayer(4f * s, 0f, 1f * s, 0xCC000000.toInt())
          c.drawText(nm, x, by, np); x += np.measureText(nm)
        }
        tp.color = textCol; tp.alpha = a
        if (theme == ChatTheme.TEXT) tp.setShadowLayer(4f * s, 0f, 1f * s, 0xCC000000.toInt())
        c.drawText(line.drop(nameHere), x, by, tp)
        consumed += line.length
      }
      y = top - gap
    }
    return b
  }

  private fun lighter(c: Int): Int {
    val r = (c shr 16 and 0xFF); val g = (c shr 8 and 0xFF); val b = (c and 0xFF)
    return (0xFF shl 24) or ((r + 255) / 2 shl 16) or ((g + 255) / 2 shl 8) or ((b + 255) / 2)
  }

  private val NEON = intArrayOf(0xFFFF7EB6.toInt(), 0xFF7EF9FF.toInt(), 0xFFB98CFF.toInt(), 0xFFFFD36E.toInt(), 0xFF7CFFB2.toInt(), 0xFFFF9F6E.toInt())
  private fun neonColor(name: String) = NEON[(name.hashCode() and 0x7FFFFFFF) % NEON.size]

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
