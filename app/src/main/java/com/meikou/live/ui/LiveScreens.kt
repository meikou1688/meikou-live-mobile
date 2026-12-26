package com.meikou.live.ui

import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.FlowRow
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.meikou.live.BuiltinTailscale
import com.meikou.live.CameraLink
import com.meikou.live.ChatMessage
import com.meikou.live.ChatSource
import com.meikou.live.LinkState
import com.meikou.live.R
import com.meikou.live.SlotState
import com.meikou.live.SlotStatus
import com.meikou.live.StreamController
import com.meikou.live.LossRateController
import com.meikou.live.StudioCam
import com.meikou.live.StudioInfo
import com.meikou.live.StudioLink
import com.meikou.live.TallyState
import com.meikou.live.Target
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Amber = Color(0xFFF2A33A)

// ---------------- 直播中 ----------------

@Composable
fun LiveOverlay(
  c: StreamController, landscape: Boolean, onEffects: (EffectsTab) -> Unit, onEnd: () -> Unit,
  onMic: () -> Unit = {}, strip: @Composable (Modifier) -> Unit = {}, onControls: () -> Unit = {},
  onDim: () -> Unit = {},
) {
  val hasChat = c.chatConfig.show && (c.chat.messages.isNotEmpty() || c.chat.status.isNotEmpty())
  // 一直都在的只有時間和狀態列；音量、平台、留言都可以收起來
  val header: @Composable () -> Unit = {
    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
      itemVerticalAlignment = Alignment.CenterVertically,
    ) {
      LiveBadge(c.liveSeconds, c.link == LinkState.RETRYING, c.link == LinkState.CONNECTING, open = c.infoOpen) { c.infoOpen = !c.infoOpen }
      if (hasChat) FoldPill("留言", c.chatOpen) { c.chatOpen = !c.chatOpen }
      StatsBar(c)
      Row(
        Modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        // 有問題的平台排最前面，收起時也留著，斷線一定看得到
        c.slots.values.forEach { if (it.state != SlotState.LIVE) SlotPill(it) }
        if (c.infoOpen) {
          GlassIcon(R.drawable.ic_moon, "螢幕變暗省電", onDim, size = 34.dp)
          MicMediaMeters(c)
          if (!c.controls.showStats) ViewersPill(c)
        }
        if (c.infoOpen) c.slots.values.forEach { if (it.state == SlotState.LIVE) SlotPill(it) }
        if (!c.controls.showStats && (c.infoOpen || !c.networkOk)) NetworkPill(c)
      }
    }
  }
  val showChat = hasChat && c.chatOpen

  if (!landscape) {
    Column(Modifier.fillMaxSize()) {
      Box(Modifier.padding(start = 10.dp, top = 10.dp, end = 10.dp, bottom = 8.dp)) { header() }
      // 只用時間、狀態列以下的空間；留言用剩下的高度，放不下時留最新的，不會往上疊到其他東西
      Column(
        Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
      ) {
        if (showChat) ChatPanel(c, Modifier.weight(1f).padding(start = 10.dp, end = 64.dp).fillMaxWidth())
        FocusBar(c, false, Modifier.padding(horizontal = 10.dp))
        ZoomChips(c)
        Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) { strip(Modifier) }
        if (c.panelOpen) Column(
          Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(C.Panel)
            .swipe(vertical = true, towardsPositive = true) { c.panelOpen = false }
            .padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Handle(vertical = false) { c.panelOpen = false }
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            LiveTools(c, onEffects, onMic = onMic, onControls = onControls)
            EndButton(onEnd, Modifier.padding(top = 1.dp))
          }
        } else Box(Modifier.padding(bottom = 10.dp)) { ExpandButton(vertical = false, recording = false) { c.panelOpen = true } }
      }
    }
  } else {
    BoxWithConstraints(Modifier.fillMaxSize()) {
      // 右側六個按鈕：放不下文字時只顯示圖示，面板也跟著變窄
      val labels = maxHeight >= labeledColumnHeight(6, 6.dp, extra = 24.dp)
      val panelW = if (!c.panelOpen) 34.dp else if (labels) 92.dp else 78.dp
      Column(Modifier.fillMaxSize().padding(end = panelW)) {
        Box(Modifier.padding(start = 12.dp, top = 10.dp, end = 8.dp, bottom = 6.dp)) { header() }
        // 只用時間、狀態列以下的空間，由上往下：留言（放不下時留最新的）、對焦條、圖層快捷列＋變焦
        Column(
          Modifier.weight(1f).fillMaxWidth().padding(start = 12.dp, end = 8.dp, bottom = 10.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
        ) {
          if (showChat) ChatPanel(c, Modifier.weight(1f).widthIn(max = 340.dp))
          FocusBar(c, true)
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { strip(Modifier) }
            ZoomChips(c)
          }
        }
      }
      if (c.panelOpen) Row(
        Modifier.align(Alignment.CenterEnd).width(panelW).fillMaxHeight()
          .clip(RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)).background(C.Panel)
          .swipe(vertical = false, towardsPositive = true) { c.panelOpen = false },
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Handle(vertical = true) { c.panelOpen = false }
        Column(
          Modifier.weight(1f).fillMaxHeight().padding(top = 8.dp, bottom = 8.dp, end = 6.dp),
          horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly,
        ) {
          LiveTools(c, onEffects, labels, onMic, onControls)
          LabeledIcon(R.drawable.ic_stop, "結束", onEnd, bg = C.Red, tint = Color.White, showLabel = labels)
        }
      } else Box(Modifier.align(Alignment.CenterEnd)) { ExpandButton(vertical = true, recording = false) { c.panelOpen = true } }
    }
  }
}

/** 留言等資訊的開關：箭頭朝上＝打開中，點一下收起 */
@Composable
private fun FoldPill(text: String, open: Boolean, onClick: () -> Unit) {
  Row(
    Modifier.height(34.dp).clip(RoundedCornerShape(17.dp)).background(C.Glass).clickable(role = Role.Button, onClick = onClick)
      .semantics { contentDescription = if (open) "收起$text" else "打開$text" }.padding(horizontal = 10.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Text(text, color = if (open) C.Text else C.Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    Icon(painterResource(R.drawable.ic_chevron_down), null, tint = C.Text, modifier = Modifier.size(14.dp).rotate(if (open) 180f else 0f))
  }
}

@Composable
private fun ViewersPill(c: StreamController) {
  val total = c.chat.totalViewers ?: return
  val detail = if (c.chat.viewers.size > 1) {
    "  " + c.chat.viewers.entries.joinToString(" · ") { "${it.key.short} ${it.value}" }
  } else ""
  Pill("$total$detail", icon = R.drawable.ic_eye)
}

@Composable
private fun SlotPill(s: SlotStatus) {
  val (dot, suffix) = when (s.state) {
    SlotState.LIVE -> C.Red to ""
    SlotState.CONNECTING -> C.Border to " 連線中"
    SlotState.RETRYING -> Amber to " 重連中"
    SlotState.FAILED -> Color(0xFF6B7078) to " 失敗"
  }
  Pill(s.label + suffix, dot = dot, color = if (s.state == SlotState.FAILED) C.Muted else C.Text)
}

/** 靠下排，從最新的往上放；放不下的整則不顯示，不會露出半則 */
@Composable
private fun ChatPanel(c: StreamController, modifier: Modifier) {
  val problems = c.chat.status.filterValues { it != "已連上留言" }
  Layout(
    modifier = modifier,
    content = {
      problems.forEach { (src, text) ->
        Text(
          "${src.short} · $text", color = C.Muted, fontSize = 11.sp, maxLines = 2,
          modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x990E0F12)).padding(horizontal = 10.dp, vertical = 4.dp),
        )
      }
      c.chat.messages.takeLast(6).forEach { ChatBubble(it) }
    },
  ) { items, limits ->
    val gap = 5.dp.roundToPx()
    val all = items.map { it.measure(Constraints(maxWidth = limits.maxWidth)) }
    layout(limits.maxWidth, limits.maxHeight) {
      var y = limits.maxHeight
      for (p in all.asReversed()) {
        if (y - p.height < 0) break
        p.placeRelative(0, y - p.height)
        y -= p.height + gap
      }
    }
  }
}

@Composable
private fun ChatBubble(m: ChatMessage) {
  Row(
    Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0x9E0E0F12)).padding(horizontal = 10.dp, vertical = 6.dp),
    verticalAlignment = Alignment.Top,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Box(
      Modifier.padding(top = 2.dp).clip(RoundedCornerShape(4.dp))
        .background(if (m.source == ChatSource.YOUTUBE) C.Red else C.Blue).padding(horizontal = 4.dp, vertical = 1.dp),
    ) { Text(m.source.short, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold) }
    Text(
      buildString { append(m.author); append("　"); append(m.text) },
      color = C.Text, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
private fun LiveTools(c: StreamController, onEffects: (EffectsTab) -> Unit, labels: Boolean = true, onMic: () -> Unit = {}, onControls: () -> Unit = {}) {
  LabeledIcon(
    if (c.micMuted) R.drawable.ic_mic_off else R.drawable.ic_mic,
    if (c.micMuted) "已靜音" else "麥克風", c::toggleMic,
    bg = if (c.micMuted) C.Red else C.Surface2, showLabel = labels, onLongClick = onMic,
  )
  LabeledIcon(R.drawable.ic_flip, "翻轉", c::switchCamera, bg = C.Surface2, showLabel = labels)
  LabeledIcon(R.drawable.ic_sparkle, "美顏", { onEffects(EffectsTab.BEAUTY) }, bg = C.Surface2, showLabel = labels)
  LabeledIcon(R.drawable.ic_layers, "圖層", { onEffects(EffectsTab.LAYERS) }, bg = C.Surface2, showLabel = labels)
  LabeledIcon(R.drawable.ic_tune, "控制", onControls, bg = C.Surface2, showLabel = labels)
}

@Composable
private fun EndButton(onEnd: () -> Unit, modifier: Modifier = Modifier) {
  Box(
    modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(C.Red)
      .clickable(role = Role.Button, onClick = onEnd).padding(horizontal = 14.dp),
    contentAlignment = Alignment.Center,
  ) { Text("結束", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
}

@Composable
private fun NetworkPill(c: StreamController) {
  val mbps = c.bitrateKbps / 1000f
  val text = when {
    c.link != LinkState.LIVE -> "等待連線"
    c.networkOk -> "網路良好 · %.1f Mbps".format(mbps)
    else -> "網路不穩 · %.1f Mbps".format(mbps)
  } + (c.linkHealth?.let { h -> " · 掉包 %.1f%% · %d ms".format(h.lossPercent, h.rttMs) + (h.path?.let { " · $it" } ?: "") } ?: "")
  Pill(text, icon = R.drawable.ic_signal, color = if (c.networkOk || c.link != LinkState.LIVE) C.Text else Amber)
}

// ---------------- 導播機攝影機（連線中） ----------------

@Composable
fun CameraLiveOverlay(c: StreamController, landscape: Boolean, onSettings: () -> Unit, onDim: () -> Unit) {
  val tally = c.studio.tally
  val tallyColor = when (tally) {
    TallyState.PROGRAM -> C.Red
    TallyState.PREVIEW -> C.Green
    else -> null
  }
  Box(Modifier.fillMaxSize()) {
    // Tally：播出紅框、預覽綠框
    if (tallyColor != null) Box(Modifier.fillMaxSize().border(8.dp, tallyColor))

    // 直式寬度放不下一整排：音量標換到第二行。名稱和 Tally 一直都在
    FlowRow(
      Modifier.align(Alignment.TopCenter).padding(start = 12.dp, end = 12.dp, top = 14.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(6.dp),
      itemVerticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
        Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(C.Glass).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
      ) { Text(c.cameraLink.name, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
      if (c.cameraLink.hasTally) TallyBadge(c)
      if (c.panelOpen) MicMediaMeters(c)
    }

    val linkText = when (c.link) {
      LinkState.CONNECTING -> "正在連線導播機…"
      LinkState.RETRYING -> "連線中斷，重新連線中…"
      else -> "已連線 · ${c.quality.summary} · %.1f Mbps".format(c.bitrateKbps / 1000f)
    }
    val linkOk = c.link == LinkState.LIVE
    // 4G／5G：掉包、延遲、直連或經中繼一直顯示在畫面上，出問題截圖就看得到
    val health = c.linkHealth?.takeIf { linkOk }
    val info: @Composable () -> Unit = {
      Row(
        Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xB80E0F12))
          .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(if (linkOk) C.Green else Amber))
        Column {
          Text(linkText, color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
          health?.let { h ->
            Text(
              h.short, fontSize = 11.sp, maxLines = 1,
              color = if (h.lossPercent >= LossRateController.BAD_LOSS) Amber else C.Muted,
            )
          }
        }
      }
    }
    val buttons: @Composable () -> Unit = {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
          Modifier.weight(1f, fill = false).height(44.dp).clip(RoundedCornerShape(22.dp))
            .background(if (c.aeAfLocked) C.Blue else Color(0xB80E0F12))
            .clickable(role = Role.Switch, onClick = c::toggleAeAfLock)
            .semantics { contentDescription = "鎖定對焦與曝光" }
            .padding(horizontal = 14.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(painterResource(R.drawable.ic_focus_lock), null, tint = Color.White, modifier = Modifier.size(18.dp))
          Text(if (c.aeAfLocked) "已鎖定" else "鎖定", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // 連導播機時沒有控制面板，在這裡切換手動對焦
        if (c.camInfo.minFocus > 0f) Box(
          Modifier.size(44.dp).clip(CircleShape).background(if (c.manualFocusOn) C.Green else Color(0xB80E0F12))
            .clickable(role = Role.Switch) { c.setManualFocus(!c.controls.manualFocus) }
            .semantics { contentDescription = if (c.manualFocusOn) "手動對焦中，點一下回到自動" else "自動對焦中，點一下改手動" },
          contentAlignment = Alignment.Center,
        ) { Text(if (c.manualFocusOn) "MF" else "AF", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
        GlassIcon(R.drawable.ic_moon, "螢幕變暗省電", onDim, bg = Color(0xB80E0F12))
        GlassIcon(R.drawable.ic_tune, "連線設定", onSettings, bg = Color(0xB80E0F12))
        Box(
          Modifier.size(36.dp).clip(CircleShape).background(Color(0xB80E0F12)).clickable(role = Role.Button) { c.panelOpen = false }
            .semantics { contentDescription = "收起控制列" },
          contentAlignment = Alignment.Center,
        ) { Icon(painterResource(R.drawable.ic_chevron_down), null, tint = C.Text, modifier = Modifier.size(16.dp)) }
      }
    }
    // 收起時只留小按鈕；連線有問題時狀態還是會出現
    val showInfo = c.panelOpen || !linkOk || (health?.lossPercent ?: 0f) >= LossRateController.BAD_LOSS
    Column(
      Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
      horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      FocusBar(c, landscape)
      if (!c.panelOpen) {
        if (showInfo) info()
        ExpandButton(vertical = false, recording = false) { c.panelOpen = true }
      } else if (landscape) Row(
        Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Box(Modifier.weight(1f).padding(end = 12.dp)) { info() } // 太長時縮短文字，不會疊到右邊按鈕
        buttons()
      } else { info(); buttons() }
    }
  }
}

@Composable
private fun TallyBadge(c: StreamController) {
  val (bg, text) = when {
    !c.studio.tallyConnected -> Color(0xB80E0F12) to "Tally 未連線"
    c.studio.tally == TallyState.PROGRAM -> C.Red to "播出中 PGM"
    c.studio.tally == TallyState.PREVIEW -> Color(0xFF1E8C55) to "預覽中 PVW"
    else -> Color(0xB80E0F12) to "待命"
  }
  Row(
    Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(bg).padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Box(Modifier.size(7.dp).clip(CircleShape).background(Color.White))
    Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
  }
}

// ---------------- 共用：面板框 ----------------

/** 直式從下方滑出、橫式從右側滑出的面板；最多佔畫面六成（直式）或一半（橫式），調整時還看得到直播畫面 */
@Composable
fun SheetFrame(
  landscape: Boolean,
  onClose: () -> Unit,
  content: @Composable ColumnScope.() -> Unit,
) {
  BoxWithConstraints(
    Modifier.fillMaxSize()
      .background(Color(0x33000000))
      .clickable(remember { MutableInteractionSource() }, null, onClick = onClose),
  ) {
    val shape = if (landscape) RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)
                else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val frame = if (landscape) Modifier.align(Alignment.CenterEnd).width(min(340.dp, maxWidth * 0.5f)).fillMaxHeight()
                else Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = maxHeight * 0.62f)
    Column(
      frame.clip(shape).background(C.Bg)
        .clickable(remember { MutableInteractionSource() }, null) {}
        .windowInsetsPadding(
          // 只避開面板真的碰到的那幾邊（橫式的瀏海在左邊、直式的在上面，和面板無關）
          WindowInsets.safeDrawing.only(if (landscape) WindowInsetsSides.End + WindowInsetsSides.Vertical else WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
        ).imePadding()
        .verticalScroll(rememberScrollState())
        .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      if (!landscape) {
        Box(Modifier.align(Alignment.CenterHorizontally).width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(C.Border))
      }
      content()
    }
  }
}

@Composable
fun SheetHeader(title: String, onClose: () -> Unit) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(title, color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
    GlassIcon(R.drawable.ic_close, "關閉", onClose, bg = C.Surface2, size = 40.dp)
  }
}

// ---------------- 掃 QR Code 後選鏡頭代號 ----------------

@Composable
fun CamPicker(studio: StudioInfo, scannedId: String, onPick: (StudioCam) -> Unit, onCancel: () -> Unit) {
  Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Surface).padding(horizontal = 14.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Text("選擇鏡頭代號", color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    Text("${studio.name} 有 ${studio.cams.size} 個手機攝影機，要當哪一個？", color = C.Muted, fontSize = 13.sp, lineHeight = 19.sp)
    studio.cams.forEach { cam ->
      val scanned = cam.id == scannedId
      Row(
        Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(12.dp))
          .background(if (scanned) C.Blue.copy(alpha = 0.15f) else Color.Transparent)
          .clickable(role = Role.Button) { onPick(cam) }.padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Icon(painterResource(R.drawable.ic_broadcast), null, tint = C.Text, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
          Text(cam.name, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
          Text(
            when {
              cam.busy -> "已有其他手機連著"
              scanned -> "剛剛掃的 QR Code"
              else -> "空著，可以用"
            },
            color = if (cam.busy) Amber else C.Muted, fontSize = 12.sp,
          )
        }
        Text("用這個", color = C.Blue, fontSize = 14.sp, fontWeight = FontWeight.Bold)
      }
    }
    Text(
      "取消", color = C.Muted, fontSize = 13.sp,
      modifier = Modifier.clickable(role = Role.Button, onClick = onCancel).padding(vertical = 6.dp),
    )
  }
}

// ---------------- 導播機連線設定 ----------------

@Composable
fun CameraLinkSheet(c: StreamController, landscape: Boolean, onClose: () -> Unit, onEnd: () -> Unit) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var manual by remember { mutableStateOf(false) }
  var url by remember { mutableStateOf(if (c.cameraLink.hasTally) "" else c.cameraLink.url) }
  var name by remember { mutableStateOf(c.cameraLink.name) }
  var pass by remember { mutableStateOf(if (c.cameraLink.hasTally) "" else c.cameraLink.passphrase) }
  var busy by remember { mutableStateOf<String?>(null) }
  // 掃完 QR Code：導播機有好幾台手機攝影機時讓使用者選鏡頭代號（second = QR Code 上那台的 id）
  var pick by remember { mutableStateOf<Pair<StudioInfo, String>?>(null) }
  val connected = c.link != LinkState.IDLE && c.target == Target.CAMERA

  // 面板打開、還沒連線時持續搜尋區網裡的導播機
  DisposableEffect(connected) {
    if (!connected) c.studio.startDiscovery()
    onDispose { c.studio.stopDiscovery() }
  }

  fun connect(link: CameraLink) {
    c.updateCameraLink(link)
    c.startCameraLink()
    if (c.link != LinkState.IDLE) onClose()
  }

  fun connectStudio(studio: StudioInfo, cam: StudioCam) = connect(
    CameraLink(
      url = "srt://${studio.host}:${cam.port}", name = cam.name,
      ctlHost = studio.host, ctlPort = studio.ctl, camId = cam.id, studioName = studio.name, passphrase = cam.key,
    ),
  )

  fun scanQr() {
    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    GmsBarcodeScanning.getClient(context, options).startScan()
      .addOnSuccessListener { code ->
        val qr = StudioLink.parseQr(code.rawValue.orEmpty())
        if (qr == null) {
          c.message = "這不是 Meikou Live Studio 的 QR Code"
          return@addOnSuccessListener
        }
        busy = if (qr.hosts.size > 1) "正在連線導播機…（同時試 ${qr.hosts.size} 個位址）" else "正在連線導播機…"
        c.studio.lastDiagnosis = null
        scope.launch {
          val probes = withContext(Dispatchers.IO) { StudioLink.probeHosts(qr.hosts, qr.ctl) }
          val d = StudioLink.diagnose(probes)
          busy = null
          val host = d.host ?: d.fallback
          if (d.host == null) c.studio.lastDiagnosis = d
          if (host == null) {
            c.message = "連不到導播機，原因在面板裡"
          } else if (d.host == null) {
            c.message = "Tally 連不上，先直接傳送畫面到 $host 試試"
            connect(CameraLink("srt://$host:${qr.port}", qr.name, host, qr.ctl, qr.id, "", qr.key))
          } else {
            // 問導播機有哪些鏡頭可以選；舊版導播機不支援就直接用 QR Code 上那台
            busy = "正在讀取鏡頭代號…"
            val info = withContext(Dispatchers.IO) { StudioLink.queryCams(host, qr.ctl, qr.id, qr.key) }
            busy = null
            if (info != null && info.cams.size > 1 && info.cams.any { it.id == qr.id }) {
              pick = info to qr.id
            } else {
              connect(CameraLink("srt://$host:${qr.port}", qr.name, host, qr.ctl, qr.id, info?.name.orEmpty(), qr.key))
            }
          }
        }
      }
      .addOnFailureListener { e ->
        c.message = "無法開啟掃描器：${e.message ?: "需要 Google Play 服務"}"
      }
  }

  SheetFrame(landscape, onClose) {
    SheetHeader("導播機攝影機模式", onClose)

    if (connected) {
      Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Surface).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(C.Blue), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_broadcast), null, tint = Color.White, modifier = Modifier.size(22.dp))
          }
          Column(Modifier.weight(1f)) {
            val live = c.link == LinkState.LIVE
            Text(if (live) "已連線" else "連線中…", color = if (live) C.Green else Amber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(
              listOf(c.cameraLink.studioName.ifBlank { "Meikou Live Studio" }, c.cameraLink.name).joinToString(" · "),
              color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
            )
          }
        }
        Text(
          when {
            !c.cameraLink.hasTally -> "手動連線，沒有 Tally 燈號"
            !c.studio.tallyConnected -> "Tally 連線中…"
            else -> "Tally：" + when (c.studio.tally) {
              TallyState.PROGRAM -> "播出中（紅框）"
              TallyState.PREVIEW -> "預覽中（綠框）"
              else -> "待命"
            }
          },
          color = C.Muted, fontSize = 12.sp,
        )
        c.studio.tallyError?.let { Text(it, color = Amber, fontSize = 12.sp) }
        // 4G／5G 連線狀況：截圖給我們就知道是頻寬、掉包還是中繼的問題
        c.linkHealth?.let { h ->
          Text(
            h.text, color = if (h.lossPercent >= LossRateController.BAD_LOSS) Amber else C.Muted,
            fontSize = 12.sp, lineHeight = 17.sp,
          )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
          Text("SRT · ${c.quality.summary}", color = C.Muted, fontSize = 12.sp)
          GhostButton("中斷連線", onEnd)
        }
      }
      return@SheetFrame
    }

    pick?.let { (studio, scannedId) ->
      CamPicker(studio, scannedId, onPick = { cam -> pick = null; connectStudio(studio, cam) }, onCancel = { pick = null })
      return@SheetFrame
    }

    PrimaryButton("掃描 QR Code", ::scanQr, Modifier.fillMaxWidth(), bg = C.Blue, fg = Color.White, enabled = busy == null)
    busy?.let { Text(it, color = C.Muted, fontSize = 13.sp) }
    // 上次掃描連不上：每個位址的結果＋該怎麼做
    c.studio.lastDiagnosis?.let { d ->
      Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Surface).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text("上次連線檢查", color = Amber, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(d.summary, color = C.Text, fontSize = 13.sp, lineHeight = 19.sp)
        d.details.forEach { Text("· $it", color = C.Muted, fontSize = 12.sp) }
        Text("關閉", color = C.Blue, fontSize = 13.sp, modifier = Modifier.clickable(role = Role.Button) { c.studio.lastDiagnosis = null }.padding(vertical = 4.dp))
      }
    }

    TailscaleCard()

    SectionLabel("搜尋到的導播機")
    val studios = c.studio.studios
    if (studios.isEmpty()) {
      Text(
        "搜尋中…（只找得到同一個 Wi‑Fi 裡的導播機）\n手機在外面用 4G／5G 時，請改用上面的「掃描 QR Code」，並在 Studio 勾選「外網連線」。",
        color = C.Muted, fontSize = 13.sp, lineHeight = 19.sp,
      )
    } else {
      studios.forEach { s ->
        Column(
          Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Surface).padding(horizontal = 14.dp, vertical = 10.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text("${s.name} · ${s.host}", color = C.Muted, fontSize = 12.sp)
          if (s.cams.isEmpty()) {
            Text("這台導播機還沒有手機攝影機訊號源，請在 Studio 按「＋ 新增訊號源 → 手機攝影機」。", color = C.Text, fontSize = 13.sp, lineHeight = 19.sp)
          }
          s.cams.forEach { cam ->
            Row(
              Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button) { connectStudio(s, cam) },
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(painterResource(R.drawable.ic_broadcast), null, tint = C.Text, modifier = Modifier.size(20.dp))
              Column(Modifier.weight(1f)) {
                Text(cam.name, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(if (cam.busy) "已有其他手機連著" else "SRT 埠 ${cam.port}", color = if (cam.busy) Amber else C.Muted, fontSize = 12.sp)
              }
              Text("連線", color = C.Blue, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
          }
        }
      }
    }

    Text(
      if (manual) "收起手動輸入" else "手動輸入 SRT 位址",
      color = C.Muted, fontSize = 13.sp,
      modifier = Modifier.clickable(role = Role.Button) { manual = !manual }.padding(vertical = 6.dp),
    )
    if (manual) {
      Field(url, { url = it }, "導播機 SRT 位址", Modifier.fillMaxWidth(), placeholder = "srt://192.168.1.20:9001")
      Field(name, { name = it.take(16) }, "攝影機名稱", Modifier.fillMaxWidth(), placeholder = "CAM 1")
      Field(pass, { pass = it.trim() }, "加密密碼（Studio 的手機攝影機要填）", Modifier.fillMaxWidth(), secret = true)
      Text("手動連線只送畫面，沒有 Tally 燈號。密碼在 Studio 的 QR Code 裡，建議直接掃描。", color = C.Muted, fontSize = 12.sp)
      if (pass.isNotEmpty() && pass.length !in 10..79) Text("密碼要 10 到 79 個字", color = Amber, fontSize = 12.sp)
      PrimaryButton(
        "連線", onClick = { connect(CameraLink(url.trim(), name.trim().ifEmpty { "CAM 1" }, passphrase = pass)) },
        modifier = Modifier.fillMaxWidth(), bg = C.Surface2, fg = C.Text,
        enabled = url.isNotBlank() && (pass.isEmpty() || pass.length in 10..79),
      )
    }
    Text(
      "畫質：${c.quality.summary} · ${if (c.quality.portrait) "直式" else "橫式"}" +
        (if (c.quality.orientation == com.meikou.live.OrientationMode.AUTO) "（跟著手機方向，橫拿就是 16:9）" else "（可在「設定」修改）") +
        "。裝置：${Build.MODEL}",
      color = C.Muted, fontSize = 12.sp,
    )
  }
}

// ---------------- 內建 Tailscale ----------------

/** 內建 Tailscale：不用另外裝 Tailscale App，手機在外面也能連回導播機 */
@Composable
fun TailscaleCard() {
  val context = LocalContext.current
  val ts = BuiltinTailscale
  var showKey by remember { mutableStateOf(false) }
  var showServer by remember { mutableStateOf(false) }
  var key by remember { mutableStateOf("") }
  var server by remember { mutableStateOf(ts.controlUrl) }
  Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Surface).padding(14.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f)) {
        Text("內建 Tailscale", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text("不用另外安裝 Tailscale App，手機在外面用 4G／5G 也能連回導播機", color = C.Muted, fontSize = 12.sp, lineHeight = 17.sp)
      }
      MSwitch(ts.enabled, { ts.changeEnabled(it) }, accent = C.Blue)
    }
    // 上次當掉：說明＋可以複製錯誤內容回報
    if (ts.crashReport.isNotBlank()) {
      Text(
        if (ts.state == "Error") ts.error else "上次內建 Tailscale 當掉了，已自動關閉。APP 其他功能不受影響。",
        color = Amber, fontSize = 13.sp, lineHeight = 19.sp,
      )
      Text(ts.crashReport.lines().take(6).joinToString("\n"), color = C.Muted, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 6)
      Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("複製錯誤內容", color = C.Blue, fontSize = 13.sp, modifier = Modifier.clickable(role = Role.Button) {
          val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
          cm.setPrimaryClip(android.content.ClipData.newPlainText("Meikou Live 內建 Tailscale 錯誤", "${Build.MODEL} Android ${Build.VERSION.RELEASE}\n" + ts.crashReport))
        }.padding(vertical = 4.dp))
        Text("清除", color = C.Muted, fontSize = 13.sp, modifier = Modifier.clickable(role = Role.Button) { ts.clearCrash() }.padding(vertical = 4.dp))
      }
    }
    if (!ts.enabled) return@Column
    Text(
      ts.statusText(),
      color = when (ts.state) { "Running" -> C.Green; "Error" -> Amber; else -> C.Muted },
      fontSize = 13.sp, lineHeight = 19.sp,
    )
    if (ts.state == "NeedsLogin" && ts.authUrl.isNotBlank()) {
      PrimaryButton(
        "登入", onClick = {
          runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(ts.authUrl))) }
        },
        modifier = Modifier.fillMaxWidth(), bg = C.Blue, fg = Color.White,
      )
    }
    if (ts.state == "Running") {
      Text("登出", color = C.Muted, fontSize = 13.sp, modifier = Modifier.clickable(role = Role.Button) { ts.logout() }.padding(vertical = 4.dp))
    } else {
      Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("用登入金鑰", color = C.Blue, fontSize = 13.sp, modifier = Modifier.clickable(role = Role.Button) { showKey = !showKey }.padding(vertical = 4.dp))
        Text("自架伺服器", color = C.Blue, fontSize = 13.sp, modifier = Modifier.clickable(role = Role.Button) { showServer = !showServer }.padding(vertical = 4.dp))
      }
    }
    if (showKey && ts.state != "Running") {
      Field(key, { key = it.trim() }, "登入金鑰（auth key）", Modifier.fillMaxWidth(), secret = true)
      Text("金鑰只用來登入這一次，不會存起來。", color = C.Muted, fontSize = 12.sp)
      PrimaryButton(
        "用金鑰登入", onClick = { ts.loginWithKey(key); key = ""; showKey = false },
        modifier = Modifier.fillMaxWidth(), bg = C.Surface2, fg = C.Text, enabled = key.isNotBlank(),
      )
    }
    if (showServer && ts.state != "Running") {
      Field(server, { server = it.trim() }, "Headscale 網址（空白＝Tailscale 官方）", Modifier.fillMaxWidth(), placeholder = "https://hs.example.com")
      PrimaryButton(
        "套用", onClick = { ts.updateControlUrl(server); showServer = false },
        modifier = Modifier.fillMaxWidth(), bg = C.Surface2, fg = C.Text,
      )
    }
  }
}
