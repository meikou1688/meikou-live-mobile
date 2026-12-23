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

  private fun handshake(mtu: Int, controlType: Int = 0): ByteArray {
    val b = java.nio.ByteBuffer.allocate(64)
    b.putShort((0x8000 or controlType).toShort()) // 控制封包
    b.position(16)
    b.putInt(5) // 版本
    b.putInt(0) // 加密＋延伸
    b.putInt(12345) // 起始序號
    b.putInt(mtu)
    b.putInt(8192) // flow window
    return b.array()
  }

  private fun mtuOf(b: ByteArray) = java.nio.ByteBuffer.wrap(b, 28, 4).int

  @Test
  fun handshakeMtuLimitedSoPacketsFitTailscale() {
    // 導播機回 1500：改成 1200 → RootEncoder 每包 6 個 TS（1128 位元組），IP 封包 1172 < Tailscale 的 1280
    val hs = handshake(1500)
    assertTrue(SrtPacer.limitHandshakeMtu(hs, hs.size))
    assertEquals(SrtPacer.SAFE_MTU, mtuOf(hs))
    val payload = (SrtPacer.SAFE_MTU - 16) / 188 * 188
    assertEquals(1128, payload)
    assertTrue("IP 封包 ${payload + 16 + 28} 要小於 1280", payload + 16 + 28 <= 1280)
    // 已經夠小的不動；資料封包、其他控制封包（ACK）不動
    val small = handshake(1000)
    assertTrue(!SrtPacer.limitHandshakeMtu(small, small.size))
    assertEquals(1000, mtuOf(small))
    val ack = handshake(1500, controlType = 2)
    assertTrue(!SrtPacer.limitHandshakeMtu(ack, ack.size))
    assertEquals(1500, mtuOf(ack))
    val data = handshake(1500).also { it[0] = 0x12 }
    assertTrue(!SrtPacer.limitHandshakeMtu(data, data.size))
  }

  @Test
  fun pacerRewritesHandshakeOnTheWayBack() {
    val studio = DatagramSocket(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0))
    val pacer = SrtPacer(InetSocketAddress(InetAddress.getByName("127.0.0.1"), studio.localPort)).start()
    val phone = DatagramSocket(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0)).apply { soTimeout = 3000 }
    val to = InetSocketAddress(InetAddress.getByName("127.0.0.1"), pacer.localPort)
    val hello = handshake(1500)
    phone.send(DatagramPacket(hello, hello.size, to))
    studio.soTimeout = 3000
    val buf = ByteArray(2048)
    val got = DatagramPacket(buf, buf.size)
    studio.receive(got)
    // 手機送出去的不改（導播機看到的照原樣）
    assertEquals(1500, java.nio.ByteBuffer.wrap(got.data, 28, 4).int)
    val reply = handshake(1500)
    studio.send(DatagramPacket(reply, reply.size, got.socketAddress))
    val back = DatagramPacket(ByteArray(2048), 2048)
    phone.receive(back)
    assertEquals(SrtPacer.SAFE_MTU, java.nio.ByteBuffer.wrap(back.data, 28, 4).int)
    pacer.stop(); studio.close(); phone.close()
  }

  @Test
  fun neverSlowerThanInput() {
    // 目標畫質被調低到 400 kbps（＋聲音 → 每秒 125 KB），但編碼器實際還在送每秒 312 KB（2.5 Mbps）
    val r = SrtPacer.effectiveRate(target = 125_000, inRate = 312_000, queued = 0)
    assertTrue("要比送進來的快：$r", r >= 312_000)
    // 排隊 1 MB：要在 250 毫秒內送完
    assertEquals(4_000_000L, SrtPacer.effectiveRate(target = 125_000, inRate = 0, queued = 1_000_000))
    // 平常照目標走
    assertEquals(650_000L, SrtPacer.effectiveRate(target = 650_000, inRate = 300_000, queued = 10_000))
  }

  @Test
  fun queueDoesNotGrowWhenInputExceedsTarget() {
    val studio = DatagramSocket(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0)).apply { receiveBufferSize = 8 shl 20 }
    val pacer = SrtPacer(InetSocketAddress(InetAddress.getByName("127.0.0.1"), studio.localPort)).start()
    pacer.rateBytesPerSecond = 50_000 // 目標很低
    val phone = DatagramSocket(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0))
    val to = InetSocketAddress(InetAddress.getByName("127.0.0.1"), pacer.localPort)
    val pkt = ByteArray(1144)
    var got = 0
    val reader = Thread {
      val buf = ByteArray(2048)
      studio.soTimeout = 3000
      try { while (true) { studio.receive(DatagramPacket(buf, buf.size)); got++ } } catch (_: Exception) {}
    }.apply { start() }
    // 實際送進來每秒約 300 KB（是目標的 6 倍），連續 3 秒
    val t0 = System.nanoTime()
    repeat(780) { i ->
      phone.send(DatagramPacket(pkt, pkt.size, to))
      val due = t0 + (i + 1) * 3_846_000L
      val wait = due - System.nanoTime()
      if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
    }
    // 舊版：照目標 50 KB/s 送，3 秒只送得出約 130 個，排隊越來越長
    assertTrue("排隊 ${pacer.queuedMs} ms，太長", pacer.queuedMs < 500)
    Thread.sleep(600)
    assertTrue("只送到 $got／780", got >= 760)
    pacer.stop(); studio.close(); phone.close(); reader.join(4000)
  }
}
