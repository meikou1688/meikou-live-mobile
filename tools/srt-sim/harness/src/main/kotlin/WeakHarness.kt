import android.media.MediaCodec
import com.pedro.common.ConnectChecker
import com.pedro.common.socket.java.TcpStreamSocketJava
import com.pedro.common.StreamingStatsReport
import com.pedro.library.util.QueueAwareBitrateAdapter
import com.pedro.rtmp.rtmp.RtmpClient
import java.io.File
import java.nio.ByteBuffer
// 和 APP 直接推平台一樣的 RTMP 送出＋自動畫質，用在 weak-uplink.sh。
// 參數：<rtmp url> <秒數> <最高位元率> <影片.h264:kbps>…；OLD_RATE=1 是 v0.9.0 以前的行為
fun weakMain(a: Array<String>) {
  val url = a[0]; val secs = a[1].toInt(); val max = a[2].toInt()
  val vs = a.drop(3).map { val (f, k) = it.split(":"); k.toInt() * 1000 to parseFrames(File(f).readBytes()) }.sortedBy { it.first }
  var target = max
  if (System.getenv("OLD_RATE") == null) TcpStreamSocketJava.sendBufferBytes = (max / 8 / 4).coerceIn(128 * 1024, 1024 * 1024)
  val adapter = QueueAwareBitrateAdapter(max + 128_000) { target = it - 128_000 }
  val mine = if (System.getenv("OLD_RATE") == null) com.meikou.live.PlatformRateController(max) else null
  var needKey = false; var ok = false; val t00 = System.nanoTime()
  fun log(m: String) = System.err.println("[%.1fs] %s".format((System.nanoTime() - t00) / 1e9, m))
  lateinit var c: RtmpClient
  c = RtmpClient(object : ConnectChecker {
    override fun onConnectionStarted(url: String) {}
    override fun onConnectionSuccess() { log("connected"); ok = true }
    override fun onConnectionFailed(reason: String) = log("failed $reason")
    override fun onDisconnect() {}
    override fun onAuthError() {}
    override fun onAuthSuccess() {}
    override fun onStreamingStats(report: StreamingStatsReport) {
      if (mine != null) mine.onSecond(report.queueBytesOut, report.bytesOutPerSecond)?.let { target = it }.also { if (mine.stale) { c.clearCache(); needKey = true; log("FLUSH") } } else adapter.onStreamingStats(report)
      log("target=${target / 1000} out=${report.bitrate / 1000} queueKB=${report.queueBytesOut / 1024} q%=${report.queueCongestionPercent.toInt()} dropV=${c.droppedVideoFrames}")
    }
  })
  c.setAudioInfo(44100, true)
  c.setVideoInfo(ByteBuffer.wrap(startCode + vs[0].second.sps), ByteBuffer.wrap(startCode + vs[0].second.pps), null)
  c.connect(url)
  while (!ok) Thread.sleep(5)
  val start = System.nanoTime()
  fun us() = (System.nanoTime() - start) / 1000
  kotlin.concurrent.thread(isDaemon = true) {
    var i = 0L
    while (true) { val w = i * 23220 - us(); if (w > 0) Thread.sleep(w / 1000); val b = ByteArray(370) { 1 }
      c.sendAudio(ByteBuffer.wrap(b), MediaCodec.BufferInfo().apply { set(0, b.size, us(), 0) }); i++ }
  }
  var off = 0
  for (i in 0 until secs * 30) {
    val w = i * 33333L - us(); if (w > 0) Thread.sleep(w / 1000, 0)
    val v = (vs.lastOrNull { it.first <= target } ?: vs[0]).second
    if (needKey) { needKey = false; off = (60 - i % 60) % 60 }
    val (key, nals) = v.frames[(i + off) % v.frames.size]
    val b = nals.fold(ByteArray(0)) { x, y -> x + startCode + y }
    c.sendVideo(ByteBuffer.wrap(b), MediaCodec.BufferInfo().apply { set(0, b.size, us(), if (key) 1 else 0) })
  }
  System.exit(0)
}
