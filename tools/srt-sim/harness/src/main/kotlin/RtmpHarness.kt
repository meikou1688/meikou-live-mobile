import android.media.MediaCodec
import com.meikou.live.ReconnectPolicy
import com.meikou.live.RetryGate
import com.meikou.live.StallDetector
import com.pedro.common.ConnectChecker
import com.pedro.rtmp.rtmp.RtmpClient
import java.io.File
import java.nio.ByteBuffer

// 和 APP 直接推平台一樣：RootEncoder RTMP ＋ APP 的重連規則，把 H.264 檔即時送到 RTMP 伺服器。
// 參數：<rtmp url> <annexb.h264> <seconds>；OLD_RECONNECT=1 是 v0.8.9 以前的行為
fun rtmpMain(args: Array<String>) {
  val url = args[0]; val video = parseFrames(File(args[1]).readBytes()); val secs = args[2].toInt()
  val old = System.getenv("OLD_RECONNECT") != null
  val gate = RetryGate(); val stall = StallDetector()
  val began = System.nanoTime()
  fun log(m: String) = System.err.println("[%.1fs] %s".format((System.nanoTime() - began) / 1e9, m))
  lateinit var client: RtmpClient
  var live = false
  fun failed(reason: String) {
    live = false
    val delay = gate.onFailed()
    if (delay == null && !old) { log("same outage: $reason"); return }
    if (!client.shouldRetry(reason)) { log("GAVE UP: $reason"); return }
    val d = if (old || delay == null) 5000L else delay
    log("failed: $reason, retry in $d ms")
    client.reConnect(d)
  }
  client = RtmpClient(object : ConnectChecker {
    override fun onConnectionStarted(url: String) { gate.onStarted() }
    override fun onConnectionSuccess() {
      log("connected"); live = true; gate.onConnected(); stall.reset()
      if (!old) client.setReTries(ReconnectPolicy.RETRIES_AFTER_LIVE)
    }
    override fun onConnectionFailed(reason: String) = failed(reason)
    override fun onDisconnect() {}
    override fun onAuthError() {}
    override fun onAuthSuccess() {}
  })
  client.setOnlyVideo(true)
  client.setReTries(ReconnectPolicy.RETRIES_BEFORE_LIVE)
  client.setVideoInfo(ByteBuffer.wrap(startCode + video.sps), ByteBuffer.wrap(startCode + video.pps), null)
  client.connect(url)
  val start = System.nanoTime()
  for (i in 0 until secs * 30) {
    val wait = start + i * 1_000_000_000L / 30 - System.nanoTime()
    if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
    val (key, nals) = video.frames[i % video.frames.size]
    val buf = nals.fold(ByteArray(0)) { acc, x -> acc + startCode + x }
    client.sendVideo(ByteBuffer.wrap(buf), MediaCodec.BufferInfo().apply { set(0, buf.size, (System.nanoTime() - start) / 1000, if (key) 1 else 0) })
    if (i % 30 == 29) {
      log("sent=${client.bytesSend}")
      if (!old && live && stall.onSecond(client.bytesSend)) failed("送不出去")
    }
  }
  System.exit(0)
}
