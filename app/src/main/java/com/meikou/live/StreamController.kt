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
import com.pedro.library.generic.GenericStream
import com.pedro.library.util.QueueAwareBitrateAdapter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

enum class LinkState { IDLE, CONNECTING, LIVE, RETRYING }
enum class Target { NONE, PLATFORM, CAMERA }

/**
 * 包住 RootEncoder 的 GenericStream：相機預覽、RTMP/RTMPS/SRT 推流、錄影、濾鏡與疊加。
 * 所有公開狀態都是 Compose state，畫面會自動更新。
 */
class StreamController(private val app: Context) : ConnectChecker {

  private val main = Handler(Looper.getMainLooper())
  val store = SettingsStore(app)

  var quality by mutableStateOf(store.loadQuality()); private set
  var destinations by mutableStateOf(store.loadDestinations()); private set
  var cameraLink by mutableStateOf(store.loadCameraLink()); private set
  var effects by mutableStateOf(Effects()); private set

  var link by mutableStateOf(LinkState.IDLE); private set
  var target by mutableStateOf(Target.NONE); private set
  var targetLabel by mutableStateOf(""); private set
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

  val isBusy get() = link != LinkState.IDLE || isRecording
  val activeDestination get() = destinations.firstOrNull { it.enabled }

  private val stream: GenericStream = GenericStream(app, this).apply {
    getGlInterface().autoHandleOrientation = true
    getStreamClient().setReTries(10)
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
    if (stream.isStreaming) stream.stopStream()
    if (stream.isRecording) stream.stopRecord()
    stream.release()
  }

  // ---------- 設定 ----------

  fun updateQuality(q: Quality) {
    if (q == quality) return
    if (isBusy) { message = "直播或錄影中不能改畫質"; return }
    quality = q
    store.saveQuality(q)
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

  /** v0.1 一次只推一個平台：打開一個就關掉其他 */
  fun selectDestination(p: Platform, on: Boolean) {
    destinations = destinations.map {
      when {
        it.platform == p -> it.copy(enabled = on)
        on -> it.copy(enabled = false)
        else -> it
      }
    }
    store.saveDestinations(destinations)
  }

  fun updateCameraLink(c: CameraLink) {
    cameraLink = c
    store.saveCameraLink(c)
  }

  // ---------- 直播 ----------

  fun startPlatformLive() {
    val d = activeDestination
    when {
      d == null -> message = "請先到「直播平台」打開一個平台"
      !d.isConfigured -> message = "${d.platform.label} 還沒填串流金鑰"
      else -> startStream(d.endpoint(), Target.PLATFORM, d.platform.label)
    }
  }

  fun startCameraLink() {
    val url = cameraLink.url.trim()
    if (!(url.startsWith("srt://", true) || url.startsWith("rtmp://", true) || url.startsWith("rtmps://", true))) {
      message = "請輸入導播機的 SRT 位址，例如 srt://192.168.1.20:9000"
      return
    }
    startStream(url, Target.CAMERA, cameraLink.name)
  }

  private fun startStream(url: String, t: Target, label: String) {
    if (stream.isStreaming) return
    if (!prepared && !prepare()) return
    target = t
    targetLabel = label
    link = LinkState.CONNECTING
    liveSeconds = 0
    liveStartAt = 0
    bitrateKbps = 0
    networkOk = true
    stream.startStream(url)
  }

  fun stopStream() {
    if (stream.isStreaming) stream.stopStream()
    link = LinkState.IDLE
    target = Target.NONE
    liveStartAt = 0
    bitrateKbps = 0
    if (aeAfLocked) toggleAeAfLock()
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

  /** 把錄好的檔案搬到相簿的 Movies/Meikou Live */
  private fun exportToGallery(file: File) {
    thread(name = "export") {
      val ok = runCatching {
        if (!file.exists() || file.length() == 0L) error("empty")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Meikou Live")
            put(MediaStore.Video.Media.IS_PENDING, 1)
          }
          val resolver = app.contentResolver
          val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: error("insert")
          resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
          values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
          resolver.update(uri, values, null, null)
        } else {
          @Suppress("DEPRECATION")
          val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Meikou Live")
          dir.mkdirs()
          val dest = File(dir, file.name)
          file.copyTo(dest, overwrite = true)
          MediaScannerConnection.scanFile(app, arrayOf(dest.absolutePath), arrayOf("video/mp4"), null)
        }
        file.delete()
      }.isSuccess
      main.post {
        message = if (ok) "已存到相簿：Movies/Meikou Live" else "錄影檔存到相簿失敗，檔案留在 APP 資料夾"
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

  // ---------- ConnectChecker（背景執行緒呼叫） ----------

  override fun onConnectionStarted(url: String) {
    main.post { bitrateAdapter.reset() }
  }

  override fun onConnectionSuccess() {
    main.post {
      if (liveStartAt == 0L) liveStartAt = SystemClock.elapsedRealtime()
      link = LinkState.LIVE
      tick()
    }
  }

  override fun onConnectionFailed(reason: String) {
    main.post {
      if (link == LinkState.IDLE) return@post
      if (stream.getStreamClient().reTry(5000, reason, null)) {
        link = LinkState.RETRYING
        message = "連線中斷，正在重新連線…"
      } else {
        stopStream()
        message = "連線失敗：$reason"
      }
    }
  }

  override fun onDisconnect() {
    main.post { bitrateKbps = 0 }
  }

  override fun onAuthError() {
    main.post {
      stopStream()
      message = "驗證失敗，請檢查串流金鑰"
    }
  }

  override fun onAuthSuccess() {}

  override fun onStreamingStats(report: StreamingStatsReport) {
    main.post {
      bitrateAdapter.onStreamingStats(report)
      bitrateKbps = report.smoothedBitrate / 1000
      networkOk = report.throughput != Throughput.INSUFFICIENT
    }
  }
}
