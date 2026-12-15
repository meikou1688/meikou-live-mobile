package com.meikou.live

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

/**
 * 和 Meikou Live Studio 的區網協定（v1），對應 Studio 的 PhoneLink：
 *   搜尋  UDP 47800：廣播 {"t":"discover","v":1}，導播機回覆 {"t":"studio",…,"cams":[…]}
 *   Tally TCP 47801：送 {"t":"hello","id":…,"key":密碼}，之後收 {"t":"tally","state":"pgm|pvw|off"}
 *   QR Code：meikoulive://cam?v=1&h=IP1,IP2,外網IP&p=SRT埠&c=47801&id=uid&k=密碼&n=名稱
 *   h 可能同時有區網、Tailscale、外網位址，手機同時試連，哪個先通用哪個。
 */

data class StudioCam(val id: String, val name: String, val port: Int, val busy: Boolean, val key: String = "")
data class StudioInfo(val name: String, val host: String, val ctl: Int, val cams: List<StudioCam>)
data class QrLink(val hosts: List<String>, val port: Int, val ctl: Int, val id: String, val name: String, val key: String = "")

enum class TallyState { UNKNOWN, OFF, PREVIEW, PROGRAM }

/** QR Code 裡每個位址的種類 */
enum class HostKind(val label: String) { LAN("區網"), TAILSCALE("Tailscale"), PUBLIC("外網"), OTHER("其他") }

/** 試連一個位址的結果 */
data class Probe(val host: String, val kind: HostKind, val ok: Boolean, val error: String = "")

/** 掃描 QR Code 後的連線檢查：host＝連得上的位址；fallback＝都連不上時仍可直接送畫面試試的外網／Tailscale 位址 */
data class QrDiagnosis(val host: String?, val fallback: String?, val summary: String, val details: List<String>)

/** post：把狀態更新丟回主執行緒（APP 裡是 Handler.post，測試時直接執行） */
class StudioLink(private val post: (() -> Unit) -> Unit) {
  var studios by mutableStateOf<List<StudioInfo>>(emptyList()); private set
  var searching by mutableStateOf(false); private set
  var tally by mutableStateOf(TallyState.UNKNOWN); private set
  var tallyConnected by mutableStateOf(false); private set
  var tallyError by mutableStateOf<String?>(null); private set
  /** 最近一次掃描 QR Code 連不上的原因（面板關掉再打開也看得到） */
  var lastDiagnosis by mutableStateOf<QrDiagnosis?>(null)

  @Volatile private var discoverySession = 0
  @Volatile private var tallySession = 0
  @Volatile private var tallySocket: Socket? = null

  // ---------------- 區網搜尋 ----------------

  fun startDiscovery() {
    val s = ++discoverySession
    searching = true
    thread(name = "studio-discovery", isDaemon = true) {
      while (s == discoverySession) {
        val found = runCatching { discoverOnce(1500) }.getOrDefault(emptyList())
        post { if (s == discoverySession) studios = found }
        var left = 2500
        while (left > 0 && s == discoverySession) { Thread.sleep(250); left -= 250 }
      }
    }
  }

  fun stopDiscovery() {
    discoverySession++
    searching = false
  }

  // ---------------- Tally ----------------

  fun startTally(link: CameraLink, device: String) {
    stopTally()
    val s = tallySession
    tally = TallyState.UNKNOWN
    tallyError = null
    thread(name = "studio-tally", isDaemon = true) {
      while (s == tallySession) {
        try {
          Socket().use { sock ->
            tallySocket = sock
            // 內建 Tailscale 已連上、導播機是 Tailscale 位址時，走手機本機的轉送埠
            val (host, port) = BuiltinTailscale.route(link.ctlHost, link.ctlPort, udp = false)
            sock.connect(InetSocketAddress(host, port), 3000)
            sock.soTimeout = 15_000 // 導播機每 5 秒 ping 一次
            sock.tcpNoDelay = true
            val hello = JSONObject().put("t", "hello").put("v", 1).put("id", link.camId).put("key", link.passphrase)
              .put("name", link.name).put("device", device)
            sock.getOutputStream().write((hello.toString() + "\n").toByteArray())
            post { if (s == tallySession) { tallyConnected = true; tallyError = null; lastDiagnosis = null } }
            val reader = sock.getInputStream().bufferedReader()
            while (s == tallySession) {
              val line = reader.readLine() ?: break
              val msg = runCatching { JSONObject(line) }.getOrNull() ?: continue
              when (msg.optString("t")) {
                "tally" -> {
                  val st = when (msg.optString("state")) {
                    "pgm" -> TallyState.PROGRAM
                    "pvw" -> TallyState.PREVIEW
                    else -> TallyState.OFF
                  }
                  post { if (s == tallySession) tally = st }
                }
                "error" -> post { if (s == tallySession) tallyError = msg.optString("msg") }
              }
            }
          }
        } catch (_: SocketTimeoutException) {
        } catch (_: Exception) {
        }
        tallySocket = null
        post { if (s == tallySession) { tallyConnected = false; tally = TallyState.UNKNOWN } }
        var left = 2000
        while (left > 0 && s == tallySession) { Thread.sleep(250); left -= 250 }
      }
    }
  }

  fun stopTally() {
    tallySession++
    runCatching { tallySocket?.close() }
    tallySocket = null
    tallyConnected = false
    tally = TallyState.UNKNOWN
    tallyError = null
  }

  companion object {
    const val DISCOVERY_PORT = 47800
    const val CONTROL_PORT = 47801

    /** 廣播一次並收集 timeoutMs 內的回覆（在背景執行緒呼叫） */
    fun discoverOnce(timeoutMs: Int): List<StudioInfo> {
      val result = LinkedHashMap<String, StudioInfo>()
      DatagramSocket().use { sock ->
        sock.broadcast = true
        val payload = JSONObject().put("t", "discover").put("v", 1).put("app", "Meikou Live Mobile")
          .toString().toByteArray()
        for (addr in broadcastAddresses()) {
          runCatching { sock.send(DatagramPacket(payload, payload.size, addr, DISCOVERY_PORT)) }
        }
        val end = System.currentTimeMillis() + timeoutMs
        val buf = ByteArray(16 * 1024)
        while (true) {
          val left = (end - System.currentTimeMillis()).toInt()
          if (left <= 0) break
          sock.soTimeout = left
          val pkt = DatagramPacket(buf, buf.size)
          try { sock.receive(pkt) } catch (_: SocketTimeoutException) { break }
          val host = pkt.address?.hostAddress ?: continue
          parseStudio(String(pkt.data, 0, pkt.length), host)?.let { result[host] = it }
        }
      }
      return result.values.toList()
    }

    fun parseStudio(text: String, host: String): StudioInfo? {
      val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
      if (o.optString("t") != "studio") return null
      val arr = o.optJSONArray("cams")
      val cams = mutableListOf<StudioCam>()
      if (arr != null) for (i in 0 until arr.length()) {
        val c = arr.getJSONObject(i)
        cams += StudioCam(c.optString("id"), c.optString("name"), c.optInt("port"), c.optBoolean("busy"), c.optString("key"))
      }
      return StudioInfo(o.optString("name").ifBlank { host }, host, o.optInt("ctl", CONTROL_PORT), cams)
    }

    private fun broadcastAddresses(): List<InetAddress> {
      val list = mutableListOf<InetAddress>()
      runCatching {
        for (nif in NetworkInterface.getNetworkInterfaces()) {
          if (!nif.isUp || nif.isLoopback) continue
          for (ia in nif.interfaceAddresses) {
            if (ia.address is Inet4Address) ia.broadcast?.let { list += it }
          }
        }
      }
      list += InetAddress.getByName("255.255.255.255")
      return list.distinct()
    }

    /**
     * 掃 QR Code 後向導播機要全部手機攝影機，讓使用者自己選鏡頭代號（在背景執行緒呼叫）。
     * 用 QR Code 裡那台的 id＋密碼證明身分。舊版導播機不認得這個要求，會逾時回傳 null。
     */
    fun queryCams(host: String, ctl: Int, id: String, key: String, timeoutMs: Int = 3000): StudioInfo? {
      val (h, p) = BuiltinTailscale.route(host, ctl, udp = false)
      return runCatching {
        Socket().use { sock ->
          sock.connect(InetSocketAddress(h, p), timeoutMs)
          sock.soTimeout = timeoutMs
          val req = JSONObject().put("t", "list").put("v", 1).put("id", id).put("key", key).toString() + "\n"
          sock.getOutputStream().apply { write(req.toByteArray()); flush() }
          val reader = sock.getInputStream().bufferedReader()
          var result: StudioInfo? = null
          while (result == null) {
            val line = reader.readLine() ?: break
            if (line.length > 64 * 1024) break
            val o = runCatching { JSONObject(line) }.getOrNull() ?: continue
            when (o.optString("t")) {
              "studio" -> result = parseStudio(line, host)
              "error" -> break
            }
          }
          result
        }
      }.getOrNull()
    }

    /** 解析導播機畫面上的 QR Code */
    fun parseQr(text: String): QrLink? {
      val uri = runCatching { Uri.parse(text.trim()) }.getOrNull() ?: return null
      if (uri.scheme != "meikoulive" || uri.host != "cam") return null
      val hosts = uri.getQueryParameter("h")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
      val port = uri.getQueryParameter("p")?.toIntOrNull() ?: return null
      val id = uri.getQueryParameter("id").orEmpty()
      if (hosts.isEmpty() || id.isEmpty()) return null
      return QrLink(hosts, port, uri.getQueryParameter("c")?.toIntOrNull() ?: CONTROL_PORT, id,
        uri.getQueryParameter("n").orEmpty().ifBlank { "CAM" }, uri.getQueryParameter("k").orEmpty())
    }

    /**
     * 導播機可能有好幾個位址（區網、Tailscale、外網），同時試連，回傳最先連上的那個
     * （在背景執行緒呼叫）。手機在外面時區網位址會連不上，所以不能一個一個等。
     */
    fun reachableHost(hosts: List<String>, port: Int, timeoutMs: Int = 4000): String? =
      probeHosts(hosts, port, timeoutMs).firstOrNull { it.ok }?.host

    /** 同時試連每個位址；有一個通就回傳，否則等全部結束（最多 timeoutMs），附上每個位址失敗的原因 */
    fun probeHosts(hosts: List<String>, port: Int, timeoutMs: Int = 5000): List<Probe> {
      if (hosts.isEmpty()) return emptyList()
      val results = java.util.concurrent.ConcurrentHashMap<String, Probe>()
      val done = java.util.concurrent.CountDownLatch(1)
      val left = java.util.concurrent.atomic.AtomicInteger(hosts.size)
      for (h in hosts) {
        thread(name = "reach-$h", isDaemon = true) {
          val p = if (hostKind(h) == HostKind.TAILSCALE && BuiltinTailscale.running) {
            // 經內建 Tailscale 試連
            val err = BuiltinTailscale.probe(h, port, timeoutMs)
            Probe(h, HostKind.TAILSCALE, err == null, if (err == null) "" else "內建 Tailscale 連不上")
          } else {
            val r = runCatching { Socket().use { it.connect(InetSocketAddress(h, port), timeoutMs) } }
            Probe(h, hostKind(h), r.isSuccess, r.exceptionOrNull()?.let { describe(it) }.orEmpty())
          }
          results[h] = p
          if (p.ok) done.countDown()
          if (left.decrementAndGet() == 0) done.countDown()
        }
      }
      done.await(timeoutMs + 500L, java.util.concurrent.TimeUnit.MILLISECONDS)
      return hosts.map { results[it] ?: Probe(it, hostKind(it), false, "沒有回應") }
    }

    private fun describe(e: Throwable): String {
      val m = (e.message ?: "").uppercase()
      return when {
        e is SocketTimeoutException || "TIMED OUT" in m || "ETIMEDOUT" in m -> "沒有回應"
        "ECONNREFUSED" in m || e is java.net.ConnectException && "REFUSED" in m -> "有回應但連接埠沒開"
        "ENETUNREACH" in m || "EHOSTUNREACH" in m || e is java.net.NoRouteToHostException -> "網路到不了"
        e is java.net.UnknownHostException -> "位址錯誤"
        else -> "連不上"
      }
    }

    /** 判斷 IPv4 位址種類 */
    fun hostKind(h: String): HostKind {
      val p = h.split('.').mapNotNull { it.toIntOrNull() }
      if (p.size != 4 || p.any { it !in 0..255 }) return HostKind.OTHER
      return when {
        p[0] == 10 || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168) -> HostKind.LAN
        p[0] == 100 && p[1] in 64..127 -> HostKind.TAILSCALE
        p[0] == 127 || p[0] == 0 || (p[0] == 169 && p[1] == 254) -> HostKind.OTHER
        else -> HostKind.PUBLIC
      }
    }

    /** 把試連結果變成看得懂的說明：該怎麼做才連得上 */
    fun diagnose(probes: List<Probe>): QrDiagnosis {
      val ok = probes.firstOrNull { it.ok }
      val details = probes.map { "${it.host}（${it.kind.label}）：${if (it.ok) "連得上" else it.error.ifBlank { "連不上" }}" }
      if (ok != null) return QrDiagnosis(ok.host, null, "已連上 ${ok.host}（${ok.kind.label}）", details)
      val pub = probes.firstOrNull { it.kind == HostKind.PUBLIC }
      val ts = probes.firstOrNull { it.kind == HostKind.TAILSCALE }
      val fallback = (pub ?: ts)?.host
      val summary = buildString {
        if (pub == null && ts == null) {
          append("這個 QR Code 裡只有區網位址，手機用 4G／5G 一定連不到。\n")
          append("① 在電腦 Studio 的「手機攝影機」視窗勾選「外網連線」，等下面出現外網 IP（已開通）後，重新掃描。\n")
          append("② 如果顯示路由器不支援、共用 IP 或失敗，請改用 Tailscale：電腦 Studio 勾選「內建 Tailscale」並登入，手機在這個面板打開「內建 Tailscale」、登入同一個帳號，再重新掃描。兩邊都不用另外安裝 Tailscale。")
        } else {
          if (pub != null) {
            append(
              when (pub.error) {
                "有回應但連接埠沒開" -> "外網位址 ${pub.host} 有回應，但 Studio 的手機連線服務沒在聽：請確認 Studio 開著、手機攝影機視窗沒有錯誤，路由器沒有轉到別台電腦。\n"
                else -> "外網位址 ${pub.host} 沒有回應：路由器沒有把連接埠轉給這台電腦（UPnP 沒生效），或電腦防火牆擋住了。請在 Studio 取消再勾選「外網連線」，看狀態是否顯示已開通；也可以改用 Tailscale。\n"
              },
            )
          }
          if (ts != null) append("Tailscale 位址 ${ts.host} 連不上：請在這個面板打開「內建 Tailscale」並登入和電腦同一個帳號（或手機的 Tailscale App 已開啟連線），再重新掃描。\n")
          append("先直接傳送畫面試試（Tally 燈號可能不會亮）。")
        }
      }.trimEnd()
      return QrDiagnosis(null, fallback, summary, details)
    }
  }
}
