package com.meikou.live

import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.audio.CustomAudioEffect
import com.pedro.encoder.input.sources.video.NoVideoSource
import com.pedro.library.base.recording.RecordController
import com.pedro.library.generic.GenericStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 在真的 Android（模擬器）上走完整條聲音路：麥克風 → 處理 → AAC 編碼 → 錄成檔案，再解碼回來檢查。
 * 模擬器的麥克風沒有聲音，所以在處理那一步換成 1000 Hz 的測試音。
 * 只要有一段的取樣率接錯，音高或長度就會不對。
 */
@RunWith(AndroidJUnit4::class)
class AudioChainDeviceTest {
  private val inst = InstrumentationRegistry.getInstrumentation()
  private val app = inst.targetContext

  private class Tone : CustomAudioEffect() {
    private var n = 0L
    override fun process(pcmBuffer: ByteArray): ByteArray {
      for (i in 0 until pcmBuffer.size / 4) {
        val v = (sin(2 * PI * 1000 * n++ / AUDIO_RATE) * 9000).roundToInt()
        VoiceFx.put(pcmBuffer, 2 * i, v); VoiceFx.put(pcmBuffer, 2 * i + 1, v)
      }
      return pcmBuffer
    }
  }

  private val WARM_UP = 10 // 開頭幾格不算平均

  private val nobody = object : ConnectChecker {
    override fun onConnectionStarted(url: String) {}
    override fun onConnectionSuccess() {}
    override fun onConnectionFailed(reason: String) {}
    override fun onDisconnect() {}
    override fun onAuthError() {}
    override fun onAuthSuccess() {}
  }

  @Test fun toneSurvivesMicEncodeAndRecord() {
    inst.uiAutomation.grantRuntimePermission(app.packageName, android.Manifest.permission.RECORD_AUDIO)
    // 傳到導播機、YouTube、有 Facebook 時的三種位元率
    for (bitrate in listOf(192_000, 160_000, 128_000)) check(bitrate)
  }

  private fun check(bitrate: Int) {
    val file = File(app.cacheDir, "chain-$bitrate.mp4").apply { delete() }
    val mic = MicSource()
    val stream = GenericStream(app, nobody, NoVideoSource(), mic)
    try {
      assertTrue(stream.prepareVideo(640, 360, 500_000))
      assertTrue("$bitrate：麥克風或編碼器不收 48 kHz", stream.prepareAudio(AUDIO_RATE, true, bitrate))
      mic.setAudioEffect(Tone())
      stream.startRecord(file.absolutePath, RecordController.RecordTracks.AUDIO) {}
      Thread.sleep(4000)
      // 直播中看得到系統實際用哪支麥克風收音
      assertEquals(android.media.AudioDeviceInfo.TYPE_BUILTIN_MIC, mic.routedDevice?.type)
      stream.stopRecord()
    } finally {
      stream.release()
    }

    // 檔案標的格式，和每一格的時間
    val ex = MediaExtractor()
    ex.setDataSource(file.absolutePath)
    val f = ex.getTrackFormat(0)
    assertEquals(AUDIO_RATE, f.getInteger(MediaFormat.KEY_SAMPLE_RATE))
    assertEquals(2, f.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
    ex.selectTrack(0)
    val times = ArrayList<Long>()
    while (ex.sampleTime >= 0) { times.add(ex.sampleTime); if (!ex.advance()) break }
    ex.release()
    assertTrue("$bitrate：只錄到 ${times.size} 格", times.size > 100)
    // 時間戳記是在讀麥克風「之前」取的，所以麥克風剛打開的等待時間（模擬器要 0.1 秒以上）會全部算在最前面一格。
    // 那不是取樣率的問題：開頭另外檢查，之後的每一格才拿來算平均。
    val gaps = times.zipWithNext { x, y -> (y - x) / 1000.0 }
    val detail = "共 ${times.size} 格，開頭間隔 ${gaps.take(WARM_UP)}，最大 ${gaps.max()}（第 ${gaps.indexOf(gaps.max())} 格）"
    android.util.Log.i("AudioChain", "$bitrate：$detail")
    assertTrue("$bitrate：麥克風打開太久，$detail", gaps.take(WARM_UP).sum() < 1000)
    val steady = gaps.drop(WARM_UP)
    assertEquals("$bitrate：每格 AAC 的時間（毫秒），$detail", 1024 * 1000.0 / AUDIO_RATE, steady.average(), 0.6)

    // 解碼回來，音高要還是 1000 Hz
    val ended = AtomicBoolean(false)
    val track = PcmTrack(app, Uri.fromFile(file), false, 1f, null) { ended.set(true) }
    val left = ArrayList<Short>()
    val buf = ShortArray(2048)
    val until = SystemClock.elapsedRealtime() + 15_000
    while (!ended.get() && SystemClock.elapsedRealtime() < until) {
      val n = track.read(buf, buf.size)
      if (n == 0) Thread.sleep(5)
      for (i in 0 until n step 2) left.add(buf[i])
    }
    track.release()
    file.delete()
    val mid = left.subList(AUDIO_RATE / 2, left.size - AUDIO_RATE / 4)
    val rises = (1 until mid.size).count { mid[it - 1] < 0 && mid[it] >= 0 }
    assertEquals("$bitrate：音高", 1000.0, rises * AUDIO_RATE.toDouble() / mid.size, 5.0)
    val peak = mid.maxOf { abs(it.toInt()) }
    assertTrue("$bitrate：音量 $peak", peak in 8000..10_500)
  }
}
