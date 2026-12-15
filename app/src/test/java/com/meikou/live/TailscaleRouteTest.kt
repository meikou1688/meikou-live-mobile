package com.meikou.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** 內建 Tailscale 的位址改寫（不載入原生元件） */
class TailscaleRouteTest {

  @Test
  fun parsesSrtHostPort() {
    assertEquals("100.64.0.1" to 9001, srtHostPort("srt://100.64.0.1:9001?streamid=a&passphrase=b"))
    assertEquals("192.168.1.20" to 9002, srtHostPort("srt://192.168.1.20:9002"))
    assertNull(srtHostPort("rtmp://a.example.com/live"))
    assertNull(srtHostPort("srt://nohost"))
  }

  @Test
  fun replacesOnlyHostPort() {
    val u = "srt://100.64.0.1:9001?streamid=cam%201&passphrase=abcdefghij"
    assertEquals("srt://127.0.0.1:40123?streamid=cam%201&passphrase=abcdefghij", srtReplaceHostPort(u, "127.0.0.1", 40123))
  }

  @Test
  fun notRunningKeepsAddress() {
    // 內建 Tailscale 沒開：Tailscale 位址也照原樣（手機另外裝了 Tailscale App 的情況）
    assertFalse(BuiltinTailscale.running)
    assertEquals("100.64.0.1" to 47801, BuiltinTailscale.route("100.64.0.1", 47801, udp = false))
    assertEquals("192.168.1.20" to 9001, BuiltinTailscale.route("192.168.1.20", 9001, udp = true))
  }

  @Test
  fun remoteGetsLongerLatency() {
    assertEquals("srt://100.64.0.1:9001?streamid=a&latency=1000", srtWithLatency("srt://100.64.0.1:9001?streamid=a", 1000))
    assertEquals("srt://1.2.3.4:9001?latency=1000", srtWithLatency("srt://1.2.3.4:9001", 1000))
    // 使用者自己指定的 latency 不改
    assertEquals("srt://1.2.3.4:9001?latency=300", srtWithLatency("srt://1.2.3.4:9001?latency=300", 1000))
    assertEquals("rtmp://a/live", srtWithLatency("rtmp://a/live", 1000))
  }
}
