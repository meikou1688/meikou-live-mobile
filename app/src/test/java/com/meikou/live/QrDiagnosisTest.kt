package com.meikou.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket

/** 手機用 4G／5G 掃 QR Code 連導播機：位址分類、試連、說明文字 */
class QrDiagnosisTest {
  @Test fun classifiesAddresses() {
    assertEquals(HostKind.LAN, StudioLink.hostKind("192.168.1.20"))
    assertEquals(HostKind.LAN, StudioLink.hostKind("10.0.0.5"))
    assertEquals(HostKind.LAN, StudioLink.hostKind("172.20.1.1"))
    assertEquals(HostKind.TAILSCALE, StudioLink.hostKind("100.101.102.103"))
    assertEquals(HostKind.PUBLIC, StudioLink.hostKind("61.220.33.4"))
    assertEquals(HostKind.PUBLIC, StudioLink.hostKind("100.128.0.1"))
    assertEquals(HostKind.OTHER, StudioLink.hostKind("127.0.0.1"))
    assertEquals(HostKind.OTHER, StudioLink.hostKind("fe80::1"))
  }

  @Test fun onlyLanAddressesExplainsWhatToDo() {
    val d = StudioLink.diagnose(listOf(Probe("192.168.1.20", HostKind.LAN, false, "沒有回應")))
    assertNull(d.host); assertNull(d.fallback)
    assertTrue(d.summary, "外網連線" in d.summary && "Tailscale" in d.summary)
    assertEquals(listOf("192.168.1.20（區網）：沒有回應"), d.details)
  }

  @Test fun publicAddressFailingStillTriesVideoDirectly() {
    val d = StudioLink.diagnose(listOf(
      Probe("192.168.1.20", HostKind.LAN, false, "沒有回應"),
      Probe("61.220.33.4", HostKind.PUBLIC, false, "沒有回應"),
    ))
    assertNull(d.host)
    assertEquals("61.220.33.4", d.fallback)
    assertTrue(d.summary, "UPnP" in d.summary)
  }

  @Test fun tailscaleIsFallbackWhenNoPublic() {
    val d = StudioLink.diagnose(listOf(Probe("100.90.1.2", HostKind.TAILSCALE, false, "沒有回應")))
    assertEquals("100.90.1.2", d.fallback)
    assertTrue("同一個帳號" in d.summary)
  }

  @Test fun probeFindsOpenPortAndExplainsClosedOne() {
    ServerSocket(0).use { open ->
      val closed = ServerSocket(0).let { val p = it.localPort; it.close(); p }
      val ok = StudioLink.probeHosts(listOf("127.0.0.1"), open.localPort, 2000)
      assertTrue(ok.single().ok)
      val no = StudioLink.probeHosts(listOf("127.0.0.1"), closed, 2000).single()
      assertEquals(false, no.ok)
      assertEquals("有回應但連接埠沒開", no.error)
    }
  }

  @Test fun probeDoesNotWaitForSlowAddressOnceOneWorks() {
    ServerSocket(0).use { open ->
      val t0 = System.currentTimeMillis()
      // 192.0.2.1 是保留給文件的位址，不會有回應
      val r = StudioLink.probeHosts(listOf("192.0.2.1", "127.0.0.1"), open.localPort, 4000)
      assertNotNull(r.firstOrNull { it.ok })
      assertTrue("等太久：${System.currentTimeMillis() - t0}ms", System.currentTimeMillis() - t0 < 2500)
    }
  }
}
