package com.meikou.live.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meikou.live.Controls
import com.meikou.live.StreamController

/** Google Play 版：不能直接要求省電例外，只帶使用者到系統設定自己改 */
internal fun batteryIntents(app: Uri) = arrayOf(
  Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app),
  Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
)
internal val BATTERY_HINT: String? = "打開後選「電池」，再選「無限制」（名稱會因手機不同）。"

/** 軟體更新：由 Google Play 處理，這裡只顯示版本和打開商店頁 */
@Composable
internal fun UpdateSection(c: StreamController, @Suppress("UNUSED_PARAMETER") k: Controls, @Suppress("UNUSED_PARAMETER") set: (Controls) -> Unit) {
  val context = LocalContext.current
  Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("目前版本 v${c.updater.current}", color = C.Text, fontSize = 15.sp)
    PrimaryButton("在 Google Play 查看更新", {
      val opened = listOf("market://details?id=${context.packageName}", "https://play.google.com/store/apps/details?id=${context.packageName}")
        .any { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isSuccess }
      if (!opened) c.message = "打不開 Google Play"
    }, Modifier.fillMaxWidth(), bg = C.Surface2, fg = C.Text)
    Hint("新版由 Google Play 自動更新，設定都會保留。")
  }
}
