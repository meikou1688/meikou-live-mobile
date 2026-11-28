package com.meikou.live

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.round

/**
 * 一個變焦按鈕。
 * physical＝這個倍率剛好是一顆實體鏡頭（超廣角／主鏡頭／長焦）；否則是數位放大（裁切）。
 * cameraId 不是 null 時，要切換到另一個相機 ID 才用得到這顆鏡頭（有些手機把鏡頭分開列）。
 */
data class ZoomStop(
  val value: Float, val physical: Boolean, val label: String,
  val cameraId: String? = null,
  /** 不是 null 時：直接拿這顆實體鏡頭的畫面（例如超廣角全幅，不被變焦範圍裁切） */
  val physicalId: String? = null,
)

/** 一顆後鏡頭：ratio 是等效倍率（主鏡頭＝1） */
data class LensInfo(val ratio: Float, val cameraId: String?)

object Lens {
  /** 鏡頭種類的名字 */
  fun kindOf(ratio: Float) = when {
    ratio < 0.85f -> "超廣角"
    ratio <= 1.3f -> "主鏡頭"
    else -> "長焦"
  }

  private fun r1(v: Float) = round(v * 10f) / 10f
  private fun r2(v: Float) = if (v < 1f) round(v * 20f) / 20f else r1(v)
  private fun near(a: Float, b: Float) = abs(a / b - 1f) < 0.12f

  /**
   * 組出變焦按鈕（純函式，方便測試）。
   * zMin／zMax：目前相機可用的變焦範圍（Android 11 以上，多鏡頭手機 zMin 會小於 1）。
   * physical：同一個相機裡的實體鏡頭倍率；separate：分開列的其他後鏡頭（要換相機 ID）。
   */
  fun stops(zMin: Float, zMax: Float, physicalLenses: List<LensInfo>, separate: List<LensInfo>): List<ZoomStop> {
    val out = ArrayList<ZoomStop>()
    val physical = physicalLenses.map { it.ratio }
    // 超廣角：變焦最廣只到 zMin 時，如果實體超廣角其實更廣（廠商把它裁切了），另外給一顆「全幅」直出
    physicalLenses.filter { it.ratio < 0.85f && it.ratio < zMin * 0.85f && it.cameraId != null }.minByOrNull { it.ratio }
      ?.let { out += ZoomStop(r2(it.ratio), true, "超廣角", physicalId = it.cameraId) }
    // 已經有全幅超廣角時，不再放被裁切的那一顆（同一顆鏡頭，兩個按鈕切換會讓相機重開，不順）
    if (out.isEmpty() && zMin < 0.95f) {
      out += ZoomStop(r1(zMin), true, "超廣角")
    } else if (out.isEmpty()) {
      separate.filter { it.ratio < 0.85f }.minByOrNull { it.ratio }?.let { out += ZoomStop(r1(it.ratio), true, "超廣角", it.cameraId) }
    }
    out += ZoomStop(1f, true, "主鏡頭")
    // 長焦：同一個相機裡的，或分開列的
    val teles = physical.filter { it > 1.3f && it <= zMax + 0.05f }.map { ZoomStop(r1(it), true, "長焦") } +
      separate.filter { it.ratio > 1.3f && physical.none { p -> near(p, it.ratio) } }.map { ZoomStop(r1(it.ratio), true, "長焦", it.cameraId) }
    teles.distinctBy { it.value }.sortedBy { it.value }.take(2).forEach { out += it }
    // 數位：沒有 2 倍左右的實體鏡頭時給一個 2x；放大上限夠的話再給 5x 或 10x
    if (out.none { it.value in 1.6f..2.4f } && zMax >= 2f) out += ZoomStop(2f, false, "數位")
    val maxStop = out.maxOf { it.value }
    listOf(10f, 5f).firstOrNull { it <= zMax + 0.01f && it > maxStop * 1.8f }?.let { out += ZoomStop(it, false, "數位") }
    return out.sortedBy { it.value }
  }

  /** 目前倍率是不是剛好在實體鏡頭上 */
  fun isPhysical(zoom: Float, stops: List<ZoomStop>) = stops.any { it.physical && near(it.value, zoom) }

  /** 等效焦距係數：焦距 ÷ 感光元件對角線，越大越「長焦」 */
  private fun factor(ch: CameraCharacteristics): Float? {
    val f = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull() ?: return null
    val s = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return null
    val d = hypot(s.width, s.height)
    return if (d > 0f) f / d else null
  }

  /** 讀出後鏡頭的實體鏡頭：mainId 是 APP 打開的後鏡頭 */
  fun probe(context: Context, mainId: String): Pair<List<LensInfo>, List<LensInfo>> = runCatching {
    val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    val main = cm.getCameraCharacteristics(mainId)
    val mainF = factor(main) ?: return emptyList<LensInfo>() to emptyList()
    val physIds = if (Build.VERSION.SDK_INT >= 28) main.physicalCameraIds.toList() else emptyList()
    val phys = physIds.mapNotNull { id -> runCatching { factor(cm.getCameraCharacteristics(id))?.div(mainF)?.let { LensInfo(it, id) } }.getOrNull() }
      .filter { abs(it.ratio - 1f) > 0.15f }
    val separate = cm.cameraIdList.filter { it != mainId && it !in physIds }.mapNotNull { id ->
      runCatching {
        val ch = cm.getCameraCharacteristics(id)
        if (ch.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_BACK) return@runCatching null
        val r = factor(ch)?.div(mainF) ?: return@runCatching null
        if (abs(r - 1f) < 0.15f) null else LensInfo(r, id)
      }.getOrNull()
    }
    phys to separate
  }.getOrDefault(emptyList<LensInfo>() to emptyList())

  /** 主鏡頭的 35mm 等效焦距 */
  fun mainMm(context: Context, mainId: String): Int? = runCatching {
    val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    factor(cm.getCameraCharacteristics(mainId))?.let { (it * 43.27f).toInt() }
  }.getOrNull()
}

/** 鏡頭檢測：列出這支手機開放給一般 APP 的所有相機，方便判斷用得到哪幾顆實體鏡頭 */
object LensReport {
  private fun facingName(f: Int?) = when (f) {
    CameraCharacteristics.LENS_FACING_BACK -> "後"
    CameraCharacteristics.LENS_FACING_FRONT -> "前"
    else -> "外接"
  }

  /** 35mm 等效焦距 ≈ 焦距 × 43.27 ÷ 感光元件對角線 */
  private fun equivMm(ch: CameraCharacteristics): Int? {
    val f = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull() ?: return null
    val s = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return null
    val d = hypot(s.width, s.height)
    return if (d > 0f) (f * 43.27f / d).toInt() else null
  }

  private fun describe(cm: CameraManager, id: String, indent: String): String {
    val ch = cm.getCameraCharacteristics(id)
    val mm = equivMm(ch)?.let { "約 ${it}mm" } ?: "焦距不明"
    val caps = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
    val logical = Build.VERSION.SDK_INT >= 28 && caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
    val zoom = if (Build.VERSION.SDK_INT >= 30) ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.let { " · 變焦 ${it.lower}–${it.upper}x" } ?: "" else ""
    val level = when (ch.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
      CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
      CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
      CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
      CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
      else -> "EXTERNAL"
    }
    val sb = StringBuilder("${indent}相機 $id（${facingName(ch.get(CameraCharacteristics.LENS_FACING))}）$mm$zoom · $level" +
      if (logical) " · 多鏡頭組合" else "")
    if (Build.VERSION.SDK_INT >= 28) {
      ch.physicalCameraIds.forEach { p ->
        sb.append('\n').append(runCatching { describe(cm, p, "$indent    └ 實體 ") }.getOrDefault("$indent    └ 實體相機 $p（讀不到）"))
      }
    }
    return sb.toString()
  }

  fun build(context: Context): String = runCatching {
    val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    "手機：${Build.MANUFACTURER} ${Build.MODEL}（Android ${Build.VERSION.RELEASE}）\n" +
      cm.cameraIdList.joinToString("\n") { describe(cm, it, "") }
  }.getOrElse { "讀取失敗：${it.message}" }
}
