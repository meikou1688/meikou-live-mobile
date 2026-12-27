package com.meikou.live

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.pedro.encoder.input.audio.CustomAudioEffect
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * 把音樂、影片的聲音混進麥克風的聲音裡（直播、錄影時才會有聲音送出去）。
 * 手機喇叭不放出聲音，免得被麥克風收到變回音；接耳機時可以監聽（EarMonitor）。
 * 兩路各自靜音、各自有音量標：麥克風靜音只把麥克風歸零，影片音樂靜音只是不混進去。
 */
class AudioMixer : CustomAudioEffect() {
  @Volatile var micMuted = false
  /** 影片、音樂靜音（和麥克風分開） */
  @Volatile var mediaMuted = false
  /** 播備用影片時暫時關掉麥克風（多半正在講別的電話），不動使用者自己的靜音設定 */
  @Volatile var micHold = false
  private val tracks = CopyOnWriteArrayList<PcmTrack>()
  private var scratch = ShortArray(0)

  /** 耳機監聽；null＝沒有 */
  @Volatile var monitor: EarMonitor? = null
  /** 監聽時也聽自己的麥克風 */
  @Volatile var monitorSelf = false
  private var ear = ByteArray(0)

  fun add(t: PcmTrack) { tracks.add(t) }
  fun remove(t: PcmTrack) { tracks.remove(t); t.release() }
  fun clear() { tracks.forEach { it.release() }; tracks.clear() }

  /** 最近一段送出去的聲音大小（左、右峰值 0–1）和時間，給音量標用 */
  val levels = Levels()
  /** 分開的音量：只有麥克風、只有影片音樂 */
  val micLevels = Levels()
  val mediaLevels = Levels()

  /** 麥克風的音量和變聲 */
  val fx = VoiceFx(AUDIO_RATE)

  override fun process(pcmBuffer: ByteArray): ByteArray {
    if (micMuted || micHold) pcmBuffer.fill(0) else fx.process(pcmBuffer)
    val now = android.os.SystemClock.elapsedRealtime()
    val (ml, mr) = Pcm.peaks(pcmBuffer, stereo = true)
    micLevels.set(ml, mr, now)
    var vl = 0f; var vr = 0f
    // 監聽聽到的就是觀眾會聽到的影片、音樂；不聽自己時另外混一份沒有麥克風的
    val mon = monitor?.takeIf { it.active }
    val mediaOnly = mon != null && !monitorSelf && !mediaMuted && tracks.isNotEmpty()
    if (mediaOnly) { if (ear.size != pcmBuffer.size) ear = ByteArray(pcmBuffer.size) else ear.fill(0) }
    if (tracks.isNotEmpty()) {
      val samples = pcmBuffer.size / 2
      if (scratch.size < samples) scratch = ShortArray(samples)
      val scratch = scratch
      for (t in tracks) {
        // 靜音時也照樣讀：位置才會繼續往前，打開聲音時和畫面對得上
        val n = t.read(scratch, samples)
        if (n <= 0 || mediaMuted) continue
        val (l, r) = Pcm.peaks(scratch, n)
        vl = maxOf(vl, l * t.volume); vr = maxOf(vr, r * t.volume)
        Pcm.mixInto(pcmBuffer, scratch, n, t.volume)
        if (mediaOnly) Pcm.mixInto(ear, scratch, n, t.volume)
      }
    }
    mediaLevels.set(vl.coerceAtMost(1f), vr.coerceAtMost(1f), now)
    val (l, r) = Pcm.peaks(pcmBuffer, stereo = true)
    levels.set(l, r, now)
    if (mediaOnly) mon?.offer(ear) else if (monitorSelf) mon?.offer(pcmBuffer)
    return pcmBuffer
  }
}

class Levels {
  @Volatile var left = 0f
  @Volatile var right = 0f
  @Volatile var at = 0L

  fun set(l: Float, r: Float, now: Long) { left = l; right = r; at = now }
}

/** 16-bit PCM 小工具（純函式，方便測試） */
object Pcm {
  /** 左右聲道峰值（0–1） */
  fun peaks(buf: ByteArray, stereo: Boolean): Pair<Float, Float> {
    var l = 0; var r = 0
    val n = buf.size / 2
    var i = 0
    while (i < n) {
      val v = kotlin.math.abs(((buf[2 * i + 1].toInt()) shl 8) or (buf[2 * i].toInt() and 0xFF))
      if (!stereo || i % 2 == 0) { if (v > l) l = v } else { if (v > r) r = v }
      i++
    }
    if (!stereo) r = l
    return l / 32768f to r / 32768f
  }

  /** 立體聲交錯樣本前 n 個的左右峰值（0–1） */
  fun peaks(src: ShortArray, n: Int): Pair<Float, Float> {
    var l = 0; var r = 0
    for (i in 0 until minOf(n, src.size)) {
      val v = kotlin.math.abs(src[i].toInt())
      if (i % 2 == 0) { if (v > l) l = v } else { if (v > r) r = v }
    }
    return l / 32768f to r / 32768f
  }

  /** 峰值換成音量標長度：-60 dB 以下是 0，0 dB 是 1 */
  fun meter(peak: Float): Float {
    if (peak <= 0.001f) return 0f
    val db = 20f * kotlin.math.log10(peak)
    return ((db + 60f) / 60f).coerceIn(0f, 1f)
  }

  /** 把 src 的前 n 個樣本乘上音量加進 dst（16-bit little endian），超過範圍就截斷 */
  fun mixInto(dst: ByteArray, src: ShortArray, n: Int, volume: Float) {
    val count = minOf(n, dst.size / 2)
    for (i in 0 until count) {
      val lo = dst[2 * i].toInt() and 0xFF
      val hi = dst[2 * i + 1].toInt()
      val a = (hi shl 8) or lo
      val v = (a + (src[i] * volume).roundToInt()).coerceIn(-32768, 32767)
      dst[2 * i] = (v and 0xFF).toByte()
      dst[2 * i + 1] = (v shr 8).toByte()
    }
  }
}

/**
 * 線性內插重新取樣，同時轉成立體聲。
 * 輸入是交錯的 16-bit 樣本（inChannels 聲道），輸出是 outRate 的立體聲交錯樣本。
 * 會記住上一段的位置，連續餵入不會有接縫。
 */
class LinearResampler(private val inRate: Int, private val outRate: Int, private val inChannels: Int) {
  private var pos = 0.0          // 下一個輸出樣本在輸入時間軸上的位置（以輸入影格為單位）
  private var prevL = 0
  private var prevR = 0
  private var hasPrev = false

  fun reset() { pos = 0.0; hasPrev = false }

  fun process(input: ShortArray, inSamples: Int, out: (Short, Short) -> Unit) {
    val frames = inSamples / inChannels
    if (frames == 0) return
    fun l(f: Int): Int = if (f < 0) prevL else input[f * inChannels].toInt()
    fun r(f: Int): Int = if (f < 0) prevR else input[f * inChannels + if (inChannels > 1) 1 else 0].toInt()
    val step = inRate.toDouble() / outRate
    // 位置 -1 代表上一段的最後一個影格
    if (!hasPrev) { pos = 0.0; hasPrev = true; prevL = l(0); prevR = r(0) }
    while (pos < frames - 1) {
      val i = kotlin.math.floor(pos).toInt()
      val f = pos - i
      val a = i.coerceAtLeast(-1)
      val oL = l(a) + (l(a + 1) - l(a)) * f
      val oR = r(a) + (r(a + 1) - r(a)) * f
      out(oL.roundToInt().toShort(), oR.roundToInt().toShort())
      pos += step
    }
    prevL = l(frames - 1); prevR = r(frames - 1)
    pos -= frames   // 換到下一段的時間軸
  }
}

/**
 * 從影片或音樂檔解碼出 48 kHz（AUDIO_RATE）立體聲 PCM，放進緩衝區給混音器讀。
 * clockMs 是「現在應該播到哪裡」（影片用畫面播放的位置），差太多（例如沒在直播時沒被讀取）
 * 就跳到正確位置，保持聲音和畫面同步。音樂傳 null：開始直播／錄影送出聲音時才從頭播。
 */
class PcmTrack(
  private val context: Context,
  private val uri: Uri,
  private val loop: Boolean,
  @Volatile var volume: Float,
  private val clockMs: (() -> Long)?,
  private val onEnded: () -> Unit,
) {
  private val outRate = AUDIO_RATE
  private val ring = ShortArray(outRate * 2 * 2)   // 約 2 秒立體聲
  private var readPos = 0L
  private var writePos = 0L
  private val lock = Object()
  @Volatile private var running = true
  @Volatile private var seekToMs = -1L
  @Volatile private var eos = false
  @Volatile private var endedReported = false
  /** 讀出去的樣本換算成毫秒＝目前聲音位置 */
  @Volatile private var playedFrames = 0L
  @Volatile private var durationMs = 0L

  private val worker = thread(name = "PcmTrack", isDaemon = true) { decodeLoop() }

  fun release() {
    running = false
    synchronized(lock) { lock.notifyAll() }
  }

  /** 讀最多 n 個樣本（交錯立體聲），回傳實際讀到的數量；不夠的部分不補（＝靜音） */
  fun read(dst: ShortArray, n: Int): Int {
    // 跟時鐘差超過 0.3 秒就重新定位
    val nowMs = clockMs?.invoke() ?: -1L
    val posMs = playedFrames * 1000 / outRate
    if (nowMs >= 0 && seekToMs < 0 && kotlin.math.abs(nowMs - posMs) > 300) {
      val target = if (loop && durationMs > 0) nowMs % durationMs else nowMs
      if (!loop && durationMs > 0 && target >= durationMs) {
        // 已經播完了
        reportEnd(); return 0
      }
      seekToMs = target
      playedFrames = target * outRate / 1000
      synchronized(lock) { readPos = writePos; lock.notifyAll() }
      return 0
    }
    var got = 0
    synchronized(lock) {
      val avail = (writePos - readPos).toInt()
      got = minOf(avail, n) and 1.inv()
      for (k in 0 until got) dst[k] = ring[((readPos + k) % ring.size).toInt()]
      readPos += got
      lock.notifyAll()
      if (got == 0 && eos && avail == 0) reportEnd()
    }
    playedFrames += got / 2
    return got
  }

  private fun reportEnd() {
    if (!endedReported && !loop) { endedReported = true; onEnded() }
  }

  private fun push(l: Short, r: Short) {
    synchronized(lock) {
      while (running && seekToMs < 0 && writePos - readPos >= ring.size - 2) lock.wait(50)
      if (!running || seekToMs >= 0) return
      ring[(writePos % ring.size).toInt()] = l
      ring[((writePos + 1) % ring.size).toInt()] = r
      writePos += 2
    }
  }

  private fun decodeLoop() {
    val ex = MediaExtractor()
    var codec: MediaCodec? = null
    try {
      ex.setDataSource(context, uri, null)
      val idx = (0 until ex.trackCount).firstOrNull {
        ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
      } ?: return
      ex.selectTrack(idx)
      val fmt = ex.getTrackFormat(idx)
      durationMs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) / 1000 else 0
      codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
      codec.configure(fmt, null, null, 0)
      codec.start()
      var resampler: LinearResampler? = null
      var inRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
      var inCh = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
      val info = MediaCodec.BufferInfo()
      var inputDone = false
      var shorts = ShortArray(0)
      while (running) {
        val seek = seekToMs
        if (seek >= 0) {
          ex.seekTo(seek * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
          codec.flush()
          resampler?.reset()
          inputDone = false; eos = false
          synchronized(lock) { writePos = readPos }
          seekToMs = -1
        }
        if (!inputDone) {
          val ii = codec.dequeueInputBuffer(10_000)
          if (ii >= 0) {
            val buf = codec.getInputBuffer(ii)!!
            val size = ex.readSampleData(buf, 0)
            if (size < 0) {
              if (loop) {
                ex.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                codec.queueInputBuffer(ii, 0, 0, 0, 0)
              } else {
                codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                inputDone = true
              }
            } else {
              codec.queueInputBuffer(ii, 0, size, ex.sampleTime, 0)
              ex.advance()
            }
          }
        }
        val oi = codec.dequeueOutputBuffer(info, 10_000)
        when {
          oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
            val of = codec.outputFormat
            inRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            inCh = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            resampler = null
          }
          oi >= 0 -> {
            val out = codec.getOutputBuffer(oi)!!
            out.position(info.offset); out.limit(info.offset + info.size)
            val n = info.size / 2
            if (shorts.size < n) shorts = ShortArray(n)
            out.order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts, 0, n)
            codec.releaseOutputBuffer(oi, false)
            val rs = resampler ?: LinearResampler(inRate, outRate, inCh.coerceAtLeast(1)).also { resampler = it }
            rs.process(shorts, n) { l, r -> push(l, r) }
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
              eos = true
              // 等讀完或被要求重新定位
              synchronized(lock) { while (running && seekToMs < 0) lock.wait(100) }
            }
          }
        }
      }
    } catch (_: Exception) {
      // 檔案讀不到或格式不支援：當作沒有聲音
    } finally {
      runCatching { codec?.stop() }
      runCatching { codec?.release() }
      runCatching { ex.release() }
    }
  }
}
