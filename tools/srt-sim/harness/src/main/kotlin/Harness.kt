import android.media.MediaCodec
import com.pedro.common.ConnectChecker
import com.pedro.srt.srt.SrtClient
import java.io.File
import java.nio.ByteBuffer

// 用 RootEncoder 2.8.2 真正的 SRT 送出程式（和 APP 同一份）把 H.264 檔即時送出。
// 參數：<srt url> <annexb.h264> [fps]
fun main(args: Array<String>) {
  if (args[0] == "app") return appMain(args.drop(1).toTypedArray())
  if (args[0] == "rtmp") return rtmpMain(args.drop(1).toTypedArray())
  if (args[0] == "weak") return weakMain(args.drop(1).toTypedArray())
  if (args[0] == "audio") return audioMain(args.drop(1).toTypedArray())
  val url = args[0]
  val data = File(args[1]).readBytes()
  val fps = args.getOrNull(2)?.toInt() ?: 30
  val nals = splitNals(data)
  var sps: ByteArray? = null; var pps: ByteArray? = null
  val frames = mutableListOf<Pair<Boolean, List<ByteArray>>>()
  var cur = mutableListOf<ByteArray>(); var key = false
  for (n in nals) {
    when (val t = n[0].toInt() and 0x1f) {
      9 -> { if (cur.isNotEmpty()) frames.add(key to cur); cur = mutableListOf(); key = false }
      7 -> if (sps == null) sps = n
      8 -> if (pps == null) pps = n
      6 -> {}
      else -> { if (t == 5) key = true; cur.add(n) }
    }
  }
  if (cur.isNotEmpty()) frames.add(key to cur)
  System.err.println("frames=${frames.size} keyframes=${frames.count { it.first }}")

  val conn = java.util.concurrent.atomic.AtomicBoolean(false)
  val client = SrtClient(object : ConnectChecker {
    override fun onConnectionStarted(url: String) {}
    override fun onConnectionSuccess() { conn.set(true); System.err.println("connected") }
    override fun onConnectionFailed(reason: String) { System.err.println("failed: $reason") }
    override fun onDisconnect() { System.err.println("disconnect") }
    override fun onAuthError() {}
    override fun onAuthSuccess() {}
  })
  client.setOnlyVideo(true)
  client.setVideoInfo(ByteBuffer.wrap(startCode + sps!!), ByteBuffer.wrap(startCode + pps!!), null)
  client.connect(url)
  val t0 = System.nanoTime()
  while (!conn.get()) { Thread.sleep(10); if (System.nanoTime() - t0 > 10_000_000_000) error("no connect") }
  val start = System.nanoTime()
  frames.forEachIndexed { i, (k, list) ->
    val due = start + i * 1_000_000_000L / fps
    val wait = due - System.nanoTime()
    if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
    val buf = list.fold(ByteArray(0)) { acc, n -> acc + startCode + n }
    val info = MediaCodec.BufferInfo().apply { set(0, buf.size, (System.nanoTime() - start) / 1000, if (k) 1 else 0) }
    client.sendVideo(ByteBuffer.wrap(buf), info)
    if (i % fps == 0) System.err.println("t=${i / fps}s sent=${client.bytesSend} lost=${client.packetsLost} uniq=${client.packetsLostUnique} rtt=${client.rtt}")
  }
  Thread.sleep(2000)
  System.err.println("done sent=${client.bytesSend} lost=${client.packetsLost} uniq=${client.packetsLostUnique}")
  client.disconnect()
  Thread.sleep(500)
  System.exit(0)
}

val startCode = byteArrayOf(0, 0, 0, 1)

fun splitNals(d: ByteArray): List<ByteArray> {
  val starts = mutableListOf<Pair<Int, Int>>()
  var i = 0
  while (i + 3 < d.size) {
    if (d[i] == 0.toByte() && d[i + 1] == 0.toByte()) {
      if (d[i + 2] == 1.toByte()) { starts.add(i + 3 to 3); i += 3; continue }
      if (d[i + 2] == 0.toByte() && d[i + 3] == 1.toByte()) { starts.add(i + 4 to 4); i += 4; continue }
    }
    i++
  }
  return starts.mapIndexed { idx, (s, _) ->
    val end = if (idx + 1 < starts.size) starts[idx + 1].first - starts[idx + 1].second else d.size
    d.copyOfRange(s, end)
  }
}
