package com.meikou.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

class SrtPacerTest {
  @Test
  fun spreadsBurstAndRelaysReplies() {
    val studio = DatagramSocket(InetSocketAddress(InetAddress.getLoopbackAddress(), 0)).apply { receiveBufferSize = 8 shl 20 }
    val pacer = SrtPacer(InetSocketAddress(InetAddress.getLoopbackAddress(), studio.localPort)).start()
    pacer.rateBytesPerSecond = 1332L * 1000 // 每秒 1000 個封包
    val phone = DatagramSocket(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0))
    // 和 APP 一樣照網址送到 127.0.0.1（v0.8.4 在 Android 上綁到 ::1，畫面送不進來）
    assertEquals("127.0.0.1", pacer.localHost)
    val to = InetSocketAddress(InetAddress.getByName("127.0.0.1"), pacer.localPort)
    val pkt = ByteArray(1332)
    // 關鍵畫面：一次 300 個
    val t0 = System.nanoTime()
    repeat(300) { phone.send(DatagramPacket(pkt, pkt.size, to)) }
    studio.soTimeout = 3000
    val buf = ByteArray(2048)
    var got = 0
    var last: java.net.SocketAddress? = null
    while (got < 300) {
      val p = DatagramPacket(buf, buf.size)
      studio.receive(p)
      last = p.socketAddress
      got++
    }
    val ms = (System.nanoTime() - t0) / 1_000_000
    assertEquals(300, got)
    // 300 個以每秒 1000 個送，要排開約 300 毫秒，不能一次全出去
    assertTrue("只花了 $ms 毫秒，沒有排開", ms >= 250)
    assertTrue("花了 $ms 毫秒，太慢", ms < 1500)
    // 導播機的回覆要原路回到手機的 SRT
    studio.send(DatagramPacket(byteArrayOf(1, 2, 3), 3, last))
    phone.soTimeout = 2000
    val r = DatagramPacket(buf, buf.size)
    phone.receive(r)
    assertEquals(3, r.length)
    pacer.stop(); studio.close(); phone.close()
  }

  @Test
  fun rateFollowsBitrate() {
    val p = SrtPacer(InetSocketAddress(InetAddress.getLoopbackAddress(), 9))
    p.setVideoBitrate(2_500_000)
    assertEquals((2_500_000 * 2L + 200_000L) / 8, p.rateBytesPerSecond)
    p.stop()
  }
}
