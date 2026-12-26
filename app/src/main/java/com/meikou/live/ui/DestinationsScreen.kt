package com.meikou.live.ui

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meikou.live.ChatConfig
import com.meikou.live.Destination
import com.meikou.live.FacebookApi
import com.meikou.live.OrientationMode
import com.meikou.live.Platform
import com.meikou.live.R
import com.meikou.live.Resolution
import com.meikou.live.StreamController
import com.meikou.live.YouTubeApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ChatDialog { NONE, YOUTUBE, FACEBOOK }

@Composable
fun DestinationsScreen(c: StreamController, landscape: Boolean, onClose: () -> Unit, onMic: () -> Unit = {}) {
  var editing by remember { mutableStateOf<Destination?>(null) }
  var chatDialog by remember { mutableStateOf(ChatDialog.NONE) }
  val busy = c.isBusy
  val enabledCount = c.enabledDestinations.size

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
          modifier = Modifier.weight(1f).padding(end = 44.dp), textAlign = TextAlign.Center)
      }
      VSpace(10.dp)

      SectionLabel("直播到（可以同時開多個）")
      Card {
        c.destinations.forEachIndexed { i, d ->
          DestinationRow(
            d,
            onEdit = { editing = d },
            onToggle = { on ->
              if (on && !d.isConfigured) editing = d.copy(enabled = true)
              else c.setDestinationEnabled(d.platform, on)
            },
          )
          if (i < c.destinations.lastIndex) Divider()
        }
      }
      Text(
        when (enabledCount) {
          0 -> "還沒有打開任何平台。點平台名稱可以填寫串流金鑰。"
          1 -> "上傳頻寬建議 %.0f Mbps 以上。點平台名稱可以修改串流金鑰。".format(c.quality.uploadMbps(1))
          else -> "同時推 $enabledCount 個平台：畫面只編碼一次，但每個平台各用一份上傳頻寬，建議 %.0f Mbps 以上。網路不夠時會自動降低畫質。"
            .format(c.quality.uploadMbps(enabledCount))
        },
        color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp, start = 2.dp),
      )

      VSpace(22.dp)
      SectionLabel("留言與觀看人數")
      Card {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
          Text("直播時在畫面上顯示留言", color = C.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
          MSwitch(c.chatConfig.show, { c.updateChat(c.chatConfig.copy(show = it)) })
        }
        Divider()
        ChatRow("YT", "YouTube",
          if (c.chatConfig.ytReady) "已設定 · " + c.chatConfig.ytChannelTitle.ifBlank { "直播網址" } else "未設定 · 需要 YouTube API 金鑰",
        ) { chatDialog = ChatDialog.YOUTUBE }
        Divider()
        ChatRow("FB", "Facebook 粉絲專頁",
          if (c.chatConfig.fbReady) "已設定 · " + c.chatConfig.fbPageName else "未設定 · 需要粉絲專頁權杖",
        ) { chatDialog = ChatDialog.FACEBOOK }
      }
      Text(
        "留言只顯示在你的手機上，不會出現在直播畫面裡。",
        color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp, start = 2.dp),
      )

      VSpace(22.dp)
      SectionLabel("收音")
      Card {
        Row(
          Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onMic),
          verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text("麥克風", color = C.Text, fontSize = 15.sp)
          Text((c.mics.current?.name ?: "手機麥克風") + (if (c.mics.pref == com.meikou.live.MicRules.AUTO) "（自動）" else "") + "  ›",
            color = C.Muted, fontSize = 14.sp)
        }
      }
      Text("支援 USB-C 無線麥克風接收器（DJI、RØDE、Hollyland、Insta360 等）、有線麥克風和藍牙。插上就自動切換；也可以長按麥克風按鈕快速選擇。",
        color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp, start = 2.dp))

      VSpace(22.dp)
      SectionLabel("鏡頭")
      var lensReport by remember { mutableStateOf<String?>(null) }
      val ctx2 = androidx.compose.ui.platform.LocalContext.current
      Card {
        Row(
          Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { lensReport = if (lensReport == null) com.meikou.live.LensReport.build(ctx2) else null },
          verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text("鏡頭檢測", color = C.Text, fontSize = 15.sp)
          Text(if (lensReport == null) "看這支手機開放哪幾顆  ›" else "收起", color = C.Muted, fontSize = 14.sp)
        }
        lensReport?.let { r ->
          Divider()
          Text(r, color = C.Text, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(vertical = 10.dp))
          val clip = androidx.compose.ui.platform.LocalClipboardManager.current
          GhostButton("複製檢測結果", {
            clip.setText(androidx.compose.ui.text.AnnotatedString(r)); c.message = "已複製，可以直接貼給我"
          }, Modifier.fillMaxWidth().height(44.dp))
          VSpace(10.dp)
        }
      }
      Text("「多鏡頭組合」底下有列出「實體」的，就是 APP 能用變焦切換的實體鏡頭；只有一個後相機又沒有實體列表，代表廠商只開放主鏡頭，放大都是數位。",
        color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp, start = 2.dp))

      VSpace(22.dp)
      SectionLabel(if (busy) "畫質（直播或錄影中無法修改）" else "畫質")
      Card {
        val q = c.quality
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val can4K = remember(q.fps) { com.meikou.live.Capabilities.supports4K(ctx, q.fps) }
        SettingRow("解析度") {
          Segmented(listOf(Resolution.HD to "720p", Resolution.FHD to "1080p", Resolution.UHD to "4K"), q.resolution, !busy) {
            when {
              it == Resolution.UHD && !can4K -> c.message = if (q.fps >= 60) "這支手機不支援 4K 60fps，可以改 30fps 再試" else "這支手機的相機或編碼器不支援 4K"
              else -> c.updateQuality(q.copy(resolution = it))
            }
          }
        }
        Divider()
        SettingRow("影格率") {
          Segmented(listOf(30 to "30 fps", 60 to "60 fps"), q.fps, !busy) {
            if (q.resolution == Resolution.UHD && !com.meikou.live.Capabilities.supports4K(ctx, it)) {
              c.message = "這支手機不支援 4K ${it}fps"
            } else c.updateQuality(q.copy(fps = it))
          }
        }
        Divider()
        SettingRow("輸出方向") {
          Segmented(
            listOf(OrientationMode.AUTO to "自動", OrientationMode.PORTRAIT to "直式", OrientationMode.LANDSCAPE to "橫式"),
            q.orientation, !busy,
          ) { c.updateQuality(q.copy(orientation = it)) }
        }
        Divider()
        SettingRow("影像編碼") {
          Segmented(com.meikou.live.CodecChoice.entries.map { it to it.label }, q.codec, !busy) {
            if (it == com.meikou.live.CodecChoice.H265 && !com.meikou.live.EncoderCaps.supportsH265(q.outWidth, q.outHeight, q.fps)) {
              c.message = "這支手機沒有支援這個畫質的 H.265 硬體編碼器"
            } else c.updateQuality(q.copy(codec = it))
          }
        }
        Divider()
        SettingRow("位元率") {
          Text("自動（最高 %.1f Mbps）".format(q.maxVideoBitrate / 1_000_000f), color = C.Muted, fontSize = 14.sp)
        }
      }
      Text(
        "目前輸出 ${c.quality.outWidth}×${c.quality.outHeight}（${if (c.quality.portrait) "直式 9:16" else "橫式 16:9"}）。" +
          when (c.quality.orientation) {
            OrientationMode.AUTO -> "「自動」會跟著手機拿的方向，開始直播或錄影後就鎖定，中途轉手機也不會變。"
            OrientationMode.PORTRAIT -> "已固定直式，APP 畫面也會固定直拿。"
            OrientationMode.LANDSCAPE -> "已固定橫式，APP 畫面也會固定橫拿。"
          } + when (c.quality.codec) {
            com.meikou.live.CodecChoice.AUTO -> "\n「影像編碼」自動：連導播機用 H.265（同樣流量比較清楚），推直播平台用 H.264。"
            com.meikou.live.CodecChoice.H264 -> "\n一律用 H.264，每個平台都收。"
            com.meikou.live.CodecChoice.H265 -> "\n連導播機、或只推 YouTube 時用 H.265；有開其他平台會自動改用 H.264。第一次推 YouTube 請先用不公開直播試。"
          } + if (c.quality.resolution == Resolution.UHD) {
            "\n4K 只能推 YouTube、自訂伺服器或錄影（Facebook、Twitch 最高 1080p）。上傳要穩定 20 Mbps 以上，網路不夠會自動降位元率；手機會比較燙，建議接電源、拿掉手機殼。"
          } else "",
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
        // 填好金鑰才算打開；沒填就維持關閉
        c.updateDestination(updated.copy(enabled = updated.enabled && updated.isConfigured))
        editing = null
      },
    )
  }
  when (chatDialog) {
    ChatDialog.YOUTUBE -> YouTubeChatDialog(c.chatConfig, onDismiss = { chatDialog = ChatDialog.NONE }) {
      c.updateChat(it); chatDialog = ChatDialog.NONE
    }
    ChatDialog.FACEBOOK -> FacebookChatDialog(c.chatConfig, onDismiss = { chatDialog = ChatDialog.NONE }) {
      c.updateChat(it); chatDialog = ChatDialog.NONE
    }
    ChatDialog.NONE -> Unit
  }
}

@Composable
private fun InitialBadge(text: String) {
  Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF2A2D33)), contentAlignment = Alignment.Center) {
    Text(text, color = C.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
  }
}

@Composable
private fun ChatRow(short: String, title: String, subtitle: String, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = onClick),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    InitialBadge(short)
    Column(Modifier.weight(1f)) {
      Text(title, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
      Text(subtitle, color = C.Muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Icon(painterResource(R.drawable.ic_chevron_right), null, tint = C.Muted, modifier = Modifier.size(18.dp))
  }
}

@Composable
private fun DestinationRow(d: Destination, onEdit: () -> Unit, onToggle: (Boolean) -> Unit) {
  Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
    Row(
      Modifier.weight(1f).clickable(role = Role.Button, onClick = onEdit).padding(vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (d.platform == Platform.CUSTOM) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF2A2D33)), contentAlignment = Alignment.Center) {
          Icon(painterResource(R.drawable.ic_broadcast), null, tint = C.Text, modifier = Modifier.size(20.dp))
        }
      } else {
        InitialBadge(d.platform.short)
      }
      Column(Modifier.weight(1f)) {
        Text(d.platform.label, color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(
          when {
            !d.isConfigured -> "未設定 · 點這裡填金鑰"
            d.platform == Platform.CUSTOM -> d.server.take(32)
            else -> "已設定 · 金鑰 ${d.maskedKey()}"
          },
          color = C.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
      }
    }
    MSwitch(d.enabled, onToggle)
  }
}

@Composable
private fun SettingRow(label: String, trailing: @Composable () -> Unit) {
  // 字放大、選項多時放不下一行：選項換到下一行，不會把最後一個壓扁
  FlowRow(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 6.dp), itemVerticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
  ) {
    Text(label, color = C.Text, fontSize = 15.sp)
    trailing()
  }
}

@Composable
private fun Help(text: String) {
  Text(text, color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp)
}

@Composable
private fun ErrorText(text: String?) {
  if (!text.isNullOrBlank()) Text(text, color = Color(0xFFF2A33A), fontSize = 13.sp, lineHeight = 19.sp)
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
        Help(
          when (d.platform) {
            Platform.YOUTUBE -> "在 YouTube 工作室 → 直播 → 串流設定 可以找到串流金鑰。"
            Platform.FACEBOOK -> "在 Facebook 直播製作工具選「串流軟體」，複製串流金鑰。"
            Platform.TWITCH -> "在 Twitch 創作者儀表板 → 設定 → 直播 可以找到主要串流金鑰。"
            Platform.CUSTOM -> "SRT 的金鑰會當成 streamid 加在網址後面。"
          },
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

@Composable
private fun YouTubeChatDialog(cfg: ChatConfig, onDismiss: () -> Unit, onSave: (ChatConfig) -> Unit) {
  var key by remember { mutableStateOf(cfg.ytApiKey) }
  var channel by remember { mutableStateOf(cfg.ytChannelTitle.ifBlank { cfg.ytChannelId }) }
  var liveUrl by remember { mutableStateOf(cfg.ytLiveUrl) }
  var show by remember { mutableStateOf(false) }
  var working by remember { mutableStateOf(false) }
  var error by remember { mutableStateOf<String?>(null) }
  val scope = rememberCoroutineScope()

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = C.Surface,
    title = { Text("YouTube 留言與觀看人數", color = C.Text) },
    text = {
      Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Field(key, { key = it.trim() }, "YouTube API 金鑰", Modifier.weight(1f), secret = !show)
          GlassIcon(if (show) R.drawable.ic_eye_off else R.drawable.ic_eye, if (show) "隱藏金鑰" else "顯示金鑰", { show = !show }, bg = C.Surface)
        }
        Field(channel, { channel = it }, "你的頻道（@帳號或頻道網址）", Modifier.fillMaxWidth(), placeholder = "@meikou")
        Field(liveUrl, { liveUrl = it.trim() }, "直播網址（選填）", Modifier.fillMaxWidth(), placeholder = "https://youtube.com/live/…")
        Help("APP 會自動找到頻道正在進行的公開直播。不公開或私人直播找不到，請在開播後把直播網址貼到上面。")
        Help(
          "怎麼取得 API 金鑰（免費，約 3 分鐘）：\n" +
            "1. 到 console.cloud.google.com 用 Google 帳號登入，建立一個專案。\n" +
            "2. 「API 和服務 → 程式庫」搜尋「YouTube Data API v3」，按「啟用」。\n" +
            "3. 「API 和服務 → 憑證 → 建立憑證 → API 金鑰」，複製金鑰貼到上面。\n" +
            "每天有 10,000 點免費額度，讀留言約可用 4 小時以上。",
        )
        ErrorText(error)
      }
    },
    confirmButton = {
      TextButton(enabled = !working, onClick = {
        error = null
        if (key.isBlank()) { error = "請填 API 金鑰"; return@TextButton }
        if (channel.isBlank() && liveUrl.isBlank()) { error = "請填頻道或直播網址"; return@TextButton }
        if (liveUrl.isNotBlank() && YouTubeApi.videoIdFromUrl(liveUrl) == null) { error = "看不懂這個直播網址"; return@TextButton }
        working = true
        scope.launch {
          val result = withContext(Dispatchers.IO) {
            runCatching {
              if (channel.isNotBlank()) {
                val ch = if (channel == cfg.ytChannelTitle && cfg.ytChannelId.isNotBlank() && key == cfg.ytApiKey)
                  YouTubeApi.Channel(cfg.ytChannelId, cfg.ytChannelTitle)
                else YouTubeApi.resolveChannel(key, channel)
                ch.id to ch.title
              } else {
                YouTubeApi.video(key, YouTubeApi.videoIdFromUrl(liveUrl)!!)
                "" to ""
              }
            }
          }
          working = false
          result.onSuccess { (id, title) ->
            onSave(cfg.copy(ytApiKey = key, ytChannelId = id, ytChannelTitle = title, ytLiveUrl = liveUrl))
          }.onFailure { e ->
            error = when {
              e is com.meikou.live.ApiError && (e.code == 400 || e.code == 403) && e.reason != "quotaExceeded" ->
                "API 金鑰無效，或還沒啟用 YouTube Data API v3（${e.message}）"
              e is java.io.IOException -> "網路連線失敗，請稍後再試"
              else -> e.message ?: "驗證失敗"
            }
          }
        }
      }) { Text(if (working) "驗證中…" else "驗證並儲存", color = C.Text, fontWeight = FontWeight.Bold) }
    },
    dismissButton = {
      Row {
        if (cfg.ytReady) TextButton(onClick = {
          onSave(cfg.copy(ytApiKey = "", ytChannelId = "", ytChannelTitle = "", ytLiveUrl = ""))
        }) { Text("清除", color = C.Muted) }
        TextButton(onClick = onDismiss) { Text("取消", color = C.Muted) }
      }
    },
  )
}

@Composable
private fun FacebookChatDialog(cfg: ChatConfig, onDismiss: () -> Unit, onSave: (ChatConfig) -> Unit) {
  var token by remember { mutableStateOf("") }
  var pages by remember { mutableStateOf<List<FacebookApi.Page>>(emptyList()) }
  var picked by remember { mutableStateOf<FacebookApi.Page?>(null) }
  var working by remember { mutableStateOf(false) }
  var error by remember { mutableStateOf<String?>(null) }
  val scope = rememberCoroutineScope()

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = C.Surface,
    title = { Text("Facebook 留言與觀看人數", color = C.Text) },
    text = {
      Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (cfg.fbReady) Text("目前：${cfg.fbPageName}", color = C.Text, fontSize = 14.sp)
        Field(token, { token = it.trim(); pages = emptyList(); picked = null }, "存取權杖", Modifier.fillMaxWidth(), secret = true)
        if (pages.isNotEmpty()) {
          Text("選擇要讀取留言的粉絲專頁", color = C.Muted, fontSize = 13.sp)
          pages.forEach { p ->
            Row(
              Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.RadioButton) { picked = p },
              verticalAlignment = Alignment.CenterVertically,
            ) {
              RadioButton(picked == p, { picked = p }, colors = RadioButtonDefaults.colors(selectedColor = C.Red))
              Text(p.name, color = C.Text, fontSize = 15.sp)
            }
          }
        }
        Help(
          "目前只支援粉絲專頁的直播。怎麼取得權杖（免費）：\n" +
            "1. 到 developers.facebook.com 用 Facebook 帳號登入，建立一個應用程式。\n" +
            "2. 打開「Graph API 測試工具」，選你的應用程式，在權限加上 pages_show_list、pages_read_engagement、pages_read_user_content，按「Generate Access Token」。\n" +
            "3. 複製權杖，到「存取權杖偵錯工具」貼上，按「延長存取權杖」，把新的長期權杖貼到上面。\n" +
            "APP 會自動換成粉絲專頁專用、不會過期的權杖，原本的權杖不會存下來。",
        )
        ErrorText(error)
      }
    },
    confirmButton = {
      TextButton(enabled = !working, onClick = {
        error = null
        val p = picked
        if (p != null) {
          onSave(cfg.copy(fbPageId = p.id, fbPageName = p.name, fbPageToken = p.token))
          return@TextButton
        }
        if (token.isBlank()) { error = "請貼上存取權杖"; return@TextButton }
        working = true
        scope.launch {
          val result = withContext(Dispatchers.IO) { runCatching { FacebookApi.pagesForToken(token) } }
          working = false
          result.onSuccess { list ->
            pages = list
            if (list.size == 1) picked = list[0]
          }.onFailure { e ->
            error = when {
              e is com.meikou.live.ApiError && e.reason == "190" -> "權杖無效或已過期，請重新產生"
              e is java.io.IOException -> "網路連線失敗，請稍後再試"
              else -> e.message ?: "讀取失敗"
            }
          }
        }
      }) {
        Text(
          when { working -> "讀取中…"; picked != null -> "儲存"; else -> "讀取粉絲專頁" },
          color = C.Text, fontWeight = FontWeight.Bold,
        )
      }
    },
    dismissButton = {
      Row {
        if (cfg.fbReady) TextButton(onClick = {
          onSave(cfg.copy(fbPageId = "", fbPageName = "", fbPageToken = ""))
        }) { Text("清除", color = C.Muted) }
        TextButton(onClick = onDismiss) { Text("取消", color = C.Muted) }
      }
    },
  )
}
