package com.meikou.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LensMicTest {
  @Test fun threeLensPhone() {
    // 超廣角 0.6、主鏡頭、3 倍長焦都在同一個邏輯相機裡（Pixel、Galaxy 常見）
    val s = Lens.stops(0.6f, 30f, listOf(LensInfo(0.6f, "2"), LensInfo(3f, "3")), emptyList())
    assertEquals(listOf(0.6f, 1f, 2f, 3f, 10f), s.map { it.value })
    assertEquals(listOf(true, true, false, true, false), s.map { it.physical })
    assertEquals("長焦", s.first { it.value == 3f }.label)
    assertTrue(Lens.isPhysical(3.1f, s))
    assertFalse(Lens.isPhysical(2f, s))
  }

  @Test fun vivoX300UltraReport() {
    // 實測：相機 0 是多鏡頭組合，主鏡頭 35mm、超廣角 13mm（相機 4）、長焦 85mm（相機 5），變焦 0.6–10x
    val s = Lens.stops(0.6f, 10f, listOf(LensInfo(13f / 35f, "4"), LensInfo(85f / 35f, "5")), emptyList())
    assertEquals(listOf(0.35f, 0.6f, 1f, 2.4f, 10f), s.map { it.value })
    assertEquals("4", s[0].physicalId)                 // 0.35≈13mm：直接用實體超廣角，不被裁切
    assertEquals(null, s[1].physicalId)                 // 0.6：變焦裁切過的超廣角
    assertTrue(s[3].physical)                           // 2.4≈85mm：實體長焦
    assertFalse(s[4].physical)                          // 10：數位
  }

  @Test fun mainLensOnlyIsAllDigitalExceptOneX() {
    // 沒開放多鏡頭給第三方 APP 的手機：只有主鏡頭，放大都是數位
    val s = Lens.stops(1f, 8f, emptyList(), emptyList())
    assertEquals(listOf(1f, 2f, 5f), s.map { it.value })
    assertEquals(listOf(true, false, false), s.map { it.physical })
  }

  @Test fun separateUltraWideIsReachableByCameraId() {
    // 超廣角分開列成另一個相機 ID（有些手機這樣做）
    val s = Lens.stops(1f, 10f, emptyList(), listOf(LensInfo(0.55f, "2"), LensInfo(2.0f, "3")))
    val uw = s.first()
    assertEquals(0.6f, uw.value, 0.001f)
    assertEquals("2", uw.cameraId)
    assertTrue(uw.physical)
    // 有 2 倍實體長焦就不再加數位 2x
    assertEquals(1, s.count { it.value in 1.6f..2.4f })
    assertEquals("3", s.first { it.value == 2f }.cameraId)
  }

  @Test fun noZoomNoStops() {
    val s = Lens.stops(1f, 1f, emptyList(), emptyList())
    assertEquals(listOf(1f), s.map { it.value })
  }

  @Test fun autoPrefersUsbThenWiredNeverBluetooth() {
    val builtin = MicDevice("BUILTIN:手機麥克風", "手機麥克風", MicKind.BUILTIN, 1)
    val bt = MicDevice("BLUETOOTH:AirPods", "AirPods", MicKind.BLUETOOTH, 2)
    val wired = MicDevice("WIRED:有線 麥克風", "有線 麥克風", MicKind.WIRED, 3)
    val dji = MicDevice("USB:DJI MIC 2", "DJI MIC 2", MicKind.USB, 4)
    assertEquals(builtin, MicRules.pickAuto(listOf(builtin, bt)))
    assertEquals(wired, MicRules.pickAuto(listOf(builtin, bt, wired)))
    assertEquals(dji, MicRules.pickAuto(listOf(builtin, bt, wired, dji)))
  }

  @Test fun chosenDeviceFallsBackWhenUnplugged() {
    val builtin = MicDevice("BUILTIN:手機麥克風", "手機麥克風", MicKind.BUILTIN, 1)
    val rode = MicDevice("USB:Wireless GO II RX", "Wireless GO II RX", MicKind.USB, 9)
    assertEquals(builtin, MicRules.resolve(builtin.key, listOf(builtin, rode)))   // 指定內建：有外接也用內建
    assertEquals(rode, MicRules.resolve(rode.key, listOf(builtin, rode)))
    assertEquals(builtin, MicRules.resolve(rode.key, listOf(builtin)))           // 拔掉了 → 自動
    assertEquals(rode, MicRules.resolve(MicRules.AUTO, listOf(builtin, rode)))
  }

  @Test fun peaksAndMeter() {
    val buf = ByteArray(8)
    fun put(i: Int, v: Int) { buf[2 * i] = (v and 0xFF).toByte(); buf[2 * i + 1] = (v shr 8).toByte() }
    put(0, 16384); put(1, -3277); put(2, -8192); put(3, 100)
    val (l, r) = Pcm.peaks(buf, stereo = true)
    assertEquals(0.5f, l, 0.001f)
    assertEquals(0.1f, r, 0.001f)
    assertEquals(0f, Pcm.meter(0f), 0f)
    assertEquals(1f, Pcm.meter(1f), 0.001f)
    // -20 dB 大約在 2/3 的位置
    assertEquals(2f / 3f, Pcm.meter(0.1f), 0.01f)
  }
}
