package com.meikou.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 直播平台 */
enum class Platform(val label: String, val short: String, val defaultServer: String) {
  YOUTUBE("YouTube", "YT", "rtmp://a.rtmp.youtube.com/live2"),
  FACEBOOK("Facebook", "FB", "rtmps://live-api-s.facebook.com:443/rtmp"),
  TWITCH("Twitch", "TW", "rtmp://live.twitch.tv/app"),
  CUSTOM("自訂 RTMP / SRT", "", ""),
}

data class Destination(
  val platform: Platform,
  val server: String = platform.defaultServer,
  val key: String = "",
  val enabled: Boolean = false,
) {
  val isConfigured: Boolean
    get() = server.isNotBlank() && (platform == Platform.CUSTOM || key.isNotBlank())

  /** 實際推流網址 */
  fun endpoint(): String {
    val s = server.trim().trimEnd('/')
    val k = key.trim()
    if (k.isEmpty()) return s
    if (s.startsWith("srt://", ignoreCase = true)) {
      if (s.contains("streamid=", ignoreCase = true)) return s
      return s + (if (s.contains('?')) "&" else "?") + "streamid=" + k
    }
    return "$s/$k"
  }

  /** 顯示用：金鑰只露出最後 4 碼 */
  fun maskedKey(): String =
    if (key.length <= 4) "••••" else "••••" + key.takeLast(4)
}

enum class Resolution(val label: String, val long: Int, val short: Int) {
  HD("720p", 1280, 720),
  FHD("1080p", 1920, 1080),
}

data class Quality(
  val resolution: Resolution = Resolution.FHD,
  val fps: Int = 30,
  val portrait: Boolean = true,
) {
  /** 輸出寬高（直式時寬高對調） */
  val outWidth get() = if (portrait) resolution.short else resolution.long
  val outHeight get() = if (portrait) resolution.long else resolution.short

  /** 自動位元率的上限 */
  val maxVideoBitrate: Int
    get() = when (resolution) {
      Resolution.HD -> if (fps >= 60) 3_500_000 else 2_500_000
      Resolution.FHD -> if (fps >= 60) 6_000_000 else 4_500_000
    }

  val summary get() = "${resolution.label} ${fps}fps"
}

data class CameraLink(
  val url: String = "",
  val name: String = "CAM 1",
)

class SettingsStore(context: Context) {
  private val prefs = context.getSharedPreferences("meikou_live", Context.MODE_PRIVATE)

  fun loadDestinations(): List<Destination> {
    val saved = prefs.getString("destinations", null)
    val map = mutableMapOf<Platform, Destination>()
    if (saved != null) {
      runCatching {
        val arr = JSONArray(saved)
        for (i in 0 until arr.length()) {
          val o = arr.getJSONObject(i)
          val p = Platform.valueOf(o.getString("platform"))
          map[p] = Destination(p, o.optString("server", p.defaultServer), o.optString("key"), o.optBoolean("enabled"))
        }
      }
    }
    return Platform.entries.map { map[it] ?: Destination(it, enabled = it == Platform.YOUTUBE) }
  }

  fun saveDestinations(list: List<Destination>) {
    val arr = JSONArray()
    list.forEach {
      arr.put(JSONObject().put("platform", it.platform.name).put("server", it.server)
        .put("key", it.key).put("enabled", it.enabled))
    }
    prefs.edit().putString("destinations", arr.toString()).apply()
  }

  fun loadQuality() = Quality(
    resolution = runCatching { Resolution.valueOf(prefs.getString("res", "FHD")!!) }.getOrDefault(Resolution.FHD),
    fps = prefs.getInt("fps", 30),
    portrait = prefs.getBoolean("portrait", true),
  )

  fun saveQuality(q: Quality) {
    prefs.edit().putString("res", q.resolution.name).putInt("fps", q.fps)
      .putBoolean("portrait", q.portrait).apply()
  }

  fun loadCameraLink() = CameraLink(
    url = prefs.getString("cam_url", "") ?: "",
    name = prefs.getString("cam_name", "CAM 1") ?: "CAM 1",
  )

  fun saveCameraLink(c: CameraLink) {
    prefs.edit().putString("cam_url", c.url).putString("cam_name", c.name).apply()
  }
}
