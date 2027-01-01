package com.meikou.live.ui

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meikou.live.Layer
import com.meikou.live.LayerKind
import com.meikou.live.Levels
import com.meikou.live.MicKind
import com.meikou.live.MicRules
import com.meikou.live.Pcm
import com.meikou.live.R
import com.meikou.live.StreamController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

// ---------------- 音量標 ----------------

/**
 * 兩條很細的左右聲道音量標：讓人一眼知道「有在收音」。
 * 只在直播、錄影時有數值（那時麥克風才開著）。
 * 預設顯示實際送出去的聲音（麥克風＋影片音樂）：麥克風靜音時，影片有聲音一樣會動。
 */
@Composable
fun AudioMeter(c: StreamController, modifier: Modifier = Modifier, levels: Levels = c.levels, label: String = "送出的音量") {
  val l = remember { mutableFloatStateOf(0f) }
  val r = remember { mutableFloatStateOf(0f) }
  LaunchedEffect(levels) {
    while (true) {
      val lv = levels
      val fresh = levelsFresh(lv.at)
      l.floatValue = meterStep(l.floatValue, if (fresh) Pcm.meter(lv.left) else 0f)
      r.floatValue = meterStep(r.floatValue, if (fresh) Pcm.meter(lv.right) else 0f)
      kotlinx.coroutines.delay(meterDelay(fresh, l.floatValue + r.floatValue))
    }
  }
  Row(
    modifier.height(22.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x66000000)).padding(horizontal = 3.dp, vertical = 3.dp)
      .semantics { contentDescription = label },
    horizontalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    MeterBar(l)
    MeterBar(r)
  }
}

/** 直播、導播機畫面上的兩組音量標：麥克風一組、影片音樂一組；靜音的那組圖示變紅 */
@Composable
fun MicMediaMeters(c: StreamController, modifier: Modifier = Modifier) {
  Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
    Icon(painterResource(if (c.micMuted) R.drawable.ic_mic_off else R.drawable.ic_mic), if (c.micMuted) "麥克風已靜音" else "麥克風",
      tint = if (c.micMuted) C.Red else C.Text, modifier = Modifier.size(14.dp))
    AudioMeter(c, levels = c.micLevels, label = "麥克風音量")
    Icon(painterResource(R.drawable.ic_music), if (c.mediaMuted) "影片、音樂已靜音" else "影片、音樂",
      tint = if (c.mediaMuted) C.Red else C.Text, modifier = Modifier.padding(start = 4.dp).size(14.dp))
    AudioMeter(c, levels = c.mediaLevels, label = "影片、音樂音量")
  }
}

private fun levelsFresh(at: Long) = SystemClock.elapsedRealtime() - at < 400

/** 上升立刻、下降慢慢掉，比較好讀；掉到看不見就歸零，畫面才會停止重畫 */
internal fun meterStep(cur: Float, new: Float): Float = max(new, cur * 0.88f).let { if (it < 0.005f) 0f else it }

/** 有聲音時一秒 25 格；沒在收音、也掉到底了就慢慢看 */
internal fun meterDelay(fresh: Boolean, level: Float) = if (fresh || level > 0f) 40L else 250L

private fun meterColor(v: Float) = when {
  v > 0.93f -> C.Red
  v > 0.78f -> Color(0xFFF2C14E)
  else -> C.Green
}

/** 音量只在「畫」的時候讀，數值變動時只重畫這一小條，不用整排重新排版 */
@Composable
private fun MeterBar(level: FloatState) {
  Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(1.5.dp)).background(Color(0x33FFFFFF)).drawBehind {
    val v = level.floatValue
    val h = size.height * v.coerceIn(0.08f, 1f)
    drawRect(if (v <= 0f) Color(0xFF6B7078) else meterColor(v), topLeft = Offset(0f, size.height - h), size = Size(size.width, h))
  })
}

// ---------------- 直播狀態列 ----------------

/**
 * 照 PRISM 的狀態列：網路＋fps、位元率、電量、觀看人數、收音音量條，右邊 ✕ 可以關掉（控制面板可再打開）。
 * 沒在直播／錄影時顯示「-」。
 */
@Composable
fun StatsBar(c: StreamController, modifier: Modifier = Modifier) {
  if (!c.controls.showStats) return
  val busy = c.isBusy
  val live = c.link != com.meikou.live.LinkState.IDLE
  // 直式手機寬度只有 360–410dp：字和間距縮小，整條約 330dp，不會擠掉右邊的 ✕
  val fs = 11.sp
  val ic = Modifier.size(14.dp)
  val warn = live && c.link == com.meikou.live.LinkState.LIVE && !c.networkOk
  Row(
    modifier.height(30.dp).clip(RoundedCornerShape(15.dp)).background(C.Glass).padding(start = 10.dp, end = 2.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    // 內容比螢幕寬時（字放大、有觀看人數）可以左右滑，右邊的 ✕ 一定留著
    Row(
      Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()),
      verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
    val netIcon = if (c.netType == "cell") R.drawable.ic_cell else R.drawable.ic_wifi
    Icon(painterResource(netIcon), if (c.netType == "cell") "行動網路" else "Wi-Fi",
      tint = if (c.netType == "none") C.Red else C.Text, modifier = ic)
    Text(if (busy && c.fps > 0) "${c.fps}fps" else "-fps", color = C.Text, fontSize = fs, maxLines = 1, softWrap = false)
    Icon(painterResource(R.drawable.ic_signal), null, tint = if (warn) Color(0xFFF2C14E) else C.Text, modifier = ic.padding(start = 2.dp))
    Text(if (live && c.bitrateKbps > 0) "${c.bitrateKbps}kbps" else "-kbps", color = if (warn) Color(0xFFF2C14E) else C.Text,
      fontSize = fs, maxLines = 1, softWrap = false)
    c.battery?.let { b ->
      BatteryIcon(b, c.charging)
      Text("$b%", color = if (b <= 15 && !c.charging) C.Red else C.Text, fontSize = fs, maxLines = 1, softWrap = false)
    }
    c.chat.totalViewers?.let { v ->
      Icon(painterResource(R.drawable.ic_eye), "觀看人數", tint = C.Text, modifier = ic)
      Text("$v", color = C.Text, fontSize = fs, maxLines = 1, softWrap = false)
    }
    Icon(painterResource(if (c.micMuted) R.drawable.ic_mic_off else R.drawable.ic_mic), null,
      tint = if (c.micMuted) C.Red else C.Text, modifier = ic)
    // 麥克風只在錄影／直播時才開，待機時沒有音量可以顯示
    if (busy) HMeter(c) else Text("待機", color = C.Muted, fontSize = fs, maxLines = 1, softWrap = false)
    }
    Box(
      Modifier.size(28.dp).clip(CircleShape).clickable { c.updateControls(c.controls.copy(showStats = false)); c.message = "狀態列已關閉，可在控制面板打開" }
        .semantics { contentDescription = "關閉狀態列" },
      contentAlignment = Alignment.Center,
    ) { Icon(painterResource(R.drawable.ic_close), null, tint = C.Text, modifier = Modifier.size(13.dp)) }
  }
}

@Composable
private fun BatteryIcon(level: Int, charging: Boolean) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(20.dp, 10.dp).border(1.5.dp, C.Text, RoundedCornerShape(3.dp)).padding(2.dp)) {
      Box(Modifier.fillMaxHeight().fillMaxWidth((level / 100f).coerceIn(0.05f, 1f)).clip(RoundedCornerShape(1.dp))
        .background(if (charging) C.Green else if (level <= 15) C.Red else C.Green))
    }
    Box(Modifier.size(2.dp, 5.dp).background(C.Text))
  }
}

/** 橫的麥克風音量條（旁邊是麥克風圖示） */
@Composable
private fun HMeter(c: StreamController) {
  val v = remember { mutableFloatStateOf(0f) }
  LaunchedEffect(Unit) {
    while (true) {
      val lv = c.micLevels
      val fresh = levelsFresh(lv.at)
      v.floatValue = meterStep(v.floatValue, if (fresh) Pcm.meter(max(lv.left, lv.right)) else 0f)
      kotlinx.coroutines.delay(meterDelay(fresh, v.floatValue))
    }
  }
  Box(Modifier.size(36.dp, 5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x55FFFFFF)).drawBehind {
    val x = v.floatValue.coerceIn(0f, 1f)
    if (x > 0f) drawRoundRect(meterColor(x), size = Size(size.width * x, size.height), cornerRadius = CornerRadius(3.dp.toPx()))
  })
}

// ---------------- 圖層快捷列 ----------------

/**
 * 畫面上的圖層快捷列：點一下＝顯示／隱藏，長按＝調整位置、編輯、刪除；＋＝快速新增。
 * 直播中不用打開設定就能換圖層。
 */
@Composable
fun LayerStrip(
  c: StreamController,
  onEditLayer: (String) -> Unit,
  onOpenLayers: (tab: EffectsTab, stickers: Boolean) -> Unit,
  modifier: Modifier = Modifier,
  onOpenWidgets: () -> Unit = {},
) {
  var addMenu by remember { mutableStateOf(false) }
  val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) c.addImageFromUri(uri) }
  val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) c.addMedia(uri, video = true) }
  val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) c.addMedia(uri, video = false) }

  if (!c.stripOpen) {
    // 收起：只留一個小按鈕
    Box(
      modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(C.Glass)
        .clickable { c.stripOpen = true }.semantics { contentDescription = "打開圖層快捷列" },
      contentAlignment = Alignment.Center,
    ) {
      Icon(painterResource(R.drawable.ic_layers), null, tint = C.Text, modifier = Modifier.size(18.dp))
      val n = c.layers.count { it.visible }
      if (n > 0) Box(
        Modifier.align(Alignment.TopEnd).padding(2.dp).size(16.dp).clip(CircleShape).background(C.Green), contentAlignment = Alignment.Center,
      ) { Text("$n", color = C.Bg, fontSize = 9.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
    }
    return
  }

  Row(
    modifier.clip(RoundedCornerShape(14.dp)).background(C.Glass).horizontalScroll(rememberScrollState()).padding(5.dp),
    horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Top,
  ) {
    // 收起
    StripButton(R.drawable.ic_chevron_down, "收起") { c.stripOpen = false }
    // 全部隱藏
    if (c.layers.any { it.visible }) StripButton(R.drawable.ic_hide_all, "清畫面") { c.hideAllLayers() }
    // 長按後左右拖曳＝調整上下層（往左＝往上層）
    val shown = c.layers.reversed()
    val stepPx = with(LocalDensity.current) { 57.dp.toPx() }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragDx by remember { mutableFloatStateOf(0f) }
    val from = shown.indexOfFirst { it.id == dragId }
    val to = if (from < 0) -1 else (from + (dragDx / stepPx).roundToInt()).coerceIn(0, shown.size - 1)
    shown.forEachIndexed { j, l ->
      val shift = when {
        from < 0 || j == from -> 0f
        from < to && j in (from + 1)..to -> -stepPx
        from > to && j in to until from -> stepPx
        else -> 0f
      }
      StripChip(
        c, l, onEditLayer, onOpenLayers,
        dragging = l.id == dragId, dragDx = if (l.id == dragId) dragDx else 0f, shift = shift,
        onDragStart = { dragId = l.id; dragDx = 0f },
        onDrag = { dragDx += it },
        onDragEnd = {
          if (from >= 0 && to != from) {
            // 畫面上是「上層在左」，清單是「下層在前」
            c.moveLayerTo(l.id, shown.size - 1 - to)
          }
          dragId = null; dragDx = 0f
        },
      )
    }
    // 新增
    Box {
      StripButton(R.drawable.ic_plus, "新增") { addMenu = true }
      DropdownMenu(addMenu, { addMenu = false }, containerColor = C.Surface) {
        MenuItem("相簿圖片") { addMenu = false; imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        MenuItem("內建貼圖、國旗、煙火") { addMenu = false; onOpenLayers(EffectsTab.LAYERS, true) }
        MenuItem("姓名標") { addMenu = false; onOpenLayers(EffectsTab.TEXT, false) }
        MenuItem("小工具（標題、時鐘、倒數、記分板…）") { addMenu = false; onOpenWidgets() }
        MenuItem("影片") { addMenu = false; videoPicker.launch(arrayOf("video/*")) }
        MenuItem("音樂") { addMenu = false; musicPicker.launch(arrayOf("audio/*")) }
        MenuItem("Logo") { addMenu = false; c.addLogo() }
        MenuItem("管理全部圖層…") { addMenu = false; onOpenLayers(EffectsTab.LAYERS, false) }
      }
    }
  }
}

@Composable
private fun MenuItem(text: String, onClick: () -> Unit) {
  DropdownMenuItem(text = { Text(text, color = C.Text, fontSize = 14.sp) }, onClick = onClick)
}

@Composable
private fun StripButton(icon: Int, label: String, onClick: () -> Unit) {
  Column(
    Modifier.width(44.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x22FFFFFF)), contentAlignment = Alignment.Center) {
      Icon(painterResource(icon), null, tint = C.Text, modifier = Modifier.size(18.dp))
    }
    Text(label, color = C.Muted, fontSize = 9.sp, lineHeight = 12.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
  }
}


@Composable
private fun StripChip(
  c: StreamController, l: Layer, onEditLayer: (String) -> Unit, onOpenLayers: (EffectsTab, Boolean) -> Unit,
  dragging: Boolean, dragDx: Float, shift: Float,
  onDragStart: () -> Unit, onDrag: (Float) -> Unit, onDragEnd: () -> Unit,
) {
  var menu by remember { mutableStateOf(false) }
  val bmp by produceState<Bitmap?>(null, l.id, l.source, l.text, l.widget) { value = withContext(Dispatchers.IO) { c.thumbnail(l) } }
  val haptic = LocalHapticFeedback.current
  val animShift by animateFloatAsState(shift, label = "shift")
  // 手勢處理只建立一次，裡面要用最新的資料和回呼
  val layerNow by rememberUpdatedState(l)
  val startCb by rememberUpdatedState(onDragStart)
  val dragCb by rememberUpdatedState(onDrag)
  val endCb by rememberUpdatedState(onDragEnd)
  Box(
    Modifier.zIndex(if (dragging) 1f else 0f)
      .graphicsLayer {
        translationX = if (dragging) dragDx else animShift
        val sc = if (dragging) 1.12f else 1f
        scaleX = sc; scaleY = sc
      },
  ) {
    Column(
      // 這裡不要 clip 圓角：長名稱的頭尾會被圓角切掉
      Modifier.width(52.dp)
        .pointerInput(l.id) {
          // 點一下＝顯示／隱藏；長按不動放開＝選單；長按後拖曳＝調整上下層；一開始就滑動＝捲動整排
          awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val result = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
              while (true) {
                val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull "cancel"
                if (!ch.pressed) return@withTimeoutOrNull "tap"
                if ((ch.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull "cancel"
              }
              @Suppress("UNREACHABLE_CODE") "cancel"
            }
            when (result) {
              "tap" -> c.setLayerVisible(layerNow.id, !layerNow.visible)
              null -> {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                startCb()
                var far = 0f
                var total = 0f
                while (true) {
                  val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                  if (!ch.pressed) break
                  val dx = ch.positionChange().x
                  total += dx
                  far = maxOf(far, kotlin.math.abs(total))
                  ch.consume()
                  dragCb(dx)
                }
                if (far < viewConfiguration.touchSlop) menu = true
                endCb()
              }
              else -> Unit
            }
          }
        }
        .semantics { contentDescription = l.name + if (l.visible) "，顯示中，點一下隱藏；長按拖曳可調整上下層" else "，已隱藏，點一下顯示" },
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Box(
        Modifier.size(52.dp, 40.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF2A2E35))
          .border(if (l.visible) 2.dp else 0.dp, if (l.visible) C.Green else Color.Transparent, RoundedCornerShape(10.dp))
          .alpha(if (l.visible) 1f else 0.45f),
        contentAlignment = Alignment.Center,
      ) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize().padding(3.dp), contentScale = ContentScale.Fit)
        else Icon(painterResource(if (l.kind == LayerKind.MUSIC) R.drawable.ic_music else R.drawable.ic_image), null,
          tint = C.Text, modifier = Modifier.size(18.dp))
        if (l.kind.media && l.visible) {
          Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(8.dp).clip(CircleShape).background(C.Red))
        }
      }
      Text(l.name, color = if (l.visible) C.Text else C.Muted, fontSize = 9.sp, lineHeight = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 2.dp).widthIn(max = 52.dp))
    }
    DropdownMenu(menu, { menu = false }, containerColor = C.Surface) {
      MenuItem(if (l.visible) "隱藏" else "顯示") { menu = false; c.setLayerVisible(l.id, !l.visible) }
      if (l.kind.visual) MenuItem("調整位置、大小") { menu = false; onEditLayer(l.id) }
      if (l.kind == LayerKind.TEXT) MenuItem("編輯文字") { menu = false; c.editTextId = l.id; onOpenLayers(EffectsTab.TEXT, false) }
      if (l.kind == LayerKind.WIDGET) MenuItem("編輯內容") { menu = false; c.editWidgetId = l.id; onOpenLayers(EffectsTab.LAYERS, false) }
      if (l.widget != null && com.meikou.live.Widgets.isCounter(l.widget.type)) {
        MenuItem("+1（目前 ${l.widget.scoreA}）") { c.score(l.id, 1, 0) }
        MenuItem("+10") { c.score(l.id, 10, 0) }
        MenuItem("歸零") { menu = false; c.score(l.id, 0, 0, reset = true) }
      }
      if (l.widget != null && com.meikou.live.Widgets.isScore(l.widget.type)) {
        MenuItem("${l.widget.text} +1") { c.score(l.id, 1, 0) }
        MenuItem("${l.widget.sub} +1") { c.score(l.id, 0, 1) }
        MenuItem("比分歸零") { menu = false; c.score(l.id, 0, 0, reset = true) }
      }
      MenuItem("往上一層") { menu = false; c.moveLayer(l.id, up = true) }
      MenuItem("往下一層") { menu = false; c.moveLayer(l.id, up = false) }
      DropdownMenuItem(text = { Text("刪除", color = C.Red, fontSize = 14.sp) }, onClick = { menu = false; c.removeLayer(l.id); c.message = "已刪除「${l.name}」" })
    }
  }
}

// ---------------- 收音來源 ----------------

@Composable
fun MicSheet(c: StreamController, landscape: Boolean, onClose: () -> Unit) {
  val m = c.mics
  SheetFrame(landscape, onClose) {
    SheetHeader("聲音", onClose)
    AudioSwitches(c)
    SectionLabel("收音來源")
    MicOption("自動（有外接麥克風就用外接）", "目前：" + (m.current?.name ?: "手機麥克風"), m.pref == MicRules.AUTO) { m.choose(MicRules.AUTO) }
    m.devices.forEach { d ->
      val tag = when (d.kind) {
        MicKind.USB -> if (d.headset) "USB-C，也能放出聲音（可能是耳機）" else "USB-C 接收器／麥克風"
        MicKind.WIRED -> if (d.headset) "有線耳機的麥克風" else "3.5mm／有線"
        MicKind.BLUETOOTH -> if (d.headset) "藍牙耳機的麥克風（通話音質，不會自動選）" else "藍牙麥克風（通話音質，不會自動選）"
        MicKind.BUILTIN -> "手機內建"
      }
      MicOption(d.name, tag, m.pref == d.key) { m.choose(d.key) }
    }
    m.actual?.let { a ->
      val ok = a == m.current?.name
      Text(if (ok) "系統實際收音：$a" else "系統實際收音：$a，和選的不同", color = if (ok) C.Green else C.Red, fontSize = 13.sp)
    }
    SectionLabel("耳機監聽")
    ToggleLine("聽影片、音樂", c.ears.earName?.let { "已接上「$it」，直播、錄影時聽得到。如果它是藍牙喇叭請關掉，免得被麥克風收進去" } ?: "接上有線或藍牙耳機才會有聲音，喇叭不會出聲", c.controls.monitor) {
      c.updateControls(c.controls.copy(monitor = it))
    }
    if (c.controls.monitor) ToggleLine("也聽自己的聲音", "藍牙耳機會慢一點點，聽起來像回音，建議用有線耳機", c.controls.monitorSelf) {
      c.updateControls(c.controls.copy(monitorSelf = it))
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      Text("送出的總音量", color = C.Muted, fontSize = 13.sp)
      AudioMeter(c)
      Text(if (c.isBusy) "" else "（直播或錄影時才會動）", color = C.Muted, fontSize = 12.sp)
    }
    Text(
      "DJI Mic、RØDE Wireless GO／ME、Hollyland Lark、Insta360 Mic Air 等無線麥克風，把 USB-C 接收器插上手機就會自動切換過去，" +
        "拔掉時自動換回手機麥克風，直播中也可以。iPhone 用的 Lightning 接收器不能用；有些接收器要在它的設定裡切到「手機／USB」模式。",
      color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp,
    )
  }
}

/** 麥克風、影片音樂各自的開關和音量標，互不影響 */
@Composable
fun AudioSwitches(c: StreamController) {
  AudioSwitch(if (c.micMuted) R.drawable.ic_mic_off else R.drawable.ic_mic, "麥克風",
    if (c.micMuted) "已靜音，觀眾聽不到現場說話" else "現場說話會送出去", !c.micMuted, c, c.micLevels, c::toggleMic)
  AudioSwitch(R.drawable.ic_music, "影片、音樂",
    if (c.mediaMuted) "已靜音，觀眾聽不到影片和音樂" else "播放時會送出去，麥克風靜音也一樣", !c.mediaMuted, c, c.mediaLevels, c::toggleMedia)
}

@Composable
private fun AudioSwitch(icon: Int, title: String, desc: String, on: Boolean, c: StreamController, levels: Levels, onToggle: () -> Unit) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Icon(painterResource(icon), null, tint = if (on) C.Text else C.Red, modifier = Modifier.size(22.dp))
    Column(Modifier.weight(1f)) {
      Text(title, color = C.Text, fontSize = 15.sp)
      Text(desc, color = C.Muted, fontSize = 12.sp)
    }
    AudioMeter(c, levels = levels, label = "$title 音量")
    MSwitch(on, { onToggle() })
  }
}

@Composable
private fun MicOption(title: String, desc: String, selected: Boolean, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (selected) C.Surface2 else Color.Transparent)
      .border(if (selected) 2.dp else 1.dp, if (selected) C.Red else C.Border, RoundedCornerShape(14.dp))
      .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(1f)) {
      Text(title, color = C.Text, fontSize = 15.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
      Text(desc, color = C.Muted, fontSize = 12.sp)
    }
    if (selected) Icon(painterResource(R.drawable.ic_check), null, tint = C.Red, modifier = Modifier.size(20.dp))
  }
}
