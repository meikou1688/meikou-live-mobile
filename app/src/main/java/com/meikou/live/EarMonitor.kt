package com.meikou.live

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

object EarRules {
  /** 哪些輸出算耳機；越小越優先。手機喇叭、電視等一律 null，不會出聲。藍牙喇叭和藍牙耳機在系統裡是同一種，分不出來（畫面上有提醒） */
  fun rank(type: Int): Int? = when (type) {
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> 0
    AudioDeviceInfo.TYPE_USB_HEADSET -> 1
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET -> 2
    // 手動改用藍牙麥克風時，耳機的聲音走通話通道
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> 3
    // 有監聽孔的無線麥克風接收器，或系統沒認成耳機的 USB-C 耳機
    AudioDeviceInfo.TYPE_USB_DEVICE -> 4
    else -> null
  }

  /** mini mic 接收器的監聽孔排最後：同時接著耳機時，聲音要到耳機 */
  fun order(rank: Int, name: String) = if (MicRules.isMicReceiver(name)) rank + 10 else rank
}

/**
 * 耳機監聽：把聲音放到耳機，不影響直播。
 * - 只在找得到耳機時才放。耳機一拔或斷線就馬上停，系統若改從喇叭放也會先把音量關到 0。
 * - 用一般音樂的方式播（藍牙走 A2DP），不會讓藍牙耳機切到通話模式、也不會打開它的麥克風。
 * - 自己一個執行緒，耳機跟不上時丟掉舊的聲音，收音和直播不會等它。
 */
class EarMonitor(
  context: Context,
  private val post: (() -> Unit) -> Unit,
  private val rank: (Int) -> Int? = EarRules::rank,
) {
  private val app = context.applicationContext
  private val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
  private val main = Handler(Looper.getMainLooper())

  /** 目前接著的耳機名稱；沒有是 null */
  var earName by mutableStateOf<String?>(null); private set
  /** 使用者有沒有打開監聽 */
  @Volatile var enabled = true
    set(v) { field = v; if (!v) hush() }

  @Volatile private var out: AudioDeviceInfo? = null
  @Volatile private var track: AudioTrack? = null
  @Volatile private var running = false
  private var worker: Thread? = null
  /** 真的從耳機放出去的影格數（測試用） */
  @Volatile var playedFrames = 0L; private set
  private val queue = ArrayBlockingQueue<ByteArray>(3)

  /** 混音器先問這個，沒人要聽就不用多算 */
  val active: Boolean get() = running && enabled && out != null

  private val devices = object : AudioDeviceCallback() {
    override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = post { refresh() }
    override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = post { refresh() }
  }
  /** 系統要改從喇叭放之前會先通知，比裝置移除更早 */
  private val noisy = object : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { out = null; hush(); main.postDelayed({ if (running) refresh() }, 1000) }
  }

  fun start() {
    if (running) return
    running = true
    refresh()
    runCatching { am.registerAudioDeviceCallback(devices, main) }
    runCatching { app.registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)) }
    worker = thread(name = "EarMonitor", isDaemon = true) { playLoop() }
  }

  fun stop() {
    if (!running) return
    running = false
    out = null
    hush()
    worker?.let { it.interrupt(); runCatching { it.join(500) } }   // 確定停了才能再開，不會有兩個同時在放
    worker = null
    runCatching { am.unregisterAudioDeviceCallback(devices) }
    runCatching { app.unregisterReceiver(noisy) }
  }

  private fun refresh() {
    val d = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { rank(it.type) != null }
      .minByOrNull { EarRules.order(rank(it.type)!!, it.productName?.toString().orEmpty()) }
    val old = out
    out = d
    if (old != null && old.id != d?.id) hush()
    earName = d?.let { it.productName?.toString()?.trim()?.takeIf { n -> n.isNotEmpty() && n != android.os.Build.MODEL } ?: "有線耳機" }
  }

  private fun hush() {
    queue.clear()
    track?.let { t -> runCatching { t.setVolume(0f); t.pause(); t.flush() } }
  }

  /** 從收音的執行緒送一段 48 kHz 立體聲過來；內容會複製，不會等耳機 */
  fun offer(pcm: ByteArray) {
    if (!active) return
    val copy = pcm.copyOf()
    while (!queue.offer(copy)) queue.poll()
  }

  private fun playLoop() {
    var devId = 0
    var n = 0
    while (running) {
      val pcm = runCatching { queue.poll(3, TimeUnit.SECONDS) }.getOrNull()
      val d = out
      // 沒聲音可放時整個關掉，藍牙可以休息、省電
      if (pcm == null || d == null || !enabled) { close(); continue }
      try {
        var t = track
        if (t == null || devId != d.id || t.playState != AudioTrack.PLAYSTATE_PLAYING) {
          close()
          t = open(d, pcm.size); track = t; devId = d.id; n = 0
          t.play()
        }
        if (t.write(pcm, 0, pcm.size) < 0) { close(); continue }
        if (n++ % 10 == 0 || !audible) guard(t)
      } catch (_: Exception) {
        close()   // 耳機剛好斷線等：直播不受影響，下一段再試
      }
    }
    close()
  }

  @Volatile private var audible = false

  /** 確認真的是從耳機出去才有音量 */
  private fun guard(t: AudioTrack) {
    val ok = enabled && out != null && t.routedDevice?.let { rank(it.type) } != null
    t.setVolume(if (ok) 1f else 0f)
    audible = ok
    if (ok) playedFrames = t.playbackHeadPosition.toLong() and 0xFFFFFFFFL
  }

  private fun open(d: AudioDeviceInfo, chunk: Int): AudioTrack {
    val fmt = AudioFormat.Builder().setSampleRate(AUDIO_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
      .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
    val min = AudioTrack.getMinBufferSize(AUDIO_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
    val t = AudioTrack(
      AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
      fmt, maxOf(min, chunk * 2), AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE,
    )
    audible = false
    t.setVolume(0f)
    t.setPreferredDevice(d)
    t.addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener { r ->
      if (r.routedDevice?.let { rank(it.type) } == null) { audible = false; runCatching { t.setVolume(0f) } }
    }, main)
    return t
  }

  private fun close() {
    val t = track ?: return
    track = null
    audible = false
    runCatching { t.pause(); t.flush() }
    runCatching { t.release() }
  }
}
