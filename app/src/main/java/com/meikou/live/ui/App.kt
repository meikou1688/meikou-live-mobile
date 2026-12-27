package com.meikou.live.ui

import androidx.compose.ui.BiasAlignment
import android.annotation.SuppressLint
import android.content.res.Configuration
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import android.content.pm.ActivityInfo
import com.meikou.live.LinkState
import com.meikou.live.OrientationMode
import com.meikou.live.MicDevice
import com.meikou.live.StreamController
import com.meikou.live.TallyState
import com.meikou.live.Target
import kotlinx.coroutines.delay

enum class Mode(val label: String) { REC("錄影"), LIVE("直播"), CAM("導播機") }
enum class Sheet { NONE, EFFECTS, DESTINATIONS, CAMERA, MIC, CONTROLS }
enum class EffectsTab(val label: String) { BEAUTY("美顏"), FILTER("濾鏡"), LAYERS("圖層"), TEXT("文字") }

@Composable
fun MeikouApp(
  c: StreamController,
  onOpenGallery: () -> Unit,
  onDim: (Boolean) -> Unit,
  onRequestOrientation: (Int) -> Unit,
) {
  var mode by rememberSaveable { mutableStateOf(Mode.LIVE) }
  var sheet by remember { mutableStateOf(Sheet.NONE) }
  var tab by remember { mutableStateOf(EffectsTab.BEAUTY) }
  var confirmEnd by remember { mutableStateOf(false) }
  var dimmed by remember { mutableStateOf(false) }
  /** 正在調整位置的圖層 */
  var editingLayer by remember { mutableStateOf<String?>(null) }
  val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
  val streaming = c.link != LinkState.IDLE

  LaunchedEffect(dimmed) { onDim(dimmed); c.setPreviewPaused(dimmed) }

  // 輸出方向：自動時跟著手機轉；直播／錄影中鎖住目前方向；固定直式／橫式時畫面也固定，
  // 讓「手機方向」和「輸出方向」永遠一致（不一致時推流函式庫會把畫面旋轉擠壓，疊加圖層會變形）
  LaunchedEffect(landscape) { c.deviceOrientationChanged(!landscape) }
  val busy = c.link != LinkState.IDLE || c.isRecording
  // 直播／錄影中要鎖在「輸出的方向」，不能用 SCREEN_ORIENTATION_LOCKED（鎖住「當下」的方向）：
  // 打開直式的系統相簿選圖片再回來時，「當下」是直式，畫面會被鎖成直的，16:9 的預覽和圖層就被擠歪
  LaunchedEffect(c.quality.orientation, c.quality.portrait, busy) {
    onRequestOrientation(
      when {
        c.quality.orientation == OrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
        c.quality.orientation == OrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        busy -> if (c.quality.portrait) ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        else -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
      },
    )
  }
  LaunchedEffect(streaming) { if (!streaming) dimmed = false }

  BackHandler(enabled = editingLayer != null) { editingLayer = null }
  BackHandler(enabled = sheet != Sheet.NONE) { sheet = Sheet.NONE }
  BackHandler(enabled = sheet == Sheet.NONE && streaming) { confirmEnd = true }

  var stickers by remember { mutableStateOf(false) }
  var widgets by remember { mutableStateOf(false) }
  val openEffects: (EffectsTab) -> Unit = {
    if (it == EffectsTab.TEXT) c.editTextId = null
    tab = it; stickers = false; widgets = false; sheet = Sheet.EFFECTS
  }
  val openLayers: (EffectsTab, Boolean) -> Unit = { t, st -> tab = t; stickers = st; widgets = false; sheet = Sheet.EFFECTS }
  val openWidgets = { tab = EffectsTab.LAYERS; stickers = false; widgets = true; sheet = Sheet.EFFECTS }
  val openControls = { sheet = Sheet.CONTROLS }
  // 遙控器／音量鍵：照目前模式按主按鈕；直播中只能在畫面上結束
  LaunchedEffect(c.remoteTick) {
    if (c.remoteTick == 0) return@LaunchedEffect
    when {
      c.isRecording -> c.toggleRecord()
      c.link != LinkState.IDLE -> c.message = "直播中：要結束請在畫面上按「結束」"
      mode == Mode.LIVE -> c.startPlatformLive()
      mode == Mode.REC -> c.toggleRecord()
      else -> c.startCameraLink()
    }
  }
  val strip: @Composable (Modifier) -> Unit = { m ->
    LayerStrip(c, onEditLayer = { editingLayer = it; sheet = Sheet.NONE }, onOpenLayers = openLayers, modifier = m, onOpenWidgets = openWidgets)
  }
  val openMic = { sheet = Sheet.MIC }

  Box(Modifier.fillMaxSize().background(Color.Black)) {
    CameraPreview(c, Modifier.fillMaxSize())

    // 手動對焦：邊緣上色和放大鏡（在按鈕下面一層，不擋點擊）
    if (editingLayer == null && !dimmed) { FocusAssist(c); AfBoxView(c) }

    if (editingLayer != null) {
      LayerEditOverlay(c, editingLayer!!, onDone = { editingLayer = null; sheet = Sheet.EFFECTS; tab = EffectsTab.LAYERS })
    } else if (!streaming) {
      // 待機畫面自己處理安全區域，讓控制面板能貼齊螢幕邊緣
      StudioOverlay(
        c, mode, landscape,
        onMode = { mode = it },
        onEffects = openEffects,
        onSettings = openControls,
        onPlatforms = { sheet = Sheet.DESTINATIONS },
        onCamera = { sheet = Sheet.CAMERA },
        onMic = openMic,
        strip = strip,
        onGallery = onOpenGallery,
      )
    } else if (!dimmed) { // 變暗時看不到，不用一直更新音量、fps
      Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (c.target == Target.CAMERA) {
          CameraLiveOverlay(c, landscape, onSettings = { sheet = Sheet.CAMERA }, onDim = { dimmed = true })
        } else {
          LiveOverlay(c, landscape, onEffects = openEffects, onEnd = { confirmEnd = true }, onMic = openMic, strip = strip, onControls = openControls,
            onDim = { dimmed = true })
        }
      }
    }

    when (sheet) {
      Sheet.EFFECTS -> if (editingLayer == null) EffectsSheet(c, landscape, tab, onTab = { tab = it }, onClose = { sheet = Sheet.NONE },
        onEditLayer = { editingLayer = it; sheet = Sheet.NONE }, startStickers = stickers, startWidgets = widgets)
      Sheet.CONTROLS -> ControlsSheet(c, landscape, onClose = { sheet = Sheet.NONE },
        onPlatforms = { sheet = Sheet.DESTINATIONS }, onMic = openMic)
      Sheet.MIC -> MicSheet(c, landscape, onClose = { sheet = Sheet.NONE })
      Sheet.DESTINATIONS -> DestinationsScreen(c, landscape, onClose = { sheet = Sheet.NONE }, onMic = openMic)
      Sheet.CAMERA -> CameraLinkSheet(c, landscape, onClose = { sheet = Sheet.NONE }, onEnd = { confirmEnd = true })
      Sheet.NONE -> Unit
    }

    // 省電暗螢幕：蓋一層全黑（OLED 不發光），預覽也停止繪製；點一下恢復
    if (dimmed) {
      Box(
        Modifier.fillMaxSize().background(Color.Black)
          .clickable(remember { MutableInteractionSource() }, null) { dimmed = false },
        contentAlignment = Alignment.Center,
      ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
          // Tally 還是看得到：正在播出時用紅字
          val onAir = c.target == Target.CAMERA && c.studio.tally == TallyState.PROGRAM
          Text(
            if (onAir) "${c.targetLabel} 播出中" else if (c.target == Target.CAMERA) "${c.targetLabel} 傳送中" else "直播中：${c.targetLabel}",
            color = if (onAir) C.Red else Color(0xFF6B7078), fontSize = 14.sp,
          )
          Text("點一下恢復亮度", color = Color(0xFF4A4E56), fontSize = 12.sp)
        }
      }
    }

    MessageToast(c)

    // 分不出是耳機還是麥克風的 USB-C 裝置：先維持原本的麥克風，問過才換
    c.mics.ask?.let { d -> HeadsetAsk(c, d) }

    if (confirmEnd) {
      val isCam = c.target == Target.CAMERA
      AlertDialog(
        onDismissRequest = { confirmEnd = false },
        containerColor = C.Surface,
        title = { Text(if (isCam) "要中斷導播機連線嗎？" else "要結束直播嗎？", color = C.Text) },
        text = { Text(if (isCam) "導播機會收不到這支手機的畫面。" else "觀眾會看到直播結束。", color = C.Muted) },
        confirmButton = {
          TextButton(onClick = { confirmEnd = false; sheet = Sheet.NONE; c.stopStream() }) {
            Text(if (isCam) "中斷" else "結束直播", color = C.Red, fontWeight = FontWeight.Bold)
          }
        },
        dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("取消", color = C.Text) } },
      )
    }
  }
}

@Composable
fun HeadsetAsk(c: StreamController, d: MicDevice) {
  AlertDialog(
    onDismissRequest = { c.mics.answer(d, use = false) },
    containerColor = C.Surface,
    title = { Text("要用「${d.name}」收音嗎？", color = C.Text) },
    text = { Text("現在仍用「${c.mics.current?.name ?: "手機麥克風"}」收音。分不出「${d.name}」是耳機還是麥克風接收器：是耳機就選「只拿來聽」。只會問這一次，之後可以長按麥克風按鈕更改。", color = C.Muted) },
    confirmButton = { TextButton(onClick = { c.mics.answer(d, use = false) }) { Text("只拿來聽", color = C.Text, fontWeight = FontWeight.Bold) } },
    dismissButton = { TextButton(onClick = { c.mics.answer(d, use = true) }) { Text("用它收音", color = C.Text) } },
  )
}

@SuppressLint("ClickableViewAccessibility")
@Composable
private fun CameraPreview(c: StreamController, modifier: Modifier) {
  AndroidView(
    modifier = modifier,
    factory = { ctx ->
      SurfaceView(ctx).apply {
        holder.addCallback(object : SurfaceHolder.Callback {
          override fun surfaceCreated(holder: SurfaceHolder) = c.attachPreview(this@apply)
          override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
            c.previewResized(width, height)
          override fun surfaceDestroyed(holder: SurfaceHolder) = c.detachPreview()
        })
        // 兩指縮放＝變焦（會換到超廣角或長焦鏡頭，看手機支援）；單指點一下＝對焦
        var scaled = false
        val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
          override fun onScale(d: ScaleGestureDetector): Boolean {
            scaled = true
            c.zoomTo(c.zoom * d.scaleFactor)
            return true
          }
        })
        setOnTouchListener { v, e ->
          scaler.onTouchEvent(e)
          if (e.actionMasked == MotionEvent.ACTION_DOWN) scaled = false
          if (e.actionMasked == MotionEvent.ACTION_UP && !scaled) c.tapToFocus(v, e)
          true
        }
      }
    },
  )
}

@Composable
private fun MessageToast(c: StreamController) {
  val msg = c.message
  LaunchedEffect(msg) {
    if (msg != null) { delay(3200); if (c.message == msg) c.message = null }
  }
  Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 24.dp)) {
    // 放在中間偏上：上方是時間、狀態列、圖層，下方是控制面板，提示不要蓋住它們
    AnimatedVisibility(msg != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(BiasAlignment(0f, 0.1f))) {
      Text(
        msg ?: "", color = C.Text, fontSize = 14.sp, textAlign = TextAlign.Center,
        modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xEE1F2227))
          .padding(horizontal = 16.dp, vertical = 10.dp),
      )
    }
  }
}
