package com.meikou.live

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

/**
 * 內建 Tailscale：手機不用另外安裝 Tailscale App。
 *
 * Tailscale 核心（Go，Tailscale 官方 tsnet，BSD-3-Clause）在獨立程序 TailnetService（:tailnet）裡執行，
 * 就算它當掉，APP 本身也不會關閉；當機原因會寫在 files/tailnet/crash.txt，面板上看得到、可以複製。
 * 主程序透過 127.0.0.1 的控制介面（附隨機權杖）查狀態、開轉送埠、試連。
 * 連導播機的 Tailscale 位址（100.64.0.0/10）時，在手機 127.0.0.1 開轉送埠，Tally（TCP）與 SRT（UDP）改連本機埠。
 *
 * 安全啟動：只有「這一版曾經成功啟動過」（ts_ok_2）才會在開 APP 時自動連線；
 * 內建 Tailscale 當掉時會自動關閉開關，不會讓 APP 一打開就出問題。
 */
object BuiltinTailscale {
  var enabled by mutableStateOf(false); private set
  var controlUrl by mutableStateOf(""); private set
  var state by mutableStateOf("Off"); private set
  var authUrl by mutableStateOf(""); private set
  var ip by mutableStateOf(""); private set
  var error by mutableStateOf(""); private set
  /** 上次當機的內容（可以複製給開發者） */
  var crashReport by mutableStateOf(""); private set

  /** 已連上 tailnet（JVM 單元測試裡一定是 false） */
  @Volatile var running = false; private set

  private var app: Context? = null
  private val main by lazy { Handler(Looper.getMainLooper()) }
  @Volatile private var session = 0
  @Volatile private var ctlPort = 0
  @Volatile private var ctlToken = ""
  private var connection: ServiceConnection? = null

  private const val PREFS = "meikou_live"
  private const val OK_KEY = "ts_ok_2"

  private fun dir(): File? = app?.let { File(it.filesDir, "tailnet") }
  private fun prefs() = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

  fun init(context: Context) {
    if (app != null) return
    app = context.applicationContext
    val p = prefs() ?: return
    controlUrl = p.getString("ts_control_url", "") ?: ""
    crashReport = readCrash()
    // 0.8.0 開了內建 Tailscale 會讓 APP 當掉：這一版沒成功啟動過就不自動連線
    if (p.getBoolean("ts_enabled", false) && p.getBoolean(OK_KEY, false)) changeEnabled(true)
    else if (p.getBoolean("ts_enabled", false)) p.edit().putBoolean("ts_enabled", false).apply()
  }

  fun changeEnabled(on: Boolean) {
    prefs()?.edit()?.putBoolean("ts_enabled", on)?.apply()
    enabled = on
    if (on) launch("") else stop("Off")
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
      call("/logout")?.optString("error")?.takeIf { it.isNotBlank() }?.let { e -> main.post { error = e } }
    }
  }

  fun clearCrash() {
    crashReport = ""
    runCatching { File(dir(), "crash.txt").delete() }
  }

  private fun hostName(): String {
    val m = (Build.MODEL ?: "android").lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-')
    return "meikou-phone-" + m.ifEmpty { "android" }.take(40)
  }

  private fun readCrash(): String =
    runCatching { File(dir(), "crash.txt").readText().trim().take(6000) }.getOrDefault("")

  private fun launch(authKey: String) {
    val ctx = app ?: return
    unbind()
    val s = ++session
    val d = dir() ?: return
    d.mkdirs()
    runCatching { File(d, "control.json").delete() }
    runCatching { File(d, "crash.txt").delete() }
    ctlPort = 0; ctlToken = ""
    state = "Starting"; error = ""; authUrl = ""; ip = ""
    running = false
    val intent = Intent(ctx, TailnetService::class.java)
      .putExtra(TailnetService.EXTRA_DIR, d.absolutePath)
      .putExtra(TailnetService.EXTRA_HOST, hostName())
      .putExtra(TailnetService.EXTRA_SERVER, controlUrl)
      .putExtra(TailnetService.EXTRA_KEY, authKey)
    val conn = object : ServiceConnection {
      override fun onServiceConnected(name: ComponentName?, service: IBinder?) {}
      override fun onServiceDisconnected(name: ComponentName?) {
        // 獨立程序結束了：當掉
        if (s == session) onCrashed()
      }
      override fun onBindingDied(name: ComponentName?) {
        if (s == session) onCrashed()
      }
    }
    connection = conn
    val flags = Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT
    if (!runCatching { ctx.bindService(intent, conn, flags) }.getOrDefault(false)) {
      connection = null
      state = "Error"; error = "無法啟動內建 Tailscale"
      return
    }
    poll(s)
  }

  private fun unbind() {
    val c = connection ?: return
    connection = null
    runCatching { app?.unbindService(c) }
  }

  private fun stop(newState: String) {
    session++
    unbind()
    running = false
    ctlPort = 0; ctlToken = ""
    state = newState; authUrl = ""; ip = ""
    if (newState == "Off") error = ""
  }

  private fun onCrashed() {
    val report = readCrash().ifBlank { "內建 Tailscale 的背景程序意外結束（沒有留下訊息）" }
    main.post {
      stop("Error")
      error = "內建 Tailscale 當掉了，已自動關閉。APP 其他功能不受影響。"
      crashReport = report
      enabled = false
      prefs()?.edit()?.putBoolean("ts_enabled", false)?.putBoolean(OK_KEY, false)?.apply()
    }
  }

  /** 每秒讀一次狀態，更新畫面 */
  private fun poll(s: Int) {
    thread(name = "tailnet-poll", isDaemon = true) {
      while (s == session) {
        if (ctlPort == 0) readControl()
        val st = if (ctlPort != 0) call("/status") else null
        if (st != null) {
          val ns = st.optString("state")
          running = s == session && ns == "Running"
          if (ns == "Running" || ns == "NeedsLogin") prefs()?.edit()?.putBoolean(OK_KEY, true)?.apply()
          main.post {
            if (s == session) {
              state = ns; authUrl = st.optString("authURL"); ip = st.optString("ip"); error = st.optString("error")
            }
          }
        }
        Thread.sleep(1000)
      }
    }
  }

  private fun readControl() {
    runCatching {
      val o = JSONObject(File(dir(), "control.json").readText())
      ctlToken = o.getString("token")
      ctlPort = o.getInt("port")
    }
  }

  /** 呼叫獨立程序的控制介面（背景執行緒） */
  private fun call(path: String, timeoutMs: Int = 3000): JSONObject? {
    val port = ctlPort
    if (port == 0) return null
    return runCatching {
      val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
      c.connectTimeout = 2000
      c.readTimeout = timeoutMs
      c.setRequestProperty("X-Meikou-Token", ctlToken)
      try { JSONObject(c.inputStream.bufferedReader().readText()) } finally { c.disconnect() }
    }.getOrNull()
  }

  /** 在背景執行緒跑，等它做完（Android 不准在主執行緒連網路，即使是本機） */
  private fun <T> offMain(timeoutMs: Long, block: () -> T): T? {
    if (Looper.myLooper() != Looper.getMainLooper()) return block()
    var r: T? = null
    val t = thread(name = "tailnet-call", isDaemon = true) { r = block() }
    t.join(timeoutMs)
    return r
  }

  /** 狀態說明（畫面用） */
  fun statusText(): String {
    val server = if (controlUrl.isBlank()) "Tailscale" else "自架伺服器"
    return when (state) {
      "Off" -> "關閉"
      "Starting" -> "連線中…"
      "NeedsLogin" -> if (authUrl.isBlank()) "需要登入，正在取得登入網址…" else "請按「登入」，在瀏覽器登入你的 $server 帳號（和電腦同一個）"
      "Running" -> "已連線（$ip），掃描 QR Code 就能從任何網路連回導播機"
      else -> error.ifBlank { "發生錯誤" }
    }
  }

  /**
   * 要連的導播機位址：Tailscale 位址而且內建 Tailscale 已連上時，改成手機本機的轉送埠；
   * 其他情況照原樣（區網、外網，或手機另外裝了 Tailscale App）。
   */
  fun route(host: String, port: Int, udp: Boolean): Pair<String, Int> {
    if (!running || StudioLink.hostKind(host) != HostKind.TAILSCALE) return host to port
    val remote = URLEncoder.encode("$host:$port", "UTF-8")
    val local = offMain(4000) { call("/forward?proto=${if (udp) "udp" else "tcp"}&remote=$remote")?.optInt("port", 0) } ?: 0
    return if (local > 0) "127.0.0.1" to local else host to port
  }

  /** 到導播機的連線方式（畫面顯示用）："直連"、"經中繼 tok"；查不到回傳 null。要在背景執行緒呼叫 */
  fun pathText(ip: String): String? {
    if (!running) return null
    val r = call("/path?ip=" + URLEncoder.encode(ip, "UTF-8")) ?: return null
    if (r.has("error")) return null
    return if (r.optBoolean("direct")) "直連" else "經中繼 " + r.optString("relay").ifBlank { "伺服器" }
  }

  /** 經內建 Tailscale 試連導播機的 TCP 埠；連得上回傳 null，否則回傳原因 */
  fun probe(host: String, port: Int, timeoutMs: Int): String? {
    val remote = URLEncoder.encode("$host:$port", "UTF-8")
    val r = offMain(timeoutMs + 2000L) { call("/probe?remote=$remote&timeout=$timeoutMs", timeoutMs + 1000) }
      ?: return "內建 Tailscale 沒有回應"
    return if (r.optBoolean("ok")) null else r.optString("error").ifBlank { "連不上" }
  }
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
