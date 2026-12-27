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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pedro.common.socket.java.TcpStreamSocketJava
import com.pedro.common.ConnectChecker
import com.pedro.common.StreamingStatsReport
import com.pedro.common.Throughput
import com.pedro.common.VideoCodec
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.MediaMetadataRetriever
import android.view.KeyEvent
import com.pedro.encoder.input.gl.render.filters.ChromaFilterRender
import com.pedro.encoder.utils.gl.AspectRatioMode
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import com.pedro.encoder.input.gl.render.filters.BaseFilterRender
import com.pedro.encoder.input.gl.render.filters.BeautyFilterRender
import com.pedro.encoder.input.gl.render.filters.EarlyBirdFilterRender
import com.pedro.encoder.input.gl.render.filters.Image70sFilterRender
import com.pedro.encoder.input.gl.render.filters.LamoishFilterRender
import com.pedro.encoder.input.gl.render.filters.SepiaFilterRender
import com.pedro.encoder.input.gl.render.filters.`object`.BaseObjectFilterRender
import com.pedro.encoder.input.gl.render.filters.`object`.GifObjectFilterRender
import com.pedro.encoder.input.gl.render.filters.`object`.SurfaceFilterRender
import com.pedro.encoder.input.gl.render.filters.BrightnessFilterRender
import com.pedro.encoder.input.gl.render.filters.ContrastFilterRender
import com.pedro.encoder.input.gl.render.filters.GreyScaleFilterRender
import com.pedro.encoder.input.gl.render.filters.SaturationFilterRender
import com.pedro.encoder.input.gl.render.filters.TemperatureFilterRender
import com.pedro.encoder.input.gl.render.filters.`object`.ImageObjectFilterRender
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
import kotlin.math.roundToInt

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
  init { BuiltinTailscale.init(app) }

  private val main = Handler(Looper.getMainLooper())
  val store = SettingsStore(app)

  var quality by mutableStateOf(store.loadQuality()); private set
  var destinations by mutableStateOf(store.loadDestinations()); private set
  var cameraLink by mutableStateOf(store.loadCameraLink()); private set
  var effects by mutableStateOf(Effects()); private set
  private val layerStore = LayerStore(app)
  /** 疊加圖層，第 0 個在最下面 */
  // 影片、音樂每次打開 APP 都先隱藏，不會一開就自己播
  var layers by mutableStateOf(layerStore.load().map { if (it.kind.media) it.copy(visible = false) else it }); private set
  /** 相機變焦倍率與範圍（0.6 以下代表有超廣角） */
  var zoom by mutableStateOf(1f); private set
  var zoomMin by mutableStateOf(1f); private set
  var zoomMax by mutableStateOf(1f); private set
  /** 變焦按鈕（哪些是實體鏡頭、哪些是數位放大） */
  var zoomStops by mutableStateOf<List<ZoomStop>>(emptyList()); private set
  /** 正在用「分開列的鏡頭」時是那顆的相機 ID，否則 null */
  var separateLens by mutableStateOf<String?>(null); private set
  /** 直接用某顆實體鏡頭（超廣角全幅）時是它的 ID */
  var physicalLens by mutableStateOf<String?>(null); private set
  /** 主鏡頭等效焦距（mm），顯示用 */
  var mainMm by mutableStateOf<Int?>(null); private set
  private val controlsStore = ControlsStore(app)
  /** 相機、音訊、直播的各種開關 */
  var controls by mutableStateOf(controlsStore.load()); private set
  /** 遙控器按了一下（畫面那邊會照目前模式執行主按鈕） */
  var remoteTick by mutableStateOf(0); private set
  /** 目前相機的能力（曝光範圍、ISO、對焦距離、閃光燈） */
  var camInfo by mutableStateOf(CamInfo()); internal set
  private var autoRecording = false

  /** 實際送出的每秒畫格數（直播／錄影時才有） */
  var fps by mutableStateOf(0); private set
  /** 電量 %、是否充電中 */
  var battery by mutableStateOf<Int?>(null); private set
  var charging by mutableStateOf(false); private set
  /** 目前網路：wifi／行動網路／有線／沒有 */
  var netType by mutableStateOf("none"); private set
  /** 控制面板（待機的下方／右側面板、直播的工具與結束、導播機的按鈕）是否展開；收起後只留一顆小按鈕 */
  var panelOpen by mutableStateOf(true)
  /** 直播畫面上的音量、平台狀態是否展開（時間和狀態列一直都在） */
  var infoOpen by mutableStateOf(true)
  /** 直播畫面上的留言是否展開 */
  var chatOpen by mutableStateOf(true)
  /** 側邊工具列是否展開 */
  var toolsOpen by mutableStateOf(true)
  /** 變焦按鈕是否展開 */
  var zoomOpen by mutableStateOf(true)
  /** 畫面上的圖層快捷列是否展開 */
  var stripOpen by mutableStateOf(true)
  /** 手動對焦條；收起時只留一顆「MF」小按鈕，放大鏡和邊緣上色也一起關 */
  var focusOpen by mutableStateOf(true)
  /** 從快捷列要求編輯的小工具 */
  var editWidgetId by mutableStateOf<String?>(null)
  /** 文字分頁正在編輯的姓名標（null＝新增） */
  var editTextId by mutableStateOf<String?>(null)
  /** 收音來源 */
  val mics = MicManager(app) { main.post(it) }
  /** 左右聲道音量（0–1，給音量標用；不是 Compose state，畫面自己定時讀） */
  val levels get() = mixer.levels
  val micLevels get() = mixer.micLevels
  val mediaLevels get() = mixer.mediaLevels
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
  /** 導播機攝影機模式走 4G／5G 時的連線狀況（延遲、掉包、直連或中繼）；區網時是 null */
  var linkHealth by mutableStateOf<LinkHealth?>(null); private set
  private var remoteCtl: LossRateController? = null
  private var srtPacer: SrtPacer? = null
  private var remoteHost: String? = null
  private var remoteLatency = RemoteLatency()
  @Volatile private var remotePath: String? = null
  private var lastPathCheck = 0L
  var micMuted by mutableStateOf(false); private set
  /** 影片、音樂靜音（和麥克風分開） */
  var mediaMuted by mutableStateOf(false); private set
  var frontCamera by mutableStateOf(false); private set
  var aeAfLocked by mutableStateOf(false); private set
  var message by mutableStateOf<String?>(null)
  var prepared by mutableStateOf(false); private set
  /** 回到 APP 的次數：設定畫面靠它重新檢查系統權限 */
  var resumes by mutableStateOf(0)

  val chat = ChatHub(main)
  val studio = StudioLink { main.post(it) }

  val isBusy get() = link != LinkState.IDLE || isRecording
  val enabledDestinations get() = destinations.filter { it.enabled }

  // ---- 多路推流：RTMP 4 路（YouTube、Facebook、Twitch、自訂／導播機），SRT 2 路（自訂、導播機） ----
  private data class Route(val type: MultiType, val index: Int)

  private inner class RouteChecker(val route: Route) : ConnectChecker {
    override fun onConnectionStarted(url: String) = main.post { gates[route]?.onStarted() }.let {}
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
    Camera2Source(app), MicSource(),
  ).apply {
    // 不讓函式庫跟著感測器轉（見 OrientationMath）：方向由 syncGlOrientation 依螢幕旋轉處理
    getGlInterface().autoHandleOrientation = false
    // 相機被別的 APP 搶走時就沒有新畫面，平台會以為直播斷了：改成重送最後一格，直到相機回來。相機正常時不會多畫
    getGlInterface().setForceRender(true, 10)
  }

  /** 使用中的線路 → 目的地 key */
  private val active = LinkedHashMap<Route, String>()
  private val lastReports = HashMap<Route, StreamingStatsReport>()
  /** 每條線路的重試狀態與「送不出去」偵測，見 ReconnectPolicy.kt */
  private val gates = HashMap<Route, RetryGate>()
  private val stalls = HashMap<Route, StallDetector>()

  // ---- 直播中的干擾：勿擾、來電、過熱（見 LiveGuard.kt） ----
  val quiet = QuietMode(app)
  val callDecliner = CallDecliner(app)
  private var heat = HeatPlan.NORMAL
  private val heatWatch = HeatWatch(app) { main.post { applyHeat(HeatPlan.of(it)) } }
  /** 直接推平台時的自動畫質；連導播機時是 null */
  private var platformCtl: PlatformRateController? = null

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
  private val mixer = AudioMixer()
  /** 耳機監聽（只有接耳機才會出聲） */
  val ears = EarMonitor(app, post = { main.post(it) })
  /** 編碼器現在照哪個格式準備好 */
  private var plan = EncodePlan()
  private val audioBitrate get() = plan.audioBitrate
  private var bitrateAdapter = newAdapter()

  private fun canH265(q: Quality = quality) = EncoderCaps.supportsH265(q.outWidth, q.outHeight, q.fps)

  private fun platformPlan() = EncodePlan.forPlatforms(quality.codec, enabledDestinations.map { it.platform }, canH265())

  private fun newAdapter() = QueueAwareBitrateAdapter(quality.maxVideoBitrate + audioBitrate) {
    stream.setVideoBitrateOnFly(it - audioBitrate)
  }

  // ---------- 準備與預覽 ----------

  fun prepare(): Boolean {
    var q = quality
    var ok = tryPrepare(q)
    if (!ok && plan.h265) {
      // 編碼器開不了 H.265：改用每支手機都有的 H.264
      plan = plan.copy(h265 = false)
      ok = tryPrepare(q)
    }
    if (!ok && q.fps > 30) {
      q = q.copy(fps = 30)
      ok = tryPrepare(q)
      if (ok) {
        quality = q; store.saveQuality(q)
        message = "這支手機的相機不支援 60fps，已改用 30fps"
      }
    }
    if (!ok && q.resolution == Resolution.UHD) {
      q = q.copy(resolution = Resolution.FHD)
      ok = tryPrepare(q)
      if (ok) {
        quality = q; store.saveQuality(q)
        message = "這支手機不支援用 4K 直播，已改用 1080p"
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
    (stream.audioSource as? MicSource)?.setAudioEffect(mixer)
    applyMic(force = true)
    (stream.videoSource as? Camera2Source)?.setCameraCallback(cameraCallbacks)
    mixer.fx.voice = controls.voice
    mixer.fx.gain = controls.micGain
    runCatching { stream.getGlInterface().setAspectRatioMode(if (controls.fill) AspectRatioMode.Fill else AspectRatioMode.Adjust) }
    bitrateAdapter = newAdapter()
    applyEffects()
    syncGlOrientation()
    return ok
  }

  /** 依螢幕目前的旋轉調整鏡頭角度（橫式倒過來拿時畫面才不會上下顛倒）；方向不一致時不動 */
  private fun syncGlOrientation() {
    val d = displayManager.getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return
    val deg = when (d.rotation) { android.view.Surface.ROTATION_90 -> 90; android.view.Surface.ROTATION_180 -> 180; android.view.Surface.ROTATION_270 -> 270; else -> 0 }
    if (!prepared || !OrientationMath.shouldApply(deg, quality.portrait)) return
    runCatching { stream.getGlInterface().setCameraOrientation(OrientationMath.glCameraOrientation(deg)) }
  }

  private val displayManager by lazy { app.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager }
  private val displayListener = object : android.hardware.display.DisplayManager.DisplayListener {
    override fun onDisplayAdded(id: Int) {}
    override fun onDisplayRemoved(id: Int) {}
    override fun onDisplayChanged(id: Int) { if (id == android.view.Display.DEFAULT_DISPLAY) syncGlOrientation() }
  }

  private fun tryPrepare(q: Quality): Boolean = try {
    stream.setVideoCodec(if (plan.h265) VideoCodec.H265 else VideoCodec.H264)
    val rotation = if (q.portrait) 90 else 0
    val profile = if (plan.h265) -1 else EncoderCaps.avcProfile(plan.main)
    // RootEncoder：寬高用橫式數值，rotation=90 代表輸出直式
    fun video(profile: Int) =
      stream.prepareVideo(q.resolution.long, q.resolution.short, q.maxVideoBitrate, q.fps, 2, rotation, profile)
    // 有些手機說支援這個等級，實際卻開不起來：退回交給手機決定（以前的做法）
    (video(profile) || (profile != -1 && video(-1))) &&
      stream.prepareAudio(AUDIO_RATE, true, audioBitrate, false, controls.noiseSuppress)
  } catch (e: IllegalArgumentException) {
    false
  }

  fun attachPreview(view: SurfaceView) {
    surface = view
    // 切到別的 APP 再回來：預覽停過，RootEncoder 已經把美顏和圖層都清掉，要先放回去再開始
    if (prepared && !stream.getGlInterface().isRunning) applyEffects()
    if (!prepared) { plan = platformPlan(); prepare() }
    if (prepared && !stream.isOnPreview) stream.startPreview(view)
    syncGlOrientation()
    refreshZoomSoon()
  }

  fun previewResized(width: Int, height: Int) {
    stream.getGlInterface().setPreviewResolution(width, height)
  }

  /** 螢幕變暗省電時不畫手機上的預覽；直播、錄影的畫面照常送出 */
  fun setPreviewPaused(paused: Boolean) = stream.getGlInterface().setPreviewEnabled(!paused)

  /** 手機上的預覽；對焦輔助從這裡讀畫面 */
  val previewView: SurfaceView? get() = surface

  fun detachPreview() {
    if (stream.isOnPreview) stream.stopPreview()
    surface = null
  }

  fun release() {
    LiveService.stop(app)
    cameraLost = false
    stopGuards()
    runCatching { displayManager.unregisterDisplayListener(displayListener) }
    runCatching { app.unregisterReceiver(batteryRx) }
    runCatching { (app.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).unregisterNetworkCallback(netCallback) }
    mics.stop()
    mixer.monitor = null
    ears.stop()
    stopAllMedia()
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
    plan = platformPlan()
    if (!prepared && surface == null) return // 相機還沒啟動：等預覽開始時用新設定準備
    reprepare()
  }

  /** 照目前的 quality、plan 重新準備編碼器（預覽會停一下再回來） */
  private fun reprepare(): Boolean {
    val view = surface
    if (stream.isOnPreview) stream.stopPreview()
    stream.release()
    prepared = false
    prepare()
    if (view != null && prepared) stream.startPreview(view)
    refreshZoomSoon()
    return prepared
  }

  /** 開始直播前把編碼器換成這一場要用的格式；換不了就回傳 false（原因寫在 message） */
  private fun usePlan(want: EncodePlan): Boolean {
    if (want == plan && prepared) return true
    if (isRecording) {
      // 錄影和直播共用編碼器，錄到一半不能換。H.264 每個目的地都收，繼續用就好
      if (!plan.h265 || want.h265) return true
      message = "錄影正在使用 H.265，這次的直播平台不支援。請先停止錄影再開始直播"
      return false
    }
    plan = want
    return reprepare()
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
      quality.resolution == Resolution.UHD && list.any { it.platform == Platform.FACEBOOK || it.platform == Platform.TWITCH } ->
        message = "Facebook 和 Twitch 最高只收 1080p。用 4K 請只開 YouTube 或自訂伺服器，或把畫質改回 1080p"
      else -> {
        if (link != LinkState.IDLE || !usePlan(platformPlan())) return
        if (!beginSession(Target.PLATFORM, list.joinToString("、") { it.platform.label })) return
        list.forEach { startSlot(it.platform.name, it.platform.label, it.endpoint()) }
        chat.start(list.map { it.platform }.toSet(), chatConfig)
        // 直播時同時在手機存一份
        if (controls.autoSave && !isRecording) { toggleRecord(); autoRecording = isRecording }
      }
    }
  }

  fun startCameraLink() {
    val url = cameraLink.url.trim()
    if (!(url.startsWith("srt://", true) || url.startsWith("rtmp://", true) || url.startsWith("rtmps://", true))) {
      message = "請輸入導播機的 SRT 位址，例如 srt://192.168.1.20:9001"
      return
    }
    if (link != LinkState.IDLE) return
    if (!usePlan(EncodePlan.forCamera(quality.codec, url, canH265()))) return
    if (!beginSession(Target.CAMERA, cameraLink.name)) return
    val streamId = cameraLink.camId.ifBlank { cameraLink.name }.ifBlank { "meikou" }
    var srtUrl = srtWithStreamId(url, streamId, cameraLink.passphrase)
    // 不在同一個區網（4G／5G 走 Tailscale 或外網）：加大 SRT 緩衝，晚到的封包才補得回來；
    // 畫質依導播機回報的掉包自動調整（從 2.5 Mbps 起跳），見 LossRateController
    srtHostPort(srtUrl)?.let { (h, _) ->
      if (StudioLink.hostKind(h) != HostKind.LAN) {
        srtUrl = srtWithLatency(srtUrl, store.loadRemoteLatency(h))
        remoteCtl = LossRateController(quality.maxVideoBitrate, LossRateController.remoteStart(quality.maxVideoBitrate))
        remoteHost = h
        remoteLatency = RemoteLatency()
      }
    }
    // 導播機是 Tailscale 位址、內建 Tailscale 已連上：SRT 改走手機本機的轉送埠
    srtHostPort(srtUrl)?.let { (h, p) ->
      val (rh, rp) = BuiltinTailscale.route(h, p, udp = true)
      if (rh != h || rp != p) srtUrl = srtReplaceHostPort(srtUrl, rh, rp)
    }
    // 遠端：封包先經 SrtPacer 平均排開再送（關鍵畫面一次上百個封包會被手機網路整批丟掉）
    val ctl = remoteCtl
    if (ctl != null) srtHostPort(srtUrl)?.let { (h, p) ->
      var pacer: SrtPacer? = null
      // 建 socket 可能要查網域名稱，Android 不准在主執行緒做
      val t = kotlin.concurrent.thread(name = "srt-pacer-init") {
        pacer = runCatching { SrtPacer(java.net.InetSocketAddress(h, p)).start() }.getOrNull()
      }
      t.join(3000)
      pacer?.let {
        it.setVideoBitrate(ctl.bitrate)
        srtPacer = it
        srtUrl = srtReplaceHostPort(srtUrl, it.localHost, it.localPort)
      }
    }
    startSlot(KEY_CAMERA, cameraLink.name, srtUrl)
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
    gates.clear()
    stalls.clear()
    bitrateAdapter.reset()
    remoteCtl = null
    platformCtl = if (t == Target.PLATFORM) PlatformRateController(quality.maxVideoBitrate) else null
    // 系統的 TCP 緩衝預設會長到好幾 MB，網路慢時資料先積在那裡、畫面越來越晚：只留約 0.25 秒的量
    TcpStreamSocketJava.sendBufferBytes = (quality.maxVideoBitrate / 8 / 4).coerceIn(128 * 1024, 1024 * 1024)
    srtPacer?.stop(); srtPacer = null
    remoteHost = null
    remotePath = null
    linkHealth = null
    fps = 0
    syncService()
    startGuards()
    scheduleBackup() // 開始直播時相機已經被別的 APP 拿走
    return true
  }

  private fun startSlot(key: String, label: String, url: String) {
    val route = routeFor(key, url)
    active[route] = key
    gates[route] = RetryGate()
    stalls[route] = StallDetector()
    slots = slots + (key to SlotStatus(label, SlotState.CONNECTING))
    val client = stream.getStreamClient(route.type, route.index)
    client.setReTries(ReconnectPolicy.RETRIES_BEFORE_LIVE)
    // SRT 走 UDP：網路整個不通時不會有錯誤，太久沒收到回應就當作斷線重連
    (client as? SrtStreamClient)?.setServerSilenceTimeout(ReconnectPolicy.SRT_SILENCE_MS)
    // 掉包補送的上限：RootEncoder 預設只給影像流量的 25%，4G 掉包又抖動時不夠用，補不回來就破圖（見 tools/srt-sim/README.md）
    (client as? SrtStreamClient)?.setRetransmitOverhead(SRT_RESEND_PERCENT)
    // 先清掉上一次的加密設定；這次的密碼由網址的 passphrase 帶入（RootEncoder 會自己讀）
    (client as? SrtStreamClient)?.setPassphrase("0000000000", EncryptionType.NONE)
    stream.startStream(route.type, route.index, if (route.type == MultiType.SRT) srtWithStreamId(url) else url)
  }

  fun stopStream() {
    stopBackup()
    if (autoRecording && isRecording) toggleRecord()
    autoRecording = false
    for (route in active.keys.toList()) {
      runCatching { stream.stopStream(route.type, route.index) }
    }
    // MultiStream 停掉最後一路時不會自己關編碼器，這裡補關
    if (stream.isStreaming) stream.stopStream()
    active.clear()
    lastReports.clear()
    gates.clear()
    stalls.clear()
    srtPacer?.stop(); srtPacer = null
    remoteCtl = null
    platformCtl = null
    stopGuards()
    linkHealth = null
    slots = emptyMap()
    link = LinkState.IDLE
    target = Target.NONE
    liveStartAt = 0
    bitrateKbps = 0
    chat.stop()
    studio.stopTally()
    if (aeAfLocked) toggleAeAfLock()
    if (!isRecording) fps = 0
    syncService()
  }

  /**
   * 直播或錄影時開前景服務（通知列會顯示），切到別的 APP 或關螢幕時，
   * 相機和麥克風才不會被系統停掉。結束就關掉。
   */
  private var serviceOn = false
  private fun syncService() {
    val want = isBusy
    if (want == serviceOn) { if (want) LiveService.update(app, serviceText()); return }
    serviceOn = want
    if (want) LiveService.start(app, serviceText()) else LiveService.stop(app)
  }

  private fun serviceText(): String = when {
    link != LinkState.IDLE && isRecording -> "直播中（同時錄影）：$targetLabel"
    link != LinkState.IDLE -> if (target == Target.CAMERA) "導播機攝影機連線中：$targetLabel" else "直播中：$targetLabel"
    else -> "錄影中"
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
    gates[route]?.onConnected()
    stalls[route]?.reset()
    platformCtl?.onReconnected()
    // 這場已經連上過：之後斷線就一直重試，不會因為一兩分鐘沒網路就整場結束
    stream.getStreamClient(route.type, route.index).setReTries(ReconnectPolicy.RETRIES_AFTER_LIVE)
    stream.requestKeyframe() // 接回來馬上有畫面，不用等下一個關鍵畫面
    updateSlot(route) { it.copy(state = SlotState.LIVE) }
    tick()
  }

  private fun onSlotFailed(route: Route, reason: String) {
    val key = active[route] ?: return
    val label = slots[key]?.label ?: key
    // 斷一次線會收到兩次失敗，第二次不要再排一條重連
    val delay = gates.getOrPut(route) { RetryGate() }.onFailed() ?: return
    if (stream.getStreamClient(route.type, route.index).reTry(delay, reason, null)) {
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
    if (route.type == MultiType.RTMP && slots[active[route]]?.state == SlotState.LIVE &&
      stalls[route]?.onSecond(report.totalBytesOut) == true) {
      onSlotFailed(route, "網路中斷，送不出去")
      return
    }
    val ctl = remoteCtl
    if (ctl != null && route == srtRoutes[1]) {
      onRemoteStats(route, report, ctl)
      return
    }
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
    val pc = platformCtl
    if (pc != null && liveRoutes.all { it.type == MultiType.RTMP }) {
      // 只有一個編碼器：跟著積最多資料的那個平台調整
      val slow = liveRoutes.maxBy { lastReports[it]?.queueBytesOut ?: 0L }
      val rep = lastReports[slow] ?: report
      pc.onSecond(rep.queueBytesOut, rep.bytesOutPerSecond)?.let { stream.setVideoBitrateOnFly(it) }
      if (pc.stale) {
        stream.getStreamClient(slow.type, slow.index).clearCache()
        stream.requestKeyframe()
      }
    } else bitrateAdapter.onStreamingStats(combined)
    bitrateKbps = combined.smoothedBitrate / 1000
    networkOk = combined.throughput != Throughput.INSUFFICIENT
  }

  /** 直播期間：勿擾、拒接、溫度監看。結束直播就全部還原 */
  private fun startGuards() {
    if (controls.quietLive) quiet.start()
    if (controls.declineCalls) callDecliner.start { message = "直播中，已自動拒接一通來電" }
    heatWatch.start()
  }

  private fun stopGuards() {
    quiet.stop()
    callDecliner.stop()
    heatWatch.stop()
    applyHeat(HeatPlan.NORMAL)
  }

  private fun applyHeat(plan: HeatPlan) {
    if (plan == heat) return
    val worse = plan.bitrateFactor < heat.bitrateFactor
    heat = plan
    platformCtl?.heatLimit(plan.bitrateFactor)?.let { stream.setVideoBitrateOnFly(it) }
    runCatching { stream.getGlInterface().forceFpsLimit(minOf(quality.fps, plan.maxFps)) }
    if (worse) plan.message?.let { message = it }
  }

  /** 手機換了網路（Wi‑Fi ↔ 行動網路）：舊連線走的是舊網路，不等它斷，馬上用新網路重連 */
  private fun onNetworkSwitched() {
    active.keys.filter { it.type == MultiType.RTMP && slots[active[it]]?.state == SlotState.LIVE }
      .forEach { onSlotFailed(it, "切換網路") }
  }

  /** 遠端導播機（4G／5G）：看 SRT 掉包調整畫質，並更新畫面上的連線狀況 */
  private fun onRemoteStats(route: Route, report: StreamingStatsReport, ctl: LossRateController) {
    val client = stream.getStreamClient(route.type, route.index) as? SrtStreamClient
    // 用「不重複」的掉包數：導播機對還沒補到的封包會一再提出重送要求，getPacketsLost() 會重複算，
    // 實際 1% 掉包算成 3% 以上，畫質一路被降到 0.9 Mbps（電腦模擬實測）
    val lost = client?.getPacketsLostUnique()?.toLong() ?: 0L
    val sent = report.totalBytesOut / SRT_PAYLOAD_BYTES
    val first = linkHealth == null
    val rttMs = (client?.getRtt() ?: 0) / 1000
    ctl.onSecond(sent, lost, rttMs)?.let { stream.setVideoBitrateOnFly(it); srtPacer?.setVideoBitrate(it) }
    if (first) stream.setVideoBitrateOnFly(ctl.bitrate) // 一連上就先降到遠端起跳的畫質
    val bad = ctl.lossPercent >= LossRateController.BAD_LOSS
    updateSlot(route) { it.copy(kbps = report.smoothedBitrate / 1000, networkOk = !bad) }
    bitrateKbps = report.smoothedBitrate / 1000
    networkOk = !bad
    linkHealth = LinkHealth(
      rttMs = rttMs,
      lossPercent = ctl.lossPercent,
      kbps = report.smoothedBitrate / 1000,
      targetKbps = ctl.bitrate / 1000,
      path = remotePath,
    )
    // 每 5 秒問一次內建 Tailscale：直連還是經中繼
    val host = remoteHost
    if (host != null) remoteLatency.onSecond(rttMs, ctl.lossPercent)?.let { store.saveRemoteLatency(host, it) }
    val now = SystemClock.elapsedRealtime()
    if (host != null && StudioLink.hostKind(host) == HostKind.TAILSCALE && now - lastPathCheck > 5000) {
      lastPathCheck = now
      kotlin.concurrent.thread(name = "tailnet-path", isDaemon = true) { remotePath = BuiltinTailscale.pathText(host) }
    }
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
        if (link == LinkState.IDLE) fps = 0
        syncService()
        tick()
      } catch (e: Exception) {
        message = "無法開始錄影：${e.message}"
      }
    } else {
      stream.stopRecord()
      isRecording = false
      recStartAt = 0
      if (link == LinkState.IDLE) fps = 0
      syncService()
      recFile?.let { exportToGallery(it) }
    }
  }

  /** 最近一支存到相簿的影片（相簿按鈕直接打開它） */
  var lastVideoUri: Uri? = null
    private set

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
          main.post { lastVideoUri = uri }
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
    finishAf(null)
    (stream.videoSource as? Camera2Source)?.let {
      it.switchCamera()
      frontCamera = it.getCameraFacing() == CameraHelper.Facing.FRONT
      aeAfLocked = false
      zoom = 1f
      separateLens = null
      if (physicalLens != null && Build.VERSION.SDK_INT >= 28) runCatching { it.openPhysicalCamera(null) }
      physicalLens = null
      refreshZoomSoon()
      if (controls.mirrorFront) updateEffects(effects)
    }
  }

  /** 麥克風靜音：只關掉麥克風那一路，音樂和影片的聲音照樣送出去 */
  fun toggleMic() {
    mixer.micMuted = !mixer.micMuted
    micMuted = mixer.micMuted
    val media = layers.any { it.kind.media && it.visible }
    message = when {
      !micMuted -> "麥克風已開啟"
      media && !mediaMuted -> "麥克風已靜音，影片、音樂的聲音照常送出"
      else -> "麥克風已靜音"
    }
  }

  /** 影片、音樂靜音：不影響麥克風 */
  fun toggleMedia() {
    mixer.mediaMuted = !mixer.mediaMuted
    mediaMuted = mixer.mediaMuted
    message = if (mediaMuted) "影片、音樂已靜音，麥克風不受影響" else "影片、音樂的聲音已開啟"
  }

  /** 套用收音來源（直播中也可以換，會立刻切過去） */
  fun applyMic(force: Boolean = false) {
    val src = stream.audioSource as? MicSource ?: return
    val d = mics.activeDevice()
    // 耳機接上、斷線時收音的麥克風沒有變，就完全不要碰正在收音的裝置
    if (!force && micApplied && d?.id == micAppliedId) return
    micApplied = true; micAppliedId = d?.id
    runCatching { src.setPreferredDevice(d) }
  }
  private var micApplied = false
  private var micAppliedId: Int? = null

  /** 軟體更新（GitHub Releases） */
  val updater = Updater(app) { main.post(it) }

  private val batteryRx = object : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: android.content.Intent) {
      val level = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
      val scale = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
      if (level >= 0 && scale > 0) battery = level * 100 / scale
      val st = i.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
      charging = st == android.os.BatteryManager.BATTERY_STATUS_CHARGING || st == android.os.BatteryManager.BATTERY_STATUS_FULL
    }
  }
  private var defaultNetwork: android.net.Network? = null
  private val netCallback = object : android.net.ConnectivityManager.NetworkCallback() {
    override fun onAvailable(n: android.net.Network) {
      main.post {
        val old = defaultNetwork
        defaultNetwork = n
        if (old != null && old != n) onNetworkSwitched()
      }
    }
    override fun onCapabilitiesChanged(n: android.net.Network, caps: android.net.NetworkCapabilities) {
      val t = when {
        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"
        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
        else -> "other"
      }
      main.post { netType = t }
    }
    override fun onLost(n: android.net.Network) { main.post { netType = "none" } }
  }

  init {
    Fonts.init(app)
    quiet.stop() // 上次直播中 APP 被關掉的話，把勿擾還原
    stream.setFpsListener { f -> main.post { fps = f } }
    runCatching {
      androidx.core.content.ContextCompat.registerReceiver(app, batteryRx,
        android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
    }
    runCatching { (app.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).registerDefaultNetworkCallback(netCallback) }
    runCatching { displayManager.registerDisplayListener(displayListener, main) }
    // 開 APP 幾秒後檢查新版（6 小時內查過就不再連網）
    main.postDelayed({
      if (controls.autoUpdate) updater.checkIfDue(controls.autoUpdateDownload) { r ->
        if (!isBusy) message = "有新版 v${r.version}，到「設定 → 軟體更新」安裝"
      }
    }, 4000)
    mics.onChanged = { note -> applyMic(); note?.let { message = it } }
    mics.start()
    applyMonitor()
    mixer.monitor = ears
    ears.start()
  }

  private fun applyMonitor() {
    ears.enabled = controls.monitor
    mixer.monitorSelf = controls.monitorSelf
  }

  // ---------- 相機、音訊、直播的開關 ----------

  fun updateControls(n: Controls) {
    val o = controls
    controls = n
    controlsStore.save(n)
    if (link != LinkState.IDLE) {
      if (o.quietLive != n.quietLive) { if (n.quietLive) quiet.start() else quiet.stop() }
      if (o.declineCalls != n.declineCalls) {
        if (n.declineCalls) callDecliner.start { message = "直播中，已自動拒接一通來電" } else callDecliner.stop()
      }
    }
    if (o.mirrorFront != n.mirrorFront || o.chroma != n.chroma || o.chromaBg != n.chromaBg || o.chromaSensitive != n.chromaSensitive) {
      if (o.chromaBg != n.chromaBg) chromaCache = null
      updateEffects(effects)
    }
    if (o.cameraOff != n.cameraOff) syncLayers()
    if (o.backup != n.backup) { if (n.backup.on) scheduleBackup() else stopBackup() }
    if (o.fill != n.fill) runCatching {
      stream.getGlInterface().setAspectRatioMode(if (n.fill) AspectRatioMode.Fill else AspectRatioMode.Adjust)
    }
    applyMonitor()
    mixer.fx.voice = n.voice
    mixer.fx.gain = n.micGain
    if (o.noiseSuppress != n.noiseSuppress) {
      if (isBusy) message = "噪音抑制會在下次開始直播或錄影時生效"
      else runCatching { stream.prepareAudio(AUDIO_RATE, true, audioBitrate, false, n.noiseSuppress) }
    }
    if (o.copy(cameraOff = false, fill = false, mirrorFront = false, chroma = false, chromaBg = "", chromaSensitive = 0f,
        noiseSuppress = false, micGain = 0f, voice = Voice.NONE, autoSave = false, remote = false, showStats = true, autoUpdate = true, autoUpdateDownload = false, quietLive = true, declineCalls = false, backup = BackupMedia(), monitor = true, monitorSelf = false) !=
      n.copy(cameraOff = false, fill = false, mirrorFront = false, chroma = false, chromaBg = "", chromaSensitive = 0f,
        noiseSuppress = false, micGain = 0f, voice = Voice.NONE, autoSave = false, remote = false, showStats = true, autoUpdate = true, autoUpdateDownload = false, quietLive = true, declineCalls = false, backup = BackupMedia(), monitor = true, monitorSelf = false)) applyCameraSettings()
  }

  // ---------- 手動對焦 ----------

  /** 正在用手動對焦，而且這顆鏡頭能調（定焦鏡頭不能） */
  val manualFocusOn: Boolean get() = controls.manualFocus && camInfo.minFocus > 0f

  /** 放大鏡看的位置（佔整個預覽的比例） */
  var focusPoint by mutableStateOf(0.5f to 0.5f); private set
  /** 每次調整或點畫面就加一，對焦輔助跟著出現 */
  var focusTouch by mutableIntStateOf(0); private set

  /** 放大鏡目前的畫面；沒在調整時是 null。放在對焦條旁邊一起排版，才不會蓋到別的按鈕 */
  var focusLoupe by mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null); internal set

  /** 不改焦距，只把放大鏡和邊緣上色叫出來 */
  fun showFocusAssist() { focusTouch++ }

  private var focusQueued = false

  /** 自動對焦時點畫面的方框；沒有時是 null。只畫在手機上，不會出現在直播和錄影裡 */
  var afBox by mutableStateOf<AfBox?>(null); private set
  private val afTimeout = Runnable { finishAf(afWatch?.onTimeout()) }
  private val afHide = Runnable { afBox = null }
  private var afWatch: AfWatch? = null

  private fun startAf(cam: Camera2Source, x: Float, y: Float) {
    main.removeCallbacks(afHide)
    main.removeCallbacks(afTimeout)
    val watch = afWatch ?: AfWatch().also { afWatch = it }
    watch.tap()
    afBox = AfBox(x, y)
    cam.setCustomOnCaptureCompletedCallback { _, request, result ->
      val trigger = request.get(CaptureRequest.CONTROL_AF_TRIGGER) == CaptureRequest.CONTROL_AF_TRIGGER_START
      val r = watch.onResult(trigger, result.get(android.hardware.camera2.CaptureResult.CONTROL_AF_STATE))
      if (r != null) main.post { if (afWatch === watch && afBox?.result == AfResult.SEARCHING) finishAf(r) }
    }
    main.postDelayed(afTimeout, 3000)
  }

  /** result 是 null：不知道有沒有對到，方框直接消失 */
  private fun finishAf(result: AfResult?) {
    main.removeCallbacks(afTimeout)
    main.removeCallbacks(afHide)
    if (afWatch != null) runCatching { (stream.videoSource as? Camera2Source)?.setCustomOnCaptureCompletedCallback(null) }
    afWatch = null
    afBox = if (result == null) null else afBox?.copy(result = result)
    if (afBox != null) main.postDelayed(afHide, 2000)
  }

  /** 切換手動／自動對焦。切到手動時從自動對焦目前的位置接著調，不會突然整個變模糊 */
  fun setManualFocus(on: Boolean) {
    if (on == controls.manualFocus) return
    finishAf(null)
    if (!on) { updateControls(controls.copy(manualFocus = false)); return }
    val cam = stream.videoSource as? Camera2Source
    var done = false
    val finish = { diopter: Float? ->
      if (!done) {
        done = true
        runCatching { cam?.setCustomOnCaptureCompletedCallback(null) }
        val f = diopter?.takeIf { camInfo.minFocus > 0f }?.let { (it / camInfo.minFocus).coerceIn(0f, 1f) } ?: controls.focus
        updateControls(controls.copy(manualFocus = true, focus = f))
        focusOpen = true
        focusTouch++
      }
    }
    if (cam == null) { finish(null); return }
    runCatching {
      cam.setCustomOnCaptureCompletedCallback { _, _, result ->
        val d = result.get(android.hardware.camera2.CaptureResult.LENS_FOCUS_DISTANCE)
        main.post { finish(d) }
      }
      cam.setCustomRequest { } // 重新送一次設定，上面的回報才會開始
    }
    main.postDelayed({ finish(null) }, 400) // 有些手機不回報對焦距離
  }

  /** 拖動對焦條時馬上套到鏡頭上（每秒最多約 30 次），還不存檔 */
  fun previewFocus(v: Float) {
    controls = controls.copy(focus = v.coerceIn(0f, 1f))
    focusTouch++
    if (focusQueued) return
    focusQueued = true
    main.postDelayed({ focusQueued = false; applyFocusDistance() }, 33)
  }

  fun commitFocus() = controlsStore.save(controls)

  private fun applyFocusDistance() {
    if (!controls.manualFocus) return
    val d = controls.focus * camInfo.minFocus
    runCatching {
      (stream.videoSource as? Camera2Source)?.setCustomRequest {
        it.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
        it.set(CaptureRequest.LENS_FOCUS_DISTANCE, d)
      }
    }
  }

  /** 把對焦、曝光、白平衡、防手震、閃光燈套到相機上（相機重開後也會再套一次） */
  fun applyCameraSettings() {
    val cam = stream.videoSource as? Camera2Source ?: return
    val k = controls
    runCatching { if (k.torch && !frontCamera) cam.enableLantern() else if (cam.isLanternEnabled()) cam.disableLantern() }
    runCatching {
      if (k.stabilization) { cam.enableVideoStabilization(); cam.enableOpticalVideoStabilization() }
      else { cam.disableVideoStabilization(); cam.disableOpticalVideoStabilization() }
    }
    runCatching {
      if (k.manualFocus) {
        cam.disableAutoFocus()
        applyFocusDistance()
      } else cam.enableAutoFocus()
    }
    runCatching {
      if (k.manualExposure) {
        cam.disableAutoExposure()
        val iso = k.iso.coerceIn(camInfo.isoMin, camInfo.isoMax)
        val ns = 1_000_000_000L / k.shutter.coerceAtLeast(1)
        cam.setCustomRequest { b -> b.set(CaptureRequest.SENSOR_SENSITIVITY, iso); b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, ns) }
      } else {
        cam.enableAutoExposure()
        cam.setExposure(k.exposure.coerceIn(camInfo.evMin, camInfo.evMax))
        if (k.aeLock) cam.enableExposureLock() else cam.disableExposureLock()
      }
    }
    runCatching {
      cam.enableAutoWhiteBalance(k.whiteBalance.mode)
      if (k.awbLock) cam.enableWhiteBalanceLock() else cam.disableWhiteBalanceLock()
    }
  }

  private fun refreshCamInfo() {
    val cam = stream.videoSource as? Camera2Source ?: return
    runCatching {
      val cm = app.getSystemService(Context.CAMERA_SERVICE) as CameraManager
      val ch = cm.getCameraCharacteristics(cam.getCurrentCameraId())
      val ev = ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
      val iso = ch.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
      val oldMinFocus = camInfo.minFocus
      camInfo = CamInfo(
        evMin = ev?.lower ?: 0, evMax = ev?.upper ?: 0,
        evStep = ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 1f,
        isoMin = iso?.lower ?: 100, isoMax = iso?.upper ?: 3200,
        minFocus = ch.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f,
        hasFlash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true,
        manualSensor = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
          ?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) == true,
      )
      if (controls.manualFocus) {
        val f = FocusMath.keepDistance(controls.focus, oldMinFocus, camInfo.minFocus)
        if (f != controls.focus) controls = controls.copy(focus = f)
      }
    }
  }

  private var chromaCache: Bitmap? = null
  private fun chromaBitmap(): Bitmap? {
    chromaCache?.let { return it }
    val src = controls.chromaBg
    val b = if (src.startsWith("color:")) {
      val col = runCatching { android.graphics.Color.parseColor(src.removePrefix("color:")) }.getOrDefault(android.graphics.Color.BLACK)
      Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888).apply { eraseColor(col) }
    } else OverlayBitmaps.fromFile(app, Uri.fromFile(File(src)), 1920) ?: run {
      message = "綠幕背景圖片讀不到，先用黑色；可以在控制面板重新選一張"
      Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLACK) }
    }
    chromaCache = b
    return b
  }

  /** 綠幕背景用相簿的圖：複製到 APP 資料夾 */
  fun setChromaImage(uri: Uri) {
    thread(name = "chroma") {
      val file = File(layerDir, "chroma_bg.jpg")
      val ok = runCatching { app.contentResolver.openInputStream(uri)!!.use { i -> file.outputStream().use { i.copyTo(it) } } }.isSuccess
      main.post {
        if (ok) { chromaCache = null; updateControls(controls.copy(chroma = true, chromaBg = file.absolutePath)); updateEffects(effects) }
        else message = "這張圖片讀不到"
      }
    }
  }

  /** 音量鍵、藍牙自拍遙控器、藍牙鍵盤：音量＋／Enter／播放鍵＝主按鈕；音量－＝麥克風靜音 */
  fun onRemoteKey(code: Int): Boolean {
    if (!controls.remote) return false
    return when (code) {
      KeyEvent.KEYCODE_VOLUME_DOWN -> { toggleMic(); true }
      KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_SPACE,
      KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_CAMERA -> { remoteTick++; true }
      else -> false
    }
  }

  // ---------- 小工具（會動的就定時重畫） ----------

  private val widgetSizes = HashMap<String, Pair<Int, Int>>()
  private val widgetBufs = HashMap<String, Array<Bitmap?>>()
  private val widgetFlip = HashMap<String, Int>()
  private val widgetLast = HashMap<String, Long>()
  private val shownAt = HashMap<String, Long>()
  private val hideTokens = HashMap<String, Int>()
  private val doneHidden = HashSet<String>()
  private var tickerOn = false
  private var tickerTask: Runnable? = null

  private val chatSeen = HashMap<String, Long>()

  private fun widgetCtx(id: String): WidgetCtx {
    val now = SystemClock.elapsedRealtime()
    val msgs = chat.messages.takeLast(12)
    msgs.forEach { m -> if (m.id !in chatSeen) chatSeen[m.id] = now }
    if (chatSeen.size > 500) chatSeen.keys.retainAll(msgs.map { it.id }.toSet())
    val elapsed = now - (shownAt[id] ?: now)
    val l = layer(id)
    val reveal = if (l?.anim == LayerAnim.TYPE && l.widget != null && Widgets.typeable(l.widget.type))
      (elapsed.toFloat() / Widgets.typeDuration(l.widget)).coerceIn(0f, 1f) else 1f
    return WidgetCtx(
      scale = textScale(), portrait = quality.portrait, elapsedMs = elapsed,
      now = java.util.Calendar.getInstance(), chat = msgs, chatSeen = HashMap(chatSeen), nowRt = now, reveal = reveal,
    )
  }

  /** 這個小工具現在要不要一直重畫：本身會動，或正在打字機 */
  private fun needsTick(l: Layer): Boolean {
    if (!l.visible || l.kind != LayerKind.WIDGET) return false
    val spec = l.widget ?: return false
    if (spec.type.tickMs > 0) return true
    if (l.anim == LayerAnim.TYPE && Widgets.typeable(spec.type)) {
      val shown = shownAt[l.id] ?: return true
      return SystemClock.elapsedRealtime() - shown < Widgets.typeDuration(spec) + 200
    }
    return false
  }

  private fun widgetBitmap(l: Layer, fresh: Boolean): Bitmap? {
    val spec = l.widget ?: return null
    val key = "${l.id}:w:${spec.hashCode()}:${textScale()}:${quality.portrait}"
    val ctx = widgetCtx(l.id)
    if ((!fresh || spec.type.tickMs == 0L) && ctx.reveal >= 1f) bitmaps[key]?.let { return it }
    val b = runCatching { Widgets.render(spec, ctx) }.getOrNull() ?: return null
    if (spec.type.tickMs == 0L && ctx.reveal >= 1f) {
      bitmaps.keys.filter { it.startsWith(l.id + ":w:") }.forEach { bitmaps.remove(it) }
      bitmaps[key] = b
    }
    widgetSizes[l.id] = (b.width / textScale()).toInt() to (b.height / textScale()).toInt()
    return b
  }

  /** 顯示／隱藏時：記住開始時間（倒數、跑馬燈從頭開始）、排定自動隱藏 */
  private fun onShownChanged(l: Layer, visible: Boolean) {
    val token = (hideTokens[l.id] ?: 0) + 1
    hideTokens[l.id] = token
    if (visible) {
      shownAt[l.id] = SystemClock.elapsedRealtime()
      widgetLast.remove(l.id)
      doneHidden.remove(l.id)
      if (l.autoHide > 0) main.postDelayed({
        if (hideTokens[l.id] == token && layer(l.id)?.visible == true) setLayerVisible(l.id, false)
      }, l.autoHide * 1000L)
    } else {
      shownAt.remove(l.id)
    }
  }

  private fun ensureWidgetTicker() {
    if (layers.none { needsTick(it) }) return
    // 已經在跑：可能正在等一秒後的下一格（例如只有時鐘），新的小工具要馬上開始動
    tickerTask?.let { if (tickerOn) { main.removeCallbacks(it); main.post(it); return } }
    tickerOn = true
    val task = object : Runnable {
      override fun run() {
        val animated = layers.filter { needsTick(it) }
        if (animated.isEmpty()) { tickerOn = false; return }
        var wait = 1000L
        val now = SystemClock.elapsedRealtime()
        for (l in animated) {
          val spec = l.widget ?: continue
          val every = if (spec.type == WidgetType.CHAT) Widgets.chatTickMs(spec, chat.messages.takeLast(12).map { chatSeen[it.id] }, now)
            else if (spec.type.tickMs > 0) spec.type.tickMs else 33L
          val left = every - (now - (widgetLast[l.id] ?: 0L))
          if (left > 0) { wait = minOf(wait, left); continue }
          wait = minOf(wait, every)
          widgetLast[l.id] = now
          if (shownAt[l.id] == null) shownAt[l.id] = now
          val f = filters[l.id] as? ImageObjectFilterRender ?: continue
          // 兩張圖輪流畫，避免畫到正在上傳到 GPU 的那一張
          val bufs = widgetBufs.getOrPut(l.id) { arrayOfNulls(2) }
          val i = ((widgetFlip[l.id] ?: 0) + 1) % 2
          widgetFlip[l.id] = i
          val ctx = widgetCtx(l.id)
          val b = runCatching { Widgets.render(spec, ctx, bufs[i]) }.getOrNull() ?: continue
          bufs[i] = b
          f.setImage(b)
          if (spec.hideWhenDone && Widgets.isDone(spec, ctx.elapsedMs) && doneHidden.add(l.id)) setLayerVisible(l.id, false)
        }
        // 等到下一個小工具該更新時再醒來：只有時鐘時一秒一次，不用一秒醒 30 次
        main.removeCallbacks(this) // 上面隱藏圖層時可能已經排了一次，不要變成兩條
        main.postDelayed(this, wait.coerceAtLeast(16L))
      }
    }
    tickerTask = task
    main.post(task)
  }

  fun addWidget(spec: WidgetSpec, anim: LayerAnim? = null): String {
    val id = newId()
    val name = when {
      spec.type.textLabel != null && spec.text.isNotBlank() && spec.type.cat != WidgetCat.SOCIAL -> spec.text.lines().first().take(16)
      else -> spec.type.label
    }
    addLayer(Layer(id, LayerKind.WIDGET, name, widget = spec, anim = anim ?: defaultAnim(LayerKind.WIDGET, spec.type)))
    return id
  }

  fun setLayerAnim(id: String, anim: LayerAnim) {
    setLayers(layers.map { if (it.id == id) it.copy(anim = anim) else it })
  }

  /** 記分板加減分 */
  fun score(id: String, a: Int, b: Int, reset: Boolean = false) {
    val l = layer(id) ?: return
    val w = l.widget ?: return
    val nw = if (reset) w.copy(scoreA = 0, scoreB = 0) else w.copy(scoreA = (w.scoreA + a).coerceAtLeast(0), scoreB = (w.scoreB + b).coerceAtLeast(0))
    updateLayer(l.copy(widget = nw))
  }

  fun setAutoHide(id: String, seconds: Int) {
    val l = layer(id) ?: return
    setLayers(layers.map { if (it.id == id) it.copy(autoHide = seconds) else it })
    if (l.visible && seconds > 0) onShownChanged(l.copy(autoHide = seconds), true)
  }

  // ---------- 變焦（鏡頭） ----------

  /** 相機打開需要一點時間，稍後再讀變焦範圍 */
  private fun refreshZoomSoon() {
    main.postDelayed({ refreshZoom() }, 600)
    main.postDelayed({ refreshZoom() }, 1500)
  }

  private var mainBackId: String? = null
  private var lensCache: Pair<List<LensInfo>, List<LensInfo>>? = null

  private fun refreshZoom() {
    val cam = stream.videoSource as? Camera2Source ?: return
    runCatching {
      val r = cam.getZoomRange()
      zoomMin = r.lower; zoomMax = r.upper
      zoom = cam.getZoom()
      val back = cam.getCameraFacing() == CameraHelper.Facing.BACK
      if (back && separateLens == null && physicalLens == null) {
        val id = cam.getCurrentCameraId()
        if (mainBackId != id || lensCache == null) { mainBackId = id; lensCache = Lens.probe(app, id); mainMm = Lens.mainMm(app, id) }
      }
      zoomStops = if (back) {
        val (phys, sep) = lensCache ?: (emptyList<LensInfo>() to emptyList())
        // 用分開的鏡頭時，範圍要用主鏡頭的（記住的）
        if (separateLens == null && physicalLens == null) Lens.stops(zoomMin, zoomMax, phys, sep) else zoomStops
      } else Lens.stops(zoomMin, zoomMax, emptyList(), emptyList())
    }
  }

  /** 畫面上顯示的倍率（用分開的鏡頭時要乘上那顆的倍率） */
  val displayZoom: Float
    get() = physicalLens?.let { id -> (zoomStops.firstOrNull { it.physicalId == id }?.value ?: 1f) * zoom }
      ?: separateLens?.let { id -> (zoomStops.firstOrNull { it.cameraId == id }?.value ?: 1f) * zoom } ?: zoom

  /** 現在是實體鏡頭還是數位放大，以及鏡頭名稱 */
  val lensLabel: String
    get() {
      val mm = mainMm?.let { " " + (it * displayZoom).roundToInt() + "mm" } ?: ""
      (physicalLens ?: separateLens)?.let { id ->
        val st = zoomStops.firstOrNull { it.physicalId == id || it.cameraId == id }
        return if (zoom < 1.1f) "實體 · " + (st?.label ?: "鏡頭") + mm else "數位$mm"
      }
      val hit = zoomStops.firstOrNull { it.physical && it.cameraId == null && it.physicalId == null && kotlin.math.abs(it.value / zoom - 1f) < 0.12f }
      return (if (hit != null) "實體 · " + hit.label else "數位") + mm
    }

  /** 相機重開（換實體鏡頭）後要套用的倍率；重開時相機會回到 1x，越快套上越不會看到跳動 */
  private var pendingZoom: Float? = null

  private val cameraCallbacks = object : com.pedro.encoder.input.video.CameraCallbacks {
    override fun onCameraChanged(facing: CameraHelper.Facing) {}
    override fun onCameraOpened() {
      main.post {
        if (cameraLost) { cameraLost = false; main.removeCallbacks(cameraRetry); message = "相機已經恢復"; onCameraBack() }
        applyPendingZoom()
        // 相機重開後，手動對焦、曝光、白平衡、閃光燈都要重新套用
        main.postDelayed({ refreshCamInfo(); applyCameraSettings() }, 250)
      }
    }
    override fun onCameraDisconnected() { main.post { onCameraLost() } }
    override fun onCameraError(error: String) {
      main.post {
        // 直接開實體鏡頭失敗：換回一般模式
        if (!cameraLost && physicalLens != null && Build.VERSION.SDK_INT >= 28) {
          physicalLens = null
          runCatching { (stream.videoSource as? Camera2Source)?.openPhysicalCamera(null) }
          message = "這支手機不讓 APP 直接開這顆鏡頭，已換回主鏡頭"
          refreshZoomSoon()
        } else if (error.startsWith("Open camera")) onCameraLost()
      }
    }
  }

  /** 相機被別的 APP（視訊通話、內建相機）搶走，或暫時打不開：直播不停，每 3 秒試著拿回來 */
  private var cameraLost = false
  private val cameraRetry = object : Runnable {
    override fun run() {
      if (!cameraLost) return
      if (!isBusy && !stream.isOnPreview) { cameraLost = false; onCameraBack(); return }
      runCatching { (stream.videoSource as? Camera2Source)?.restart() }
      main.removeCallbacks(this)
      main.postDelayed(this, 3000)
    }
  }
  private fun onCameraLost() {
    if (cameraLost) return
    cameraLost = true
    if (isBusy) message = "相機正被其他 APP 使用，直播會停在最後一格畫面；對方用完會自動恢復"
    main.removeCallbacks(cameraRetry)
    main.postDelayed(cameraRetry, 1500)
    outage.onLost(SystemClock.elapsedRealtime())
    main.removeCallbacks(backupStop)
    scheduleBackup()
  }

  // ---------- 相機中斷太久：自動播備用影片（見 BackupMedia.kt） ----------

  private val outage = CameraOutage()
  /** 正在播的備用影片、音樂（不在圖層清單裡，使用者看不到也不會存檔） */
  private var backupLayer: Layer? = null
  /** 備用影片播出中；沒選檔案時只有圖卡 */
  var backupOn by mutableStateOf(false); private set
  /** 要不要顯示「訊號中斷」圖卡：沒有影片畫面（音樂、沒選檔案、檔案打不開）時 */
  private var backupCard = false

  private val backupStart = Runnable { startBackup() }
  private val backupStop = Runnable { stopBackup() }

  private fun scheduleBackup() {
    main.removeCallbacks(backupStart)
    if (link == LinkState.IDLE || backupOn || !controls.backup.on) return
    outage.waitMs(SystemClock.elapsedRealtime(), controls.backup.seconds)?.let { main.postDelayed(backupStart, it) }
  }

  private fun onCameraBack() {
    outage.onBack(SystemClock.elapsedRealtime())
    main.removeCallbacks(backupStart)
    if (backupOn) main.postDelayed(backupStop, CameraOutage.STABLE_MS)
  }

  private fun startBackup() {
    // 使用者自己關掉相機畫面時，本來就不靠相機，不用換
    if (!cameraLost || link == LinkState.IDLE || backupOn || !controls.backup.on || controls.cameraOff) return
    backupLayer = controls.backup.toLayer()
    backupCard = backupLayer?.kind != LayerKind.VIDEO
    backupOn = true
    mixer.micHold = true
    syncLayers()
    syncMedia()
    message = "相機中斷超過 ${controls.backup.seconds} 秒，直播正在播備用畫面、麥克風暫時關閉；相機恢復後自動切回"
  }

  private fun stopBackup() {
    main.removeCallbacks(backupStart)
    main.removeCallbacks(backupStop)
    if (!backupOn) return
    backupOn = false
    backupLayer = null
    mixer.micHold = false
    syncLayers()
    syncMedia()
  }

  /** 備用影片打不開：改顯示圖卡 */
  private fun onBackupFailed() {
    if (!backupOn || backupCard) return
    backupCard = true
    filters.remove(BACKCARD)?.let { stream.getGlInterface().removeFilter(it) }
    chain.remove(BACKCARD)
    syncLayers()
  }

  private fun backupBackground(): Bitmap {
    if (!backupCard) return Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLACK) }
    val w = quality.outWidth; val h = quality.outHeight
    return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
      eraseColor(android.graphics.Color.rgb(18, 21, 28))
      val canvas = android.graphics.Canvas(this)
      val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textAlign = android.graphics.Paint.Align.CENTER }
      val unit = minOf(w, h) / 1080f
      paint.color = android.graphics.Color.WHITE; paint.textSize = 96 * unit; paint.isFakeBoldText = true
      canvas.drawText("訊號中斷", w / 2f, h / 2f - 20 * unit, paint)
      paint.color = android.graphics.Color.rgb(163, 169, 179); paint.textSize = 48 * unit; paint.isFakeBoldText = false
      canvas.drawText("馬上回來，請稍候", w / 2f, h / 2f + 80 * unit, paint)
    }
  }

  /** 選備用影片或音樂；和圖層一樣只記住檔案網址，不複製 */
  fun setBackupMedia(uri: Uri, video: Boolean) {
    runCatching { app.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    thread(name = "backupMedia") {
      val size = if (video) videoSize(uri) else 0 to 0
      val name = displayName(uri) ?: if (video) "影片" else "音樂"
      main.post {
        if (size == null) { message = "這個影片檔讀不到"; return@post }
        updateControls(controls.copy(backup = controls.backup.copy(on = true, uri = uri.toString(), name = name, video = video,
          w = size.first, h = size.second)))
        message = "備用${if (video) "影片" else "音樂"}已設為「$name」"
      }
    }
  }

  private fun applyPendingZoom() {
    val z = pendingZoom ?: return
    val cam = stream.videoSource as? Camera2Source ?: return
    // 相機剛打開時拍攝工作階段還在建立，連試幾次（第一次通常就成功）
    listOf(30L, 90L, 180L, 320L).forEach { d ->
      main.postDelayed({ if (pendingZoom == z) runCatching { cam.setZoom(z); zoom = z } }, d)
    }
    main.postDelayed({ if (pendingZoom == z) { pendingZoom = null; refreshZoom() } }, 450)
  }

  /** 點變焦按鈕：同一個相機就調倍率；分開列的鏡頭要換相機 ID */
  fun selectZoomStop(stop: ZoomStop) {
    val cam = stream.videoSource as? Camera2Source ?: return
    val target = stop.cameraId
    runCatching {
      // 直接用實體鏡頭（超廣角全幅）
      if (stop.physicalId != null && Build.VERSION.SDK_INT >= 28) {
        if (physicalLens != stop.physicalId) {
          cam.openPhysicalCamera(stop.physicalId)
          physicalLens = stop.physicalId
          zoom = 1f
        }
        return
      }
      if (physicalLens != null && Build.VERSION.SDK_INT >= 28) {
        pendingZoom = stop.value
        zoom = stop.value
        physicalLens = null
        cam.openPhysicalCamera(null)
        return
      }
      when {
        target != null && separateLens != target -> {
          cam.openCameraId(target)
          separateLens = target
          zoom = 1f
          main.postDelayed({ refreshZoom() }, 700)
        }
        target == null && separateLens != null -> {
          separateLens = null
          pendingZoom = stop.value
          zoom = stop.value
          mainBackId?.let { cam.openCameraId(it) }
        }
        else -> zoomTo(stop.value)
      }
    }.onFailure { message = "這顆鏡頭打不開" }
  }

  fun zoomTo(level: Float) {
    val cam = stream.videoSource as? Camera2Source ?: return
    val z = level.coerceIn(zoomMin, zoomMax)
    runCatching { cam.setZoom(z) }
    zoom = z
  }

  /** 點畫面：自動對焦時對點到的地方對焦（鎖定時不動作）；手動對焦時改成選放大鏡要看的地方 */
  fun tapToFocus(view: android.view.View, event: android.view.MotionEvent) {
    if (view.width == 0 || view.height == 0) return
    if (manualFocusOn) {
      focusPoint = (event.x / view.width).coerceIn(0f, 1f) to (event.y / view.height).coerceIn(0f, 1f)
      focusTouch++
      return
    }
    if (aeAfLocked) return
    val cam = stream.videoSource as? Camera2Source ?: return
    val (sx, sy) = runCatching { sensorPoint(cam, view, event) }.getOrNull() ?: return
    // 函式庫直接把「點在畫面的比例」當成感光元件上的比例，所以給它換算好的位置
    val e = android.view.MotionEvent.obtain(event)
    e.setLocation(sx * view.width, sy * view.height)
    startAf(cam, event.x / view.width, event.y / view.height)
    // 定焦鏡頭沒有對焦可言，不顯示方框
    if (!runCatching { cam.tapToFocus(view, e) }.getOrDefault(false)) finishAf(null)
    e.recycle()
  }

  private fun sensorPoint(cam: Camera2Source, view: android.view.View, event: android.view.MotionEvent): Pair<Float, Float>? {
    val ch = (app.getSystemService(Context.CAMERA_SERVICE) as CameraManager).getCameraCharacteristics(cam.getCurrentCameraId())
    val sensor = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return null
    val out = quality
    val r = FocusMath.frameRect(view.width, view.height, out.outWidth, out.outHeight, controls.fill)
    val u = (event.x - r.x) / r.w
    val v = (event.y - r.y) / r.h
    if (u !in 0f..1f || v !in 0f..1f) return null // 點在黑邊上
    @Suppress("DEPRECATION")
    val deg = when (view.display?.rotation) {
      android.view.Surface.ROTATION_90 -> 90
      android.view.Surface.ROTATION_180 -> 180
      android.view.Surface.ROTATION_270 -> 270
      else -> 0
    }
    val legacy = ch.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL) == CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY
    val ratioZoom = Build.VERSION.SDK_INT >= 30 && !legacy
    return FocusMath.toSensor(
      u, v, ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90, deg, frontCamera,
      // Android 會把前鏡頭送到預覽的畫面左右翻轉；開「前鏡頭左右翻轉」時又翻一次
      mirrored = frontCamera && !controls.mirrorFront,
      sensorAspect = sensor.width().toFloat() / sensor.height(),
      frameAspect = maxOf(out.outWidth, out.outHeight).toFloat() / minOf(out.outWidth, out.outHeight),
      cropZoom = if (ratioZoom) 1f else zoom,
    )
  }

  /** 鎖定對焦和曝光（當攝影機用時避免畫面忽明忽暗） */
  fun toggleAeAfLock() {
    val cam = stream.videoSource as? Camera2Source ?: return
    finishAf(null)
    if (!aeAfLocked) {
      cam.disableAutoFocus()
      cam.enableExposureLock()
      aeAfLocked = true
    } else {
      cam.disableExposureLock()
      if (!controls.manualFocus) cam.enableAutoFocus() // 手動對焦時解除鎖定不能把焦距拉走
      aeAfLocked = false
    }
  }

  // ---------- 濾鏡與疊加 ----------

  /**
   * 濾鏡鏈的樣子（和 RootEncoder 裡一致）：前面是美顏／濾鏡，後面是顯示中的圖層。
   * RootEncoder 每一格畫面只處理一個濾鏡變更，所以「全部清掉再加回來」會讓其他圖層消失幾格（閃一下）。
   * 這裡只改真的有變的那一個，其他圖層不動。
   */
  private var colorFilters: List<BaseFilterRender> = emptyList()
  private val chain = ArrayList<String>()

  fun updateEffects(e: Effects) {
    effects = e
    val gl = stream.getGlInterface()
    colorFilters.forEach { gl.removeFilter(it) }
    colorFilters = buildColorFilters()
    colorFilters.forEachIndexed { i, f -> gl.addFilter(i, f) }
  }

  private fun buildColorFilters(): List<BaseFilterRender> = buildList {
    val k = controls
    if (k.mirrorFront && frontCamera) add(MirrorFilterRender())
    if (k.chroma) chromaBitmap()?.let { bg -> add(ChromaFilterRender().apply { setImage(bg); setSensitive(k.chromaSensitive) }) }
    val e = effects
    if (e.smooth) add(BeautyFilterRender())
    if (e.whiten > 0.01f) add(BrightnessFilterRender().apply { setBrightness(1f + e.whiten * 0.35f) })
    addAll(presetFilters(e.preset))
  }

  /** 全部重建：只在相機／畫質重新準備後用（那時候濾鏡本來就要重來） */
  private fun applyEffects() {
    val gl = stream.getGlInterface()
    gl.clearFilters()
    filters.clear()
    chain.clear()
    colorFilters = buildColorFilters()
    colorFilters.forEach { gl.addFilter(it) }
    syncLayers()
  }

  /** 讓濾鏡鏈裡的圖層和清單一致：只新增、移除或搬動有變的那幾個 */
  private fun syncLayers() {
    val gl = stream.getGlInterface()
    val want = (if (controls.cameraOff) listOf(CAMOFF) else emptyList()) +
      (if (backupOn) listOf(BACKCARD) else emptyList()) + listOfNotNull(backupLayer?.takeIf { it.kind.visual }?.id) +
      layers.filter { it.kind.visual && (it.visible || it.id in fadingOut) }.map { it.id }
    chain.toList().filter { it !in want }.forEach { id ->
      filters.remove(id)?.let { gl.removeFilter(it) }
      chain.remove(id)
    }
    // 順序變了：保留最多「已經是正確順序」的圖層不動，只把被拖動的那幾個拿出來再放回正確位置
    val keep = LayerOrder.stable(chain, want)
    chain.toList().filter { it !in keep }.forEach { id ->
      filters.remove(id)?.let { gl.removeFilter(it) }
      chain.remove(id)
    }
    var pos = 0
    for (id in want) {
      if (chain.getOrNull(pos) == id) { pos++; continue }
      if (id in chain) { filters.remove(id)?.let { gl.removeFilter(it) }; chain.remove(id) }
      if (id == CAMOFF) {
        // 關閉相機：一張全黑的圖蓋住鏡頭畫面，圖層照樣在上面
        val f = ImageObjectFilterRender().apply {
          setImage(Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLACK) })
          setScale(100f, 100f); setPosition(0f, 0f)
        }
        gl.addFilter(colorFilters.size + pos, f)
        filters[id] = f; chain.add(pos, id); pos++
        continue
      }
      if (id == BACKCARD) {
        val f = ImageObjectFilterRender().apply { setImage(backupBackground()); setScale(100f, 100f); setPosition(0f, 0f) }
        gl.addFilter(colorFilters.size + pos, f)
        filters[id] = f; chain.add(pos, id); pos++
        continue
      }
      val l = layer(id) ?: continue
      val f = runCatching { createLayerFilter(l) }.getOrNull() ?: continue
      place(f, l)
      f.alpha = if (id in fadingIn) 0f else 1f
      gl.addFilter(colorFilters.size + pos, f)
      filters[id] = f
      chain.add(pos, id)
      pos++
    }
    ensureWidgetTicker()
  }

  /** 換掉一個圖層的內容（例如改姓名標文字）：同一個位置一次換好，不會閃 */
  private fun replaceLayerFilter(id: String) {
    val idx = chain.indexOf(id)
    val l = layer(id) ?: return
    if (idx < 0) { syncLayers(); return }
    val f = runCatching { createLayerFilter(l) }.getOrNull() ?: return
    place(f, l)
    f.alpha = filters[id]?.alpha ?: 1f
    stream.getGlInterface().setFilter(colorFilters.size + idx, f)
    filters[id] = f
  }

  /** 濾鏡：RootEncoder 內建的 OpenGL 濾鏡 */
  private fun presetFilters(p: FilterPreset): List<BaseFilterRender> = when (p) {
    FilterPreset.NONE -> emptyList()
    FilterPreset.CLEAR -> listOf(SaturationFilterRender().apply { setSaturation(0.25f) }, ContrastFilterRender().apply { setContrast(1.08f) })
    FilterPreset.VIVID -> listOf(SaturationFilterRender().apply { setSaturation(0.5f) }, ContrastFilterRender().apply { setContrast(1.12f) })
    FilterPreset.SOFT -> listOf(SaturationFilterRender().apply { setSaturation(-0.25f) }, ContrastFilterRender().apply { setContrast(0.9f) },
      BrightnessFilterRender().apply { setBrightness(1.04f) })
    FilterPreset.WARM -> listOf(TemperatureFilterRender().apply { setTemperature(0.72f) })
    FilterPreset.COOL -> listOf(TemperatureFilterRender().apply { setTemperature(0.28f) })
    FilterPreset.RETRO -> listOf(Image70sFilterRender())
    FilterPreset.EARLY -> listOf(EarlyBirdFilterRender())
    FilterPreset.LOMO -> listOf(LamoishFilterRender())
    FilterPreset.SEPIA -> listOf(SepiaFilterRender())
    FilterPreset.MONO -> listOf(GreyScaleFilterRender())
  }

  // ---------- 圖層 ----------

  private val filters = HashMap<String, BaseObjectFilterRender>()
  private val CAMOFF = "__camera_off__"
  private val BACKCARD = "__backup_card__"
  /** GIF 解碼很花時間，同一個圖層重複使用同一個濾鏡 */
  private val gifFilters = HashMap<String, ReusableGifFilter>()
  private val bitmaps = HashMap<String, Bitmap>()
  private val textSizes = HashMap<String, Pair<Int, Int>>()
  private val players = HashMap<String, MediaPlayer>()
  private val playerStart = HashMap<String, Long>()
  private val tracks = HashMap<String, PcmTrack>()
  private val fadingIn = HashSet<String>()
  private val fadingOut = HashSet<String>()
  private val layerDir get() = File(app.filesDir, "layers").apply { mkdirs() }

  fun layer(id: String) = if (id == BackupMedia.ID) backupLayer else layers.firstOrNull { it.id == id }

  /** 輸出畫面上圖層的大小（像素）；姓名標要先畫出來才知道 */
  fun layerSize(l: Layer): Pair<Int, Int> = when (l.kind) {
    LayerKind.TEXT -> textSizes[l.id] ?: textBitmap(l)?.let { it.width to it.height } ?: (1 to 1)
    LayerKind.WIDGET -> widgetSizes[l.id] ?: widgetBitmap(l, fresh = false)?.let { (it.width / textScale()).toInt() to (it.height / textScale()).toInt() } ?: (1 to 1)
    else -> l.srcW to l.srcH
  }

  /** 目前輸出方向下的位置（沒調整過就是自動擺放） */
  fun placementOf(l: Layer): Placement {
    val (w, h) = layerSize(l)
    if (l.id == BackupMedia.ID) return Fit.contain(w, h, quality.outWidth, quality.outHeight)
    return l.placement(quality.portrait)
      ?: l.widget?.let { Fit.anchored(it.type.anchor, w, h, quality.outWidth, quality.outHeight) }
      ?: Fit.auto(l.kind, w, h, quality.outWidth, quality.outHeight)
  }

  private fun textScale() = quality.resolution.long / 1920f

  private fun textBitmap(l: Layer): Bitmap? {
    val t = l.text ?: return null
    val key = "${l.id}:${t.hashCode()}:${textScale()}"
    bitmaps[key]?.let { return it }
    val bmp = OverlayBitmaps.lowerThird(t, textScale()) ?: return null
    bitmaps.keys.filter { it.startsWith(l.id + ":") }.forEach { bitmaps.remove(it) }
    bitmaps[key] = bmp
    // 位置以 1080p 為基準計算，記錄縮放前的大小
    textSizes[l.id] = (bmp.width / textScale()).toInt() to (bmp.height / textScale()).toInt()
    return bmp
  }

  private fun imageBitmap(l: Layer): Bitmap? {
    val key = "${l.id}:img:${quality.resolution}"
    bitmaps[key]?.let { return it }
    val maxSide = if (quality.resolution == Resolution.UHD) 2560 else 1920
    val bmp = when {
      l.source.startsWith("asset:") -> OverlayBitmaps.fromAsset(app, l.source.removePrefix("asset:"))
      l.source == "res:logo" -> OverlayBitmaps.logo(app)
      else -> OverlayBitmaps.fromFile(app, Uri.fromFile(File(l.source)), maxSide)
    } ?: return null
    bitmaps.keys.filter { it.startsWith(l.id + ":img") }.forEach { bitmaps.remove(it) }
    bitmaps[key] = bmp
    return bmp
  }

  private fun createLayerFilter(l: Layer): BaseObjectFilterRender? {
    return when {
      l.kind == LayerKind.TEXT -> ImageObjectFilterRender().also { f -> textBitmap(l)?.let { f.setImage(it) } ?: return null }
      l.kind == LayerKind.WIDGET -> ImageObjectFilterRender().also { f -> widgetBitmap(l, fresh = true)?.let { f.setImage(it) } ?: return null }
      l.kind == LayerKind.VIDEO -> SurfaceFilterRender { st ->
        players[l.id]?.let { p -> runCatching { p.setSurface(videoSurface(l.id, st)) } }
      }
      l.gif -> gifFilters.getOrPut(l.id) {
        ReusableGifFilter().also { f ->
          val input = if (l.source.startsWith("asset:")) app.assets.open(l.source.removePrefix("asset:")) else File(l.source).inputStream()
          input.use { f.setGif(it) }
        }
      }
      else -> ImageObjectFilterRender().also { f -> imageBitmap(l)?.let { f.setImage(it) } ?: return null }
    }
  }

  private fun place(f: BaseObjectFilterRender, l: Layer) = placeAt(f, l, placementOf(l))

  private fun placeAt(f: BaseObjectFilterRender, l: Layer, p: Placement) {
    val (sw, sh) = layerSize(l)
    val h = Fit.heightOf(p.w, sw, sh, quality.outWidth, quality.outHeight)
    if (l.flipV) {
      // 負的縮放＝上下翻轉，位置改從下緣算
      f.setScale(p.w * 100f, -h * 100f)
      f.setPosition(p.x * 100f, (p.y + h) * 100f)
    } else {
      f.setScale(p.w * 100f, h * 100f)
      f.setPosition(p.x * 100f, p.y * 100f)
    }
  }

  private fun setLayers(list: List<Layer>, persist: Boolean = true) {
    layers = list
    if (persist) layerStore.save(list)
  }

  /** 新增圖層（放在最上面）並淡入 */
  fun addLayer(l: Layer) {
    if (l.visible) onShownChanged(l, true)
    setLayers(layers + l)
    if (l.visible) fadeIn(l.id) else syncLayers()
    syncMedia()
  }

  /** 修改圖層內容（文字、音量、循環…） */
  fun updateLayer(l: Layer) {
    val old = layer(l.id) ?: return
    setLayers(layers.map { if (it.id == l.id) l else it })
    if (old.text != l.text) { textSizes.remove(l.id) }
    if (old.source != l.source || old.loop != l.loop) stopMedia(l.id)
    tracks[l.id]?.volume = l.volume
    if (old.widget != l.widget) widgetSizes.remove(l.id)
    when {
      old.text != l.text || old.source != l.source || old.widget != l.widget -> replaceLayerFilter(l.id)
      old.flipV != l.flipV -> filters[l.id]?.let { place(it, l) }
    }
    syncLayers()
    syncMedia()
  }

  fun renameLayer(id: String, name: String) {
    setLayers(layers.map { if (it.id == id) it.copy(name = name) else it })
  }

  /** 顯示／隱藏，有 0.3 秒淡入淡出 */
  fun setLayerVisible(id: String, visible: Boolean) {
    val l = layer(id) ?: return
    if (l.visible == visible) return
    onShownChanged(l, visible)
    setLayers(layers.map { if (it.id == id) it.copy(visible = visible) else it })
    if (visible) {
      if (l.kind.visual) fadeIn(id) else syncLayers()
      syncMedia()
    } else if (l.kind.visual && filters[id] != null) {
      fadingOut.add(id)
      animateLayer(id, show = false) {
        fadingOut.remove(id)
        syncLayers()
        syncMedia()
      }
    } else {
      syncLayers()
      syncMedia()
    }
  }

  /** 全部隱藏（換節目段落時一鍵清畫面） */
  fun hideAllLayers() {
    layers.filter { it.visible }.forEach { setLayerVisible(it.id, false) }
  }

  /** 往上（蓋住別人）或往下移一層 */
  fun moveLayer(id: String, up: Boolean) {
    val i = layers.indexOfFirst { it.id == id }
    val j = if (up) i + 1 else i - 1
    if (i < 0 || j !in layers.indices) return
    val list = layers.toMutableList()
    list[i] = list[j].also { list[j] = list[i] }
    setLayers(list)
    syncLayers()
  }

  /** 拖曳排序：把圖層移到清單第 index 個（0＝最下面） */
  fun moveLayerTo(id: String, index: Int) {
    val i = layers.indexOfFirst { it.id == id }
    if (i < 0) return
    val list = layers.toMutableList()
    val l = list.removeAt(i)
    list.add(index.coerceIn(0, list.size), l)
    if (list.map { it.id } == layers.map { it.id }) return
    setLayers(list)
    syncLayers()
  }

  /** 刪除圖層；回傳原本的位置，方便「復原」 */
  fun removeLayer(id: String): Int {
    val i = layers.indexOfFirst { it.id == id }
    if (i < 0) return -1
    stopMedia(id)
    gifFilters.remove(id)
    bitmaps.keys.filter { it.startsWith("$id:") }.forEach { bitmaps.remove(it) }
    setLayers(layers.filterNot { it.id == id })
    syncLayers()
    // 檔案晚一點再刪，讓「復原」來得及
    main.removeCallbacks(purgeTask)
    main.postDelayed(purgeTask, 8000)
    return i
  }

  fun restoreLayer(l: Layer, index: Int) {
    if (layer(l.id) != null) return
    val list = layers.toMutableList()
    list.add(index.coerceIn(0, list.size), l)
    setLayers(list)
    syncLayers()
    syncMedia()
  }

  private val purgeTask = Runnable { purgeFiles() }

  /** 刪掉沒有圖層在用的檔案 */
  private fun purgeFiles() {
    val used = layers.map { it.source }.toSet() + controls.chromaBg
    layerDir.listFiles()?.forEach { if (it.absolutePath !in used) it.delete() }
  }

  /** 拖曳、縮放中：直接改畫面，不存檔 */
  fun previewPlacement(id: String, p: Placement) {
    val l = layer(id) ?: return
    val (sw, sh) = layerSize(l)
    val clamped = Fit.clamp(p, Fit.heightOf(p.w, sw, sh, quality.outWidth, quality.outHeight))
    val nl = l.withPlacement(quality.portrait, clamped)
    setLayers(layers.map { if (it.id == id) nl else it }, persist = false)
    filters[id]?.let { place(it, nl) }
  }

  fun commitPlacement() = layerStore.save(layers)

  /** 回到自動擺放 */
  fun resetPlacement(id: String) {
    val l = layer(id) ?: return
    val nl = l.withPlacement(quality.portrait, null)
    setLayers(layers.map { if (it.id == id) nl else it })
    filters[id]?.let { place(it, nl) }
  }

  private fun fadeIn(id: String) {
    fadingIn.add(id)
    syncLayers()
    animateLayer(id, show = true) { fadingIn.remove(id) }
  }

  /**
   * 出現／消失動畫：直接改濾鏡的位置、大小、透明度（不用重畫圖），每格 16ms。
   * 打字機效果由小工具重畫處理，這裡只做淡入。
   */
  private fun animateLayer(id: String, show: Boolean, done: () -> Unit) {
    val anim = layer(id)?.anim ?: LayerAnim.FADE
    val start = SystemClock.uptimeMillis()
    val dur = when { !show -> 320L; anim == LayerAnim.POP -> 460L; anim == LayerAnim.FADE || anim == LayerAnim.TYPE -> 300L; else -> 520L }
    main.post(object : Runnable {
      override fun run() {
        val t = ((SystemClock.uptimeMillis() - start).toFloat() / dur).coerceIn(0f, 1f)
        val f = filters[id]
        val l = layer(id)
        if (f != null && l != null) {
          // e：0＝完全不見、1＝完全出現
          val e = Anim.visibility(show, t)
          f.alpha = if (anim == LayerAnim.TYPE && show) (t * 4f).coerceAtMost(1f) else e.coerceIn(0f, 1f)
          if (anim != LayerAnim.FADE && anim != LayerAnim.TYPE) placeAt(f, l, Anim.place(anim, placementOf(l), layerHeight(l), e, show, t))
        }
        if (t < 1f) main.postDelayed(this, 16)
        else {
          if (show && f != null && l != null) place(f, l)
          done()
        }
      }
    })
  }

  private fun layerHeight(l: Layer): Float {
    val (sw, sh) = layerSize(l)
    return Fit.heightOf(placementOf(l).w, sw, sh, quality.outWidth, quality.outHeight)
  }

  // ----- 影片、音樂 -----

  /** 顯示中的影片／音樂要播放，隱藏或刪掉的就停掉 */
  private fun syncMedia() {
    val want = (layers.filter { it.kind.media && (it.visible || it.id in fadingOut) } + listOfNotNull(backupLayer)).associateBy { it.id }
    (players.keys + tracks.keys).toSet().forEach { if (it !in want) stopMedia(it) }
    want.values.forEach { l ->
      when (l.kind) {
        LayerKind.VIDEO -> if (l.id !in players) startVideo(l)
        LayerKind.MUSIC -> if (l.id !in tracks) startMusic(l)
        else -> Unit
      }
    }
  }

  private fun startVideo(l: Layer) {
    val uri = Uri.parse(l.source)
    val p = MediaPlayer()
    players[l.id] = p
    runCatching {
      p.setDataSource(app, uri)
      p.setVolume(0f, 0f)            // 手機不出聲，聲音交給混音器送進直播
      p.isLooping = l.loop
      p.setOnPreparedListener {
        if (players[l.id] !== p) return@setOnPreparedListener
        (filters[l.id] as? SurfaceFilterRender)?.surfaceTexture?.let { st -> runCatching { p.setSurface(videoSurface(l.id, st)) } }
        p.setVolume(0f, 0f)          // 開播前再確認一次：手機喇叭絕對不能出聲
        p.start()
        playerStart[l.id] = SystemClock.elapsedRealtime()
        val duration = p.duration.toLong()
        val track = PcmTrack(app, uri, l.loop, l.volume, clockMs = {
          val st = playerStart[l.id] ?: -1L
          if (st < 0) -1L else (SystemClock.elapsedRealtime() - st).let { if (l.loop && duration > 0) it % duration else it }
        }, onEnded = {})
        tracks[l.id] = track
        mixer.add(track)
      }
      p.setOnCompletionListener { if (!l.loop) main.post { setLayerVisible(l.id, false) } }
      p.setOnErrorListener { _, _, _ ->
        main.post { message = "影片「${l.name}」無法播放"; if (l.id == BackupMedia.ID) onBackupFailed() }; true
      }
      p.prepareAsync()
    }.onFailure {
      message = "影片「${l.name}」打不開，可能已被刪除或沒有讀取權限"
      players.remove(l.id)
      p.release()
      if (l.id == BackupMedia.ID) onBackupFailed()
    }
  }

  private fun startMusic(l: Layer) {
    val track = PcmTrack(app, Uri.parse(l.source), l.loop, l.volume, clockMs = null) {
      main.post { setLayerVisible(l.id, false) }
    }
    tracks[l.id] = track
    mixer.add(track)
  }

  /** 影片畫面要畫到濾鏡的 SurfaceTexture；同一個 texture 重複用同一個 Surface */
  private val videoSurfaces = HashMap<String, Pair<android.graphics.SurfaceTexture, Surface>>()
  private fun videoSurface(id: String, st: android.graphics.SurfaceTexture): Surface = synchronized(videoSurfaces) {
    videoSurfaces[id]?.let { (t, s) -> if (t === st && s.isValid) return s; s.release() }
    Surface(st).also { videoSurfaces[id] = st to it }
  }

  private fun stopMedia(id: String) {
    players.remove(id)?.let { runCatching { it.stop() }; it.release() }
    synchronized(videoSurfaces) { videoSurfaces.remove(id) }?.second?.release()
    playerStart.remove(id)
    tracks.remove(id)?.let { mixer.remove(it) }
  }

  private fun stopAllMedia() {
    (players.keys + tracks.keys).toSet().forEach { stopMedia(it) }
    mixer.clear()
  }

  // ----- 從檔案、貼圖新增 -----

  private fun newId() = java.util.UUID.randomUUID().toString().take(12)

  private fun displayName(uri: Uri): String? = runCatching {
    app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
      if (it.moveToFirst()) it.getString(0) else null
    }
  }.getOrNull()?.substringBeforeLast('.')

  /** 從相簿加圖片（PNG／JPG／WebP／GIF）：複製一份到 APP 資料夾，原檔刪了也沒關係 */
  fun addImageFromUri(uri: Uri) {
    thread(name = "addImage") {
      val id = newId()
      val mime = app.contentResolver.getType(uri) ?: ""
      var gif = mime == "image/gif"
      val ext = when { gif -> "gif"; mime.contains("png") -> "png"; mime.contains("webp") -> "webp"; else -> "jpg" }
      val file = File(layerDir, "$id.$ext")
      val ok = runCatching {
        app.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
      }.isSuccess
      val size = if (!ok) null else if (gif) {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.absolutePath, o)
        // 太大的 GIF 每一格都要放進記憶體，當成靜態圖片避免當機
        if (o.outWidth.toLong() * o.outHeight > 1_000_000) gif = false
        o.outWidth to o.outHeight
      } else {
        OverlayBitmaps.fromFile(app, Uri.fromFile(file), 4096)?.let { b -> (b.width to b.height).also { b.recycle() } }
      }
      val name = displayName(uri) ?: "圖片"
      main.post {
        if (size == null || size.first <= 0) {
          file.delete(); message = "這張圖片讀不到"
        } else {
          addLayer(Layer(id, LayerKind.IMAGE, name, source = file.absolutePath, gif = gif, srcW = size.first, srcH = size.second))
          message = "已加入「$name」：在圖層清單點「調整位置」可以拖曳、縮放"
        }
      }
    }
  }

  fun addSticker(item: StickerItem) {
    addLayer(Layer(newId(), LayerKind.STICKER, item.name, source = "asset:" + item.file, gif = item.gif, srcW = item.w, srcH = item.h,
      anim = defaultAnim(LayerKind.STICKER)))
    message = "已加入「${item.name}」"
  }

  fun addText(lt: LowerThird, anim: LayerAnim = defaultAnim(LayerKind.TEXT)): String {
    val id = newId()
    addLayer(Layer(id, LayerKind.TEXT, lt.title.ifBlank { lt.subtitle }.take(20), text = lt, anim = anim))
    return id
  }

  fun addLogo() {
    val b = OverlayBitmaps.logo(app)
    addLayer(Layer(newId(), LayerKind.LOGO, "Meikou Live Logo", source = "res:logo", srcW = b.width, srcH = b.height))
  }

  /** 影片轉正後的寬高；不是影片或讀不到時是 null */
  private fun videoSize(uri: Uri): Pair<Int, Int>? = runCatching {
    val r = MediaMetadataRetriever()
    try {
      r.setDataSource(app, uri)
      fun num(key: Int) = r.extractMetadata(key)?.toIntOrNull() ?: 0
      val w = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
      val h = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
      val rot = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
      if (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != "yes" || w <= 0 || h <= 0) null
      else if (rot == 90 || rot == 270) h to w else w to h
    } finally { r.release() }
  }.getOrNull()

  /** 影片、音樂不複製（可能很大），記住檔案網址並保留讀取權限 */
  fun addMedia(uri: Uri, video: Boolean) {
    runCatching { app.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    thread(name = "addMedia") {
      val size = if (video) videoSize(uri) else null
      val name = displayName(uri) ?: if (video) "影片" else "音樂"
      main.post {
        if (video && size == null) { message = "這個影片檔讀不到"; return@post }
        if (size != null) {
          addLayer(Layer(newId(), LayerKind.VIDEO, name, source = uri.toString(), srcW = size.first, srcH = size.second))
          message = "已加入影片「$name」，播完會自動隱藏；直播或錄影時會連聲音一起送出"
        } else {
          addLayer(Layer(newId(), LayerKind.MUSIC, name, visible = false, source = uri.toString(), loop = true, volume = 0.6f))
          message = "已加入音樂「$name」：打開眼睛就開始播，直播或錄影時才會送出聲音"
        }
      }
    }
  }

  /** 圖層清單的小縮圖 */
  fun thumbnail(l: Layer): Bitmap? = runCatching {
    when (l.kind) {
      LayerKind.TEXT -> l.text?.let { OverlayBitmaps.lowerThird(it, 0.4f) }
      LayerKind.WIDGET -> l.widget?.let { Widgets.render(it, WidgetCtx(scale = 0.3f, portrait = quality.portrait, chat = chat.messages.toList())) }
      LayerKind.MUSIC -> null
      LayerKind.VIDEO -> MediaMetadataRetriever().run {
        setDataSource(app, Uri.parse(l.source))
        val b = getFrameAtTime(500_000)
        release()
        b?.let { Bitmap.createScaledBitmap(it, 160, (160f * it.height / it.width).toInt().coerceAtLeast(1), true) }
      }
      LayerKind.LOGO -> OverlayBitmaps.logo(app)
      else -> {
        val src = l.source
        if (src.startsWith("asset:")) {
          val path = src.removePrefix("asset:").substringBeforeLast('.') + "_thumb.webp"
          OverlayBitmaps.fromAsset(app, path) ?: OverlayBitmaps.fromAsset(app, src.removePrefix("asset:"))
        } else OverlayBitmaps.fromFile(app, Uri.fromFile(File(src)), 200)
      }
    }
  }.getOrNull()

  // ---------- 計時 ----------

  private var ticking = false
  private var ticks = 0

  private fun checkMic() {
    val src = stream.audioSource as? MicSource ?: return
    mics.checkRouted(src.routedDevice, reapply = { applyMic(force = true) })?.let { message = it }
  }

  private fun tick() {
    if (ticking) return
    ticking = true
    main.post(object : Runnable {
      override fun run() {
        val now = SystemClock.elapsedRealtime()
        if (liveStartAt > 0) liveSeconds = (now - liveStartAt) / 1000
        if (recStartAt > 0) recSeconds = (now - recStartAt) / 1000
        if (ticks++ % 4 == 0) checkMic()
        if (link != LinkState.IDLE || isRecording) main.postDelayed(this, 500) else { ticking = false; mics.checkRouted(null) {} }
      }
    })
  }

  companion object {
    const val KEY_CAMERA = "CAMERA"
    /** RootEncoder 每個 SRT 資料封包裝 7 個 MPEG-TS 封包（7 × 188） */
    // 遠端（經 SrtPacer）時每包影像 1128 位元組（見 SrtPacer.SAFE_MTU）
    const val SRT_PAYLOAD_BYTES = 1128L
    /** SRT 掉包補送最多用影像流量的幾 %（傳給 RootEncoder） */
    const val SRT_RESEND_PERCENT = 100
  }
}

/** 可以重複加入的 GIF 濾鏡：清掉濾鏡後再加回來時，重新上傳已解碼的畫格 */
class ReusableGifFilter : GifObjectFilterRender() {
  override fun initGlFilter(context: Context) {
    super.initGlFilter(context)
    if (streamObject?.bitmaps != null) shouldLoad = true
  }
}
