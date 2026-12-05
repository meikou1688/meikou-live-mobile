package com.meikou.live

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * 檢查與安裝新版：讀 GitHub Releases（meikou1688/meikou-live-mobile）最新版，
 * 有新版就提示；下載後核對 SHA256.txt 的雜湊，再交給系統安裝程式（使用者按「安裝」才會裝，
 * 而且系統會確認簽名和現在裝的是同一把金鑰）。直播／錄影中不會跳出安裝。
 */
class Updater(private val app: Context, private val post: (() -> Unit) -> Unit) {

  data class Release(val version: String, val notes: String, val apkUrl: String, val apkSize: Long, val shaUrl: String?, val page: String)

  sealed interface State {
    data object Idle : State
    data object Checking : State
    data object UpToDate : State
    data class Available(val r: Release) : State
    data class Downloading(val r: Release, val progress: Float) : State
    data class Ready(val r: Release, val file: File) : State
    data class Failed(val msg: String) : State
  }

  var state by mutableStateOf<State>(State.Idle); private set
  val current: String = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "0"
  private val prefs = app.getSharedPreferences("meikou_update", Context.MODE_PRIVATE)
  @Volatile private var working = false

  /** 開 APP 時呼叫：距離上次檢查超過 6 小時才連網 */
  fun checkIfDue(autoDownload: Boolean, onFound: (Release) -> Unit) {
    val last = prefs.getLong("lastCheck", 0)
    if (System.currentTimeMillis() - last < 6 * 3600_000L) {
      // 之前已下載好的新版還在，就直接提示安裝
      restoreDownloaded()?.let { onFound(it) }
      return
    }
    check(silent = true) { r -> onFound(r); if (autoDownload && onUnmetered()) download(r) }
  }

  fun check(silent: Boolean = false, onFound: (Release) -> Unit = {}) {
    if (working) return
    working = true
    if (!silent) state = State.Checking
    thread(name = "update-check", isDaemon = true) {
      val result = runCatching { fetchLatest() }
      post {
        working = false
        prefs.edit().putLong("lastCheck", System.currentTimeMillis()).apply()
        result.fold(
          onSuccess = { r ->
            if (r != null && isNewer(r.version, current)) {
              state = restoreDownloaded()?.takeIf { it.version == r.version }?.let { State.Ready(it, apkFile(it.version)) } ?: State.Available(r)
              onFound(r)
            } else if (!silent) state = State.UpToDate else if (state is State.Checking) state = State.Idle
          },
          onFailure = { e -> if (!silent) state = State.Failed("檢查失敗：${e.message ?: "網路不通"}") },
        )
      }
    }
  }

  fun download(r: Release) {
    if (working) return
    working = true
    state = State.Downloading(r, 0f)
    thread(name = "update-download", isDaemon = true) {
      val result = runCatching {
        val dir = File(app.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { if (it.name != apkFile(r.version).name) it.delete() }
        val part = File(dir, "download.part")
        httpGet(r.apkUrl) { conn ->
          val total = conn.contentLengthLong.takeIf { it > 0 } ?: r.apkSize
          var got = 0L; var lastPost = 0L
          conn.inputStream.use { input -> part.outputStream().use { out ->
            val buf = ByteArray(64 * 1024)
            while (true) {
              val n = input.read(buf); if (n < 0) break
              out.write(buf, 0, n); got += n
              val now = System.currentTimeMillis()
              if (now - lastPost > 250 && total > 0) { lastPost = now; val p = got.toFloat() / total; post { state = State.Downloading(r, p) } }
            }
          } }
        }
        // 核對雜湊：發佈頁的 SHA256.txt
        r.shaUrl?.let { url ->
          val expected = parseSha(httpText(url), "MeikouLiveMobile-v${r.version}.apk")
          val actual = sha256(part)
          if (expected != null && !expected.equals(actual, ignoreCase = true)) { part.delete(); error("檔案核對不符，已刪除，請重新下載") }
        }
        val apk = apkFile(r.version); apk.delete(); part.renameTo(apk)
        prefs.edit().putString("readyVersion", r.version).putString("readyNotes", r.notes).putString("readyPage", r.page).apply()
        apk
      }
      post {
        working = false
        state = result.fold({ State.Ready(r, it) }, { State.Failed("下載失敗：${it.message ?: "網路不通"}") })
      }
    }
  }

  /** 交給系統安裝程式。第一次會先請使用者允許「安裝不明應用程式」 */
  fun install(activity: Context, file: File): String? {
    if (Build.VERSION.SDK_INT >= 26 && !app.packageManager.canRequestPackageInstalls()) {
      runCatching {
        activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
      }
      return "請允許 Meikou Live Mobile「安裝不明應用程式」，回來後再按一次「安裝」"
    }
    return runCatching {
      val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
      activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
      null
    }.getOrElse { "無法開啟安裝程式：${it.message}" }
  }

  private fun apkFile(v: String) = File(File(app.cacheDir, "updates"), "MeikouLiveMobile-v$v.apk")

  private fun restoreDownloaded(): Release? {
    val v = prefs.getString("readyVersion", null) ?: return null
    val f = apkFile(v)
    if (!isNewer(v, current) || !f.exists()) { prefs.edit().remove("readyVersion").apply(); f.delete(); return null }
    val r = Release(v, prefs.getString("readyNotes", "").orEmpty(), "", f.length(), null, prefs.getString("readyPage", "").orEmpty())
    state = State.Ready(r, f)
    return r
  }

  private fun onUnmetered(): Boolean = runCatching {
    val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
    cm.isActiveNetworkMetered.not()
  }.getOrDefault(false)

  private fun fetchLatest(): Release? = parseRelease(httpText(LATEST_API))

  private fun <T> httpGet(url: String, read: (HttpURLConnection) -> T): T {
    var u = URL(url)
    repeat(6) {
      // 只接受 https（GitHub 下載會轉到 objects.githubusercontent.com，也是 https）
      if (u.protocol != "https") error("不安全的下載位址")
      val conn = (u.openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 20_000; instanceFollowRedirects = false
        setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream, */*")
        setRequestProperty("User-Agent", "MeikouLiveMobile/$current")
      }
      try {
        val code = conn.responseCode
        if (code in 300..399) { u = URL(u, conn.getHeaderField("Location") ?: error("轉址錯誤")); return@repeat }
        if (code != 200) error("伺服器回應 $code")
        return read(conn)
      } finally { conn.disconnect() }
    }
    error("轉址太多次")
  }

  private fun httpText(url: String): String = httpGet(url) { it.inputStream.bufferedReader().readText() }

  companion object {
    const val REPO = "meikou1688/meikou-live-mobile"
    const val LATEST_API = "https://api.github.com/repos/$REPO/releases/latest"

    /** 比較版本號：0.10.0 > 0.9.9；前面的 v 和後面的 -beta 不影響 */
    fun isNewer(latest: String, current: String): Boolean {
      fun parts(v: String) = v.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
      val a = parts(latest); val b = parts(current)
      for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
      }
      return false
    }

    /** 解析 GitHub Releases API；找 MeikouLiveMobile-v*.apk 和 SHA256.txt */
    fun parseRelease(json: String): Release? {
      val o = JSONObject(json)
      if (o.optBoolean("draft") || o.optBoolean("prerelease")) return null
      val tag = o.optString("tag_name").ifBlank { return null }
      val assets = o.optJSONArray("assets") ?: return null
      var apk: JSONObject? = null; var sha: String? = null
      for (i in 0 until assets.length()) {
        val a = assets.getJSONObject(i); val name = a.optString("name")
        if (name.endsWith(".apk") && name.startsWith("MeikouLiveMobile")) apk = a
        if (name == "SHA256.txt") sha = a.optString("browser_download_url")
      }
      apk ?: return null
      val url = apk.optString("browser_download_url")
      if (!url.startsWith("https://github.com/$REPO/releases/download/")) return null
      return Release(tag.removePrefix("v"), notesOf(o.optString("body")), url, apk.optLong("size"), sha, o.optString("html_url"))
    }

    /** 發佈說明裡「這一版更新」那段（去掉 markdown 符號） */
    fun notesOf(body: String): String {
      val lines = body.replace("\r", "").lines()
      val start = lines.indexOfFirst { it.trim().startsWith("## 這一版更新") }
      if (start < 0) return ""
      return lines.drop(start + 1).takeWhile { !it.trim().startsWith("## ") }
        .map { it.trim().removePrefix("- ").removePrefix("* ").replace("**", "").replace(Regex("\\[([^]]+)]\\([^)]+\\)"), "$1") }
        .filter { it.isNotBlank() }.joinToString("\n").take(800)
    }

    fun parseSha(text: String, fileName: String): String? =
      text.lines().map { it.trim().split(Regex("\\s+")) }.firstOrNull { it.size >= 2 && it[1].trimStart('*') == fileName }?.get(0)

    fun sha256(f: File): String {
      val md = MessageDigest.getInstance("SHA-256")
      f.inputStream().use { i -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
      return md.digest().joinToString("") { "%02x".format(it) }
    }
  }
}
