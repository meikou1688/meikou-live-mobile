package com.meikou.live

import android.net.Uri
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 用真的影片檔、真的 Android 解碼器確認：麥克風和影片的聲音互不影響。
 * 麥克風用一段固定的假聲音代替，照直播的速度（44.1kHz 立體聲）一段一段送進混音器。
 */
@RunWith(AndroidJUnit4::class)
class AudioMixerDeviceTest {
  private val inst = InstrumentationRegistry.getInstrumentation()
  private val app = inst.targetContext
  private val mixer = AudioMixer()
  private lateinit var file: File

  private val chunk = 4096            // 1024 個立體聲影格，約 23 毫秒
  private val micPeak = 3277          // 約 0.1

  @Before fun copyClip() {
    file = File(app.cacheDir, "tone.mp4")
    inst.context.assets.open("tone.mp4").use { i -> file.outputStream().use { i.copyTo(it) } }
  }

  @After fun cleanup() { mixer.clear(); file.delete() }

  /** startedAgoMs：影片在開始直播前多久就已經在播 */
  private fun playVideo(startedAgoMs: Long = 0, loop: Boolean = false) {
    val start = SystemClock.elapsedRealtime() - startedAgoMs
    mixer.add(PcmTrack(app, Uri.fromFile(file), loop, 1f,
      clockMs = { (SystemClock.elapsedRealtime() - start).let { if (loop) it % 8000 else it } }, onEnded = {}))
  }

  /** 送 ms 毫秒的聲音，回傳每一段輸出的峰值 */
  private fun run(ms: Long): List<Float> {
    val out = ArrayList<Float>()
    val t0 = SystemClock.elapsedRealtime()
    var i = 0
    while (i * 1024L * 1000 / AUDIO_RATE < ms) {
      val wait = t0 + i * 1024L * 1000 / AUDIO_RATE - SystemClock.elapsedRealtime()
      if (wait > 0) Thread.sleep(wait)
      val buf = ByteArray(chunk)
      for (k in 0 until chunk / 2) VoiceFx.put(buf, k, if (k / 2 % 100 < 50) micPeak else -micPeak)
      out += Pcm.peaks(mixer.process(buf), stereo = true).first
      i++
    }
    return out
  }

  private fun share(p: List<Float>, f: (Float) -> Boolean) = p.count(f) / p.size.toFloat()

  @Test fun micMutedKeepsVideoSound() {
    playVideo()
    run(1500)                                   // 解碼器暖機
    mixer.micMuted = true
    val p = run(2500)
    assertTrue("麥克風靜音後影片要有聲音：$p", share(p) { it > 0.2f } > 0.95f)
    assertEquals(0f, mixer.micLevels.left, 0f)
    assertTrue(mixer.mediaLevels.left > 0.2f)
  }

  @Test fun mutedBeforeVideoStartsKeepsVideoSound() {
    mixer.micMuted = true
    playVideo(startedAgoMs = 3000)              // 開始直播前影片就在播
    run(1500)
    val p = run(2000)
    assertTrue("影片要有聲音：$p", share(p) { it > 0.2f } > 0.95f)
  }

  @Test fun loopingVideoKeepsSoundWhileMuted() {
    mixer.micMuted = true
    playVideo(startedAgoMs = 5000, loop = true) // 3 秒後會繞回開頭
    run(1500)
    val p = run(5000)
    assertTrue("循環播放時要有聲音：$p", share(p) { it > 0.2f } > 0.85f)
  }

  @Test fun mediaMutedKeepsMic() {
    playVideo()
    run(1500)
    mixer.mediaMuted = true
    val p = run(1000)
    assertTrue("只剩麥克風的聲音：$p", p.all { it in 0.09f..0.11f })
    assertEquals(0f, mixer.mediaLevels.left, 0f)
    mixer.mediaMuted = false
    val q = run(1000)
    assertTrue("打開後影片馬上有聲音：$q", share(q) { it > 0.2f } > 0.9f)
  }

  @Test fun bothMutedIsSilent() {
    playVideo()
    run(1000)
    mixer.micMuted = true; mixer.mediaMuted = true
    assertTrue(run(500).all { it == 0f })
  }
}
