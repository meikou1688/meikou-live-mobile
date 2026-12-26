package com.meikou.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.min

/** 圖層種類 */
enum class LayerKind(val label: String) {
  IMAGE("圖片"), STICKER("貼圖"), TEXT("姓名標"), LOGO("Logo"), VIDEO("影片"), MUSIC("音樂"), WIDGET("小工具");

  /** 會畫在畫面上的種類（音樂沒有畫面） */
  val visual get() = this != MUSIC
  /** 有聲音、會播放的種類 */
  val media get() = this == VIDEO || this == MUSIC
}

/**
 * 圖層在輸出畫面上的位置：都是 0–1 的比例。
 * x、y 是左上角，w 是寬度；高度由圖片比例和畫面比例算出來（不會變形）。
 */
data class Placement(val x: Float, val y: Float, val w: Float)

/** 下標（姓名標）樣式 */
enum class LtStyle(val label: String) {
  CLASSIC("經典"), NEWS("新聞"), BRAND("品牌綠"), MINIMAL("極簡"), GOLD("金色"), PILL("膠囊"), PLAIN("純文字"),
}

/** 下標內容；mainColor／subColor 為 null 時用樣式預設的顏色 */
data class LowerThird(
  val title: String,
  val subtitle: String,
  val style: LtStyle = LtStyle.CLASSIC,
  val mainColor: Int? = null,
  val subColor: Int? = null,
)

data class Layer(
  val id: String,
  val kind: LayerKind,
  val name: String,
  val visible: Boolean = true,
  /** 圖片／GIF：APP 資料夾裡的檔案路徑；貼圖：asset:路徑；Logo：res:logo；影片／音樂：content:// 網址 */
  val source: String = "",
  val gif: Boolean = false,
  /** 來源的像素寬高（文字圖層在畫的時候才知道，存 0） */
  val srcW: Int = 0,
  val srcH: Int = 0,
  /** 橫式、直式各自記住位置；null＝還沒調整過，用自動擺放 */
  val land: Placement? = null,
  val port: Placement? = null,
  val text: LowerThird? = null,
  /** 影片／音樂：循環播放；不循環的播完會自動隱藏 */
  val loop: Boolean = false,
  /** 影片／音樂的音量 0–1 */
  val volume: Float = 1f,
  /** 影片上下翻轉（少數手機影片畫面會顛倒時用） */
  val flipV: Boolean = false,
  /** 小工具的內容 */
  val widget: WidgetSpec? = null,
  /** 顯示幾秒後自動隱藏（0＝不會自動隱藏） */
  val autoHide: Int = 0,
  /** 出現／消失的動畫 */
  val anim: LayerAnim = LayerAnim.FADE,
) {
  fun placement(portrait: Boolean): Placement? = if (portrait) port else land
  fun withPlacement(portrait: Boolean, p: Placement?) = if (portrait) copy(port = p) else copy(land = p)
}

/** 圖層擺放的計算（純函式，方便測試） */
object Fit {
  /** 圖片比例和畫面比例差不到 3% 就當成一樣，直接滿版 */
  private const val SAME_ASPECT = 0.03f

  /** 高度比例：圖片高（像素）/ 畫面高（像素） */
  fun heightOf(w: Float, srcW: Int, srcH: Int, outW: Int, outH: Int): Float {
    if (srcW <= 0 || srcH <= 0) return w
    val frameAspect = outW.toFloat() / outH
    val imgAspect = srcW.toFloat() / srcH
    return w * frameAspect / imgAspect
  }

  /** 等比例放到最大、完整顯示、置中 */
  fun contain(srcW: Int, srcH: Int, outW: Int, outH: Int): Placement {
    val full = heightOf(1f, srcW, srcH, outW, outH)
    val w = if (full > 1f) 1f / full else 1f
    val h = heightOf(w, srcW, srcH, outW, outH)
    return Placement((1f - w) / 2f, (1f - h) / 2f, w)
  }

  /** 以 1080p 為基準的畫面寬度（直式 1080、橫式 1920），讓為 1080p 做的圖在 720p／4K 一樣大小 */
  fun basisWidth(portrait: Boolean) = if (portrait) 1080f else 1920f

  /**
   * 自動擺放：
   * - 跟畫面同比例（例如 16:9 直播放 1920×1080 的圖）→ 滿版
   * - 圖片／影片 → 照原始像素大小（以 1080p 為基準），放不下就縮到剛好放進畫面，置中
   * - 姓名標 → 左下；Logo → 右上；貼圖 → 中間，約畫面 1/4 寬
   */
  fun auto(kind: LayerKind, srcW: Int, srcH: Int, outW: Int, outH: Int): Placement {
    val portrait = outH > outW
    if (srcW <= 0 || srcH <= 0) return Placement(0.3f, 0.3f, 0.4f)
    fun h(w: Float) = heightOf(w, srcW, srcH, outW, outH)
    return when (kind) {
      LayerKind.TEXT -> {
        val w = min(srcW / basisWidth(portrait), 0.92f)
        val mx = 0.04f
        val bottom = if (portrait) 0.13f else 0.07f
        Placement(mx, (1f - h(w) - bottom).coerceAtLeast(0f), w)
      }
      LayerKind.LOGO -> {
        val w = if (portrait) 0.16f else 0.09f
        val mx = 0.035f
        val my = mx * outW / outH
        Placement(1f - w - mx, my + if (portrait) 0.03f else 0f, w)
      }
      LayerKind.STICKER -> centered(if (portrait) 0.42f else 0.24f, ::h)
      LayerKind.WIDGET -> anchored(Anchor.CENTER, srcW, srcH, outW, outH)
      LayerKind.IMAGE, LayerKind.VIDEO, LayerKind.MUSIC -> {
        val frameAspect = outW.toFloat() / outH
        val imgAspect = srcW.toFloat() / srcH
        if (abs(imgAspect / frameAspect - 1f) < SAME_ASPECT) return Placement(0f, 0f, 1f)
        var w = srcW / basisWidth(portrait)
        if (w > 1f) w = 1f
        if (h(w) > 1f) w /= h(w)
        centered(w, ::h)
      }
    }
  }

  /** 小工具：照原始大小（以 1080p 為基準）放在指定位置 */
  fun anchored(anchor: Anchor, srcW: Int, srcH: Int, outW: Int, outH: Int): Placement {
    val portrait = outH > outW
    if (srcW <= 0 || srcH <= 0) return Placement(0.3f, 0.3f, 0.4f)
    fun h(w: Float) = heightOf(w, srcW, srcH, outW, outH)
    if (anchor == Anchor.FULL) return fill(srcW, srcH, outW, outH)
    val mx = 0.04f
    val my = mx * outW / outH * (if (portrait) 1.6f else 1f)
    var w = min(srcW / basisWidth(portrait), 1f)
    // 靠邊的位置要留邊：太寬的就縮到放得下（滿寬的跑馬燈除外）
    if (anchor != Anchor.BOTTOM_FULL) w = min(w, 1f - 2f * mx)
    val maxH = if (anchor == Anchor.BOTTOM_FULL) 1f else 1f - 2f * my
    if (h(w) > maxH) w *= maxH / h(w)
    val hh = h(w)
    val p = when (anchor) {
      Anchor.TOP_CENTER -> Placement((1f - w) / 2f, my + if (portrait) 0.04f else 0.02f, w)
      Anchor.TOP_RIGHT -> Placement(1f - w - mx, my, w)
      Anchor.TOP_LEFT -> Placement(mx, my, w)
      Anchor.BOTTOM_LEFT -> Placement(mx, 1f - hh - my, w)
      Anchor.BOTTOM_CENTER -> Placement((1f - w) / 2f, 1f - hh - my * 1.6f, w)
      Anchor.BOTTOM_RIGHT -> Placement(1f - w - mx, 1f - hh - my, w)
      Anchor.BOTTOM_FULL -> Placement(0f, 1f - hh - my * 0.8f, w)
      Anchor.LEFT_MIDDLE -> Placement(mx, (1f - hh) / 2f, w)
      else -> centered(w, ::h)
    }
    return Placement(p.x.coerceIn(0f, (1f - w).coerceAtLeast(0f)), p.y.coerceIn(0f, (1f - hh).coerceAtLeast(0f)), w)
  }

  /** 滿版：塞滿整個畫面寬或高（比例不同時置中，不裁切） */
  fun fill(srcW: Int, srcH: Int, outW: Int, outH: Int): Placement {
    var w = 1f
    val h = heightOf(w, srcW, srcH, outW, outH)
    if (h > 1f) w /= h
    return centered(w) { heightOf(it, srcW, srcH, outW, outH) }
  }

  fun center(p: Placement, srcW: Int, srcH: Int, outW: Int, outH: Int): Placement =
    centered(p.w) { heightOf(it, srcW, srcH, outW, outH) }

  private fun centered(w: Float, h: (Float) -> Float) = Placement((1f - w) / 2f, (1f - h(w)) / 2f, w)

  /** 拖曳或縮放後：寬度 2%–300%，位置至少留 4% 在畫面裡，免得拉不回來 */
  fun clamp(p: Placement, hFrac: Float): Placement {
    val w = p.w.coerceIn(0.02f, 3f)
    val keepX = min(0.04f, w)
    val keepY = min(0.04f, hFrac)
    return Placement(p.x.coerceIn(keepX - w, 1f - keepX), p.y.coerceIn(keepY - hFrac, 1f - keepY), w)
  }
}

/** 出現／消失動畫的計算（純函式，方便測試） */
object Anim {
  /** 0＝完全不見、1＝完全出現。出現用 ease-out，消失用 ease-in-out */
  fun visibility(show: Boolean, t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (show) 1f - (1f - x) * (1f - x) * (1f - x) else 1f - x * x * (3f - 2f * x)
  }

  /** 有一點回彈的 ease-out（彈出用） */
  fun backOut(t: Float): Float {
    val c1 = 1.70158f; val c3 = c1 + 1f; val x = t - 1f
    return 1f + c3 * x * x * x + c1 * x * x
  }

  /** 動畫中這一格的位置；p 是最後的位置，h 是高度比例，e 是 visibility */
  fun place(anim: LayerAnim, p: Placement, h: Float, e: Float, show: Boolean, t: Float): Placement = when (anim) {
    LayerAnim.SLIDE_UP -> p.copy(y = p.y + (1f - e) * (maxOf(0.12f, h) + 0.04f))
    LayerAnim.SLIDE_LEFT -> p.copy(x = p.x - (1f - e) * (p.x + p.w + 0.02f))
    LayerAnim.SLIDE_RIGHT -> p.copy(x = p.x + (1f - e) * (1f - p.x + 0.02f))
    LayerAnim.POP -> {
      val k = if (show) 0.55f + 0.45f * backOut(t) else 0.7f + 0.3f * e
      val w = p.w * k
      Placement(p.x + (p.w - w) / 2f, p.y + (h - h * k) / 2f, w)
    }
    else -> p
  }
}

/** 新圖層的預設動畫 */
fun defaultAnim(kind: LayerKind, w: WidgetType? = null): LayerAnim = when (kind) {
  LayerKind.STICKER -> LayerAnim.POP
  LayerKind.TEXT -> LayerAnim.SLIDE_LEFT
  LayerKind.WIDGET -> when (w?.cat) {
    WidgetCat.TITLE -> if (w == WidgetType.TITLE_MARQUEE) LayerAnim.SLIDE_UP else LayerAnim.SLIDE_UP
    WidgetCat.CAPTION -> LayerAnim.TYPE
    WidgetCat.SOCIAL -> LayerAnim.SLIDE_LEFT
    WidgetCat.STICKER -> LayerAnim.POP
    else -> LayerAnim.FADE
  }
  else -> LayerAnim.FADE
}

object LayerOrder {
  /**
   * 濾鏡鏈目前的順序 current、想要的順序 want，回傳可以不動的圖層（最長的「相對順序已正確」子序列）。
   * 例如把一個圖層從最下面拖到最上面，只有它要重新放，其他都不動、不會閃。
   */
  fun stable(current: List<String>, want: List<String>): Set<String> {
    val seq = want.filter { it in current }.map { current.indexOf(it) }
    if (seq.isEmpty()) return emptySet()
    val len = IntArray(seq.size) { 1 }
    val prev = IntArray(seq.size) { -1 }
    for (i in seq.indices) for (j in 0 until i) {
      if (seq[j] < seq[i] && len[j] + 1 > len[i]) { len[i] = len[j] + 1; prev[i] = j }
    }
    var k = len.indices.maxByOrNull { len[it] }!!
    val out = HashSet<String>()
    while (k >= 0) { out += current[seq[k]]; k = prev[k] }
    return out
  }
}

/** 圖層清單存在 SharedPreferences（JSON），檔案在 APP 資料夾 layers/ */
class LayerStore(context: Context) {
  private val prefs = context.getSharedPreferences("meikou_layers", Context.MODE_PRIVATE)

  fun load(): List<Layer> = runCatching { fromJson(prefs.getString("layers", "[]") ?: "[]") }.getOrDefault(emptyList())

  fun save(list: List<Layer>) = prefs.edit().putString("layers", toJson(list)).apply()

  companion object {
    fun toJson(list: List<Layer>): String {
      val arr = JSONArray()
      list.forEach { l ->
        val o = JSONObject().put("id", l.id).put("kind", l.kind.name).put("name", l.name).put("visible", l.visible)
          .put("source", l.source).put("gif", l.gif).put("w", l.srcW).put("h", l.srcH)
          .put("loop", l.loop).put("volume", l.volume.toDouble()).put("flipV", l.flipV).put("autoHide", l.autoHide).put("anim", l.anim.name)
        l.widget?.let { w ->
          val wo = JSONObject().put("type", w.type.name).put("text", w.text).put("sub", w.sub).put("seconds", w.seconds)
            .put("hideWhenDone", w.hideWhenDone).put("a", w.scoreA).put("b", w.scoreB)
            .put("theme", w.chatTheme.name).put("src", w.showSource).put("name", w.showName).put("right", w.alignRight)
            .put("fade", w.fadeSec).put("opacity", w.opacity.toDouble())
          w.color?.let { wo.put("color", it) }
          o.put("widget", wo)
        }
        l.land?.let { o.put("land", place(it)) }
        l.port?.let { o.put("port", place(it)) }
        l.text?.let { t ->
          val to = JSONObject().put("title", t.title).put("subtitle", t.subtitle).put("style", t.style.name)
          t.mainColor?.let { to.put("main", it) }
          t.subColor?.let { to.put("sub", it) }
          o.put("text", to)
        }
        arr.put(o)
      }
      return arr.toString()
    }

    fun fromJson(s: String): List<Layer> {
      val arr = JSONArray(s)
      return (0 until arr.length()).mapNotNull { i ->
        runCatching {
          val o = arr.getJSONObject(i)
          val t = o.optJSONObject("text")
          Layer(
            id = o.getString("id"),
            kind = LayerKind.valueOf(o.getString("kind")),
            name = o.optString("name"),
            visible = o.optBoolean("visible", true),
            source = o.optString("source"),
            gif = o.optBoolean("gif"),
            srcW = o.optInt("w"),
            srcH = o.optInt("h"),
            land = o.optJSONObject("land")?.let(::unplace),
            port = o.optJSONObject("port")?.let(::unplace),
            text = t?.let {
              LowerThird(
                it.optString("title"), it.optString("subtitle"),
                runCatching { LtStyle.valueOf(it.optString("style")) }.getOrDefault(LtStyle.CLASSIC),
                if (it.has("main")) it.getInt("main") else null,
                if (it.has("sub")) it.getInt("sub") else null,
              )
            },
            loop = o.optBoolean("loop"),
            volume = o.optDouble("volume", 1.0).toFloat(),
            flipV = o.optBoolean("flipV"),
            widget = o.optJSONObject("widget")?.let { w ->
              WidgetSpec(
                WidgetType.valueOf(w.getString("type")), w.optString("text"), w.optString("sub"),
                if (w.has("color")) w.getInt("color") else null, w.optInt("seconds", 300), w.optBoolean("hideWhenDone"),
                w.optInt("a"), w.optInt("b"),
                runCatching { ChatTheme.valueOf(w.optString("theme")) }.getOrDefault(ChatTheme.DARK),
                w.optBoolean("src", true), w.optBoolean("name", true), w.optBoolean("right"), w.optInt("fade"),
                w.optDouble("opacity", 1.0).toFloat(),
              )
            },
            autoHide = o.optInt("autoHide"),
            anim = runCatching { LayerAnim.valueOf(o.optString("anim")) }.getOrDefault(LayerAnim.FADE),
          )
        }.getOrNull()
      }
    }

    private fun place(p: Placement) = JSONObject().put("x", p.x.toDouble()).put("y", p.y.toDouble()).put("w", p.w.toDouble())
    private fun unplace(o: JSONObject) = Placement(o.getDouble("x").toFloat(), o.getDouble("y").toFloat(), o.getDouble("w").toFloat())
  }
}

/** 內建貼圖目錄（assets/stickers/index.json） */
data class StickerItem(val id: String, val name: String, val file: String, val thumb: String, val gif: Boolean, val w: Int, val h: Int, val code: String)
data class StickerCategory(val id: String, val name: String, val items: List<StickerItem>)

object StickerCatalog {
  @Volatile private var cache: List<StickerCategory>? = null

  fun load(context: Context): List<StickerCategory> = cache ?: synchronized(this) {
    cache ?: runCatching {
      val json = context.assets.open("stickers/index.json").bufferedReader().use { it.readText() }
      parse(json)
    }.getOrDefault(emptyList()).also { cache = it }
  }

  fun parse(json: String): List<StickerCategory> {
    val cats = JSONObject(json).getJSONArray("categories")
    return (0 until cats.length()).map { i ->
      val c = cats.getJSONObject(i)
      val items = c.getJSONArray("items")
      StickerCategory(c.getString("id"), c.getString("name"), (0 until items.length()).map { j ->
        val o = items.getJSONObject(j)
        StickerItem(o.getString("id"), o.getString("name"), o.getString("file"), o.optString("thumb", o.getString("file")),
          o.optBoolean("gif"), o.optInt("w"), o.optInt("h"), o.optString("code"))
      })
    }
  }
}
