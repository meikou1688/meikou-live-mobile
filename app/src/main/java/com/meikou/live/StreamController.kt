package com.meikou.live

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.view.SurfaceView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pedro.common.ConnectChecker
import com.pedro.common.StreamingStatsReport
import com.pedro.common.Throughput
import com.pedro.encoder.input.gl.render.filters.BeautyFilterRender
import com.pedro.encoder.input.gl.render.filters.BrightnessFilterRender
import com.pedro.encoder.input.gl.render.filters.ContrastFilterRender
import com.pedro.encoder.input.gl.render.filters.GreyScaleFilterRender
import com.pedro.encoder.input.gl.render.filters.SaturationFilterRender
import com.pedro.encoder.input.gl.render.filters.TemperatureFilterRender
import com.pedro.encoder.input.gl.render.filters.`object`.ImageObjectFilterRender
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.video.Camera2Source
import com.pedro.encoder.input.video.CameraHelper
import com.pedro.library.base.recording.RecordController
import com.pedro.library.multiple.MultiStream
import com.pedro.library.multiple.MultiType
import com.pedro.library.util.QueueAwareBitrateAdapter
import com.pedro.library.util.streamclient.SrtStreamClient
import com.pedro.srt.srt.packets.control.handshake.EncryptionType
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

enum class LinkState { IDLE, CONNECTING, LIVE, RETRYING }
enum class Target { NONE, PLATFORM, CAMERA }
enum class SlotState { CONNECTING, LIVE, RETRYING, FAILED }

/** 一個推流目的地（一個平台或導播機）的即時狀態 */
data class SlotStatus(val label: String, val state: SlotState, val kbps: Long = 0, val networkOk: Boolean = true)

/**
 * 包住 RootEncoder 的 MultiStream：一次編碼，同時推到多個平台（RTMP／RTMPS／SRT），
 * 加上相機預覽、錄影、濾鏡與疊加。所有公開狀態都是 Compose state，畫面會自動更新。
 */
class StreamController(private val app: Context) {

  private val main = Handler(Looper.getMainLooper())
  val store = SettingsStore(app)

  var quality by mutableStateOf(store.loadQuality()); private set
  var destinations by mutableStateOf(store.loadDestinations()); private set
  var cameraLink by mutableStateOf(store.loadCameraLink()); private set
  var effects by mutableStateOf(Effects()); private set
  var chatConfig by mutableStateOf(store.loadChat()); private set

  var link by mutableStateOf(LinkState.IDLE); private set
  var target by mutableStateOf(Target.NONE); private set
  var targetLabel by mutableStateOf(""); private set
  /** 每個目的地的狀態，key＝平台名稱或 CAMERA，依開始順序排列 */
  var slots by mutableStateOf<Map<String, SlotStatus>>(emptyMap()); private set
  var liveSeconds by mutableStateOf(0L); private set
  var isRecording by mutableStateOf(false); private set
  var recSeconds by mutableStateOf(0L); private set
  var bitrateKbps by mutableStateOf(0L); private set
  var networkOk by mutableStateOf(true); private set
  var micMuted by mutableStateOf(false); private set
  var frontCamera by mutableStateOf(false); private set
  var aeAfLocked by mutableStateOf(false); private set
  var message by mutableStateOf<String?>(null)
  var prepared by mutableStateOf(false); private set

  val chat = ChatHub(main)
  val studio = StudioLink { main.post(it) }

  val isBusy get() = link != LinkState.IDLE || isRecording
  val enabledDestinations get() = destinations.filter { it.enabled }

  // ---- 多路推流：RTMP 4 路（YouTube、Facebook、Twitch、自訂／導播機），SRT 2 路（自訂、導播機） ----
  private data class Route(val type: MultiType, val index: Int)

  private inner class RouteChecker(val route: Route) : ConnectChecker {
    override fun onConnectionStarted(url: String) {}
    override fun onConnectionSuccess() = main.post { onSlotConnected(route) }.let {}
    override fun onConnectionFailed(reason: String) = main.post { onSlotFailed(route, reason) }.let {}
    override fun onNewBitrate(bitrate: Long) {}
    override fun onDisconnect() {}
    override fun onAuthError() = main.post { onSlotAuthError(route) }.let {}
    override fun onAuthSuccess() {}
    override fun onStreamingStats(report: StreamingStatsReport) = main.post { onSlotStats(route, report) }.let {}
  }

  private val rtmpRoutes = (0 until 4).map { Route(MultiType.RTMP, it) }
  private val srtRoutes = (0 until 2).map { Route(MultiType.SRT, it) }
  private val stream = MultiStream(
    app,
    rtmpRoutes.map { RouteChecker(it) as ConnectChecker }.toTypedArray(),
    null,
    srtRoutes.map { RouteChecker(it) as ConnectChecker }.toTypedArray(),
    null,
  ).apply {
    getGlInterface().autoHandleOrientation = true
  }

  /** 使用中的線路 → 目的地 key */
  private val active = LinkedHashMap<Route, String>()
  private val lastReports = HashMap<Route, StreamingStatsReport>()

  private fun routeFor(key: String, url: String): Route {
    val srt = url.startsWith("srt://", ignoreCase = true)
    return when {
      srt && key == KEY_CAMERA -> srtRoutes[1]
      srt -> srtRoutes[0]
      key == Platform.YOUTUBE.name -> rtmpRoutes[0]
      key == Platform.FACEBOOK.name -> rtmpRoutes[1]
      key == Platform.TWITCH.name -> rtmpRoutes[2]
      else -> rtmpRoutes[3]
    }
  }

  private var surface: SurfaceView? = null
  private var liveStartAt = 0L
  private var recStartAt = 0L
  private var recFile: File? = null
  private var customImage: Bitmap? = null
  private var customImageUri: android.net.Uri? = null
  private val audioBitrate = 128_000
  private var bitrateAdapter = newAdapter()

  private fun newAdapter() = QueueAwareBitrateAdapter(quality.maxVideoBitrate + audioBitrate) {
    stream.setVideoBitrateOnFly(it - audioBitrate)
  }

  // ---------- 準備與預覽 ----------

  fun prepare(): Boolean {
    var q = quality
    var ok = tryPrepare(q)
    if (!ok && q.fps > 30) {
      q = q.copy(fps = 30)
      ok = tryPrepare(q)
      if (ok) {
        quality = q; store.saveQuality(q)
        message = "這支手機的相機不支援 60fps，已改用 30fps"
      }
    }
    if (!ok && q.resolution == Resolution.FHD) {
      q = q.copy(resolution = Resolution.HD)
      ok = tryPrepare(q)
      if (ok) {
        quality = q; store.saveQuality(q)
        message = "這支手機的相機不支援 1080p，已改用 720p"
      }
    }
    prepared = ok
    if (!ok) message = "相機或麥克風初始化失敗"
    bitrateAdapter = newAdapter()
    applyEffects()
    return ok
  }

  private fun tryPrepare(q: Quality): Boolean = try {
    // RootEncoder：寬高用橫式數值，rotation=90 代表輸出直式
    stream.prepareVideo(q.resolution.long, q.resolution.short, q.maxVideoBitrate, q.fps, 2,
      if (q.portrait) 90 else 0) &&
      stream.prepareAudio(44_100, true, audioBitrate)
  } catch (e: IllegalArgumentException) {
    false
  }

  fun attachPreview(view: SurfaceView) {
    surface = view
    if (!prepared) prepare()
    if (prepared && !stream.isOnPreview) stream.startPreview(view)
  }

  fun previewResized(width: Int, height: Int) {
    stream.getGlInterface().setPreviewResolution(width, height)
  }

  fun detachPreview() {
    if (stream.isOnPreview) stream.stopPreview()
    surface = null
  }

  fun release() {
    stopStream()
    if (stream.isRecording) stream.stopRecord()
    stream.release()
  }

  // ---------- 設定 ----------

  /** 手機目前拿的方向（由畫面回報） */
  var devicePortrait = true
    private set

  /** 手機轉向：輸出方向是「自動」且沒在直播／錄影時，跟著換成直式或橫式 */
  fun deviceOrientationChanged(portrait: Boolean) {
    devicePortrait = portrait
    val q = quality
    if (q.orientation == OrientationMode.AUTO && q.portrait != portrait && !isBusy) {
      applyQuality(q.copy(portrait = portrait))
    }
  }

  fun updateQuality(q0: Quality) {
    // 固定方向就照設定；自動就跟著手機目前的方向
    val q = when (q0.orientation) {
      OrientationMode.PORTRAIT -> q0.copy(portrait = true)
      OrientationMode.LANDSCAPE -> q0.copy(portrait = false)
      OrientationMode.AUTO -> q0.copy(portrait = devicePortrait)
    }
    if (q == quality) return
    if (isBusy) { message = "直播或錄影中不能改畫質"; return }
    applyQuality(q)
  }

  private fun applyQuality(q: Quality) {
    quality = q
    store.saveQuality(q)
    if (!prepared && surface == null) return // 相機還沒啟動：等預覽開始時用新設定準備
    val view = surface
    if (stream.isOnPreview) stream.stopPreview()
    stream.release()
    prepared = false
    prepare()
    if (view != null && prepared) stream.startPreview(view)
  }

  fun updateDestination(d: Destination) {
    destinations = destinations.map { if (it.platform == d.platform) d else it }
    store.saveDestinations(destinations)
  }

  /** 打開或關閉一個平台；可以同時開多個 */
  fun setDestinationEnabled(p: Platform, on: Boolean) {
    if (link != LinkState.IDLE) { message = "直播中不能更改平台，請先結束直播"; return }
    destinations = destinations.map { if (it.platform == p) it.copy(enabled = on) else it }
    store.saveDestinations(destinations)
  }

  fun updateCameraLink(c: CameraLink) {
    cameraLink = c
    store.saveCameraLink(c)
  }

  fun updateChat(c: ChatConfig) {
    chatConfig = c
    store.saveChat(c)
  }

  // ---------- 直播 ----------

  fun startPlatformLive() {
    val list = enabledDestinations
    val missing = list.firstOrNull { !it.isConfigured }
    when {
      list.isEmpty() -> message = "請先到「直播平台」打開至少一個平台"
      missing != null -> message = "${missing.platform.label} 還沒填串流金鑰"
      else -> {
        if (!beginSession(Target.PLATFORM, list.joinToString("、") { it.platform.label })) return
        list.forEach { startSlot(it.platform.name, it.platform.label, it.endpoint()) }
        chat.start(list.map { it.platform }.toSet(), chatConfig)
      }
    }
  }

  fun startCameraLink() {
    val url = cameraLink.url.trim()
    if (!(url.startsWith("srt://", true) || url.startsWith("rtmp://", true) || url.startsWith("rtmps://", true))) {
      message = "請輸入導播機的 SRT 位址，例如 srt://192.168.1.20:9001"
      return
    }
    if (!beginSession(Target.CAMERA, cameraLink.name)) return
    val streamId = cameraLink.camId.ifBlank { cameraLink.name }.ifBlank { "meikou" }
    startSlot(KEY_CAMERA, cameraLink.name, srtWithStreamId(url, streamId, cameraLink.passphrase))
    if (cameraLink.hasTally) studio.startTally(cameraLink, android.os.Build.MODEL ?: "Android")
  }

  private fun beginSession(t: Target, label: String): Boolean {
    if (link != LinkState.IDLE) return false
    if (!prepared && !prepare()) return false
    target = t
    targetLabel = label
    link = LinkState.CONNECTING
    liveSeconds = 0
    liveStartAt = 0
    bitrateKbps = 0
    networkOk = true
    slots = emptyMap()
    active.clear()
    lastReports.clear()
    bitrateAdapter.reset()
    return true
  }

  private fun startSlot(key: String, label: String, url: String) {
    val route = routeFor(key, url)
    active[route] = key
    slots = slots + (key to SlotStatus(label, SlotState.CONNECTING))
    val client = stream.getStreamClient(route.type, route.index)
    client.setReTries(10)
    // 先清掉上一次的加密設定；這次的密碼由網址的 passphrase 帶入（RootEncoder 會自己讀）
    (client as? SrtStreamClient)?.setPassphrase("0000000000", EncryptionType.NONE)
    stream.startStream(route.type, route.index, if (route.type == MultiType.SRT) srtWithStreamId(url) else url)
  }

  fun stopStream() {
    for (route in active.keys.toList()) {
      runCatching { stream.stopStream(route.type, route.index) }
    }
    // MultiStream 停掉最後一路時不會自己關編碼器，這裡補關
    if (stream.isStreaming) stream.stopStream()
    active.clear()
    lastReports.clear()
    slots = emptyMap()
    link = LinkState.IDLE
    target = Target.NONE
    liveStartAt = 0
    bitrateKbps = 0
    chat.stop()
    studio.stopTally()
    if (aeAfLocked) toggleAeAfLock()
  }

  private fun updateSlot(route: Route, change: (SlotStatus) -> SlotStatus) {
    val key = active[route] ?: return
    val cur = slots[key] ?: return
    slots = slots + (key to change(cur))
    recomputeLink()
  }

  private fun recomputeLink() {
    if (link == LinkState.IDLE) return
    val states = slots.values.map { it.state }
    link = when {
      states.any { it == SlotState.LIVE } -> LinkState.LIVE
      states.any { it == SlotState.CONNECTING } -> LinkState.CONNECTING
      states.any { it == SlotState.RETRYING } -> LinkState.RETRYING
      else -> LinkState.IDLE
    }
    if (link == LinkState.IDLE) {
      // 全部失敗：整場結束
      val keepMessage = message
      stopStream()
      message = keepMessage
    }
  }

  private fun onSlotConnected(route: Route) {
    if (route !in active) return
    if (liveStartAt == 0L) liveStartAt = SystemClock.elapsedRealtime()
    updateSlot(route) { it.copy(state = SlotState.LIVE) }
    tick()
  }

  private fun onSlotFailed(route: Route, reason: String) {
    val key = active[route] ?: return
    val label = slots[key]?.label ?: key
    if (stream.getStreamClient(route.type, route.index).reTry(5000, reason, null)) {
      updateSlot(route) { it.copy(state = SlotState.RETRYING, kbps = 0) }
      message = "$label 連線中斷，正在重新連線…"
    } else {
      // 不在這裡單獨停這一路：MultiStream 單獨停線時可能把共用的編碼器一起關掉，
      // 影響其他還在直播的平台。結束直播時會統一停掉。
      lastReports.remove(route)
      message = "$label 連線失敗：$reason"
      updateSlot(route) { it.copy(state = SlotState.FAILED, kbps = 0) }
    }
  }

  private fun onSlotAuthError(route: Route) {
    val key = active[route] ?: return
    val label = slots[key]?.label ?: key
    lastReports.remove(route)
    message = "$label 驗證失敗，請檢查串流金鑰"
    updateSlot(route) { it.copy(state = SlotState.FAILED, kbps = 0) }
  }

  /**
   * 每一路每秒回報一次。只有一個編碼器，所以位元率跟著「最差的那一路」調整：
   * 取所有連線中線路的最大佇列、最低實際速率、最差的網路狀態，合成一份報告給調整器。
   */
  private fun onSlotStats(route: Route, report: StreamingStatsReport) {
    if (route !in active) return
    lastReports[route] = report
    updateSlot(route) {
      it.copy(kbps = report.smoothedBitrate / 1000, networkOk = report.throughput != Throughput.INSUFFICIENT)
    }
    val liveRoutes = active.keys.filter { r -> slots[active[r]]?.state == SlotState.LIVE && lastReports[r] != null }
    if (liveRoutes.isEmpty() || route != liveRoutes.first()) return
    val reports = liveRoutes.mapNotNull { lastReports[it] }
    val worst = reports.minBy { it.smoothedBitrate }
    val combined = worst.copy(
      queueBytesOut = reports.maxOf { it.queueBytesOut },
      queueCongestionPercent = reports.maxOf { it.queueCongestionPercent },
      throughput = if (reports.any { it.throughput == Throughput.INSUFFICIENT }) Throughput.INSUFFICIENT else worst.throughput,
    )
    bitrateAdapter.onStreamingStats(combined)
    bitrateKbps = combined.smoothedBitrate / 1000
    networkOk = combined.throughput != Throughput.INSUFFICIENT
  }

  // ---------- 錄影 ----------

  fun toggleRecord() {
    if (!isRecording) {
      if (!prepared && !prepare()) return
      val dir = app.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: app.filesDir
      dir.mkdirs()
      val name = "MeikouLive_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
      val file = File(dir, name)
      recFile = file
      try {
        stream.startRecord(file.absolutePath) { status ->
          main.post {
            if (status == RecordController.Status.RECORDING && recStartAt == 0L) {
              recStartAt = SystemClock.elapsedRealtime()
            }
          }
        }
        isRecording = true
        recSeconds = 0
        recStartAt = 0
        tick()
      } catch (e: Exception) {
        message = "無法開始錄影：${e.message}"
      }
    } else {
      stream.stopRecord()
      isRecording = false
      recStartAt = 0
      recFile?.let { exportToGallery(it) }
    }
  }

  /** 把錄好的檔案搬到相簿的 Movies/Meikou Live Mobile */
  private fun exportToGallery(file: File) {
    thread(name = "export") {
      val ok = runCatching {
        if (!file.exists() || file.length() == 0L) error("empty")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Meikou Live Mobile")
            put(MediaStore.Video.Media.IS_PENDING, 1)
          }
          val resolver = app.contentResolver
          val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: error("insert")
          resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
          values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
          resolver.update(uri, values, null, null)
        } else {
          @Suppress("DEPRECATION")
          val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Meikou Live Mobile")
          dir.mkdirs()
          val dest = File(dir, file.name)
          file.copyTo(dest, overwrite = true)
          MediaScannerConnection.scanFile(app, arrayOf(dest.absolutePath), arrayOf("video/mp4"), null)
        }
        file.delete()
      }.isSuccess
      main.post {
        message = if (ok) "已存到相簿：Movies/Meikou Live Mobile" else "錄影檔存到相簿失敗，檔案留在 APP 資料夾"
      }
    }
  }

  // ---------- 相機與麥克風 ----------

  fun switchCamera() {
    (stream.videoSource as? Camera2Source)?.let {
      it.switchCamera()
      frontCamera = it.getCameraFacing() == CameraHelper.Facing.FRONT
      aeAfLocked = false
    }
  }

  fun toggleMic() {
    (stream.audioSource as? MicrophoneSource)?.let {
      if (it.isMuted()) it.unMute() else it.mute()
      micMuted = it.isMuted()
    }
  }

  /** 點畫面對焦（鎖定時不動作） */
  fun tapToFocus(view: android.view.View, event: android.view.MotionEvent) {
    if (aeAfLocked) return
    (stream.videoSource as? Camera2Source)?.tapToFocus(view, event)
  }

  /** 鎖定對焦和曝光（當攝影機用時避免畫面忽明忽暗） */
  fun toggleAeAfLock() {
    val cam = stream.videoSource as? Camera2Source ?: return
    if (!aeAfLocked) {
      cam.disableAutoFocus()
      cam.enableExposureLock()
      aeAfLocked = true
    } else {
      cam.disableExposureLock()
      cam.enableAutoFocus()
      aeAfLocked = false
    }
  }

  // ---------- 濾鏡與疊加 ----------

  fun updateEffects(e: Effects) {
    effects = e
    applyEffects()
  }

  private fun applyEffects() {
    val gl = stream.getGlInterface()
    gl.clearFilters()
    val e = effects
    if (e.smooth) gl.addFilter(BeautyFilterRender())
    if (e.whiten > 0.01f) gl.addFilter(BrightnessFilterRender().apply { setBrightness(1f + e.whiten * 0.35f) })
    when (e.preset) {
      FilterPreset.NONE -> Unit
      FilterPreset.CLEAR -> {
        gl.addFilter(SaturationFilterRender().apply { setSaturation(0.25f) })
        gl.addFilter(ContrastFilterRender().apply { setContrast(1.08f) })
      }
      FilterPreset.WARM -> gl.addFilter(TemperatureFilterRender().apply { setTemperature(0.72f) })
      FilterPreset.COOL -> gl.addFilter(TemperatureFilterRender().apply { setTemperature(0.28f) })
      FilterPreset.MONO -> gl.addFilter(GreyScaleFilterRender())
    }
    if (e.imageOn && e.imageUri != null) {
      if (customImageUri != e.imageUri) {
        customImage = OverlayBitmaps.fromUri(app, e.imageUri)
        customImageUri = e.imageUri
      }
      customImage?.let { addOverlay(it, if (quality.portrait) 34f else 22f, e.imageCorner) }
    }
    if (e.logoOn) {
      addOverlay(OverlayBitmaps.logo(app), if (quality.portrait) 16f else 9f, e.logoCorner)
    }
    if (e.lowerThirdOn) {
      OverlayBitmaps.lowerThird(e.title, e.subtitle)?.let { bmp ->
        // 下標以 1080p 為基準保持一樣的實際大小
        val basis = if (quality.portrait) 1080f else 1920f
        val pct = (bmp.width / basis * 100f).coerceAtMost(92f)
        addOverlay(bmp, pct, Corner.BOTTOM_LEFT, bottomExtra = if (quality.portrait) 10f else 4f)
      }
    }
  }

  private fun addOverlay(bmp: Bitmap, widthPct: Float, corner: Corner, bottomExtra: Float = 0f) {
    val f = ImageObjectFilterRender()
    stream.getGlInterface().addFilter(f)
    f.setImage(bmp)
    val ratio = quality.outWidth.toFloat() / quality.outHeight.toFloat()
    val sx = widthPct
    val sy = widthPct * bmp.height / bmp.width * ratio
    f.setScale(sx, sy)
    val mx = 4f
    val my = mx * ratio
    val left = corner == Corner.TOP_LEFT || corner == Corner.BOTTOM_LEFT
    val top = corner == Corner.TOP_LEFT || corner == Corner.TOP_RIGHT
    val x = if (left) mx else 100f - sx - mx
    val y = if (top) my + (if (quality.portrait) 3f else 0f) else 100f - sy - my - bottomExtra
    f.setPosition(x, y)
  }

  // ---------- 計時 ----------

  private var ticking = false
  private fun tick() {
    if (ticking) return
    ticking = true
    main.post(object : Runnable {
      override fun run() {
        val now = SystemClock.elapsedRealtime()
        if (liveStartAt > 0) liveSeconds = (now - liveStartAt) / 1000
        if (recStartAt > 0) recSeconds = (now - recStartAt) / 1000
        if (link != LinkState.IDLE || isRecording) main.postDelayed(this, 500) else ticking = false
      }
    })
  }

  companion object {
    const val KEY_CAMERA = "CAMERA"
  }
}
