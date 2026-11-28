package com.meikou.live.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
) {
  val info = modeInfo(c, mode)
  val onPill = if (mode == Mode.CAM) onCamera else onSettings
  val onBig: () -> Unit = when (mode) {
    Mode.LIVE -> c::startPlatformLive
    Mode.REC -> c::toggleRecord
    Mode.CAM -> onCamera
  }
  val modeLocked = c.isRecording // 錄影中不能切模式

  if (!landscape) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
      // 右側工具在上方列與下方控制面板（約 300dp）之間
      val labels = maxHeight >= labeledColumnHeight(4, 14.dp, extra = 76.dp + 300.dp)
      // 上方列
      Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        GlassIcon(R.drawable.ic_tune, "設定", onSettings)
        SelectorPill(info.pill, onPill, Modifier.weight(1f, fill = false).padding(horizontal = 10.dp))
        GlassIcon(R.drawable.ic_flip, "翻轉鏡頭", c::switchCamera)
      }
      if (c.isRecording) RecBadge(c.recSeconds, Modifier.align(Alignment.TopCenter).padding(top = 64.dp))

      // 右側工具
      Column(
        Modifier.align(Alignment.TopEnd).padding(top = 76.dp, end = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) { SideTools(c, onEffects, labels) }

      // 下方控制面板
      Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
          .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(C.Bg)
          .padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
          Image(painterResource(R.drawable.logo_wordmark), "Meikou Live Studio", Modifier.height(22.dp), contentScale = ContentScale.FillHeight)
          StatusLine(info)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(30.dp)) {
          Mode.entries.forEach { m -> ModeTab(m, m == mode, enabled = !modeLocked) { onMode(m) } }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
          SquareButton(R.drawable.ic_folder, "相簿", onGallery)
          BigButton(mode, c.isRecording, onBig)
          SquareButton(R.drawable.ic_layers, "疊加圖層", { onEffects(EffectsTab.IMAGE) })
        }
        Text(info.caption, color = C.Muted, fontSize = 12.sp)
      }
    }
  } else {
    Box(Modifier.fillMaxSize()) {
      // 左側：細長半透明工具列（只有圖示），不擋畫面
      SlimToolbar(c, onSettings, onEffects, Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 12.dp))
      // 中間上方：平台 + 翻轉
      Row(
        Modifier.align(Alignment.TopCenter).padding(top = 12.dp, end = 120.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        SelectorPill(info.pill, onPill)
        GlassIcon(R.drawable.ic_flip, "翻轉鏡頭", c::switchCamera)
      }
      if (c.isRecording) RecBadge(c.recSeconds, Modifier.align(Alignment.TopCenter).padding(top = 64.dp, end = 120.dp))
      // 左下狀態
      Row(
        Modifier.align(Alignment.BottomStart).padding(start = 64.dp, bottom = 14.dp)
          .clip(RoundedCornerShape(15.dp)).background(C.Glass).padding(horizontal = 12.dp, vertical = 7.dp),
      ) { StatusLine(info) }

      // 右側控制面板
      Column(
        Modifier.align(Alignment.CenterEnd).width(120.dp).fillMaxHeight()
          .clip(RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)).background(C.Bg)
          .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
      ) {
        Image(painterResource(R.drawable.logo_round), "Meikou Live Studio", Modifier.size(34.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Mode.entries.forEach { m -> ModeTab(m, m == mode, enabled = !modeLocked, vertical = true) { onMode(m) } }
        }
        BigButton(mode, c.isRecording, onBig, size = 76)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          SquareButton(R.drawable.ic_folder, "相簿", onGallery, size = 44)
          SquareButton(R.drawable.ic_layers, "疊加圖層", { onEffects(EffectsTab.IMAGE) }, size = 44)
        }
      }
    }
  }
}

/** 橫式用：一條細長半透明膠囊，按鈕沒有各自的底色 */
@Composable
private fun SlimToolbar(c: StreamController, onSettings: () -> Unit, onEffects: (EffectsTab) -> Unit, modifier: Modifier) {
  Column(
    modifier.width(42.dp).clip(RoundedCornerShape(21.dp)).background(Color(0x520E0F12)).padding(vertical = 3.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    SlimButton(R.drawable.ic_tune, "設定", onClick = onSettings)
    SlimButton(R.drawable.ic_sparkle, "美顏") { onEffects(EffectsTab.BEAUTY) }
    SlimButton(R.drawable.ic_text, "文字") { onEffects(EffectsTab.TEXT) }
    SlimButton(R.drawable.ic_image, "圖片") { onEffects(EffectsTab.IMAGE) }
    SlimButton(
      if (c.micMuted) R.drawable.ic_mic_off else R.drawable.ic_mic,
      if (c.micMuted) "已靜音，點一下開啟麥克風" else "麥克風",
      tint = if (c.micMuted) C.Red else C.Text,
      onClick = c::toggleMic,
    )
  }
}

@Composable
private fun SlimButton(icon: Int, desc: String, tint: Color = C.Text, onClick: () -> Unit) {
  Box(
    Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
      .semantics { contentDescription = desc },
    contentAlignment = Alignment.Center,
  ) { Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(19.dp)) }
}

@Composable
private fun SideTools(c: StreamController, onEffects: (EffectsTab) -> Unit, labels: Boolean = true) {
  LabeledIcon(R.drawable.ic_sparkle, "美顏", { onEffects(EffectsTab.BEAUTY) }, showLabel = labels)
  LabeledIcon(R.drawable.ic_text, "文字", { onEffects(EffectsTab.TEXT) }, showLabel = labels)
  LabeledIcon(R.drawable.ic_image, "圖片", { onEffects(EffectsTab.IMAGE) }, showLabel = labels)
  LabeledIcon(
    if (c.micMuted) R.drawable.ic_mic_off else R.drawable.ic_mic,
    if (c.micMuted) "已靜音" else "麥克風",
    c::toggleMic,
    bg = if (c.micMuted) C.Red else C.Glass,
    showLabel = labels,
  )
}

@Composable
private fun SelectorPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
  Row(
    modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(C.Glass)
      .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Text(text, color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    Icon(painterResource(R.drawable.ic_chevron_down), null, tint = C.Text, modifier = Modifier.size(16.dp))
  }
}

@Composable
private fun StatusLine(info: ModeInfo) {
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    Box(Modifier.size(7.dp).clip(CircleShape).background(if (info.statusOk) C.Green else Color(0xFFF2A33A)))
    Text(info.status, color = C.Muted, fontSize = 12.sp, maxLines = 1)
  }
}

@Composable
private fun ModeTab(m: Mode, selected: Boolean, enabled: Boolean, vertical: Boolean = false, onClick: () -> Unit) {
  val accent = if (m == Mode.CAM) C.Blue else C.Red
  Box(
    Modifier.height(if (vertical) 36.dp else 44.dp)
      .clickable(enabled = enabled || selected, role = Role.Tab, onClick = onClick)
      .padding(horizontal = 4.dp),
    contentAlignment = Alignment.Center,
  ) {
    if (vertical) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (selected) accent else Color.Transparent))
        Text(m.label, color = if (selected) C.Text else C.Dim, fontSize = 14.sp,
          fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
      }
    } else {
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(m.label, color = if (selected) C.Text else C.Dim, fontSize = 15.sp,
          fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
        Box(Modifier.padding(top = 6.dp).width(28.dp).height(2.dp).background(if (selected) accent else Color.Transparent))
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
        Text("LIVE", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
      }
      Mode.REC -> if (recording) {
        Box(Modifier.size((size * 0.38f).dp).clip(RoundedCornerShape(6.dp)).background(C.Red))
      } else {
        Box(Modifier.size((size - 20).dp).clip(CircleShape).background(C.Red))
      }
      Mode.CAM -> Box(Modifier.size(inner).clip(CircleShape).background(C.Blue), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_broadcast), null, tint = Color.White, modifier = Modifier.size(28.dp))
      }
    }
  }
}

@Composable
private fun SquareButton(icon: Int, desc: String, onClick: () -> Unit, size: Int = 52) {
  Box(
    Modifier.size(size.dp).clip(RoundedCornerShape(14.dp)).background(C.Surface2)
      .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = desc },
    contentAlignment = Alignment.Center,
  ) { Icon(painterResource(icon), null, tint = C.Text, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun RecBadge(seconds: Long, modifier: Modifier) {
  Row(
    modifier.height(30.dp).clip(RoundedCornerShape(15.dp)).background(C.Glass).padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Box(Modifier.size(8.dp).clip(CircleShape).background(C.Red))
    Text("REC ${formatTime(seconds)}", color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
  }
}
