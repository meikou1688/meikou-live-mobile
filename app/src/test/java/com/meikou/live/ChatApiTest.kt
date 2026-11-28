package com.meikou.live

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URLDecoder

/** 用本機假伺服器回傳和官方文件相同格式的回應，檢查 YouTube／Facebook 的解析與錯誤處理 */
class ChatApiTest {
  private lateinit var server: HttpServer
  private val routes = mutableMapOf<String, Pair<Int, String>>()
  val queries = mutableListOf<String>()

  @Before fun up() {
    server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/") { ex ->
      val path = ex.requestURI.path
      queries += URLDecoder.decode(ex.requestURI.rawQuery ?: "", "UTF-8")
      val (code, body) = routes.entries.firstOrNull { path.endsWith(it.key) }?.value ?: (404 to "{}")
      val bytes = body.toByteArray()
      ex.sendResponseHeaders(code, bytes.size.toLong())
      ex.responseBody.use { it.write(bytes) }
    }
    server.start()
    val base = "http://127.0.0.1:${server.address.port}"
    YouTubeApi.BASE = "$base/youtube/v3"
    FacebookApi.BASE = "$base/v25.0"
  }

  @After fun down() = server.stop(0)

  @Test fun youtubeChannelLiveAndChat() {
    routes["/channels"] = 200 to """{"items":[{"id":"UCabcdefghijklmnopqrstuv","snippet":{"title":"Meikou 頻道"}}]}"""
    val ch = YouTubeApi.resolveChannel("KEY", "https://www.youtube.com/@meikou")
    assertEquals("UCabcdefghijklmnopqrstuv", ch.id)
    assertEquals("Meikou 頻道", ch.title)
    assertTrue(queries.last().contains("forHandle=@meikou"))

    routes["/search"] = 200 to """{"items":[{"id":{"kind":"youtube#video","videoId":"abcdefghijk"}}]}"""
    assertEquals("abcdefghijk", YouTubeApi.findLiveVideo("KEY", ch.id))
    assertTrue(queries.last().contains("eventType=live"))

    routes["/videos"] = 200 to """{"items":[{"id":"abcdefghijk","liveStreamingDetails":{"actualStartTime":"2026-11-28T04:00:00Z","concurrentViewers":"128","activeLiveChatId":"CHAT123"}}]}"""
    val v = YouTubeApi.video("KEY", "abcdefghijk")!!
    assertEquals("CHAT123", v.chatId)
    assertEquals(128, v.viewers)
    assertEquals(false, v.ended)

    routes["/liveChat/messages"] = 200 to """{"pollingIntervalMillis":5000,"nextPageToken":"P2","items":[
      {"id":"m1","snippet":{"type":"textMessageEvent","displayMessage":"哈囉～"},"authorDetails":{"displayName":"小雨"}},
      {"id":"m2","snippet":{"type":"superChatEvent","displayMessage":""},"authorDetails":{"displayName":"空"}},
      {"id":"m3","snippet":{"displayMessage":"畫面好清楚"},"authorDetails":{"displayName":"阿傑"}}]}"""
    val m = YouTubeApi.messages("KEY", "CHAT123", null)
    assertEquals(listOf("小雨" to "哈囉～", "阿傑" to "畫面好清楚"), m.items.map { it.author to it.text })
    assertEquals("P2", m.next)
    assertEquals(5000L, m.pollMs)
    assertTrue(m.items.all { it.source == ChatSource.YOUTUBE && it.id.startsWith("yt:") })
  }

  @Test fun youtubeQuotaError() {
    routes["/liveChat/messages"] = 403 to """{"error":{"code":403,"message":"The request cannot be completed because you have exceeded your quota.","errors":[{"reason":"quotaExceeded","domain":"youtube.quota"}]}}"""
    try {
      YouTubeApi.messages("KEY", "CHAT", "P")
      fail("should throw")
    } catch (e: ApiError) {
      assertEquals(403, e.code)
      assertEquals("quotaExceeded", e.reason)
    }
  }

  @Test fun youtubeNoLive() {
    routes["/search"] = 200 to """{"items":[]}"""
    assertNull(YouTubeApi.findLiveVideo("KEY", "UC"))
    routes["/videos"] = 200 to """{"items":[]}"""
    assertNull(YouTubeApi.video("KEY", "abcdefghijk"))
  }

  @Test fun facebookUserTokenListsPages() {
    routes["/me"] = 200 to """{"id":"10001","name":"Meikou"}"""
    routes["/me/accounts"] = 200 to """{"data":[{"id":"P1","name":"Meikou 粉專","access_token":"PAGETOKEN"}]}"""
    val pages = FacebookApi.pagesForToken("USERTOKEN")
    assertEquals(listOf(FacebookApi.Page("P1", "Meikou 粉專", "PAGETOKEN")), pages)
  }

  @Test fun facebookPageTokenIsAccepted() {
    routes["/me"] = 200 to """{"id":"P1","name":"Meikou 粉專","category":"Video Creator"}"""
    assertEquals(listOf(FacebookApi.Page("P1", "Meikou 粉專", "PAGETOKEN")), FacebookApi.pagesForToken(" PAGETOKEN "))
  }

  @Test fun facebookLiveViewsAndComments() {
    routes["/P1/live_videos"] = 200 to """{"data":[{"id":"LV9","live_views":42}]}"""
    assertEquals("LV9" to 42, FacebookApi.currentLive("P1", "T"))
    assertTrue(queries.last().contains("broadcast_status=[\"LIVE\"]"))
    routes["/LV9"] = 200 to """{"live_views":57,"status":"LIVE","id":"LV9"}"""
    assertEquals(57, FacebookApi.liveViews("LV9", "T"))
    routes["/LV9/comments"] = 200 to """{"data":[
      {"id":"c3","message":"第三則","from":{"name":"C"}},
      {"id":"c2","message":"第二則"},
      {"id":"c1","message":"第一則","from":{"name":"A"}}]}"""
    val list = FacebookApi.comments("LV9", "T")
    assertEquals(listOf("第一則", "第二則", "第三則"), list.map { it.text })
    assertEquals("觀眾", list[1].author)
    assertTrue(queries.last().contains("from{name}"))
  }

  @Test fun facebookExpiredToken() {
    routes["/P1/live_videos"] = 400 to """{"error":{"message":"Error validating access token: Session has expired","type":"OAuthException","code":190,"error_subcode":463}}"""
    try {
      FacebookApi.currentLive("P1", "T")
      fail("should throw")
    } catch (e: ApiError) {
      assertEquals("190", e.reason)
    }
  }

  @Test fun facebookNoLive() {
    routes["/P1/live_videos"] = 200 to """{"data":[]}"""
    assertNull(FacebookApi.currentLive("P1", "T"))
  }
}
