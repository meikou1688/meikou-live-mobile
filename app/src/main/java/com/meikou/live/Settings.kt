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
  fun endpoint(): String = srtWithStreamId(rawEndpoint())

  private fun rawEndpoint(): String {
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
  UHD("4K", 3840, 2160),
}

/** 輸出方向：自動＝跟著手機拿的方向（開播後鎖定） */
enum class OrientationMode { AUTO, PORTRAIT, LANDSCAPE }

data class Quality(
  val resolution: Resolution = Resolution.FHD,
  val fps: Int = 30,
  /** 目前實際的輸出方向 */
  val portrait: Boolean = true,
  val orientation: OrientationMode = OrientationMode.AUTO,
  /** 影像編碼：H.264／H.265（實際用哪個見 [EncodePlan]） */
  val codec: CodecChoice = CodecChoice.AUTO,
) {
  /** 輸出寬高（直式時寬高對調） */
  val outWidth get() = if (portrait) resolution.short else resolution.long
  val outHeight get() = if (portrait) resolution.long else resolution.short

  /** 自動位元率的上限 */
  val maxVideoBitrate: Int
    get() = when (resolution) {
      Resolution.HD -> if (fps >= 60) 3_500_000 else 2_500_000
      Resolution.FHD -> if (fps >= 60) 6_000_000 else 4_500_000
      // YouTube 建議 4K30 約 30 Mbps、4K60 約 35 Mbps；手機上傳很難撐住，上限抓 20／30，網路不夠會自動往下調
      Resolution.UHD -> if (fps >= 60) 30_000_000 else 20_000_000
    }

  val summary get() = "${resolution.label} ${fps}fps"

  /** 同時推 n 個平台需要的上傳頻寬（Mbps，含音訊與 25% 餘裕） */
  fun uploadMbps(n: Int): Float = n * (maxVideoBitrate + 160_000) * 1.25f / 1_000_000f
}

/** 導播機攝影機模式的連線資訊（掃 QR Code 或區網搜尋時會帶入 Tally 用的欄位） */
data class CameraLink(
  val url: String = "",
  val name: String = "CAM 1",
  /** Meikou Live Studio 的 Tally 連線（TCP），沒有時就只送畫面 */
  val ctlHost: String = "",
  val ctlPort: Int = 0,
  val camId: String = "",
  val studioName: String = "",
  /** SRT 加密密碼（AES-128），Tally 也用它驗證 */
  val passphrase: String = "",
) {
  val hasTally get() = ctlHost.isNotBlank() && ctlPort > 0 && camId.isNotBlank()
}

/** 留言與觀看人數 */
data class ChatConfig(
  val show: Boolean = true,
  val ytApiKey: String = "",
  val ytChannelId: String = "",
  val ytChannelTitle: String = "",
  /** 不公開／私人直播搜尋不到，需要手動貼直播網址 */
  val ytLiveUrl: String = "",
  val fbPageId: String = "",
  val fbPageName: String = "",
  val fbPageToken: String = "",
) {
  val ytReady get() = ytApiKey.isNotBlank() && (ytChannelId.isNotBlank() || ytLiveUrl.isNotBlank())
  val fbReady get() = fbPageId.isNotBlank() && fbPageToken.isNotBlank()
}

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
    orientation = runCatching { OrientationMode.valueOf(prefs.getString("orient", "AUTO")!!) }.getOrDefault(OrientationMode.AUTO),
    codec = runCatching { CodecChoice.valueOf(prefs.getString("codec", "AUTO")!!) }.getOrDefault(CodecChoice.AUTO),
  )

  fun saveQuality(q: Quality) {
    prefs.edit().putString("res", q.resolution.name).putInt("fps", q.fps)
      .putBoolean("portrait", q.portrait).putString("orient", q.orientation.name)
      .putString("codec", q.codec.name).apply()
  }

  fun loadCameraLink() = CameraLink(
    url = prefs.getString("cam_url", "") ?: "",
    name = prefs.getString("cam_name", "CAM 1") ?: "CAM 1",
    ctlHost = prefs.getString("cam_ctl_host", "") ?: "",
    ctlPort = prefs.getInt("cam_ctl_port", 0),
    camId = prefs.getString("cam_id", "") ?: "",
    studioName = prefs.getString("cam_studio", "") ?: "",
    passphrase = prefs.getString("cam_pass", "") ?: "",
  )

  fun saveCameraLink(c: CameraLink) {
    prefs.edit().putString("cam_url", c.url).putString("cam_name", c.name)
      .putString("cam_ctl_host", c.ctlHost).putInt("cam_ctl_port", c.ctlPort)
      .putString("cam_id", c.camId).putString("cam_studio", c.studioName)
      .putString("cam_pass", c.passphrase).apply()
  }

  /** 連這台導播機該用的 SRT 緩衝毫秒數（依上次量到的線路，見 RemoteLatency） */
  fun loadRemoteLatency(host: String): Int =
    if (prefs.getString("remote_latency_host", null) == host) prefs.getInt("remote_latency_ms", SRT_REMOTE_LATENCY_MS)
    else SRT_REMOTE_LATENCY_MS

  fun saveRemoteLatency(host: String, ms: Int) {
    if (prefs.getString("remote_latency_host", null) == host && loadRemoteLatency(host) == ms) return
    prefs.edit().putString("remote_latency_host", host).putInt("remote_latency_ms", ms).apply()
  }

  fun loadChat() = ChatConfig(
    show = prefs.getBoolean("chat_show", true),
    ytApiKey = prefs.getString("yt_key", "") ?: "",
    ytChannelId = prefs.getString("yt_channel", "") ?: "",
    ytChannelTitle = prefs.getString("yt_channel_title", "") ?: "",
    ytLiveUrl = prefs.getString("yt_live_url", "") ?: "",
    fbPageId = prefs.getString("fb_page", "") ?: "",
    fbPageName = prefs.getString("fb_page_name", "") ?: "",
    fbPageToken = prefs.getString("fb_token", "") ?: "",
  )

  fun saveChat(c: ChatConfig) {
    prefs.edit().putBoolean("chat_show", c.show).putString("yt_key", c.ytApiKey)
      .putString("yt_channel", c.ytChannelId).putString("yt_channel_title", c.ytChannelTitle)
      .putString("yt_live_url", c.ytLiveUrl).putString("fb_page", c.fbPageId)
      .putString("fb_page_name", c.fbPageName).putString("fb_token", c.fbPageToken).apply()
  }
}

/**
 * RootEncoder 的 SRT 網址一定要有 streamid（或路徑），沒有會直接拒絕連線。
 * 沒寫的話補上 streamid=meikou；有密碼時加上 passphrase（AES-128）。
 */
/** 遠端（4G／5G、Tailscale、外網）用的 SRT 緩衝毫秒數：行動網路延遲和抖動大，太短會掉封包變成雪花 */
const val SRT_REMOTE_LATENCY_MS = 1000

/** 上次連同一台導播機時線路又快又穩，就用這個（見 RemoteLatency） */
const val SRT_GOOD_LATENCY_MS = 700

/** SRT 網址沒有指定 latency 時補上（毫秒） */
fun srtWithLatency(url: String, ms: Int): String {
  if (!url.startsWith("srt://", ignoreCase = true)) return url
  if (Regex("[?&]latency=", RegexOption.IGNORE_CASE).containsMatchIn(url)) return url
  return url + (if (url.contains('?')) "&" else "?") + "latency=" + ms
}

fun srtWithStreamId(url: String, streamId: String = "meikou", passphrase: String = ""): String {
  if (!url.startsWith("srt://", ignoreCase = true)) return url
  var u = url
  val afterHost = u.substringAfter("srt://").substringBefore('?')
  val hasPath = afterHost.contains('/') && afterHost.substringAfter('/').isNotEmpty()
  if (!hasPath && !u.contains("streamid=", ignoreCase = true)) {
    u += (if (u.contains('?')) "&" else "?") + "streamid=" + java.net.URLEncoder.encode(streamId, "UTF-8")
  }
  if (passphrase.isNotEmpty() && !u.contains("passphrase=", ignoreCase = true)) {
    u += (if (u.contains('?')) "&" else "?") + "passphrase=" + java.net.URLEncoder.encode(passphrase, "UTF-8")
  }
  return u
}
