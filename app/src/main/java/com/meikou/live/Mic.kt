package com.meikou.live

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 麥克風種類；rank 越小，「自動」時越優先 */
enum class MicKind(val rank: Int, val label: String) {
  USB(0, "USB-C"), WIRED(1, "有線"), BLUETOOTH(5, "藍牙"), BUILTIN(9, "手機內建"),
}

/**
 * 一個收音裝置。key 用「種類:名稱」，重新插拔後 id 會變，名稱不會。
 * headset：同時也是耳機（能放出聲音）。多半是拿來聽的，不會自己變成收音來源。
 */
data class MicDevice(val key: String, val name: String, val kind: MicKind, val id: Int, val headset: Boolean = false)

object MicRules {
  fun kindOf(type: Int): MicKind? = when (type) {
    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> MicKind.USB
    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL -> MicKind.WIRED
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> MicKind.BLUETOOTH
    AudioDeviceInfo.TYPE_BUILTIN_MIC -> MicKind.BUILTIN
    else -> if (Build.VERSION.SDK_INT >= 31 && type == AudioDeviceInfo.TYPE_BLE_HEADSET) MicKind.BLUETOOTH else null
  }

  /**
   * 「自動」選哪一個：有 USB-C 接收器（DJI、RØDE、Hollyland、Insta360…）就用它，其次是有線麥克風，
   * 都沒有就用手機內建。藍牙不會自動選（音質是通話用的，而且多半是耳機），要自己指定。
   * 有線耳機的麥克風也不會自動選；分不出來的 USB-C 裝置要使用者說過要用它（allowed）。
   */
  fun pickAuto(list: List<MicDevice>, allowed: Set<String> = emptySet()): MicDevice? =
    list.filter { it.kind != MicKind.BLUETOOTH && (!it.headset || it.key in allowed) }.minByOrNull { it.kind.rank }

  /**
   * 剛接上、分不出是耳機還是麥克風接收器的 USB-C 裝置，問一次。
   * 有線、藍牙耳機一律只拿來聽，不問；已經有更優先的外接麥克風也不用問。
   */
  fun toAsk(pref: String, list: List<MicDevice>, allowed: Set<String>, denied: Set<String>): MicDevice? {
    if (pref != AUTO) return null
    val now = pickAuto(list, allowed)
    return list.filter { it.headset && it.kind == MicKind.USB && it.key !in allowed && it.key !in denied }
      .minByOrNull { it.kind.rank }?.takeIf { now == null || it.kind.rank < now.kind.rank }
  }

  /**
   * 以前手動選過藍牙耳機收音，之後再連上時不能又自動變成收音的麥克風：回到「自動」。
   * before：上一次看到的裝置；這次才出現（或才認出是耳機）的才算剛連上，連著的時候手動選的不動。
   */
  fun prefAfterConnect(pref: String, before: List<MicDevice>, now: List<MicDevice>): String {
    val d = now.firstOrNull { it.key == pref } ?: return pref
    val fresh = before.none { it.key == pref && it.headset }
    return if (d.kind == MicKind.BLUETOOTH && d.headset && fresh) AUTO else pref
  }

  /** 專業無線麥克風的接收器：有些有監聽孔，系統會當成耳機，用名稱認出來，插上就直接收音 */
  private val MIC_NAMES = listOf("dji", "insta360", "rode", "røde", "hollyland", "lark", "wireless go", "wireless mic", "saramonic", "boya", "godox", "comica", "synco", "sennheiser profile", "receiver")
  fun isMicReceiver(name: String): Boolean = name.lowercase().let { n -> MIC_NAMES.any { it in n } }

  /** 這個輸入是不是耳機：系統認得的耳機，或同名裝置也能放出聲音 */
  fun isHeadset(type: Int, name: String, outputs: List<Pair<Int, String>>): Boolean = when (type) {
    AudioDeviceInfo.TYPE_WIRED_HEADSET -> true
    AudioDeviceInfo.TYPE_USB_HEADSET -> !isMicReceiver(name)
    AudioDeviceInfo.TYPE_USB_DEVICE -> !isMicReceiver(name) && outputs.any { it.first == type && it.second == name }
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> outputs.any { it.first == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP && it.second == name }
    else -> type == AudioDeviceInfo.TYPE_BLE_HEADSET
  }

  /** 依設定挑出要用的裝置；指定的拔掉了就退回自動 */
  fun resolve(pref: String, list: List<MicDevice>, allowed: Set<String> = emptySet()): MicDevice? = when (pref) {
    AUTO -> pickAuto(list, allowed)
    else -> list.firstOrNull { it.key == pref } ?: pickAuto(list, allowed)
  }

  const val AUTO = "auto"
}

/**
 * 核對系統實際用哪一支收音。每 2 秒看一次；換裝置、開藍牙通道要幾秒，所以連續不對才算數：
 * 先重新指定一次，還是不對才提醒，同一種狀況只提醒一次。
 */
class MicWatch {
  enum class Act { NONE, REAPPLY, WARN }
  private var bad = 0

  fun check(want: MicDevice?, kind: MicKind?, name: String): Act {
    val same = want == null || kind == null || (kind == want.kind && (kind == MicKind.BUILTIN || name == want.name))
    if (same) { bad = 0; return Act.NONE }
    return when (++bad) { 3 -> Act.REAPPLY; 5 -> Act.WARN; else -> Act.NONE }
  }

  fun reset() { bad = 0 }
}

/**
 * 管理收音來源：列出手機看得到的麥克風、插拔時自動切換並提示。
 * 實際切換由 StreamController.applyMic() 交給 RootEncoder（AudioRecord.setPreferredDevice），直播中也能換。
 */
class MicManager(context: Context, private val post: (() -> Unit) -> Unit) {
  private val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
  private val prefs = context.getSharedPreferences("meikou_live", Context.MODE_PRIVATE)

  var devices by mutableStateOf<List<MicDevice>>(emptyList()); private set
  var pref by mutableStateOf(prefs.getString("mic_pref", MicRules.AUTO) ?: MicRules.AUTO); private set
  /** 目前實際使用的裝置 */
  var current by mutableStateOf<MicDevice?>(null); private set

  /** 接上了分不出是耳機還是麥克風的 USB-C 裝置，要問使用者要不要用它收音；還沒回答前維持原本的麥克風 */
  var ask by mutableStateOf<MicDevice?>(null); private set
  /** 系統實際收音的裝置名稱；沒在直播、錄影時是 null */
  var actual by mutableStateOf<String?>(null); private set
  private val watch = MicWatch()
  private val allowed get() = prefs.getStringSet("mic_headset_yes", emptySet())!!.toSet()
  private val denied get() = prefs.getStringSet("mic_headset_no", emptySet())!!.toSet()

  /** 裝置或選擇改變時呼叫；參數是要顯示給使用者的提示（沒有就是 null） */
  var onChanged: (String?) -> Unit = {}

  private val callback = object : AudioDeviceCallback() {
    override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = post { refresh(notify = true) }
    override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = post { refresh(notify = true) }
  }

  fun start() {
    refresh(notify = false)
    runCatching { am.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper())) }
  }

  fun stop() {
    runCatching { am.unregisterAudioDeviceCallback(callback) }
    setBluetooth(null)
  }

  fun choose(key: String) {
    pref = key
    prefs.edit().putString("mic_pref", key).apply()
    refresh(notify = false)
  }

  /** 回答要不要用耳機的麥克風；會記住，之後可以在收音來源直接點選 */
  fun answer(d: MicDevice, use: Boolean) {
    prefs.edit().putStringSet("mic_headset_yes", if (use) allowed + d.key else allowed - d.key)
      .putStringSet("mic_headset_no", if (use) denied - d.key else denied + d.key).apply()
    refresh(notify = use)
  }

  /** 直播、錄影中定時核對；回傳要給使用者的提醒 */
  fun checkRouted(routed: AudioDeviceInfo?, reapply: () -> Unit): String? {
    if (routed == null) { actual = null; watch.reset(); return null }
    val kind = MicRules.kindOf(routed.type)
    val name = nameOf(routed, kind)
    actual = name
    return when (watch.check(current, kind, name)) {
      MicWatch.Act.REAPPLY -> { reapply(); null }
      MicWatch.Act.WARN -> "注意：現在實際用「$name」收音，不是「${current?.name}」。請長按麥克風按鈕重新選擇"
      MicWatch.Act.NONE -> null
    }
  }

  fun activeDevice(): AudioDeviceInfo? {
    val c = current ?: return null
    return am.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.id == c.id }
  }

  private fun rawName(d: AudioDeviceInfo) = d.productName?.toString()?.trim().orEmpty()

  private fun nameOf(d: AudioDeviceInfo, kind: MicKind?): String {
    val raw = rawName(d)
    return when {
      kind == MicKind.BUILTIN -> "手機麥克風"
      raw.isEmpty() || raw.equals(Build.MODEL, true) -> (kind?.label ?: "其他") + " 麥克風"
      else -> raw
    }
  }

  private fun list(): List<MicDevice> {
    val seen = HashSet<String>()
    val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type to rawName(it) }
    return am.getDevices(AudioManager.GET_DEVICES_INPUTS).mapNotNull { d ->
      val kind = MicRules.kindOf(d.type) ?: return@mapNotNull null
      val name = nameOf(d, kind)
      val key = "${kind.name}:$name"
      // 同一個裝置常常會列兩次（例如內建麥克風有上下兩顆），只留一個
      if (!seen.add(key)) null else MicDevice(key, name, kind, d.id, MicRules.isHeadset(d.type, rawName(d), outputs))
    }.sortedBy { it.kind.rank }
  }

  private fun refresh(notify: Boolean) {
    val before = current
    val had = devices.map { it.key }.toSet()
    val old = devices
    devices = list()
    MicRules.prefAfterConnect(pref, old, devices).let { if (it != pref) { pref = it; prefs.edit().putString("mic_pref", it).apply() } }
    val now = MicRules.resolve(pref, devices, allowed)
    current = now
    watch.reset()
    ask = MicRules.toAsk(pref, devices, allowed, denied)
    val ear = devices.firstOrNull { it.headset && it.key !in had && it.key != now?.key }
    setBluetooth(if (now?.kind == MicKind.BLUETOOTH) now else null)
    val note = when {
      !notify -> null
      before?.key == now?.key -> if (ear != null && ask == null) "已接上「${ear.name}」，仍用「${now?.name}」收音" else null
      now == null -> null
      now.kind != MicKind.BUILTIN -> "已接上「${now.name}」，改用它收音"
      before != null && before.kind != MicKind.BUILTIN -> "外接麥克風已拔除，改用手機麥克風"
      else -> null
    }
    onChanged(note)
  }

  private var btOpen = false

  /** 藍牙麥克風要先打開通話音訊通道才收得到聲音 */
  @Suppress("DEPRECATION")
  private fun setBluetooth(d: MicDevice?) {
    // 沒開過就不用關：耳機斷線時不去動系統的聲音路線
    if (d == null && !btOpen) return
    btOpen = d != null
    runCatching {
      if (Build.VERSION.SDK_INT >= 31) {
        if (d == null) am.clearCommunicationDevice()
        else am.availableCommunicationDevices.firstOrNull { it.productName?.toString() == d.name || it.id == d.id }
          ?.let { am.setCommunicationDevice(it) }
      } else {
        if (d == null) { if (am.isBluetoothScoOn) am.stopBluetoothSco() } else am.startBluetoothSco()
      }
    }
  }
}
