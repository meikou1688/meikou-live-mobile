package com.meikou.live

import android.media.AudioDeviceInfo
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
    // 0.6（被裁切的超廣角）不再出現，只留全幅 0.35
    assertEquals(listOf(0.35f, 1f, 2.4f, 10f), s.map { it.value })
    assertEquals("4", s[0].physicalId)                 // 0.35≈13mm：直接用實體超廣角，不被裁切
    assertTrue(s[2].physical)                           // 2.4≈85mm：實體長焦
    assertFalse(s[3].physical)                          // 10：數位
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

  private val phone = MicDevice("BUILTIN:手機麥克風", "手機麥克風", MicKind.BUILTIN, 1)
  private val buds = MicDevice("BLUETOOTH:Buds", "Buds", MicKind.BLUETOOTH, 2, headset = true)
  private val wiredEar = MicDevice("WIRED:有線 麥克風", "有線 麥克風", MicKind.WIRED, 3, headset = true)
  private val usbEar = MicDevice("USB:Type-C Earphone", "Type-C Earphone", MicKind.USB, 4, headset = true)
  private val mini = MicDevice("USB:DJI MIC MINI", "DJI MIC MINI", MicKind.USB, 5)

  @Test fun earphonesNeverTakeOverTheMic() {
    assertEquals(phone, MicRules.pickAuto(listOf(phone, buds, wiredEar, usbEar)))
    assertEquals(mini, MicRules.pickAuto(listOf(phone, buds, wiredEar, mini)))
    // 藍牙耳機就算說過要用也不會自動選
    assertEquals(phone, MicRules.pickAuto(listOf(phone, buds), setOf(buds.key)))
    // 使用者說過要用這副有線耳機收音
    assertEquals(wiredEar, MicRules.pickAuto(listOf(phone, wiredEar), setOf(wiredEar.key)))
    // 指定的 mini mic 拔掉，也不會跑去用耳機
    assertEquals(phone, MicRules.resolve(mini.key, listOf(phone, buds, wiredEar)))
  }

  @Test fun oldChoiceOfBluetoothEarphoneDoesNotComeBack() {
    // 重新連上（或重開 APP）：回到自動
    assertEquals(MicRules.AUTO, MicRules.prefAfterConnect(buds.key, listOf(phone), listOf(phone, buds)))
    assertEquals(MicRules.AUTO, MicRules.prefAfterConnect(buds.key, emptyList(), listOf(phone, buds)))
    // 剛連上時系統還沒報出它能放聲音，之後才認出是耳機
    assertEquals(MicRules.AUTO, MicRules.prefAfterConnect(buds.key, listOf(phone, buds.copy(headset = false)), listOf(phone, buds)))
    // 連著的時候手動選的、藍牙 mini mic、USB 接收器都不動
    assertEquals(buds.key, MicRules.prefAfterConnect(buds.key, listOf(phone, buds), listOf(phone, buds, mini)))
    val btMini = MicDevice("BLUETOOTH:Mic Mini", "Mic Mini", MicKind.BLUETOOTH, 6)
    assertEquals(btMini.key, MicRules.prefAfterConnect(btMini.key, listOf(phone), listOf(phone, btMini)))
    assertEquals(mini.key, MicRules.prefAfterConnect(mini.key, listOf(phone), listOf(phone, mini)))
  }

  @Test fun askOnlyWhenItMatters() {
    val none = emptySet<String>()
    assertEquals(null, MicRules.toAsk(MicRules.AUTO, listOf(phone, wiredEar), none, none))
    assertEquals(usbEar, MicRules.toAsk(MicRules.AUTO, listOf(phone, usbEar), none, none))
    assertEquals(null, MicRules.toAsk(MicRules.AUTO, listOf(phone, buds), none, none))
    assertEquals(null, MicRules.toAsk(MicRules.AUTO, listOf(phone, usbEar, mini), none, none))
    assertEquals(null, MicRules.toAsk(MicRules.AUTO, listOf(phone, usbEar), none, setOf(usbEar.key)))
    assertEquals(null, MicRules.toAsk(phone.key, listOf(phone, usbEar), none, none))
  }

  @Test fun headsetIsRecognized() {
    val usb = AudioDeviceInfo.TYPE_USB_DEVICE; val sco = AudioDeviceInfo.TYPE_BLUETOOTH_SCO; val a2dp = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
    assertTrue(MicRules.isHeadset(AudioDeviceInfo.TYPE_WIRED_HEADSET, "", emptyList()))
    assertTrue(MicRules.isHeadset(usb, "耳機", listOf(usb to "耳機")))
    // 有監聽孔的 mini mic 接收器不能當成耳機
    for (n in listOf("DJI MIC MINI", "Insta360 Mic Air", "Wireless GO II RX"))
      for (type in listOf(usb, AudioDeviceInfo.TYPE_USB_HEADSET)) assertEquals(n, false, MicRules.isHeadset(type, n, listOf(type to n)))
    assertTrue(MicRules.isHeadset(AudioDeviceInfo.TYPE_USB_HEADSET, "Type-C Earphone", emptyList()))
    assertTrue(MicRules.isHeadset(sco, "Buds", listOf(a2dp to "Buds")))
    assertEquals(false, MicRules.isHeadset(sco, "Mic Mini", listOf(a2dp to "Buds")))
  }

  @Test fun wrongMicIsRetriedThenReportedOnce() {
    val w = MicWatch()
    val acts = (1..8).map { w.check(mini, MicKind.BLUETOOTH, "Buds") }
    assertEquals(2, acts.indexOf(MicWatch.Act.REAPPLY)); assertEquals(4, acts.indexOf(MicWatch.Act.WARN))
    assertEquals(2, acts.count { it != MicWatch.Act.NONE })
    assertEquals(MicWatch.Act.NONE, w.check(mini, MicKind.USB, mini.name))
    assertEquals(MicWatch.Act.NONE, w.check(phone, MicKind.BUILTIN, "隨便"))
  }

  @Test fun monitorOnlyPlaysOnEarphones() {
    assertEquals(null, EarRules.rank(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
    assertEquals(null, EarRules.rank(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE))
    assertEquals(null, EarRules.rank(AudioDeviceInfo.TYPE_HDMI))
    assertTrue(EarRules.rank(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)!! < EarRules.rank(AudioDeviceInfo.TYPE_USB_DEVICE)!!)
    // 藍牙耳機＋DJI 接收器：監聽到藍牙耳機，不是接收器的監聽孔
    val r = { t: Int, n: String -> EarRules.order(EarRules.rank(t)!!, n) }
    assertTrue(r(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Buds") < r(AudioDeviceInfo.TYPE_USB_HEADSET, "DJI MIC MINI"))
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
