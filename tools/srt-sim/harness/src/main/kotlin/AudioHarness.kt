import android.media.MediaCodec
import com.pedro.common.ConnectChecker
import com.pedro.rtmp.rtmp.RtmpClient
import com.pedro.srt.srt.SrtClient
import java.io.File
import java.nio.ByteBuffer

// 用和 APP 一樣的送出程式傳真的影像＋AAC 聲音，接收端存檔後檢查聲音（audio-check.sh）。
// 參數：<srt:// 或 rtmp:// 網址> <影片.h264> <聲音.aac（ADTS）> <取樣率>
fun audioMain(a: Array<String>) {
  val (url, video, audio) = a; val rate = a[3].toInt()
  val v = parseFrames(File(video).readBytes()); val aac = adtsFrames(File(audio).readBytes())
  var ok = false
  val check = object : ConnectChecker {
    override fun onConnectionStarted(url: String) {}
    override fun onConnectionSuccess() { ok = true }
    override fun onConnectionFailed(reason: String) { System.err.println("failed $reason"); System.exit(1) }
    override fun onDisconnect() {}
    override fun onAuthError() {}
    override fun onAuthSuccess() {}
  }
  val sps = ByteBuffer.wrap(startCode + v.sps); val pps = ByteBuffer.wrap(startCode + v.pps)
  val sendV: (ByteBuffer, MediaCodec.BufferInfo) -> Unit; val sendA: (ByteBuffer, MediaCodec.BufferInfo) -> Unit
  if (url.startsWith("srt")) SrtClient(check).let { c ->
    // PACE=1：和 APP 遠端模式一樣先經 SrtPacer 排開再送
    var to = url
    if (System.getenv("PACE") == "1") {
      val u = java.net.URI(url)
      val p = com.meikou.live.SrtPacer(java.net.InetSocketAddress(u.host, u.port)).start()
      p.setVideoBitrate(4_000_000)
      to = "srt://${p.localHost}:${p.localPort}?${u.query}"
    }
    c.setAudioInfo(rate, true); c.setVideoInfo(sps, pps, null); c.connect(to); sendV = c::sendVideo; sendA = c::sendAudio
  } else RtmpClient(check).let { c ->
    c.setAudioInfo(rate, true); c.setVideoInfo(sps, pps, null); c.connect(url); sendV = c::sendVideo; sendA = c::sendAudio
  }
  while (!ok) Thread.sleep(5)
  val start = System.nanoTime()
  // 量延遲用（delay.sh）：影像時間 0 對應的時鐘
  System.err.println("START ${System.currentTimeMillis()}")
  // SKIP=20：從第 20 格開始送，模擬手機已經在編碼、連上時還沒輪到關鍵畫面
  val skip = System.getenv("SKIP")?.toInt() ?: 0
  var vi = 0; var ai = 0
  // 依時間先後交錯送出
  while (ai < aac.size && vi + skip < v.frames.size) {
    val vt = vi * 1_000_000L / 30; val at = ai * 1024L * 1_000_000 / rate
    val t = minOf(vt, at)
    val wait = t - (System.nanoTime() - start) / 1000
    if (wait > 0) Thread.sleep(wait / 1000, (wait % 1000 * 1000).toInt())
    if (at <= vt) {
      val b = aac[ai++]
      sendA(ByteBuffer.wrap(b), MediaCodec.BufferInfo().apply { set(0, b.size, t, 0) })
    } else {
      val (key, nals) = v.frames[skip + vi++]
      val b = nals.fold(ByteArray(0)) { x, y -> x + startCode + y }
      sendV(ByteBuffer.wrap(b), MediaCodec.BufferInfo().apply { set(0, b.size, t, if (key) 1 else 0) })
    }
  }
  Thread.sleep(2000)
  System.exit(0)
}

/** 拆開 ADTS，拿掉檔頭只留 AAC 內容（Android 編碼器給的就是這樣） */
fun adtsFrames(d: ByteArray): List<ByteArray> {
  val out = ArrayList<ByteArray>(); var i = 0
  while (i + 7 <= d.size) {
    val len = (d[i + 3].toInt() and 3 shl 11) or (d[i + 4].toInt() and 0xff shl 3) or (d[i + 5].toInt() and 0xff shr 5)
    val head = if (d[i + 1].toInt() and 1 == 1) 7 else 9
    out.add(d.copyOfRange(i + head, i + len)); i += len
  }
  return out
}
