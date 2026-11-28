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
    val s = StudioLink.parseStudio("""{"t":"studio","v":1,"name":"PC","ctl":47801,"cams":[{"id":"a","name":"CAM","port":9002,"busy":true}]}""", "192.168.1.20")
    assertNotNull(s)
    assertEquals("192.168.1.20", s!!.host)
    assertEquals(9002, s.cams[0].port)
    assertTrue(s.cams[0].busy)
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
    link.startTally(CameraLink("srt://127.0.0.1:9001", "CAM 1", "127.0.0.1", server.localPort, "in-7", "PC"), "TestPhone")

    val sock = server.accept()
    val reader = sock.getInputStream().bufferedReader()
    val out = sock.getOutputStream()
    val hello = JSONObject(reader.readLine())
    assertEquals("hello", hello.getString("t"))
    assertEquals("in-7", hello.getString("id"))
    assertEquals("TestPhone", hello.getString("device"))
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
