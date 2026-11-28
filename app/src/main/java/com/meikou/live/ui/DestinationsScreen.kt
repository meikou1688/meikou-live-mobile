package com.meikou.live.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meikou.live.Destination
import com.meikou.live.Platform
import com.meikou.live.R
import com.meikou.live.Resolution
import com.meikou.live.StreamController

@Composable
fun DestinationsScreen(c: StreamController, landscape: Boolean, onClose: () -> Unit) {
  var editing by remember { mutableStateOf<Destination?>(null) }
  val busy = c.isBusy

  Box(
    Modifier.fillMaxSize().background(C.Bg)
      .clickable(remember { MutableInteractionSource() }, null) {}
      .windowInsetsPadding(WindowInsets.safeDrawing),
    contentAlignment = Alignment.TopCenter,
  ) {
    Column(
      Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
      Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassIcon(R.drawable.ic_back, "返回", onClose, bg = C.Bg)
        Text("直播平台與畫質", color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold,
          modifier = Modifier.weight(1f).padding(end = 44.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
      }
      VSpace(10.dp)

      SectionLabel("直播到")
      Card {
        c.destinations.forEachIndexed { i, d ->
          DestinationRow(
            d,
            onEdit = { editing = d },
            onToggle = { on ->
              if (on && !d.isConfigured) editing = d.copy(enabled = true)
              else c.selectDestination(d.platform, on)
            },
          )
          if (i < c.destinations.lastIndex) Divider()
        }
      }
      Text(
        "目前一次推送到一個平台。點平台名稱可以填寫或修改串流金鑰。",
        color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp, start = 2.dp),
      )

      VSpace(22.dp)
      SectionLabel(if (busy) "畫質（直播或錄影中無法修改）" else "畫質")
      Card {
        val q = c.quality
        SettingRow("解析度") {
          Segmented(listOf(Resolution.HD to "720p", Resolution.FHD to "1080p"), q.resolution, !busy) {
            c.updateQuality(q.copy(resolution = it))
          }
        }
        Divider()
        SettingRow("影格率") {
          Segmented(listOf(30 to "30 fps", 60 to "60 fps"), q.fps, !busy) { c.updateQuality(q.copy(fps = it)) }
        }
        Divider()
        SettingRow("輸出方向") {
          Segmented(listOf(true to "直式 9:16", false to "橫式 16:9"), q.portrait, !busy) {
            c.updateQuality(q.copy(portrait = it))
          }
        }
        Divider()
        SettingRow("位元率") {
          Text("自動（最高 %.1f Mbps）".format(q.maxVideoBitrate / 1_000_000f), color = C.Muted, fontSize = 14.sp)
        }
      }
      Text(
        "輸出畫面 ${c.quality.outWidth}×${c.quality.outHeight}。手機轉向時畫面會自動轉正，輸出方向不變。",
        color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp, start = 2.dp),
      )

      Box(Modifier.fillMaxWidth().padding(vertical = 22.dp), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.logo_round), "Meikou Live Studio", Modifier.size(56.dp))
      }
      PrimaryButton("完成", onClose, Modifier.fillMaxWidth())
      VSpace(12.dp)
    }
  }

  editing?.let { d ->
    DestinationDialog(
      d,
      onDismiss = { editing = null },
      onSave = { updated ->
        c.updateDestination(updated)
        if (updated.enabled && updated.isConfigured) c.selectDestination(updated.platform, true)
        editing = null
      },
    )
  }
}

@Composable
private fun DestinationRow(d: Destination, onEdit: () -> Unit, onToggle: (Boolean) -> Unit) {
  Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
    Row(
      Modifier.weight(1f).clickable(role = Role.Button, onClick = onEdit).padding(vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Box(Modifier.size(38.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(0xFF2A2D33)), contentAlignment = Alignment.Center) {
        if (d.platform == Platform.CUSTOM) {
          Icon(painterResource(R.drawable.ic_broadcast), null, tint = C.Text, modifier = Modifier.size(20.dp))
        } else {
          Text(d.platform.short, color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
      }
      Column(Modifier.weight(1f)) {
        Text(d.platform.label, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(
          when {
            !d.isConfigured -> "尚未設定 · 點這裡填串流金鑰"
            d.platform == Platform.CUSTOM -> d.server.take(32)
            else -> "已設定 · 金鑰 ${d.maskedKey()}"
          },
          color = C.Muted, fontSize = 12.sp, maxLines = 1,
        )
      }
    }
    MSwitch(d.enabled, onToggle)
  }
}

@Composable
private fun SettingRow(label: String, trailing: @Composable () -> Unit) {
  Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, color = C.Text, fontSize = 15.sp)
    trailing()
  }
}

@Composable
private fun DestinationDialog(d: Destination, onDismiss: () -> Unit, onSave: (Destination) -> Unit) {
  var server by remember { mutableStateOf(d.server) }
  var key by remember { mutableStateOf(d.key) }
  var show by remember { mutableStateOf(false) }
  val custom = d.platform == Platform.CUSTOM
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = C.Surface,
    title = { Text(d.platform.label, color = C.Text) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Field(server, { server = it.trim() }, if (custom) "伺服器網址（rtmp://、rtmps:// 或 srt://）" else "伺服器網址",
          Modifier.fillMaxWidth(), placeholder = if (custom) "rtmp://伺服器/app" else d.platform.defaultServer)
        Row(verticalAlignment = Alignment.CenterVertically) {
          Field(key, { key = it.trim() }, if (custom) "串流金鑰（選填）" else "串流金鑰", Modifier.weight(1f), secret = !show)
          GlassIcon(if (show) R.drawable.ic_eye_off else R.drawable.ic_eye, if (show) "隱藏金鑰" else "顯示金鑰", { show = !show }, bg = C.Surface)
        }
        Text(
          when (d.platform) {
            Platform.YOUTUBE -> "在 YouTube 工作室 → 直播 → 串流設定 可以找到串流金鑰。"
            Platform.FACEBOOK -> "在 Facebook 直播製作工具選「串流軟體」，複製串流金鑰。"
            Platform.TWITCH -> "在 Twitch 創作者儀表板 → 設定 → 直播 可以找到主要串流金鑰。"
            Platform.CUSTOM -> "SRT 的金鑰會當成 streamid 加在網址後面。"
          },
          color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp,
        )
        if (!custom && server != d.platform.defaultServer) {
          TextButton(onClick = { server = d.platform.defaultServer }) { Text("還原預設伺服器", color = C.Muted, fontSize = 12.sp) }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = { onSave(d.copy(server = server, key = key)) }) {
        Text("儲存", color = C.Text, fontWeight = FontWeight.Bold)
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("取消", color = C.Muted) } },
  )
}
