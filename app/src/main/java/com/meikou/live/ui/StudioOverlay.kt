package com.meikou.live.ui

import androidx.compose.foundation.Image
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meikou.live.R
import com.meikou.live.StreamController

private data class ModeInfo(val pill: String, val status: String, val statusOk: Boolean, val caption: String)

private fun modeInfo(c: StreamController, mode: Mode): ModeInfo {
  val q = c.quality
  val orient = (if (q.portrait) "直式" else "橫式") + if (q.orientation == com.meikou.live.OrientationMode.AUTO) "（自動）" else ""
  return when (mode) {
    Mode.LIVE -> {
      val list = c.enabledDestinations
      val missing = list.firstOrNull { !it.isConfigured }
      ModeInfo(
        pill = when (list.size) {
          0 -> "未選平台"
          1 -> list[0].platform.label
          else -> "${list.size} 個平台"
        } + " · ${q.summary} · $orient",
        status = when {
          list.isEmpty() -> "請先選一個直播平台"
          missing != null -> "${missing.platform.label} 還沒填串流金鑰"
          else -> "準備好了 · " + list.joinToString("、") { it.platform.label }
        },
        statusOk = list.isNotEmpty() && missing == null,
        caption = if (list.size > 1) "點一下同時開始 ${list.size} 個平台的直播" else "點一下開始直播",
      )
    }
    Mode.REC -> ModeInfo(
      pill = "錄影 · ${q.summary} · $orient",
      status = if (c.isRecording) "錄影中 ${formatTime(c.recSeconds)}" else "影片會存到相簿 Movies/Meikou Live Mobile",
      statusOk = true,
      caption = if (c.isRecording) "點一下停止錄影" else "點一下開始錄影",
    )
    Mode.CAM -> {
      val url = c.cameraLink.url
      val link = c.cameraLink
      ModeInfo(
        pill = "SRT · ${link.name}",
        status = when {
          url.isBlank() -> "點下方按鈕搜尋或掃描導播機"
          link.hasTally -> "上次連線：" + link.studioName.ifBlank { link.ctlHost } + " · " + link.name
          else -> "導播機：" + url.removePrefix("srt://").substringBefore('?')
        },
        statusOk = true,
        caption = "把這支手機當成 Meikou Live Studio 的攝影機",
      )
    }
  }
}

@Composable
fun StudioOverlay(
  c: StreamController,
  mode: Mode,
  landscape: Boolean,
  onMode: (Mode) -> Unit,
  onEffects: (EffectsTab) -> Unit,
  onSettings: () -> Unit,
  onCamera: () -> Unit,
  onGallery: () -> Unit,
  onMic: () -> Unit = {},
  strip: @Composable (Modifier) -> Unit = {},
  onPlatforms: () -> Unit = onSettings,
) {
  val info = modeInfo(c, mode)
  val onPill = if (mode == Mode.CAM) onCamera else onPlatforms
  val onBig: () -> Unit = when (mode) {
    Mode.LIVE -> c::startPlatformLive
    Mode.REC -> c::toggleRecord
    Mode.CAM -> onCamera
  }
  val modeLocked = c.isRecording // 錄影中不能切模式

  // 控制面板可以收起來，只留一個小按鈕（直式往下滑、橫式往右滑；點小按鈕或反方向滑叫回來）
  // 上方的設定／平台／翻轉、下方的狀態文字也跟著收，畫面上只剩狀態列
  val collapsed = !c.panelOpen
  var panelH by remember { mutableIntStateOf(0) }
  val safe = WindowInsets.safeDrawing

  if (!landscape) {
    Box(Modifier.fillMaxSize()) {
      Box(Modifier.fillMaxSize().windowInsetsPadding(safe)) {
        // 由上往下排：設定列、狀態列、錄影時間＋工具列。位置由排版決定，字放大也不會疊在一起
        Column(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
          if (!collapsed) Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            GlassIcon(R.drawable.ic_tune, "設定", onSettings)
            SelectorPill(info.pill, onPill, Modifier.weight(1f, fill = false).padding(horizontal = 10.dp))
            GlassIcon(R.drawable.ic_flip, "翻轉鏡頭", c::switchCamera)
          }
          StatsBar(c, Modifier.padding(horizontal = 10.dp))
          Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp), verticalAlignment = Alignment.Top) {
            if (c.isRecording) RecBadge(c, Modifier)
            Spacer(Modifier.weight(1f))
            // 右側工具：細長半透明膠囊（美顏、文字、麥克風），可收成一顆小按鈕；圖層在下方控制面板。
            // 直式高度不夠同時放工具列和對焦條（含放大鏡），所以一次只開一個
            val focusing = c.manualFocusOn && c.focusOpen
            if (c.toolsOpen && !focusing) SlimToolbar(c, null, onEffects, onMic, Modifier)
            else CollapseButton(rotation = 0f, desc = "打開工具列", filled = true) {
              c.toolsOpen = true
              if (focusing) c.focusOpen = false
            }
          }
        }
      }

      // 控制面板上方：變焦（鏡頭）＋圖層快捷列
      val density = androidx.compose.ui.platform.LocalDensity.current
      Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(safe)
          .padding(bottom = if (collapsed) 54.dp else with(density) { panelH.toDp() } + 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        FocusBar(c, false, Modifier.padding(horizontal = 12.dp))
        ZoomChips(c)
        Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) { strip(Modifier) }
      }

      // 下方控制面板：半透明、貼齊螢幕底部，往下滑收起
      AnimatedVisibility(
        !collapsed, Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
      ) {
        Column(
          Modifier.fillMaxWidth()
            .onSizeChanged { panelH = it.height }
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(C.Panel)
            .swipe(vertical = true, towardsPositive = true) { c.panelOpen = false }
            .windowInsetsPadding(safe.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(start = 20.dp, end = 20.dp, bottom = 6.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          Handle(vertical = false) { c.panelOpen = false }
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Image(painterResource(R.drawable.logo_wordmark), "Meikou Live Studio", Modifier.height(15.dp), contentScale = ContentScale.FillHeight)
            if (!c.isRecording) StatusLine(info, Modifier.weight(1f, fill = false).padding(start = 10.dp))
          }
          Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
            Mode.entries.forEach { m -> ModeTab(m, m == mode, enabled = !modeLocked, compact = true) { onMode(m) } }
          }
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            SquareButton(R.drawable.ic_folder, "相簿", onGallery, size = 40)
            BigButton(mode, c.isRecording, onBig, size = 58)
            SquareButton(R.drawable.ic_layers, "疊加圖層", { onEffects(EffectsTab.LAYERS) }, size = 40)
          }
        }
      }
      AnimatedVisibility(
        collapsed, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(safe).padding(bottom = 10.dp),
        enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut(),
      ) {
        ExpandButton(vertical = false, recording = c.isRecording) { c.panelOpen = true }
      }
    }
  } else {
    Box(Modifier.fillMaxSize()) {
      Box(Modifier.fillMaxSize().windowInsetsPadding(safe)) {
        // 左側：細長半透明工具列（只有圖示），不擋畫面
        if (c.toolsOpen) {
          SlimToolbar(c, onSettings, onEffects, onMic, Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 12.dp))
        } else {
          CollapseButton(rotation = -90f, desc = "打開工具列", filled = true,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 12.dp)) { c.toolsOpen = true }
        }
        // 上方置中（以整個畫面為準）：圖層鍵＋平台／畫質＋翻轉；打開圖層快捷列時蓋過平台那一顆
        val endGap = if (collapsed) 40.dp else 100.dp
        // 錄影時間和狀態列排在這一排「下面」：由排版決定位置，系統字放大、圖層很多時也不會蓋到圖層按鈕
        Column(
          Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = 6.dp),
          horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Row(
            Modifier.fillMaxWidth().padding(horizontal = 120.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
          ) {
            Box(Modifier.weight(1f, fill = false)) { strip(Modifier) }
            if (!c.stripOpen && !collapsed) {
              SelectorPill(info.pill, onPill, Modifier.weight(1f, fill = false).padding(top = 4.dp), compact = true)
              GlassIcon(R.drawable.ic_flip, "翻轉鏡頭", c::switchCamera, size = 40.dp)
            }
          }
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (c.isRecording) RecBadge(c, Modifier)
            StatsBar(c)
          }
        }
        // 下方由上往下：對焦條、狀態（太長會變成「…」，不會擠到變焦）和變焦
        Column(
          Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 64.dp, bottom = 12.dp, end = endGap + 8.dp),
          horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FocusBar(c, true)
          Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            if (!c.isRecording && !collapsed) StatusLine(info, Modifier.weight(1f, fill = false).padding(end = 10.dp)
              .clip(RoundedCornerShape(15.dp)).background(C.Glass).padding(horizontal = 12.dp, vertical = 7.dp))
            else Spacer(Modifier.width(1.dp))
            ZoomChips(c)
          }
        }
      }

      // 右側控制面板：半透明、貼齊螢幕右邊，往右滑收起
      AnimatedVisibility(
        !collapsed, Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
        enter = slideInHorizontally { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut(),
      ) {
        Row(
          Modifier.fillMaxHeight()
            .clip(RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)).background(C.Panel)
            .swipe(vertical = false, towardsPositive = true) { c.panelOpen = false }
            .windowInsetsPadding(safe.only(WindowInsetsSides.End + WindowInsetsSides.Vertical)),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Handle(vertical = true) { c.panelOpen = false }
          Column(
            Modifier.width(68.dp).fillMaxHeight().padding(top = 10.dp, bottom = 10.dp, end = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
          ) {
            Image(painterResource(R.drawable.logo_round), "Meikou Live Studio", Modifier.size(26.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Mode.entries.forEach { m -> ModeTab(m, m == mode, enabled = !modeLocked, vertical = true) { onMode(m) } }
            }
            BigButton(mode, c.isRecording, onBig, size = 56)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
              SquareButton(R.drawable.ic_layers, "疊加圖層", { onEffects(EffectsTab.LAYERS) }, size = 36)
              SquareButton(R.drawable.ic_folder, "相簿", onGallery, size = 36)
            }
          }
        }
      }
      AnimatedVisibility(
        collapsed, Modifier.align(Alignment.CenterEnd).windowInsetsPadding(safe.only(WindowInsetsSides.End)),
        enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut(),
      ) {
        ExpandButton(vertical = true, recording = c.isRecording) { c.panelOpen = true }
      }
    }
  }
}

/**
 * 鏡頭變焦按鈕：有小圓點的是實體鏡頭（超廣角／主鏡頭／長焦），沒有的是數位放大。
 * 最後的小字告訴你現在用的是實體鏡頭還是數位變焦。兩指縮放也可以。
 */
@Composable
fun ZoomChips(c: StreamController, modifier: Modifier = Modifier) {
  val stops = c.zoomStops
  if (stops.size < 2) return
  val shown = c.displayZoom
  val active = c.physicalLens?.let { id -> stops.firstOrNull { it.physicalId == id } }
    ?: c.separateLens?.let { id -> stops.firstOrNull { it.cameraId == id } }
    ?: stops.filter { it.cameraId == null && it.physicalId == null }.minByOrNull { kotlin.math.abs(kotlin.math.ln(it.value / shown)) }
  if (!c.zoomOpen) {
    // 收起：只留一顆顯示目前倍率的小按鈕
    Box(
      modifier.size(46.dp, 34.dp).clip(RoundedCornerShape(17.dp)).background(C.Glass)
        .clickable(role = Role.Button) { c.zoomOpen = true }
        .semantics { contentDescription = "目前 ${fmtZoom(shown)} 倍，點一下打開變焦按鈕" },
      contentAlignment = Alignment.Center,
    ) { Text(fmtZoom(shown) + "x", color = Color(0xFFFFD54A), fontSize = 12.sp, fontWeight = FontWeight.Bold) }
    return
  }
  Row(
    modifier.clip(RoundedCornerShape(18.dp)).background(C.Glass).padding(3.dp),
    horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically,
  ) {
    stops.forEach { z ->
      val on = z == active
      val label = if (on) fmtZoom(shown) + "x" else fmtZoom(z.value)
      Box(
        Modifier.size(if (on) 46.dp else 34.dp, 34.dp).clip(RoundedCornerShape(17.dp))
          .background(if (on) Color(0x33FFFFFF) else Color.Transparent)
          .clickable(role = Role.Button) { c.selectZoomStop(z) }
          .semantics { contentDescription = "變焦 ${fmtZoom(z.value)} 倍，" + if (z.physical) "實體${z.label}" else "數位放大" },
        contentAlignment = Alignment.Center,
      ) {
        Text(label, color = if (on) Color(0xFFFFD54A) else C.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        if (z.physical) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp).size(3.dp).clip(CircleShape).background(C.Text))
      }
    }
    Text(c.lensLabel, color = C.Muted, fontSize = 10.sp, maxLines = 1, softWrap = false,
      modifier = Modifier.padding(start = 4.dp, end = 2.dp))
    // 收起
    Box(
      Modifier.size(30.dp).clip(CircleShape).clickable(role = Role.Button) { c.zoomOpen = false }
        .semantics { contentDescription = "收起變焦按鈕" },
      contentAlignment = Alignment.Center,
    ) { Icon(painterResource(R.drawable.ic_chevron_down), null, tint = C.Muted, modifier = Modifier.size(16.dp).rotate(90f)) }
  }
}

private fun fmtZoom(z: Float): String {
  val r = kotlin.math.round(z * 10f) / 10f
  return if (r % 1f == 0f) r.toInt().toString() else r.toString()
}

/** 面板上方（直式）或左邊（橫式）的小把手：點一下或拖動都會收起 */
@Composable
internal fun Handle(vertical: Boolean, onClick: () -> Unit) {
  Box(
    Modifier.clickable(role = Role.Button, onClick = onClick)
      .semantics { contentDescription = "收起控制列" }
      .padding(if (vertical) PaddingValues(horizontal = 11.dp, vertical = 24.dp) else PaddingValues(horizontal = 28.dp, vertical = 11.dp)),
    contentAlignment = Alignment.Center,
  ) {
    Box(
      Modifier.size(if (vertical) 4.dp else 36.dp, if (vertical) 36.dp else 4.dp)
        .clip(CircleShape).background(Color(0x73FFFFFF)),
    )
  }
}

/** 收起後留下的小按鈕；錄影中加一個紅點提醒 */
@Composable
internal fun ExpandButton(vertical: Boolean, recording: Boolean, onClick: () -> Unit) {
  val shape = if (vertical) RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp) else RoundedCornerShape(16.dp)
  Box(
    Modifier.size(if (vertical) 34.dp else 60.dp, if (vertical) 60.dp else 32.dp)
      .clip(shape).background(C.Panel)
      .swipe(vertical = !vertical, towardsPositive = false, onSwipe = onClick)
      .clickable(role = Role.Button, onClick = onClick)
      .semantics { contentDescription = "打開控制列" },
    contentAlignment = Alignment.Center,
  ) {
    // ic_chevron_down 轉 180° 朝上（直式）、轉 90° 朝左（橫式）
    Icon(
      painterResource(R.drawable.ic_chevron_down), null, tint = C.Text,
      modifier = Modifier.size(20.dp).rotate(if (vertical) 90f else 180f),
    )
    if (recording) {
      Box(
        Modifier.align(if (vertical) Alignment.TopCenter else Alignment.CenterStart)
          .padding(if (vertical) PaddingValues(top = 8.dp) else PaddingValues(start = 9.dp))
          .size(7.dp).clip(CircleShape).background(C.Red),
      )
    }
  }
}

/** 滑動手勢：超過 36dp 就觸發。towardsPositive = 往下（直）／往右（橫） */
internal fun Modifier.swipe(vertical: Boolean, towardsPositive: Boolean, onSwipe: () -> Unit): Modifier =
  pointerInput(vertical, towardsPositive) {
    val threshold = 36.dp.toPx()
    val sign = if (towardsPositive) 1f else -1f
    var total = 0f
    if (vertical) {
      detectVerticalDragGestures(
        onDragStart = { total = 0f },
        onDragEnd = { if (total * sign > threshold) onSwipe() },
      ) { change, dy -> total += dy; change.consume() }
    } else {
      detectHorizontalDragGestures(
        onDragStart = { total = 0f },
        onDragEnd = { if (total * sign > threshold) onSwipe() },
      ) { change, dx -> total += dx; change.consume() }
    }
  }

/** 收起／打開工具列的小按鈕；filled＝收起後留下的那顆 */
@Composable
private fun CollapseButton(rotation: Float, desc: String, filled: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
  Box(
    modifier.size(if (filled) 42.dp else 34.dp).clip(CircleShape).background(if (filled) Color(0x8C0E0F12) else Color(0x400E0F12))
      .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = desc },
    contentAlignment = Alignment.Center,
  ) { Icon(painterResource(R.drawable.ic_chevron_down), null, tint = C.Text, modifier = Modifier.size(18.dp).rotate(rotation)) }
}

/** 橫式用：一條細長半透明膠囊，按鈕沒有各自的底色 */
@Composable
private fun SlimToolbar(c: StreamController, onSettings: (() -> Unit)?, onEffects: (EffectsTab) -> Unit, onMic: () -> Unit, modifier: Modifier) {
  Column(
    modifier.width(42.dp).clip(RoundedCornerShape(21.dp)).background(Color(0x520E0F12)).padding(vertical = 3.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    if (onSettings != null) SlimButton(R.drawable.ic_tune, "設定", onClick = onSettings)
    SlimButton(R.drawable.ic_sparkle, "美顏") { onEffects(EffectsTab.BEAUTY) }
    SlimButton(R.drawable.ic_text, "文字") { onEffects(EffectsTab.TEXT) }
    SlimButton(
      if (c.micMuted) R.drawable.ic_mic_off else R.drawable.ic_mic,
      if (c.micMuted) "已靜音，點一下開啟麥克風" else "麥克風",
      tint = if (c.micMuted) C.Red else C.Text,
      onLongClick = onMic,
      onClick = c::toggleMic,
    )
    // 收起
    Box(
      Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button) { c.toolsOpen = false }
        .semantics { contentDescription = "收起工具列" },
      contentAlignment = Alignment.Center,
    ) { Icon(painterResource(R.drawable.ic_chevron_down), null, tint = C.Muted, modifier = Modifier.size(16.dp).rotate(180f)) }
  }
}

@Composable
private fun SlimButton(icon: Int, desc: String, tint: Color = C.Text, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
  Box(
    Modifier.size(40.dp).clip(CircleShape).combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
      .semantics { contentDescription = desc },
    contentAlignment = Alignment.Center,
  ) { Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(19.dp)) }
}

@Composable
private fun SelectorPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
  Row(
    modifier.height(if (compact) 32.dp else 40.dp).clip(RoundedCornerShape(20.dp)).background(C.Glass)
      .clickable(role = Role.Button, onClick = onClick).padding(horizontal = if (compact) 11.dp else 14.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    Text(text, color = C.Text, fontSize = if (compact) 12.sp else 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
      overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
    Icon(painterResource(R.drawable.ic_chevron_down), null, tint = C.Text, modifier = Modifier.size(if (compact) 14.dp else 16.dp))
  }
}

@Composable
private fun StatusLine(info: ModeInfo, modifier: Modifier = Modifier) {
  Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    Box(Modifier.size(7.dp).clip(CircleShape).background(if (info.statusOk) C.Green else Color(0xFFF2A33A)))
    Text(info.status, color = C.Muted, fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
  }
}

@Composable
private fun ModeTab(m: Mode, selected: Boolean, enabled: Boolean, vertical: Boolean = false, compact: Boolean = false, onClick: () -> Unit) {
  val accent = if (m == Mode.CAM) C.Blue else C.Red
  Box(
    Modifier.heightIn(min = if (vertical || compact) 30.dp else 38.dp)
      .clickable(enabled = enabled || selected, role = Role.Tab, onClick = onClick)
      .padding(horizontal = if (vertical) 1.dp else 4.dp),
    contentAlignment = Alignment.Center,
  ) {
    if (vertical) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(if (selected) accent else Color.Transparent))
        Text(m.label, color = if (selected) C.Text else C.Dim, fontSize = 12.sp, maxLines = 1, softWrap = false,
          fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
      }
    } else {
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(m.label, color = if (selected) C.Text else C.Dim, fontSize = if (compact) 13.sp else 15.sp,
          fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
        Box(Modifier.padding(top = if (compact) 2.dp else 4.dp).width(24.dp).height(2.dp).background(if (selected) accent else Color.Transparent))
      }
    }
  }
}

@Composable
private fun BigButton(mode: Mode, recording: Boolean, onClick: () -> Unit, size: Int = 80) {
  val desc = when (mode) {
    Mode.LIVE -> "開始直播"; Mode.REC -> if (recording) "停止錄影" else "開始錄影"; Mode.CAM -> "連線導播機"
  }
  Box(
    Modifier.size(size.dp).clip(CircleShape).border(4.dp, C.Text, CircleShape)
      .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = desc },
    contentAlignment = Alignment.Center,
  ) {
    val inner = (size - 16).dp
    when (mode) {
      Mode.LIVE -> Box(Modifier.size(inner).clip(CircleShape).background(C.Red), contentAlignment = Alignment.Center) {
        Text("LIVE", color = Color.White, fontSize = if (size < 64) 12.sp else 14.sp, fontWeight = FontWeight.Bold)
      }
      Mode.REC -> if (recording) {
        Box(Modifier.size((size * 0.38f).dp).clip(RoundedCornerShape(6.dp)).background(C.Red))
      } else {
        Box(Modifier.size((size - 20).dp).clip(CircleShape).background(C.Red))
      }
      Mode.CAM -> Box(Modifier.size(inner).clip(CircleShape).background(C.Blue), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_broadcast), null, tint = Color.White, modifier = Modifier.size(if (size < 64) 22.dp else 28.dp))
      }
    }
  }
}

@Composable
private fun SquareButton(icon: Int, desc: String, onClick: () -> Unit, size: Int = 52) {
  Box(
    Modifier.size(size.dp).clip(RoundedCornerShape(14.dp)).background(C.PanelButton)
      .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = desc },
    contentAlignment = Alignment.Center,
  ) { Icon(painterResource(icon), null, tint = C.Text, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun RecBadge(c: StreamController, modifier: Modifier) {
  // 音量看上方狀態列；這裡只顯示錄影時間（直式在左上角，橫式在狀態列左邊）
  RecPill(c.recSeconds, modifier)
}

@Composable
private fun RecPill(seconds: Long, modifier: Modifier) {
  Row(
    modifier.height(22.dp).clip(RoundedCornerShape(11.dp)).background(C.Glass).padding(horizontal = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    Box(Modifier.size(6.dp).clip(CircleShape).background(C.Red))
    Text("REC ${formatTime(seconds)}", color = C.Text, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
  }
}
