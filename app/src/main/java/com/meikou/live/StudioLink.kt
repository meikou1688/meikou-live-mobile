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

/** post：把狀態更新丟回主執行緒（APP 裡是 Handler.post，測試時直接執行） */
class StudioLink(private val post: (() -> Unit) -> Unit) {
  var studios by mutableStateOf<List<StudioInfo>>(emptyList()); private set
  var searching by mutableStateOf(false); private set
  var tally by mutableStateOf(TallyState.UNKNOWN); private set
  var tallyConnected by mutableStateOf(false); private set
  var tallyError by mutableStateOf<String?>(null); private set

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
            sock.connect(InetSocketAddress(link.ctlHost, link.ctlPort), 3000)
            sock.soTimeout = 15_000 // 導播機每 5 秒 ping 一次
            sock.tcpNoDelay = true
            val hello = JSONObject().put("t", "hello").put("v", 1).put("id", link.camId).put("key", link.passphrase)
              .put("name", link.name).put("device", device)
            sock.getOutputStream().write((hello.toString() + "\n").toByteArray())
            post { if (s == tallySession) { tallyConnected = true; tallyError = null } }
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
    fun reachableHost(hosts: List<String>, port: Int, timeoutMs: Int = 4000): String? {
      if (hosts.isEmpty()) return null
      val result = java.util.concurrent.atomic.AtomicReference<String?>(null)
      val done = java.util.concurrent.CountDownLatch(1)
      val left = java.util.concurrent.atomic.AtomicInteger(hosts.size)
      for (h in hosts) {
        thread(name = "reach-$h", isDaemon = true) {
          val ok = runCatching { Socket().use { it.connect(InetSocketAddress(h, port), timeoutMs) } }.isSuccess
          if (ok && result.compareAndSet(null, h)) done.countDown()
          if (left.decrementAndGet() == 0) done.countDown()
        }
      }
      done.await(timeoutMs + 500L, java.util.concurrent.TimeUnit.MILLISECONDS)
      return result.get()
    }
  }
}
