package com.meikou.live

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlin.concurrent.thread

/**
 * 內建 Tailscale：手機不用另外安裝 Tailscale App。
 *
 * 實際連線是 Go 寫的 tailnet 元件（Tailscale 官方 tsnet，BSD-3-Clause，用 gomobile 編成 .aar）。
 * 網路堆疊在 APP 裡執行，不需要 VPN 權限，只有連導播機的連線走 tailnet。
 * 連導播機的 Tailscale 位址（100.64.0.0/10）時，元件在手機 127.0.0.1 開一個轉送埠，
 * Tally（TCP）與 SRT（UDP）改連這個本機埠就會走 tailnet。
 *
 * 登入：瀏覽器登入（預設）、登入金鑰（只用這一次，不存檔）、自架 Headscale 網址。
 * 登入資料存在 APP 私有資料夾 files/tailnet，下次開 APP 自動連上。
 */
object BuiltinTailscale {
  var enabled by mutableStateOf(false); private set
  var controlUrl by mutableStateOf(""); private set
  var state by mutableStateOf("Off"); private set
  var authUrl by mutableStateOf(""); private set
  var ip by mutableStateOf(""); private set
  var error by mutableStateOf(""); private set

  /** 已連上 tailnet（JVM 單元測試裡一定是 false，不會載入原生元件） */
  @Volatile var running = false; private set

  private var app: Context? = null
  private val main by lazy { Handler(Looper.getMainLooper()) }
  @Volatile private var polling = false

  private const val PREFS = "meikou_live"

  fun init(context: Context) {
    if (app != null) return
    app = context.applicationContext
    val p = prefs() ?: return
    controlUrl = p.getString("ts_control_url", "") ?: ""
    if (p.getBoolean("ts_enabled", false)) changeEnabled(true)
  }

  private fun prefs() = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

  fun changeEnabled(on: Boolean) {
    prefs()?.edit()?.putBoolean("ts_enabled", on)?.apply()
    enabled = on
    if (on) launch("") else stop()
  }

  /** 用登入金鑰登入（金鑰只交給元件這一次，不存檔） */
  fun loginWithKey(key: String) {
    prefs()?.edit()?.putBoolean("ts_enabled", true)?.apply()
    enabled = true
    launch(key.trim())
  }

  /** 自架 Headscale 網址；空白＝Tailscale 官方 */
  fun updateControlUrl(url: String) {
    val u = url.trim()
    prefs()?.edit()?.putString("ts_control_url", u)?.apply()
    controlUrl = u
    if (enabled) launch("")
  }

  fun logout() {
    thread(name = "tailnet-logout", isDaemon = true) {
      runCatching { tailnet.Tailnet.logout() }.onFailure { e -> main.post { error = e.message ?: "登出失敗" } }
    }
  }

  private fun hostName(): String {
    val m = (Build.MODEL ?: "android").lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-')
    return "meikou-phone-" + m.ifEmpty { "android" }.take(40)
  }

  private fun launch(authKey: String) {
    val ctx = app ?: return
    val dir = File(ctx.filesDir, "tailnet").absolutePath
    val host = hostName()
    val server = controlUrl
    state = "Starting"; error = ""; authUrl = ""; ip = ""
    running = false
    thread(name = "tailnet-start", isDaemon = true) {
      val r = runCatching { tailnet.Tailnet.start(dir, host, server, authKey) }
      r.exceptionOrNull()?.let { e -> main.post { state = "Error"; error = e.message ?: e.toString() } }
    }
    startPolling()
  }

  private fun stop() {
    running = false
    state = "Off"; authUrl = ""; ip = ""; error = ""
    thread(name = "tailnet-stop", isDaemon = true) { runCatching { tailnet.Tailnet.stop() } }
  }

  /** 每秒讀一次元件狀態，更新畫面 */
  private fun startPolling() {
    if (polling) return
    polling = true
    thread(name = "tailnet-poll", isDaemon = true) {
      while (enabled) {
        val s = runCatching { tailnet.Tailnet.state() }.getOrDefault("Error")
        val u = runCatching { tailnet.Tailnet.authURL() }.getOrDefault("")
        val a = runCatching { tailnet.Tailnet.ip() }.getOrDefault("")
        val e = runCatching { tailnet.Tailnet.lastError() }.getOrDefault("")
        running = enabled && s == "Running"
        main.post {
          if (enabled) { state = s; authUrl = u; ip = a; error = e }
        }
        Thread.sleep(1000)
      }
      polling = false
    }
  }

  /** 狀態說明（畫面用） */
  fun statusText(): String {
    val server = if (controlUrl.isBlank()) "Tailscale" else "自架伺服器"
    return when (state) {
      "Off" -> "關閉"
      "Starting" -> "連線中…"
      "NeedsLogin" -> if (authUrl.isBlank()) "需要登入，正在取得登入網址…" else "請按「登入」，在瀏覽器登入你的 $server 帳號（和電腦同一個）"
      "Running" -> "已連線（$ip），掃描 QR Code 就能從任何網路連回導播機"
      else -> "發生錯誤：" + error.ifBlank { "未知" }
    }
  }

  /**
   * 要連的導播機位址：Tailscale 位址而且內建 Tailscale 已連上時，改成手機本機的轉送埠；
   * 其他情況照原樣（區網、外網，或手機另外裝了 Tailscale App）。在背景執行緒呼叫。
   */
  fun route(host: String, port: Int, udp: Boolean): Pair<String, Int> {
    if (!running || StudioLink.hostKind(host) != HostKind.TAILSCALE) return host to port
    val remote = "$host:$port"
    val local = runCatching {
      if (udp) tailnet.Tailnet.forwardUDP(remote) else tailnet.Tailnet.forwardTCP(remote)
    }.getOrNull() ?: return host to port
    return "127.0.0.1" to local.toInt()
  }

  /** 經內建 Tailscale 試連導播機的 TCP 埠；連得上回傳 null，否則回傳原因。只在 running 時有意義 */
  fun probe(host: String, port: Int, timeoutMs: Int): String? =
    runCatching { tailnet.Tailnet.probe("$host:$port", timeoutMs.toLong()) }.exceptionOrNull()?.let { it.message ?: "連不上" }
}

/** srt://host:port?…  的 host 與 port；不是 srt 網址回傳 null */
fun srtHostPort(url: String): Pair<String, Int>? {
  if (!url.startsWith("srt://", ignoreCase = true)) return null
  val hp = url.substring(6).substringBefore('?').substringBefore('/')
  val i = hp.lastIndexOf(':')
  if (i <= 0) return null
  val port = hp.substring(i + 1).toIntOrNull() ?: return null
  return hp.substring(0, i) to port
}

/** 把 srt 網址的 host:port 換掉，其餘（streamid、passphrase）保留 */
fun srtReplaceHostPort(url: String, host: String, port: Int): String {
  val hp = srtHostPort(url) ?: return url
  return url.replaceFirst("${hp.first}:${hp.second}", "$host:$port")
}
