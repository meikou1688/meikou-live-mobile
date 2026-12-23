import android.media.MediaCodec
import com.meikou.live.LossRateController
import com.meikou.live.SrtPacer
import com.pedro.common.ConnectChecker
import com.pedro.srt.srt.SrtClient
import java.io.File
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue

// 和 APP 遠端模式一樣：RootEncoder SRT → SrtPacer → 網路；每秒依掉包調整畫質（換成對應位元率的影片，在關鍵畫面切換）
// 參數：<remote host> <port> <query> <seconds> <pace:1/0> <file:kbps>...
fun appMain(args: Array<String>) {
  val host = args[0]; val port = args[1].toInt(); val query = args[2]; val secs = args[3].toInt(); val pace = args[4] == "1"
  val versions = args.drop(5).map { val (f, k) = it.split(":"); k.toInt() * 1000 to parseFrames(File(f).readBytes()) }.sortedBy { it.first }
  val ctl = LossRateController(versions.last().first, LossRateController.remoteStart(versions.last().first))
  var pacer: SrtPacer? = null
  var url = "srt://$host:$port?$query"
  if (pace) {
    pacer = SrtPacer(InetSocketAddress(host, port)).start()
    pacer.setVideoBitrate(ctl.bitrate)
    url = "srt://${pacer.localHost}:${pacer.localPort}?$query"
  }
  val q = pacer?.let { p -> SrtPacer::class.java.getDeclaredField("queue").apply { isAccessible = true }.get(p) as ArrayBlockingQueue<*> }
  val conn = java.util.concurrent.atomic.AtomicBoolean(false)
  val client = SrtClient(object : ConnectChecker {
    override fun onConnectionStarted(url: String) {}
    override fun onConnectionSuccess() { conn.set(true) }
    override fun onConnectionFailed(reason: String) { System.err.println("failed: $reason") }
    override fun onDisconnect() {}
    override fun onAuthError() {}
    override fun onAuthSuccess() {}
  })
  client.setOnlyVideo(true)
  System.getenv("MTU")?.toInt()?.let { mtu ->
    val f = SrtClient::class.java.getDeclaredField("commandsManager").apply { isAccessible = true }
    val cm = f.get(client)
    cm.javaClass.getMethod("setMTU", Int::class.javaPrimitiveType).invoke(cm, mtu)
    System.err.println("MTU=" + cm.javaClass.getMethod("getMTU").invoke(cm))
  }
  System.getenv("OVERHEAD")?.toInt()?.let { client.setRetransmitOverhead(it) }
  val first = versions.first().second
  client.setVideoInfo(ByteBuffer.wrap(startCode + first.sps), ByteBuffer.wrap(startCode + first.pps), null)
  client.connect(url)
  val t0 = System.nanoTime()
  while (!conn.get()) { Thread.sleep(10); if (System.nanoTime() - t0 > 10_000_000_000) error("no connect") }
  val start = System.nanoTime()
  var cur = versions.indexOfLast { it.first <= ctl.bitrate }.coerceAtLeast(0)
  val n = secs * 30
  for (i in 0 until n) {
    val due = start + i * 1_000_000_000L / 30
    val wait = due - System.nanoTime()
    if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
    val frames = versions[cur].second.frames
    val (k, list) = frames[i % frames.size]
    if (k) cur = if (System.getenv("IGNORE_TARGET") != null) versions.size - 1 else versions.indexOfLast { it.first <= ctl.bitrate }.coerceAtLeast(0)
    val (k2, list2) = versions[cur].second.frames[i % versions[cur].second.frames.size]
    val buf = list2.fold(ByteArray(0)) { acc, x -> acc + startCode + x }
    val info = MediaCodec.BufferInfo().apply { set(0, buf.size, (System.nanoTime() - start) / 1000, if (k2) 1 else 0) }
    client.sendVideo(ByteBuffer.wrap(buf), info)
    if (i % 30 == 29) {
      val r = ctl.onSecond(client.bytesSend / 1316L, client.packetsLostUnique.toLong(), client.rtt / 1000)
      if (r != null) pacer?.setVideoBitrate(r)
      System.err.println("t=${(i + 1) / 30}s target=${ctl.bitrate / 1000}k video=${versions[cur].first / 1000}k loss%=${"%.1f".format(ctl.lossPercent)} lost=${client.packetsLost} uniq=${client.packetsLostUnique} rtt=${client.rtt / 1000}ms pacerQ=${q?.size} pacerDrop=${pacer?.dropped}")
    }
  }
  Thread.sleep(2000)
  client.disconnect(); pacer?.stop()
  Thread.sleep(300)
  System.exit(0)
}

class Parsed(val sps: ByteArray, val pps: ByteArray, val frames: List<Pair<Boolean, List<ByteArray>>>)

fun parseFrames(data: ByteArray): Parsed {
  var sps: ByteArray? = null; var pps: ByteArray? = null
  val frames = mutableListOf<Pair<Boolean, List<ByteArray>>>()
  var cur = mutableListOf<ByteArray>(); var key = false
  for (nal in splitNals(data)) {
    when (val t = nal[0].toInt() and 0x1f) {
      9 -> { if (cur.isNotEmpty()) frames.add(key to cur); cur = mutableListOf(); key = false }
      7 -> if (sps == null) sps = nal
      8 -> if (pps == null) pps = nal
      6 -> {}
      else -> { if (t == 5) key = true; cur.add(nal) }
    }
  }
  if (cur.isNotEmpty()) frames.add(key to cur)
  return Parsed(sps!!, pps!!, frames)
}
