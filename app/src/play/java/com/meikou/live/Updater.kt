package com.meikou.live

import android.content.Context

/**
 * Google Play 版：新版一律由 Google Play 更新。
 * Google Play 不准 APP 自己下載、安裝新版，所以這裡沒有檢查、下載、安裝的程式，也不會連到 GitHub。
 */
class Updater(app: Context, @Suppress("UNUSED_PARAMETER") post: (() -> Unit) -> Unit) {
  data class Release(val version: String)

  val current: String = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "0"

  @Suppress("UNUSED_PARAMETER")
  fun checkIfDue(autoDownload: Boolean, onFound: (Release) -> Unit) {}
}
