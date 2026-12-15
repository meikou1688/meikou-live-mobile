package com.meikou.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import kotlin.concurrent.thread

/** 模擬 Meikou Live Studio 的 PhoneLink（UDP 47800），確認手機端搜尋得到導播機與攝影機清單 */
class StudioLinkTest {

  @Test
  fun discoversStudioOnLan() {
    val server = DatagramSocket(null).apply {
      reuseAddress = true
      bind(InetSocketAddress(StudioLink.DISCOVERY_PORT))
      soTimeout = 5000
    }
    var request: JSONObject? = null
    val t = thread {
      try {
        val buf = ByteArray(4096)
        val pkt = DatagramPacket(buf, buf.size)
        server.receive(pkt)
        request = JSONObject(String(pkt.data, 0, pkt.length))
        val reply = JSONObject().put("t", "studio").put("v", 1).put("name", "導播室電腦").put("ctl", 47801)
          .put("cams", JSONArray().put(JSONObject().put("id", "in-7").put("name", "手機 CAM 1").put("port", 9001).put("busy", false)))
          .toString().toByteArray()
        server.send(DatagramPacket(reply, reply.size, pkt.address, pkt.port))
      } catch (_: Exception) {
      }
    }
    val found = StudioLink.discoverOnce(2000)
    t.join(3000)
    server.close()

    assertEquals("discover", request?.optString("t"))
    assertEquals(1, found.size)
    val s = found[0]
    assertEquals("導播室電腦", s.name)
    assertEquals(47801, s.ctl)
    assertEquals(listOf(StudioCam("in-7", "手機 CAM 1", 9001, false)), s.cams)
    assertTrue(s.host.isNotBlank())
  }

  @Test
  fun parsesStudioReply() {
    val s = StudioLink.parseStudio("""{"t":"studio","v":1,"name":"PC","ctl":47801,"cams":[{"id":"a","name":"CAM","port":9002,"busy":true,"key":"k123456789"}]}""", "192.168.1.20")
    assertNotNull(s)
    assertEquals("192.168.1.20", s!!.host)
    assertEquals(9002, s.cams[0].port)
    assertTrue(s.cams[0].busy)
    assertEquals("k123456789", s.cams[0].key)
    assertEquals(null, StudioLink.parseStudio("""{"t":"other"}""", "x"))
  }
}

/** 模擬 Studio 的 Tally 服務（TCP），確認手機端送出 hello、收到 pvw／pgm、斷線後狀態歸零 */
class TallyClientTest {

  private fun waitUntil(ms: Long, cond: () -> Boolean): Boolean {
    val end = System.currentTimeMillis() + ms
    while (System.currentTimeMillis() < end) { if (cond()) return true; Thread.sleep(20) }
    return cond()
  }

  @Test
  fun receivesTallyStates() {
    val server = java.net.ServerSocket(0)
    val link = StudioLink { it() }
    link.startTally(CameraLink("srt://127.0.0.1:9001", "CAM 1", "127.0.0.1", server.localPort, "in-7", "PC", "pass-1234567890"), "TestPhone")

    val sock = server.accept()
    val reader = sock.getInputStream().bufferedReader()
    val out = sock.getOutputStream()
    val hello = JSONObject(reader.readLine())
    assertEquals("hello", hello.getString("t"))
    assertEquals("in-7", hello.getString("id"))
    assertEquals("TestPhone", hello.getString("device"))
    assertEquals("pass-1234567890", hello.getString("key"))
    assertTrue(waitUntil(2000) { link.tallyConnected })

    out.write("{\"t\":\"tally\",\"state\":\"pvw\"}\n".toByteArray()); out.flush()
    assertTrue(waitUntil(2000) { link.tally == TallyState.PREVIEW })
    out.write("{\"t\":\"ping\"}\n{\"t\":\"tally\",\"state\":\"pgm\",\"name\":\"手機 CAM 1\"}\n".toByteArray()); out.flush()
    assertTrue(waitUntil(2000) { link.tally == TallyState.PROGRAM })
    out.write("{\"t\":\"tally\",\"state\":\"off\"}\n".toByteArray()); out.flush()
    assertTrue(waitUntil(2000) { link.tally == TallyState.OFF })

    sock.close()
    assertTrue(waitUntil(3000) { !link.tallyConnected && link.tally == TallyState.UNKNOWN })
    // 斷線後會自動重連
    val again = server.accept()
    assertEquals("hello", JSONObject(again.getInputStream().bufferedReader().readLine()).getString("t"))
    link.stopTally()
    again.close()
    server.close()
  }
}

/** 外網連線：QR Code 裡的多個位址要同時試連；SRT 網址要有 streamid 和密碼 */
class RemoteLinkTest {

  @Test
  fun picksReachableHostWithoutWaitingForDeadOnes() {
    val server = java.net.ServerSocket(0)
    thread { runCatching { while (true) server.accept().close() } }
    val start = System.currentTimeMillis()
    // 10.255.255.1 不會回應（模擬手機在外面時的區網位址），127.0.0.1 才連得到
    val host = StudioLink.reachableHost(listOf("10.255.255.1", "127.0.0.1"), server.localPort, 4000)
    val ms = System.currentTimeMillis() - start
    server.close()
    assertEquals("127.0.0.1", host)
    assertTrue("等太久：$ms ms", ms < 2000)
  }

  @Test
  fun noHostReachable() {
    assertEquals(null, StudioLink.reachableHost(listOf("127.0.0.1"), 1, 1000))
    assertEquals(null, StudioLink.reachableHost(emptyList(), 1, 1000))
  }

  @Test
  fun srtUrlGetsStreamIdAndPassphrase() {
    assertEquals("srt://1.2.3.4:9001?streamid=in-7&passphrase=abcdefghij12",
      srtWithStreamId("srt://1.2.3.4:9001", "in-7", "abcdefghij12"))
    assertEquals("srt://1.2.3.4:9001?streamid=meikou", srtWithStreamId("srt://1.2.3.4:9001"))
    assertEquals("srt://h:1/live", srtWithStreamId("srt://h:1/live"))
    assertEquals("srt://h:1?latency=200&streamid=x", srtWithStreamId("srt://h:1?latency=200&streamid=x"))
    assertEquals("srt://h:1?latency=200&streamid=meikou", srtWithStreamId("srt://h:1?latency=200"))
    assertEquals("rtmp://a/b/key", srtWithStreamId("rtmp://a/b/key"))
    // 自訂平台：金鑰當 streamid
    assertEquals("srt://h:9000?streamid=k1", Destination(Platform.CUSTOM, "srt://h:9000", "k1").endpoint())
    assertEquals("srt://h:9000?streamid=meikou", Destination(Platform.CUSTOM, "srt://h:9000", "").endpoint())
  }

  /** 模擬導播機的 TCP 47801：用 QR Code 那台的 id＋密碼查全部手機攝影機 */
  @Test
  fun queryCamsAfterScan() {
    val server = java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
    val t = thread(isDaemon = true) {
      repeat(2) {
        server.accept().use { s ->
          val req = JSONObject(s.getInputStream().bufferedReader().readLine())
          val reply = if (req.getString("t") == "list" && req.getString("key") == "right-key-123") {
            """{"t":"studio","v":1,"name":"PC","ctl":47801,"cams":[{"id":"a","name":"手機 CAM 1","port":9001,"busy":false,"key":"k1aaaaaaaa"},{"id":"b","name":"手機 CAM 2","port":9002,"busy":true,"key":"k2bbbbbbbb"}]}"""
          } else {
            """{"t":"error","msg":"密碼不符"}"""
          }
          s.getOutputStream().write((reply + "\n").toByteArray())
          s.getOutputStream().flush()
        }
      }
    }
    val ok = StudioLink.queryCams("127.0.0.1", server.localPort, "b", "right-key-123")
    assertNotNull(ok)
    assertEquals(listOf("手機 CAM 1", "手機 CAM 2"), ok!!.cams.map { it.name })
    assertEquals("127.0.0.1", ok.host)
    assertTrue(ok.cams[1].busy)
    assertEquals(null, StudioLink.queryCams("127.0.0.1", server.localPort, "b", "wrong"))
    t.join(3000)
    server.close()
  }

  @Test
  fun queryCamsOldStudioTimesOut() {
    // 舊版導播機不回應 list：逾時回傳 null，手機改用 QR Code 那台
    val server = java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
    val t = thread(isDaemon = true) { runCatching { server.accept().use { Thread.sleep(1500) } } }
    assertEquals(null, StudioLink.queryCams("127.0.0.1", server.localPort, "a", "k", timeoutMs = 500))
    t.join(3000)
    server.close()
  }
}
