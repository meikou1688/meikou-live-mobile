package com.meikou.live.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meikou.live.Controls
import com.meikou.live.StreamController
import com.meikou.live.Updater
import kotlin.math.roundToInt

/** GitHub 版：直接問系統要不要讓這個 APP 不受省電限制 */
internal fun batteryIntents(app: Uri) = arrayOf(
  Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app),
  Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
)
internal val BATTERY_HINT: String? = null

/** 軟體更新：目前版本、檢查、下載進度、安裝；自動檢查／自動下載開關 */
@Composable
internal fun UpdateSection(c: StreamController, k: Controls, set: (Controls) -> Unit) {
  val u = c.updater
  val context = LocalContext.current
  val busy = c.isBusy
  Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("目前版本 v${u.current}", color = C.Text, fontSize = 15.sp)
    when (val st = u.state) {
      is Updater.State.Idle -> {}
      is Updater.State.Checking -> Text("正在檢查…", color = C.Muted, fontSize = 13.sp)
      is Updater.State.UpToDate -> Text("已經是最新版", color = C.Green, fontSize = 13.sp)
      is Updater.State.Failed -> Text(st.msg, color = Color(0xFFF2A33A), fontSize = 13.sp)
      is Updater.State.Available -> {
        Text("有新版 v${st.r.version}（約 ${st.r.apkSize / 1_000_000} MB）", color = C.Green, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        if (st.r.notes.isNotBlank()) Text(st.r.notes, color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp)
      }
      is Updater.State.Downloading -> {
        Text("下載中 ${(st.progress * 100).roundToInt()}%", color = C.Text, fontSize = 13.sp)
        LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth(), color = C.Green, trackColor = C.Border)
      }
      is Updater.State.Ready -> {
        Text("v${st.r.version} 已下載好，按「安裝」更新", color = C.Green, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        if (st.r.notes.isNotBlank()) Text(st.r.notes, color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp)
      }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      when (val st = u.state) {
        is Updater.State.Available ->
          PrimaryButton("下載新版", { u.download(st.r) }, Modifier.weight(1f), bg = C.Green, fg = Color.Black)
        is Updater.State.Ready ->
          PrimaryButton(if (busy) "結束直播／錄影後再安裝" else "安裝", {
            u.install(context, st.file)?.let { c.message = it }
          }, Modifier.weight(1f), bg = C.Green, fg = Color.Black, enabled = !busy)
        is Updater.State.Downloading, is Updater.State.Checking -> {}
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
