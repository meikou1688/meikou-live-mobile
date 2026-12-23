package com.meikou.live

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketAddress
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread

/**
 * 把手機送給遠端導播機的 SRT 封包「平均排開」再送出去。
 *
 * 實測（真的 H.264 影片、SRT）：每次關鍵畫面，編碼器會一口氣送出上百個封包，
 * 4G／5G 或 Tailscale 中繼的緩衝一滿就整批丟掉，電腦上每一格畫面只剩前段，下面全是拉長的色條。
 * 就算網路頻寬比畫質高（8 Mbps 送 4.5 Mbps）也一樣；把封包用畫質 2 倍的速度排開送，同樣的網路就完全正常。
 * （1.5 倍不夠：再遇到 2% 隨機掉包時，重送的封包排在後面來不及，畫面一樣會壞；2 倍實測 0 錯誤。）
 *
 * 用法：start(導播機位址, 埠) 會在手機本機 127.0.0.1 開一個埠，SRT 改送到這個埠；
 * 回程（導播機的確認、重送要求）原路送回 SRT。rateBytesPerSecond 跟著目前畫質調整。
 */
class SrtPacer(private val remote: InetSocketAddress) {
  // 一定要綁 IPv4 的 127.0.0.1：SRT 網址寫的是 127.0.0.1，而 Android 的 getLoopbackAddress() 是 IPv6 的 ::1
  // （v0.8.4 就是這樣，畫面完全送不進來）
  private val local = DatagramSocket(InetSocketAddress(LOCALHOST, 0)).apply {
    runCatching { receiveBufferSize = 4 shl 20 }
  }
  private val out = DatagramSocket().apply {
    runCatching { sendBufferSize = 1 shl 20 }
    runCatching { receiveBufferSize = 1 shl 20 }
    connect(remote)
  }
  private val queue = ArrayBlockingQueue<ByteArray>(QUEUE)
  @Volatile private var app: SocketAddress? = null
  @Volatile private var running = true

  /** 送出速度（位元組／秒） */
  @Volatile var rateBytesPerSecond: Long = 1_000_000L / 8
  /** 排不進佇列而丟掉的封包數（網路長時間比畫質慢才會發生） */
  @Volatile var dropped = 0L; private set
  private val queuedBytes = java.util.concurrent.atomic.AtomicLong()
  private val inBytes = java.util.concurrent.atomic.AtomicLong()
  /** 目前排隊的資料要多久才送得完（毫秒），畫面上顯示用 */
  val queuedMs: Long get() = queuedBytes.get() * 1000 / rateBytesPerSecond.coerceAtLeast(MIN_RATE)

  val localPort: Int get() = local.localPort
  /** 給 SRT 的本機位址（固定 127.0.0.1，和網址一致） */
  val localHost: String get() = local.localAddress.hostAddress ?: "127.0.0.1"

  fun start(): SrtPacer {
    thread(name = "srt-pacer-in", isDaemon = true) {
      val buf = ByteArray(2048)
      while (running) {
        val p = DatagramPacket(buf, buf.size)
        try { local.receive(p) } catch (_: Exception) { break }
        app = p.socketAddress
        if (queue.offer(p.data.copyOf(p.length))) {
          queuedBytes.addAndGet(p.length.toLong())
          inBytes.addAndGet(p.length.toLong())
        } else dropped++
      }
    }
    thread(name = "srt-pacer-out", isDaemon = true) {
      var next = System.nanoTime()
      var windowStart = next
      var windowIn = 0L
      var inRate = 0L // 最近量到的送進來速度（位元組／秒）
      while (running) {
        val pkt = try { queue.poll(200, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { break } ?: continue
        queuedBytes.addAndGet(-pkt.size.toLong())
        val now = System.nanoTime()
        if (now - windowStart >= RATE_WINDOW_NS) {
          val got = inBytes.get()
          inRate = (got - windowIn) * 1_000_000_000L / (now - windowStart)
          windowIn = got
          windowStart = now
        }
        if (next < now - MAX_CREDIT_NS) next = now - MAX_CREDIT_NS // 閒置太久不要攢太多額度一次爆出去
        if (next > now) LockSupport.parkNanos(next - now)
        try { out.send(DatagramPacket(pkt, pkt.size)) } catch (_: Exception) { if (!running) break }
        next += pkt.size * 1_000_000_000L / effectiveRate(rateBytesPerSecond, inRate, queuedBytes.get())
      }
    }
    thread(name = "srt-pacer-back", isDaemon = true) {
      val buf = ByteArray(2048)
      while (running) {
        val p = DatagramPacket(buf, buf.size)
        try { out.receive(p) } catch (_: Exception) { if (!running) break else continue }
        val a = app ?: continue
        limitHandshakeMtu(p.data, p.length)
        try { local.send(DatagramPacket(p.data, p.length, a)) } catch (_: Exception) {}
      }
    }
    return this
  }

  /** 依目前的影像位元率設定送出速度：2 倍（給重送與關鍵畫面的空間）＋聲音 */
  fun setVideoBitrate(bps: Int) {
    rateBytesPerSecond = (bps * 2L + 200_000L) / 8
  }

  fun stop() {
    running = false
    local.close()
    out.close()
    queue.clear()
  }

  companion object {
    /**
     * 實際送出速度：排開送出只是把關鍵畫面的爆量攤平，絕對不能比畫面產生得慢。
     * v0.8.6 以前只照「目標畫質 × 2」送：畫質被自動調低、但手機編碼器沒真的降下來時，
     * 送得比產生得慢，排隊越來越長（電腦模擬 40 秒延遲漲到 10 秒），太晚到的畫面被導播機丟掉 → 破圖＋嚴重延遲。
     * 現在至少是最近實際送進來速度的 1.3 倍；排隊超過 MAX_QUEUE_MS 就用「MAX_QUEUE_MS 內送完」的速度。
     */
    fun effectiveRate(target: Long, inRate: Long, queued: Long): Long {
      var r = maxOf(target, inRate * 13 / 10, MIN_RATE)
      val drain = queued * 1000 / MAX_QUEUE_MS
      if (drain > r) r = drain
      return r
    }

    /** 排隊最多攢這麼多毫秒的資料，超過就加速 */
    const val MAX_QUEUE_MS = 250L
    const val RATE_WINDOW_NS = 500_000_000L

    /**
     * 導播機回的 SRT 握手封包裡有「MTU」，RootEncoder 照它決定每個封包多大（預設 1500 → 一包 1316 位元組影像）。
     * 1316 加上標頭是 1360 位元組，超過 Tailscale 的 1280：每包都要切成兩片，4G 上大封包常常整片不見，
     * 重送也一樣大、一樣送不到，超過重送額度就整格畫面掉了 → 上面一條正常、下面拉成直條紋（電腦模擬重現）。
     * 這裡把 MTU 改成 1200：每包 6 個 TS（1128 位元組影像），整個 IP 封包 1172 位元組，不用切片。
     * 握手封包沒有加密，也沒有檢查碼，改這個欄位不影響加密。
     */
    const val SAFE_MTU = 1200

    /** SRT 控制封包類型 0（握手）：CIF 的第 4 個欄位（第 28 位元組起）是 MTU，大於 SAFE_MTU 就改小 */
    fun limitHandshakeMtu(b: ByteArray, len: Int): Boolean {
      if (len < 32 || (b[0].toInt() and 0x80) == 0) return false
      val type = ((b[0].toInt() and 0x7f) shl 8) or (b[1].toInt() and 0xff)
      if (type != 0) return false
      val mtu = ((b[28].toInt() and 0xff) shl 24) or ((b[29].toInt() and 0xff) shl 16) or
        ((b[30].toInt() and 0xff) shl 8) or (b[31].toInt() and 0xff)
      if (mtu <= SAFE_MTU) return false
      b[28] = 0; b[29] = 0; b[30] = (SAFE_MTU shr 8).toByte(); b[31] = SAFE_MTU.toByte()
      return true
    }

    val LOCALHOST: InetAddress = InetAddress.getByAddress("localhost", byteArrayOf(127, 0, 0, 1))

    /** 最多排 4096 個（約 5 MB，2.5 Mbps 約 16 秒）；超過代表網路長時間跟不上，交給自動降畫質 */
    const val QUEUE = 4096
    const val MIN_RATE = 1_000_000L / 8
    /** 最多累積 20 毫秒的額度 */
    const val MAX_CREDIT_NS = 20_000_000L
  }
}
