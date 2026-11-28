package com.meikou.live.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meikou.live.CameraLink
import com.meikou.live.LinkState
import com.meikou.live.R
import com.meikou.live.StreamController
import com.meikou.live.Target

// ---------------- 直播中 ----------------

@Composable
fun LiveOverlay(c: StreamController, landscape: Boolean, onEffects: () -> Unit, onEnd: () -> Unit) {
  val status: @Composable () -> Unit = {
    LiveBadge(c.liveSeconds, c.link == LinkState.RETRYING, c.link == LinkState.CONNECTING)
  }
  val pills: @Composable () -> Unit = {
    Pill("${c.targetLabel} 直播中", dot = if (c.link == LinkState.LIVE) C.Red else C.Border)
    NetworkPill(c)
  }
  if (!landscape) {
    Box(Modifier.fillMaxSize()) {
      Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        status()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { pills() }
      }
      Row(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
          .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(C.Bg)
          .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 18.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
      ) {
        LiveTools(c, onEffects)
        EndButton(onEnd, Modifier.padding(top = 1.dp))
      }
    }
  } else {
    Box(Modifier.fillMaxSize()) {
      Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        status(); pills()
      }
      Column(
        Modifier.align(Alignment.CenterEnd).width(92.dp).fillMaxHeight()
          .clip(RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)).background(C.Bg)
          .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly,
      ) {
        LiveTools(c, onEffects)
        LabeledIcon(R.drawable.ic_stop, "結束", onEnd, bg = C.Red, tint = Color.White)
      }
    }
  }
}

@Composable
private fun LiveTools(c: StreamController, onEffects: () -> Unit) {
  LabeledIcon(
    if (c.micMuted) R.drawable.ic_mic_off else R.drawable.ic_mic,
    if (c.micMuted) "已靜音" else "麥克風", c::toggleMic,
    bg = if (c.micMuted) C.Red else C.Surface2,
  )
  LabeledIcon(R.drawable.ic_flip, "翻轉", c::switchCamera, bg = C.Surface2)
  LabeledIcon(R.drawable.ic_sparkle, "美顏", onEffects, bg = C.Surface2)
  LabeledIcon(R.drawable.ic_layers, "疊加", onEffects, bg = C.Surface2)
}

@Composable
private fun EndButton(onEnd: () -> Unit, modifier: Modifier = Modifier) {
  Box(
    modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(C.Red)
      .clickable(role = Role.Button, onClick = onEnd).padding(horizontal = 20.dp),
    contentAlignment = Alignment.Center,
  ) { Text("結束", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun NetworkPill(c: StreamController) {
  val mbps = c.bitrateKbps / 1000f
  val text = when {
    c.link != LinkState.LIVE -> "等待連線"
    c.networkOk -> "網路良好 · %.1f Mbps".format(mbps)
    else -> "網路不穩 · %.1f Mbps".format(mbps)
  }
  Pill(text, icon = R.drawable.ic_signal, color = if (c.networkOk || c.link != LinkState.LIVE) C.Text else Color(0xFFF2A33A))
}

// ---------------- 導播機攝影機（連線中） ----------------

@Composable
fun CameraLiveOverlay(c: StreamController, landscape: Boolean, onSettings: () -> Unit, onDim: () -> Unit) {
  Box(Modifier.fillMaxSize()) {
    Row(
      Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Box(
        Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(C.Glass).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
      ) { Text(c.cameraLink.name, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
    }
    val linkText = when (c.link) {
      LinkState.CONNECTING -> "正在連線導播機…"
      LinkState.RETRYING -> "連線中斷，重新連線中…"
      else -> "已連線 · ${c.quality.summary} · %.1f Mbps".format(c.bitrateKbps / 1000f)
    }
    val linkOk = c.link == LinkState.LIVE
    val info: @Composable () -> Unit = {
      Row(
        Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xB80E0F12)).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(if (linkOk) C.Green else Color(0xFFF2A33A)))
        Text(linkText, color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
      }
    }
    val buttons: @Composable () -> Unit = {
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
          Modifier.height(44.dp).clip(RoundedCornerShape(22.dp))
            .background(if (c.aeAfLocked) C.Blue else Color(0xB80E0F12))
            .clickable(role = Role.Switch, onClick = c::toggleAeAfLock)
            .semantics { contentDescription = "鎖定對焦與曝光" }
            .padding(horizontal = 14.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(painterResource(R.drawable.ic_focus_lock), null, tint = Color.White, modifier = Modifier.size(18.dp))
          Text(if (c.aeAfLocked) "AE/AF 已鎖定" else "AE/AF 鎖定", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        GlassIcon(R.drawable.ic_moon, "螢幕變暗省電", onDim, bg = Color(0xB80E0F12))
        GlassIcon(R.drawable.ic_tune, "連線設定", onSettings, bg = Color(0xB80E0F12))
      }
    }
    if (landscape) {
      Box(Modifier.align(Alignment.BottomStart).padding(16.dp)) { info() }
      Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) { buttons() }
    } else {
      Column(
        Modifier.align(Alignment.BottomCenter).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) { info(); buttons() }
    }
  }
}

// ---------------- 共用：面板框 ----------------

/** 直式從下方滑出、橫式從右側滑出的面板 */
@Composable
fun SheetFrame(
  landscape: Boolean,
  onClose: () -> Unit,
  content: @Composable ColumnScope.() -> Unit,
) {
  Box(
    Modifier.fillMaxSize()
      .background(Color(0x33000000))
      .clickable(remember { MutableInteractionSource() }, null, onClick = onClose),
  ) {
    val shape = if (landscape) RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)
                else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val frame = if (landscape) Modifier.align(Alignment.CenterEnd).width(380.dp).fillMaxHeight()
                else Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = 620.dp)
    Column(
      frame.clip(shape).background(C.Bg)
        .clickable(remember { MutableInteractionSource() }, null) {}
        .windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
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

// ---------------- 導播機連線設定 ----------------

@Composable
fun CameraLinkSheet(c: StreamController, landscape: Boolean, onClose: () -> Unit, onEnd: () -> Unit) {
  var url by remember { mutableStateOf(c.cameraLink.url) }
  var name by remember { mutableStateOf(c.cameraLink.name) }
  val connected = c.link != LinkState.IDLE && c.target == Target.CAMERA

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
            Text(if (live) "已連線" else "連線中…", color = if (live) C.Green else Color(0xFFF2A33A), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text("Meikou Live Studio · ${c.cameraLink.name}", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
          }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
          Text("SRT · ${c.quality.summary}", color = C.Muted, fontSize = 12.sp)
          GhostButton("中斷連線", onEnd)
        }
      }
    } else {
      Text(
        "在 Meikou Live Studio 新增一個 SRT 輸入，把它的位址填在下面。手機和導播電腦要在同一個網路。",
        color = C.Muted, fontSize = 13.sp, lineHeight = 19.sp,
      )
      Field(url, { url = it }, "導播機 SRT 位址", Modifier.fillMaxWidth(), placeholder = "srt://192.168.1.20:9000")
      Field(name, { name = it.take(16) }, "攝影機名稱", Modifier.fillMaxWidth(), placeholder = "CAM 1")
      Text("畫質：${c.quality.summary} · ${if (c.quality.portrait) "直式" else "橫式"}（可在「設定」修改）", color = C.Muted, fontSize = 12.sp)
      PrimaryButton(
        "連線", onClick = {
          c.updateCameraLink(CameraLink(url.trim(), name.trim().ifEmpty { "CAM 1" }))
          c.startCameraLink()
          if (c.link != LinkState.IDLE) onClose()
        },
        modifier = Modifier.fillMaxWidth(), bg = C.Blue, fg = Color.White,
      )
    }
  }
}
