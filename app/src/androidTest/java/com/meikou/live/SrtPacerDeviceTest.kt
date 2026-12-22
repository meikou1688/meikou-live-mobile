package com.meikou.live

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pedro.common.ConnectChecker
import com.pedro.common.StreamingStatsReport
import com.pedro.srt.srt.SrtClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

/**
 * 在真的 Android（模擬器）上跑：v0.8.4 的 SrtPacer 綁在 getLoopbackAddress()，
 * Android 上那是 IPv6 的 ::1，SRT 照網址送 127.0.0.1 就送不進去，電腦上的 Java 測試抓不到。
 */
@RunWith(AndroidJUnit4::class)
class SrtPacerDeviceTest {
  private val v4 = InetAddress.getByName("127.0.0.1")

  @Test
  fun pacerListensOnIpv4Loopback() {
    val studio = DatagramSocket(InetSocketAddress(v4, 0))
    val pacer = SrtPacer(InetSocketAddress(v4, studio.localPort)).start()
    try {
      assertEquals("127.0.0.1", pacer.localHost)
      val phone = DatagramSocket(InetSocketAddress(v4, 0))
      phone.send(DatagramPacket(byteArrayOf(9, 9, 9), 3, InetSocketAddress(v4, pacer.localPort)))
      studio.soTimeout = 3000
      val buf = ByteArray(64)
      val p = DatagramPacket(buf, buf.size)
      studio.receive(p)
      assertEquals(3, p.length)
      // 回程
      studio.send(DatagramPacket(byteArrayOf(7), 1, p.socketAddress))
      phone.soTimeout = 3000
      val r = DatagramPacket(buf, buf.size)
      phone.receive(r)
      assertEquals(1, r.length)
      phone.close()
    } finally {
      pacer.stop(); studio.close()
    }
  }

  /** 和 APP 一樣：RootEncoder 的 SRT 照「srt://127.0.0.1:<pacer 埠>」連線，握手封包要經 SrtPacer 送到導播機 */
  @Test
  fun rootEncoderSrtHandshakeGoesThroughPacer() {
    val studio = DatagramSocket(InetSocketAddress(v4, 0))
    val pacer = SrtPacer(InetSocketAddress(v4, studio.localPort)).start()
    pacer.setVideoBitrate(2_500_000)
    val client = SrtClient(object : ConnectChecker {
      override fun onConnectionStarted(url: String) {}
      override fun onConnectionSuccess() {}
      override fun onConnectionFailed(reason: String) {}
      override fun onNewBitrate(bitrate: Long) {}
      override fun onDisconnect() {}
      override fun onAuthError() {}
      override fun onAuthSuccess() {}
      override fun onStreamingStats(report: StreamingStatsReport) {}
    })
    try {
      val url = srtWithLatency(
        srtReplaceHostPort("srt://100.64.0.1:9001?streamid=cam&passphrase=abcdefghij0123456789", pacer.localHost, pacer.localPort),
        SRT_REMOTE_LATENCY_MS,
      )
      client.connect(url)
      studio.soTimeout = 5000
      val buf = ByteArray(2048)
      val p = DatagramPacket(buf, buf.size)
      val got = try { studio.receive(p); true } catch (_: SocketTimeoutException) { false }
      assertTrue("SRT 握手封包沒有經過 SrtPacer 送到導播機（$url）", got)
      // SRT 控制封包：第一個位元是 1，類型 0 是握手
      assertTrue("不是 SRT 握手封包", (buf[0].toInt() and 0x80) != 0 && (buf[0].toInt() and 0x7f) == 0 && buf[1].toInt() == 0)
    } finally {
      client.disconnect(); pacer.stop(); studio.close()
    }
  }
}
