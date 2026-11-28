package com.meikou.live

import android.net.Uri
import android.os.Handler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

enum class ChatSource(val short: String, val label: String) {
  YOUTUBE("YT", "YouTube"),
  FACEBOOK("FB", "Facebook"),
}

data class ChatMessage(val id: String, val source: ChatSource, val author: String, val text: String)

class ApiError(val code: Int, message: String, val reason: String = "") : Exception(message)

// ---------------------------------------------------------------- HTTP

internal object Http {
  fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

  fun getJson(url: String): JSONObject {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 10_000
    conn.readTimeout = 15_000
    conn.setRequestProperty("Accept", "application/json")
    try {
      val code = conn.responseCode
      val stream = if (code in 200..299) conn.inputStream else conn.errorStream
      val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
      if (code !in 200..299) {
        val err = runCatching { JSONObject(body).getJSONObject("error") }.getOrNull()
        val msg = err?.optString("message")?.takeIf { it.isNotBlank() } ?: "HTTP $code"
        val reason = err?.optJSONArray("errors")?.optJSONObject(0)?.optString("reason")
          ?: err?.optInt("code")?.toString() ?: ""
        throw ApiError(code, msg, reason)
      }
      return JSONObject(body)
    } finally {
      conn.disconnect()
    }
  }
}

// ---------------------------------------------------------------- YouTube

/** YouTube Data API v3（只用 API 金鑰，不需要登入） */
object YouTubeApi {
  /** 測試時可以換成本機假伺服器 */
  internal var BASE = "https://www.googleapis.com/youtube/v3"

  data class Channel(val id: String, val title: String)
  data class Video(val chatId: String?, val viewers: Int?, val ended: Boolean)
  data class Messages(val items: List<ChatMessage>, val next: String?, val pollMs: Long)

  /** 頻道可以填 @帳號、頻道網址或 UC 開頭的頻道 ID */
  fun resolveChannel(key: String, input: String): Channel {
    val s = input.trim()
    val idMatch = Regex("(UC[A-Za-z0-9_-]{22})").find(s)
    val handle = Regex("@([A-Za-z0-9._-]{3,100})").find(s)?.value
    val url = when {
      idMatch != null -> "$BASE/channels?part=snippet&id=${idMatch.value}&key=${Http.enc(key)}"
      handle != null -> "$BASE/channels?part=snippet&forHandle=${Http.enc(handle)}&key=${Http.enc(key)}"
      else -> throw ApiError(0, "請填頻道的 @帳號（例如 @meikou）或頻道網址")
    }
    val items = Http.getJson(url).optJSONArray("items")
    val item = items?.optJSONObject(0) ?: throw ApiError(404, "找不到這個頻道")
    return Channel(item.getString("id"), item.getJSONObject("snippet").optString("title"))
  }

  /** 找頻道正在直播的影片（只找得到公開直播） */
  fun findLiveVideo(key: String, channelId: String): String? {
    val json = Http.getJson("$BASE/search?part=id&channelId=$channelId&eventType=live&type=video&maxResults=1&key=${Http.enc(key)}")
    return json.optJSONArray("items")?.optJSONObject(0)?.optJSONObject("id")?.optString("videoId")?.takeIf { it.isNotBlank() }
  }

  fun video(key: String, videoId: String): Video? {
    val json = Http.getJson("$BASE/videos?part=liveStreamingDetails&id=${Http.enc(videoId)}&key=${Http.enc(key)}")
    val d = json.optJSONArray("items")?.optJSONObject(0)?.optJSONObject("liveStreamingDetails") ?: return null
    return Video(
      chatId = d.optString("activeLiveChatId").takeIf { it.isNotBlank() },
      viewers = d.optString("concurrentViewers").toIntOrNull(),
      ended = d.has("actualEndTime"),
    )
  }

  fun messages(key: String, chatId: String, pageToken: String?): Messages {
    val url = buildString {
      append("$BASE/liveChat/messages?part=snippet,authorDetails&maxResults=200&liveChatId=${Http.enc(chatId)}&key=${Http.enc(key)}")
      if (pageToken != null) append("&pageToken=${Http.enc(pageToken)}")
    }
    val json = Http.getJson(url)
    val list = mutableListOf<ChatMessage>()
    val items = json.optJSONArray("items")
    if (items != null) for (i in 0 until items.length()) {
      val it = items.getJSONObject(i)
      val text = it.optJSONObject("snippet")?.optString("displayMessage").orEmpty()
      if (text.isBlank()) continue
      val author = it.optJSONObject("authorDetails")?.optString("displayName").orEmpty()
      list += ChatMessage("yt:" + it.optString("id"), ChatSource.YOUTUBE, author.ifBlank { "觀眾" }, text)
    }
    return Messages(list, json.optString("nextPageToken").takeIf { it.isNotBlank() }, json.optLong("pollingIntervalMillis", 8000))
  }

  /** 從直播網址取出影片 ID：youtu.be/ID、watch?v=ID、/live/ID、/shorts/ID 或直接 11 碼 ID */
  fun videoIdFromUrl(input: String): String? {
    val s = input.trim()
    if (s.isEmpty()) return null
    if (Regex("^[A-Za-z0-9_-]{11}$").matches(s)) return s
    val uri = runCatching { Uri.parse(s) }.getOrNull() ?: return null
    uri.getQueryParameter("v")?.let { if (it.length == 11) return it }
    val segs = uri.pathSegments
    val host = uri.host.orEmpty()
    if (host.endsWith("youtu.be") && segs.isNotEmpty()) return segs[0].take(11)
    val i = segs.indexOfFirst { it == "live" || it == "shorts" || it == "embed" }
    if (i >= 0 && i + 1 < segs.size) return segs[i + 1].take(11)
    return null
  }
}

// ---------------------------------------------------------------- Facebook

/** Facebook Graph API：粉絲專頁的直播留言與觀看人數 */
object FacebookApi {
  /** 測試時可以換成本機假伺服器 */
  internal var BASE = "https://graph.facebook.com/v25.0"

  data class Page(val id: String, val name: String, val token: String)

  /** 貼上的可以是使用者權杖（列出可管理的粉絲專頁）或粉絲專頁權杖 */
  fun pagesForToken(token: String): List<Page> {
    val t = Http.enc(token.trim())
    val me = Http.getJson("$BASE/me?fields=id,name,category&access_token=$t")
    if (me.has("category")) return listOf(Page(me.getString("id"), me.optString("name"), token.trim()))
    val json = Http.getJson("$BASE/me/accounts?fields=id,name,access_token&limit=100&access_token=$t")
    val arr = json.optJSONArray("data")
    val pages = mutableListOf<Page>()
    if (arr != null) for (i in 0 until arr.length()) {
      val o = arr.getJSONObject(i)
      pages += Page(o.getString("id"), o.optString("name"), o.optString("access_token"))
    }
    if (pages.isEmpty()) throw ApiError(0, "這個權杖沒有可以管理的粉絲專頁，請確認有勾選 pages_show_list 權限")
    return pages
  }

  /** 粉絲專頁目前的直播（live_video_id 與觀看人數） */
  fun currentLive(pageId: String, token: String): Pair<String, Int?>? {
    val status = Http.enc("[\"LIVE\"]")
    val json = Http.getJson("$BASE/$pageId/live_videos?broadcast_status=$status&fields=id,live_views&limit=1&access_token=${Http.enc(token)}")
    val o = json.optJSONArray("data")?.optJSONObject(0) ?: return null
    return o.getString("id") to (if (o.has("live_views")) o.optInt("live_views") else null)
  }

  fun liveViews(liveId: String, token: String): Int? {
    val o = Http.getJson("$BASE/$liveId?fields=live_views,status&access_token=${Http.enc(token)}")
    return if (o.has("live_views")) o.optInt("live_views") else null
  }

  /** 最新的留言（舊到新） */
  fun comments(liveId: String, token: String): List<ChatMessage> {
    val json = Http.getJson(
      "$BASE/$liveId/comments?order=reverse_chronological&limit=25&fields=id,message,from%7Bname%7D&access_token=${Http.enc(token)}",
    )
    val arr = json.optJSONArray("data") ?: return emptyList()
    val list = mutableListOf<ChatMessage>()
    for (i in 0 until arr.length()) {
      val o = arr.getJSONObject(i)
      val text = o.optString("message")
      if (text.isBlank()) continue
      val author = o.optJSONObject("from")?.optString("name").orEmpty()
      list += ChatMessage("fb:" + o.optString("id"), ChatSource.FACEBOOK, author.ifBlank { "觀眾" }, text)
    }
    return list.reversed()
  }
}

// ---------------------------------------------------------------- 留言中心

/**
 * 直播開始時依平台啟動 YouTube／Facebook 的讀取執行緒，直播結束時停止。
 * 讀不到（沒設定、找不到直播、額度用完）只會顯示在狀態，不會影響直播本身。
 */
class ChatHub(private val main: Handler) {
  val messages = mutableStateListOf<ChatMessage>()
  var viewers by mutableStateOf<Map<ChatSource, Int>>(emptyMap()); private set
  var status by mutableStateOf<Map<ChatSource, String>>(emptyMap()); private set

  @Volatile private var session = 0
  private val seen = LinkedHashSet<String>()

  val totalViewers: Int? get() = if (viewers.isEmpty()) null else viewers.values.sum()

  fun start(platforms: Set<Platform>, cfg: ChatConfig) {
    stop()
    val s = session
    if (Platform.YOUTUBE in platforms) {
      if (cfg.ytReady) thread(name = "yt-chat", isDaemon = true) { runYouTube(s, cfg) }
      else setStatus(s, ChatSource.YOUTUBE, "未設定留言（到設定填 API 金鑰）")
    }
    if (Platform.FACEBOOK in platforms) {
      if (cfg.fbReady) thread(name = "fb-chat", isDaemon = true) { runFacebook(s, cfg) }
      else setStatus(s, ChatSource.FACEBOOK, "未設定留言（到設定貼粉絲專頁權杖）")
    }
  }

  fun stop() {
    session++
    seen.clear()
    messages.clear()
    viewers = emptyMap()
    status = emptyMap()
  }

  private fun alive(s: Int) = s == session

  private fun ui(s: Int, block: () -> Unit) {
    main.post { if (alive(s)) block() }
  }

  private fun setStatus(s: Int, src: ChatSource, text: String) = ui(s) { status = status + (src to text) }
  private fun setViewers(s: Int, src: ChatSource, n: Int?) = ui(s) {
    viewers = if (n == null) viewers - src else viewers + (src to n)
  }

  private fun add(s: Int, list: List<ChatMessage>) = ui(s) {
    for (m in list) {
      if (!seen.add(m.id)) continue
      messages.add(m)
    }
    while (messages.size > 60) messages.removeAt(0)
    while (seen.size > 2000) seen.remove(seen.first())
  }

  /** 可中斷的等待：直播結束時盡快離開 */
  private fun sleep(s: Int, ms: Long): Boolean {
    var left = ms
    while (left > 0) {
      if (!alive(s)) return false
      Thread.sleep(minOf(left, 250))
      left -= 250
    }
    return alive(s)
  }

  private fun friendly(e: Exception): String = when {
    e is ApiError && e.reason == "quotaExceeded" -> "今天的 YouTube API 額度用完了"
    e is ApiError && (e.reason == "190" || e.code == 401) -> "權杖過期或無效，請到設定重新貼上"
    e is ApiError && e.reason == "liveChatDisabled" -> "這場直播關閉了聊天室"
    e is ApiError -> e.message ?: "讀取失敗"
    e is java.io.IOException -> "網路連線不穩，稍後重試"
    else -> e.message ?: "讀取失敗"
  }

  private fun runYouTube(s: Int, cfg: ChatConfig) {
    val src = ChatSource.YOUTUBE
    val key = cfg.ytApiKey
    var videoId = YouTubeApi.videoIdFromUrl(cfg.ytLiveUrl)
    // 1. 找直播：推流後 YouTube 需要一點時間才會開始直播
    setStatus(s, src, "等待 YouTube 開始直播…")
    if (!sleep(s, 15_000)) return
    var attempts = 0
    var chatId: String? = null
    while (alive(s) && chatId == null) {
      try {
        if (videoId == null && cfg.ytChannelId.isNotBlank()) {
          videoId = YouTubeApi.findLiveVideo(key, cfg.ytChannelId)
        }
        if (videoId != null) {
          val v = YouTubeApi.video(key, videoId)
          setViewers(s, src, v?.viewers)
          chatId = v?.chatId
        }
      } catch (e: Exception) {
        setStatus(s, src, friendly(e))
        if (e is ApiError && e.reason == "quotaExceeded") return
      }
      if (chatId != null) break
      attempts++
      if (attempts >= 12) {
        setStatus(s, src, "找不到正在直播的影片。不公開直播請到設定貼直播網址")
        return
      }
      setStatus(s, src, "尋找 YouTube 直播中…")
      if (!sleep(s, 30_000)) return
    }
    val id = videoId ?: return
    val chat = chatId ?: return
    setStatus(s, src, "已連上留言")

    // 2. 讀留言（每次扣 5 點額度，至少間隔 8 秒）＋ 每 15 秒更新觀看人數（每次 1 點）
    var page: String? = null
    var first = true
    var lastViewers = 0L
    while (alive(s)) {
      var wait = 8_000L
      try {
        val r = YouTubeApi.messages(key, chat, page)
        page = r.next
        add(s, if (first) r.items.takeLast(5) else r.items)
        first = false
        wait = maxOf(8_000L, r.pollMs)
        val now = System.currentTimeMillis()
        if (now - lastViewers >= 15_000) {
          lastViewers = now
          val v = YouTubeApi.video(key, id)
          setViewers(s, src, v?.viewers)
          if (v?.ended == true) { setStatus(s, src, "YouTube 直播已結束"); return }
        }
        setStatus(s, src, "已連上留言")
      } catch (e: Exception) {
        setStatus(s, src, friendly(e))
        if (e is ApiError && (e.reason == "quotaExceeded" || e.reason == "liveChatEnded")) return
        wait = 15_000
      }
      if (!sleep(s, wait)) return
    }
  }

  private fun runFacebook(s: Int, cfg: ChatConfig) {
    val src = ChatSource.FACEBOOK
    val token = cfg.fbPageToken
    setStatus(s, src, "等待 Facebook 開始直播…")
    if (!sleep(s, 10_000)) return
    var liveId: String? = null
    var attempts = 0
    while (alive(s) && liveId == null) {
      try {
        val live = FacebookApi.currentLive(cfg.fbPageId, token)
        if (live != null) {
          liveId = live.first
          setViewers(s, src, live.second)
          break
        }
      } catch (e: Exception) {
        setStatus(s, src, friendly(e))
        if (e is ApiError && e.reason == "190") return
      }
      attempts++
      if (attempts >= 30) {
        setStatus(s, src, "「${cfg.fbPageName}」找不到正在直播的影片")
        return
      }
      setStatus(s, src, "尋找 Facebook 直播中…")
      if (!sleep(s, 10_000)) return
    }
    val id = liveId ?: return
    setStatus(s, src, "已連上留言")
    var first = true
    var round = 0
    while (alive(s)) {
      try {
        val list = FacebookApi.comments(id, token)
        add(s, if (first) list.takeLast(5) else list)
        first = false
        if (round++ % 2 == 0) setViewers(s, src, FacebookApi.liveViews(id, token))
        setStatus(s, src, "已連上留言")
      } catch (e: Exception) {
        setStatus(s, src, friendly(e))
        if (e is ApiError && e.reason == "190") return
      }
      if (!sleep(s, 5_000)) return
    }
  }
}
