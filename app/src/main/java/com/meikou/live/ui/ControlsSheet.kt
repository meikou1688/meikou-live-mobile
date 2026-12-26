package com.meikou.live.ui

import androidx.compose.foundation.layout.heightIn
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meikou.live.BackupMedia
import com.meikou.live.CallDecliner
import com.meikou.live.Controls
import com.meikou.live.LayerKind
import com.meikou.live.R
import com.meikou.live.StreamController
import com.meikou.live.Voice
import com.meikou.live.WhiteBalance
import kotlin.math.roundToInt

/** 控制面板：閃光燈、麥克風、相機、檢視 + 直播／相機／音訊設定（照 PRISM 的「…」面板） */
@Composable
fun ControlsSheet(c: StreamController, landscape: Boolean, onClose: () -> Unit, onPlatforms: () -> Unit, onMic: () -> Unit) {
  val k = c.controls
  val set: (Controls) -> Unit = { c.updateControls(it) }
  var pro by remember { mutableStateOf(false) }
  val bgPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) c.setChromaImage(uri) }

  SheetFrame(landscape, onClose) {
    SheetHeader("控制面板", onClose)
    // 快速開關
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
      QuickToggle(R.drawable.ic_flash, "閃光燈", k.torch, enabled = !c.frontCamera && c.camInfo.hasFlash) { set(k.copy(torch = !k.torch)) }
      QuickToggle(if (c.micMuted) R.drawable.ic_mic_off else R.drawable.ic_mic, "麥克風", !c.micMuted) { c.toggleMic() }
      QuickToggle(R.drawable.ic_camera, "相機", !k.cameraOff) { set(k.copy(cameraOff = !k.cameraOff)) }
      QuickToggle(R.drawable.ic_fit, if (k.fill) "填滿" else "完整", true, labelOnly = true) { set(k.copy(fill = !k.fill)) }
    }
    if (k.cameraOff) Hint("相機畫面已關閉（直播變黑），圖層和聲音照常送出。")

    Row(
      Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Surface).clickable(onClick = onPlatforms).padding(horizontal = 16.dp, vertical = 14.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text("直播平台與畫質", color = C.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
      Text("›", color = C.Muted, fontSize = 18.sp)
    }

    SectionLabel("直播")
    Card {
      ToggleLine("直播狀態列", "fps、位元率、電量、觀看人數、收音音量", k.showStats) { set(k.copy(showStats = it)) }
      Divider()
      ToggleLine("自動儲存影片", "直播時同時在手機錄一份，存到相簿", k.autoSave) { set(k.copy(autoSave = it)) }
      Divider()
      ToggleLine("遙控器／音量鍵", "音量＋、藍牙自拍遙控器、Enter＝主按鈕（開始錄影／直播、停止錄影）；音量－＝麥克風靜音", k.remote) { set(k.copy(remote = it)) }
    }

    LiveGuardCard(c, k, set)

    SectionLabel("相機")
    Card {
      ToggleLine("前鏡頭左右翻轉", "像照鏡子一樣；文字、圖層不會跟著反過來", k.mirrorFront) { set(k.copy(mirrorFront = it)) }
      Divider()
      ToggleLine("防手震", "電子＋光學防手震（手機支援的話）", k.stabilization) { set(k.copy(stabilization = it)) }
      Divider()
      Line("對焦") {
        ChipRow(listOf(false to "AF 自動", true to "MF 手動"), k.manualFocus, enabled = c.camInfo.minFocus > 0f) { c.setManualFocus(it) }
      }
      if (k.manualFocus) {
        SliderLine("遠", "近", k.focus, 0f..1f, onDrag = { c.previewFocus(it) }) { c.commitFocus() }
        Hint("關掉這個面板後，畫面上也有對焦條：邊拖邊看，清楚的邊緣會變綠色。")
      }
      Divider()
      Row(Modifier.fillMaxWidth().height(52.dp).clickable { pro = !pro }, verticalAlignment = Alignment.CenterVertically) {
        Text("相機 Pro", color = C.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text(if (pro) "收起" else "曝光、白平衡、ISO  ›", color = C.Muted, fontSize = 13.sp)
      }
      if (pro) {
        if (!k.manualExposure) {
          val ev = c.camInfo
          if (ev.evMax > ev.evMin) {
            Text("曝光補償 ${"%+.1f".format(k.exposure * ev.evStep)} EV", color = C.Muted, fontSize = 13.sp)
            SliderLine("暗", "亮", k.exposure.toFloat(), ev.evMin.toFloat()..ev.evMax.toFloat()) { set(k.copy(exposure = it.roundToInt())) }
          }
          ToggleLine("鎖定曝光", "固定目前的亮度，不隨畫面變化", k.aeLock) { set(k.copy(aeLock = it)) }
        }
        Text("白平衡", color = C.Muted, fontSize = 13.sp)
        ChipRow(WhiteBalance.entries.map { it to it.label }, k.whiteBalance) { set(k.copy(whiteBalance = it)) }
        ToggleLine("鎖定白平衡", "固定目前的色溫", k.awbLock) { set(k.copy(awbLock = it)) }
        if (c.camInfo.manualSensor) {
          ToggleLine("手動 ISO／快門", "專業模式：自己設定感光度和快門", k.manualExposure) { set(k.copy(manualExposure = it)) }
          if (k.manualExposure) {
            Text("ISO ${k.iso}", color = C.Muted, fontSize = 13.sp)
            SliderLine("${c.camInfo.isoMin}", "${c.camInfo.isoMax}", k.iso.toFloat(), c.camInfo.isoMin.toFloat()..c.camInfo.isoMax.toFloat()) {
              set(k.copy(iso = (it / 50f).roundToInt() * 50))
            }
            Text("快門", color = C.Muted, fontSize = 13.sp)
            ChipRow(listOf(30, 50, 60, 100, 125, 250, 500, 1000).map { it to "1/$it" }, k.shutter) { set(k.copy(shutter = it)) }
          }
        }
      }
      Divider()
      ToggleLine("綠幕去背（色度鍵）", "把綠色背景換成圖片或純色", k.chroma) { set(k.copy(chroma = it)) }
      if (k.chroma) {
        Text("背景", color = C.Muted, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          listOf("#101114", "#FFFFFF", "#1E3A8A", "#2FD1A4").forEach { hex ->
            val on = k.chromaBg == "color:$hex"
            Box(Modifier.size(32.dp).clip(CircleShape).background(Color(android.graphics.Color.parseColor(hex)))
              .border(if (on) 3.dp else 1.dp, if (on) C.Red else C.Border, CircleShape)
              .clickable { set(k.copy(chromaBg = "color:$hex")) })
          }
          Text(if (k.chromaBg.startsWith("color:")) "選相簿圖片" else "換一張圖片", color = C.Blue, fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable {
              bgPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }.padding(8.dp))
        }
        Text("去背強度", color = C.Muted, fontSize = 13.sp)
        SliderLine("弱", "強", k.chromaSensitive, 0.8f..8f) { set(k.copy(chromaSensitive = it)) }
      }
    }

    SectionLabel("音訊")
    Card {
      Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onMic), verticalAlignment = Alignment.CenterVertically) {
        Text("聲音開關、收音來源", color = C.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text((c.mics.current?.name ?: "手機麥克風") + "  ›", color = C.Muted, fontSize = 14.sp)
      }
      Divider()
      ToggleLine("噪音抑制", "降低冷氣、風扇等背景雜音（下次開始直播／錄影時生效）", k.noiseSuppress) { set(k.copy(noiseSuppress = it)) }
      Divider()
      Text("音訊混音器", color = C.Text, fontSize = 15.sp, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
      AudioSwitches(c)
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("麥克風", color = C.Muted, fontSize = 13.sp, modifier = Modifier.width(64.dp))
        Box(Modifier.weight(1f)) { SliderLine(null, "${(k.micGain * 100).roundToInt()}%", k.micGain, 0f..2f) { set(k.copy(micGain = it)) } }
      }
      c.layers.filter { it.kind == LayerKind.MUSIC || it.kind == LayerKind.VIDEO }.forEach { l ->
        var v by remember(l.id) { mutableFloatStateOf(l.volume) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(l.name, color = C.Muted, fontSize = 13.sp, maxLines = 1, modifier = Modifier.width(64.dp))
          Slider(v, { v = it }, onValueChangeFinished = { c.updateLayer(l.copy(volume = v)) }, modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = C.Red, inactiveTrackColor = C.Border))
          Text("${(v * 100).roundToInt()}%", color = C.Muted, fontSize = 12.sp, modifier = Modifier.width(40.dp))
        }
      }
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(vertical = 6.dp)) {
        Text("送出的總音量", color = C.Muted, fontSize = 12.sp); AudioMeter(c)
      }
      Divider()
      Text("變聲器", color = C.Text, fontSize = 15.sp, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
      ChipRow(Voice.entries.map { it to it.label }, k.voice) { set(k.copy(voice = it)) }
      Hint("只改麥克風的聲音，音樂和影片不受影響。")
    }

    SectionLabel("軟體更新")
    Card { UpdateSection(c, k) { set(it) } }
    Hint("目前不支援：RTMP 影片來源、網頁小工具、播放清單（之後再加）。")
  }
}

@Composable
private fun QuickToggle(icon: Int, label: String, on: Boolean, enabled: Boolean = true, labelOnly: Boolean = false, onClick: () -> Unit) {
  Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(72.dp)) {
    Box(
      Modifier.size(56.dp).clip(CircleShape)
        .background(if (!enabled) Color.Transparent else if (on && !labelOnly) C.Text else Color.Transparent)
        .border(1.dp, if (enabled) C.Border else C.Line, CircleShape)
        .clickable(enabled = enabled, role = Role.Switch, onClick = onClick),
      contentAlignment = Alignment.Center,
    ) {
      Icon(painterResource(icon), label, tint = if (!enabled) C.Border else if (on && !labelOnly) C.Bg else C.Text, modifier = Modifier.size(24.dp))
    }
    Text(label, color = if (enabled) C.Text else C.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
    Text(if (labelOnly) "" else if (on) "開" else "關", color = C.Muted, fontSize = 11.sp)
  }
}

@Composable
private fun ToggleLine(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
  Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 10.dp)) {
      Text(title, color = C.Text, fontSize = 15.sp)
      Text(desc, color = C.Muted, fontSize = 12.sp, lineHeight = 17.sp)
    }
    MSwitch(checked, onChange)
  }
}

@Composable
private fun Line(title: String, content: @Composable () -> Unit) {
  Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(title, color = C.Text, fontSize = 15.sp, modifier = Modifier.weight(1f)); content()
  }
}

@Composable
private fun SliderLine(
  left: String?, right: String, value: Float, range: ClosedFloatingPointRange<Float>,
  /** 拖的時候就要看到效果的（對焦）用這個；其他的放開才套用 */
  onDrag: ((Float) -> Unit)? = null,
  onDone: (Float) -> Unit,
) {
  var v by remember(value) { mutableFloatStateOf(value) }
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    left?.let { Text(it, color = C.Muted, fontSize = 12.sp) }
    Slider(v, { v = it; onDrag?.invoke(it) }, valueRange = range, onValueChangeFinished = { onDone(v) }, modifier = Modifier.weight(1f),
      colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = C.Red, inactiveTrackColor = C.Border))
    Text(right, color = C.Muted, fontSize = 12.sp)
  }
}

@Composable
private fun Hint(text: String) {
  Text(text, color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)
}

/** 軟體更新：目前版本、檢查、下載進度、安裝；自動檢查／自動下載開關 */
@Composable
private fun UpdateSection(c: StreamController, k: com.meikou.live.Controls, set: (com.meikou.live.Controls) -> Unit) {
  val u = c.updater
  val context = androidx.compose.ui.platform.LocalContext.current
  val busy = c.isBusy
  Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("目前版本 v${u.current}", color = C.Text, fontSize = 15.sp)
    when (val st = u.state) {
      is com.meikou.live.Updater.State.Idle -> {}
      is com.meikou.live.Updater.State.Checking -> Text("正在檢查…", color = C.Muted, fontSize = 13.sp)
      is com.meikou.live.Updater.State.UpToDate -> Text("已經是最新版", color = C.Green, fontSize = 13.sp)
      is com.meikou.live.Updater.State.Failed -> Text(st.msg, color = Color(0xFFF2A33A), fontSize = 13.sp)
      is com.meikou.live.Updater.State.Available -> {
        Text("有新版 v${st.r.version}（約 ${st.r.apkSize / 1_000_000} MB）", color = C.Green, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        if (st.r.notes.isNotBlank()) Text(st.r.notes, color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp)
      }
      is com.meikou.live.Updater.State.Downloading -> {
        Text("下載中 ${(st.progress * 100).roundToInt()}%", color = C.Text, fontSize = 13.sp)
        androidx.compose.material3.LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth(), color = C.Green, trackColor = C.Border)
      }
      is com.meikou.live.Updater.State.Ready -> {
        Text("v${st.r.version} 已下載好，按「安裝」更新", color = C.Green, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        if (st.r.notes.isNotBlank()) Text(st.r.notes, color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp)
      }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      when (val st = u.state) {
        is com.meikou.live.Updater.State.Available ->
          PrimaryButton("下載新版", { u.download(st.r) }, Modifier.weight(1f), bg = C.Green, fg = Color.Black)
        is com.meikou.live.Updater.State.Ready ->
          PrimaryButton(if (busy) "結束直播／錄影後再安裝" else "安裝", {
            u.install(context, st.file)?.let { c.message = it }
          }, Modifier.weight(1f), bg = C.Green, fg = Color.Black, enabled = !busy)
        is com.meikou.live.Updater.State.Downloading, is com.meikou.live.Updater.State.Checking -> {}
        else -> PrimaryButton("檢查更新", { u.check() }, Modifier.weight(1f), bg = C.Surface2, fg = C.Text)
      }
    }
    Divider()
    ToggleLine("自動檢查新版", "開 APP 時檢查（6 小時最多一次），有新版會提示", k.autoUpdate) { set(k.copy(autoUpdate = it)) }
    Divider()
    ToggleLine("Wi‑Fi 下自動下載", "有新版時先在 Wi‑Fi 下載好；安裝還是要你按，直播中不會打擾", k.autoUpdateDownload) { set(k.copy(autoUpdateDownload = it)) }
    Hint("新版從 GitHub（meikou1688/meikou-live-mobile）下載，會核對檔案雜湊；系統也會確認是同一把金鑰簽的才讓你覆蓋安裝，設定都會保留。")
  }
}

/** 直播不中斷：勿擾、拒接電話、背景執行 */
@Composable
private fun LiveGuardCard(c: StreamController, k: Controls, set: (Controls) -> Unit) {
  val context = LocalContext.current
  val checks = c.resumes // 從系統設定回來時重新檢查權限
  val quietAllowed = remember(checks) { c.quiet.allowed }
  val batteryOk = remember(checks) {
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
  }
  val callPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
    if (c.callDecliner.allowed) set(c.controls.copy(declineCalls = true))
    else c.message = "沒有允許電話權限，不能自動拒接"
  }
  fun open(vararg intents: Intent) {
    if (intents.none { i -> runCatching { context.startActivity(i) }.isSuccess }) c.message = "這支手機打不開這個設定頁，請到系統設定裡找"
  }

  SectionLabel("直播不中斷")
  Card {
    ToggleLine("直播中自動勿擾", "來電、簡訊、通知不出聲也不跳出來，直播結束自動恢復", k.quietLive) { set(k.copy(quietLive = it)) }
    if (k.quietLive && !quietAllowed) {
      PrimaryButton("允許勿擾模式（只要一次）", { open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) },
        Modifier.fillMaxWidth().padding(vertical = 8.dp), bg = C.Green, fg = Color.Black)
    }
    if (CallDecliner.supported) {
      Divider()
      ToggleLine("直播中自動拒接電話", "所有一般來電都會直接掛斷；LINE 等 APP 的通話不能代為拒接", k.declineCalls) {
        if (it && !c.callDecliner.allowed) callPermission.launch(CallDecliner.PERMISSIONS) else set(k.copy(declineCalls = it))
      }
    }
    Divider()
    val b = k.backup
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) c.setBackupMedia(it, video = true) }
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) c.setBackupMedia(it, video = false) }
    ToggleLine("相機中斷時播備用影片", "相機被視訊電話等 APP 拿走太久時，直播自動改播影片或音樂，恢復後自動切回", b.on) {
      set(k.copy(backup = b.copy(on = it)))
    }
    if (b.on) {
      Text(if (b.uri.isBlank()) "還沒選檔案，會顯示「訊號中斷」圖卡" else "${if (b.video) "影片" else "音樂"}：${b.name}",
        color = C.Text, fontSize = 13.sp, maxLines = 1)
      Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PrimaryButton("選影片", { videoPicker.launch(arrayOf("video/*")) }, Modifier.weight(1f), bg = C.Surface2, fg = C.Text)
        PrimaryButton("選音樂", { musicPicker.launch(arrayOf("audio/*")) }, Modifier.weight(1f), bg = C.Surface2, fg = C.Text)
      }
      Text("中斷多久後播放", color = C.Muted, fontSize = 13.sp)
      ChipRow(BackupMedia.SECONDS.map { it to "$it 秒" }, b.seconds) { set(k.copy(backup = b.copy(seconds = it))) }
      Hint("播放時麥克風會暫時關閉。手機自己沒有網路時，備用影片也送不出去；傳到導播機時，請在電腦版設定「斷線備用影片」。")
    }
    Divider()
    val app = Uri.fromParts("package", context.packageName, null)
    if (batteryOk) Hint("背景執行：已允許，切到別的 APP 時系統不會因為省電停掉直播。")
    else PrimaryButton("允許背景直播", {
      open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app), Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }, Modifier.fillMaxWidth().padding(vertical = 8.dp), bg = C.Surface2, fg = C.Text)
    if (Build.MANUFACTURER.equals("vivo", true) || Build.BRAND.equals("iqoo", true)) {
      Hint("vivo 手機另外要到「設定 → 電池 → 背景耗電管理」，把 Meikou Live Mobile 設成允許（名稱會因系統版本不同）。")
      PrimaryButton("打開這個 APP 的系統設定", { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)) },
        Modifier.fillMaxWidth().padding(vertical = 8.dp), bg = C.Surface2, fg = C.Text)
    }
  }
}
