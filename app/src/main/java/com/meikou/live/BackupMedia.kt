package com.meikou.live

import org.json.JSONObject

/**
 * 相機中斷（被視訊電話等 APP 拿走）太久時，直播自動改播的影片或音樂。
 * 只能處理「手機還連得上網」的情況：手機自己沒網路時，什麼都送不出去。
 * 傳到導播機時，手機斷線的備用影片由電腦版播。
 */
data class BackupMedia(
  val on: Boolean = false,
  /** content:// 網址；空白＝還沒選，只顯示「訊號中斷」圖卡 */
  val uri: String = "",
  val name: String = "",
  val video: Boolean = true,
  val w: Int = 0,
  val h: Int = 0,
  val seconds: Int = 15,
) {
  /** 播出用的隱藏圖層；沒選檔案時是 null */
  fun toLayer(): Layer? = if (uri.isBlank()) null else
    Layer(ID, if (video) LayerKind.VIDEO else LayerKind.MUSIC, name, source = uri, srcW = w, srcH = h, loop = true)

  fun toJson(): JSONObject = JSONObject().put("on", on).put("uri", uri).put("name", name).put("video", video)
    .put("w", w).put("h", h).put("sec", seconds)

  companion object {
    const val ID = "__backup__"
    /** 選單上可以選的秒數 */
    val SECONDS = listOf(5, 15, 30, 60)

    fun fromJson(o: JSONObject?): BackupMedia = if (o == null) BackupMedia() else BackupMedia(
      on = o.optBoolean("on"), uri = o.optString("uri"), name = o.optString("name"), video = o.optBoolean("video", true),
      w = o.optInt("w"), h = o.optInt("h"), seconds = o.optInt("sec", 15).coerceIn(5, 300),
    )
  }
}

/** 相機中斷的計時：恢復不到 [STABLE_MS] 又斷掉，沿用原本的起點，不重新等一次。時間由外面傳入，方便測試 */
class CameraOutage {
  private var lostAt = -1L
  private var backAt = -1L

  fun onLost(now: Long) {
    if (lostAt < 0 || (backAt >= 0 && now - backAt >= STABLE_MS)) lostAt = now
    backAt = -1
  }

  fun onBack(now: Long) { if (lostAt >= 0) backAt = now }

  /** 再等幾毫秒才該播備用影片；相機正常時是 null */
  fun waitMs(now: Long, seconds: Int): Long? =
    if (lostAt < 0 || backAt >= 0) null else (lostAt + seconds * 1000L - now).coerceAtLeast(0)

  companion object {
    /** 相機恢復後穩定這麼久才切回，避免一直跳來跳去 */
    const val STABLE_MS = 2_000L
  }
}
