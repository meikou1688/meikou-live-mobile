package com.meikou.live

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 預覽畫面在螢幕上的位置（像素，可能超出螢幕：「填滿」時會裁掉一部分） */
data class FrameRect(val x: Float, val y: Float, val w: Float, val h: Float)

/** 對焦用的換算：螢幕、感光元件、距離。不碰 Android，電腦上就能測 */
object FocusMath {
  fun frameRect(viewW: Int, viewH: Int, outW: Int, outH: Int, fill: Boolean): FrameRect {
    val sx = viewW.toFloat() / outW
    val sy = viewH.toFloat() / outH
    val k = if (fill) max(sx, sy) else min(sx, sy)
    return FrameRect((viewW - outW * k) / 2f, (viewH - outH * k) / 2f, outW * k, outH * k)
  }

  /**
   * 點在畫面上的位置（0～1）→ 感光元件上的位置（0～1）。
   * 感光元件是橫的，手機拿直時畫面轉了 90 度，不換算會對到別的地方。
   *
   * @param sensorOrientation 感光元件裝的角度（CameraCharacteristics.SENSOR_ORIENTATION）
   * @param displayDeg 螢幕旋轉角度
   * @param mirrored 畫面左右相反
   * @param sensorAspect 感光元件寬／高；frameAspect 影像長邊／短邊。兩者不同時影像是從中間裁出來的
   * @param cropZoom 用裁切做的變焦倍率；用 CONTROL_ZOOM_RATIO 變焦時座標已經是放大後的，填 1
   */
  fun toSensor(
    u: Float, v: Float, sensorOrientation: Int, displayDeg: Int, front: Boolean, mirrored: Boolean,
    sensorAspect: Float, frameAspect: Float, cropZoom: Float = 1f,
  ): Pair<Float, Float> {
    val x = (if (mirrored) 1f - u else u).coerceIn(0f, 1f)
    val y = v.coerceIn(0f, 1f)
    val rotation = (if (front) sensorOrientation + displayDeg else sensorOrientation - displayDeg).mod(360)
    var (sx, sy) = when (rotation) {
      90 -> y to 1f - x
      180 -> 1f - x to 1f - y
      270 -> 1f - y to x
      else -> x to y
    }
    if (frameAspect > sensorAspect) sy = 0.5f + (sy - 0.5f) * sensorAspect / frameAspect
    else sx = 0.5f + (sx - 0.5f) * frameAspect / sensorAspect
    val z = max(1f, cropZoom)
    return 0.5f + (sx - 0.5f) / z to 0.5f + (sy - 0.5f) / z
  }

  /** 對焦位置（0＝最遠、1＝最近）→ 大約的距離。鏡頭用的單位是「1／公尺」 */
  fun distanceLabel(focus: Float, minFocus: Float): String {
    val d = focus * minFocus
    if (d < 0.05f) return "最遠"
    val cm = 100f / d
    return if (cm >= 100f) "約 %.1f 公尺".format(cm / 100f) else "約 ${cm.roundToInt()} 公分"
  }

  /** 換到最近對焦距離不同的鏡頭時，保持同樣的實際距離 */
  fun keepDistance(focus: Float, oldMin: Float, newMin: Float): Float =
    if (oldMin <= 0f || newMin <= 0f || oldMin == newMin) focus else (focus * oldMin / newMin).coerceIn(0f, 1f)
}

/** 點畫面對焦的方框：找焦點中（白）、對到（綠）、沒對到（黃） */
enum class AfResult { SEARCHING, FOCUSED, MISSED }

/** x、y 是點的位置佔整個預覽的比例 */
data class AfBox(val x: Float, val y: Float, val result: AfResult = AfResult.SEARCHING)

/**
 * 看相機回報的對焦狀態，判斷「這一次點的」有沒有對到。
 * 相機的回報會慢幾格，點下去之後還會收到點之前的結果，所以要等對焦指令執行到了才開始看。
 */
class AfWatch {
  private var waiting = 0
  private var searching = false
  /** 指令送出但還沒執行到的次數（連點時會大於 1，只看最後一次） */
  fun tap() { waiting++; searching = false }

  /** trigger：這一格是對焦指令那一格；state：CaptureResult.CONTROL_AF_STATE。還沒有結果時回傳 null */
  fun onResult(trigger: Boolean, state: Int?): AfResult? {
    if (trigger && waiting > 0) waiting--
    if (waiting > 0) return null
    if (state == ACTIVE_SCAN) searching = true
    return when (state) { FOCUSED_LOCKED -> AfResult.FOCUSED; NOT_FOCUSED_LOCKED -> AfResult.MISSED; else -> null }
  }

  /** 等太久：一直在找就是沒對到；手機根本不回報就不知道，不能亂說，回傳 null */
  fun onTimeout(): AfResult? = if (searching) AfResult.MISSED else null

  private companion object { const val ACTIVE_SCAN = 3; const val FOCUSED_LOCKED = 4; const val NOT_FOCUSED_LOCKED = 5 }
}

/**
 * 找出畫面上清楚（對到焦）的邊緣，給手動對焦上色用。
 * 看的是相鄰像素的明暗變化有多「急」：對到焦的邊緣一兩個像素就變完，模糊的邊緣要好多像素才變完。
 */
object FocusPeaking {
  const val THRESHOLD = 24
  const val COLOR = 0xFF3DFF6E.toInt()

  /** out 大小是 (w/2)×(h/2)：清楚的地方填 COLOR，其他透明。回傳上色的格數 */
  fun mark(px: IntArray, w: Int, h: Int, out: IntArray, threshold: Int = THRESHOLD): Int {
    val ow = w / 2
    val oh = h / 2
    var n = 0
    for (oy in 0 until oh) for (ox in 0 until ow) {
      val x = ox * 2
      val y = oy * 2
      val o = oy * ow + ox
      out[o] = 0
      if (x < 1 || y < 1 || x + 2 >= w || y + 2 >= h) continue
      val i = y * w + x
      // 這一格 2×2 取左上、右下兩點，邊緣落在哪一邊都抓得到
      if (sharp(px, i, w) >= threshold || sharp(px, i + w + 1, w) >= threshold) { out[o] = COLOR; n++ }
    }
    return n
  }

  private fun sharp(px: IntArray, i: Int, w: Int): Int {
    val c = 2 * green(px[i])
    return max(abs(c - green(px[i - 1]) - green(px[i + 1])), abs(c - green(px[i - w]) - green(px[i + w])))
  }

  private fun green(p: Int) = (p shr 8) and 0xFF
}
