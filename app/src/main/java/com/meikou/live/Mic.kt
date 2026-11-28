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

/** 一個收音裝置。key 用「種類:名稱」，重新插拔後 id 會變，名稱不會 */
data class MicDevice(val key: String, val name: String, val kind: MicKind, val id: Int)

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
   * 都沒有就用手機內建。藍牙耳機音質差（通話用的 16kHz），不會自動選，要自己指定。
   */
  fun pickAuto(list: List<MicDevice>): MicDevice? =
    list.filter { it.kind != MicKind.BLUETOOTH }.minByOrNull { it.kind.rank }

  /** 依設定挑出要用的裝置；指定的拔掉了就退回自動 */
  fun resolve(pref: String, list: List<MicDevice>): MicDevice? = when (pref) {
    AUTO -> pickAuto(list)
    else -> list.firstOrNull { it.key == pref } ?: pickAuto(list)
  }

  const val AUTO = "auto"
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

  fun activeDevice(): AudioDeviceInfo? {
    val c = current ?: return null
    return am.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.id == c.id }
  }

  private fun list(): List<MicDevice> {
    val seen = HashSet<String>()
    return am.getDevices(AudioManager.GET_DEVICES_INPUTS).mapNotNull { d ->
      val kind = MicRules.kindOf(d.type) ?: return@mapNotNull null
      val raw = d.productName?.toString()?.trim().orEmpty()
      val name = when {
        kind == MicKind.BUILTIN -> "手機麥克風"
        raw.isEmpty() || raw.equals(Build.MODEL, true) -> kind.label + " 麥克風"
        else -> raw
      }
      val key = "${kind.name}:$name"
      // 同一個裝置常常會列兩次（例如內建麥克風有上下兩顆），只留一個
      if (!seen.add(key)) null else MicDevice(key, name, kind, d.id)
    }.sortedBy { it.kind.rank }
  }

  private fun refresh(notify: Boolean) {
    val before = current
    devices = list()
    val now = MicRules.resolve(pref, devices)
    current = now
    setBluetooth(if (now?.kind == MicKind.BLUETOOTH) now else null)
    val note = when {
      !notify || before?.key == now?.key -> null
      now == null -> null
      now.kind != MicKind.BUILTIN -> "已接上「${now.name}」，改用它收音"
      before != null && before.kind != MicKind.BUILTIN -> "外接麥克風已拔除，改用手機麥克風"
      else -> null
    }
    onChanged(note)
  }

  /** 藍牙麥克風要先打開通話音訊通道才收得到聲音 */
  @Suppress("DEPRECATION")
  private fun setBluetooth(d: MicDevice?) {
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
