package com.meikou.live

import android.media.AudioDeviceInfo
import android.net.Uri
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** 模擬器沒有耳機：確認喇叭不會出聲；再把喇叭當成耳機，確認聲音真的放得出去、而且不會拖慢收音 */
@RunWith(AndroidJUnit4::class)
class EarMonitorDeviceTest {
  private val inst = InstrumentationRegistry.getInstrumentation()
  private val app = inst.targetContext
  private val post: (() -> Unit) -> Unit = { inst.runOnMainSync(it) }
  private val chunk = 4096

  /** 照直播的速度送 ms 毫秒，回傳處理一段最久花了多少毫秒 */
  private fun feed(mixer: AudioMixer, ms: Long): Long {
    val t0 = SystemClock.elapsedRealtime()
    var worst = 0L
    var i = 0
    while (i * 1024L * 1000 / AUDIO_RATE < ms) {
      val wait = t0 + i * 1024L * 1000 / AUDIO_RATE - SystemClock.elapsedRealtime()
      if (wait > 0) Thread.sleep(wait)
      val s = SystemClock.elapsedRealtime()
      mixer.process(ByteArray(chunk))
      worst = maxOf(worst, SystemClock.elapsedRealtime() - s)
      i++
    }
    return worst
  }

  private fun withVideo(ears: EarMonitor, block: (AudioMixer) -> Unit) {
    val file = File(app.cacheDir, "ear.mp4")
    inst.context.assets.open("tone.mp4").use { i -> file.outputStream().use { i.copyTo(it) } }
    val mixer = AudioMixer()
    try {
      mixer.monitor = ears
      ears.start()
      mixer.add(PcmTrack(app, Uri.fromFile(file), true, 1f, null) {})
      block(mixer)
    } finally { ears.stop(); mixer.clear(); file.delete() }
  }

  @Test fun speakerStaysSilent() {
    val ears = EarMonitor(app, post)
    withVideo(ears) { m ->
      feed(m, 1500)
      assertEquals(null, ears.earName)
      assertFalse(ears.active)
      assertEquals(0L, ears.playedFrames)
    }
  }

  @Test fun videoIsPlayedAndStopsWhenTurnedOff() {
    val ears = EarMonitor(app, post) { if (it == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) 0 else null }
    withVideo(ears) { m ->
      assertTrue(ears.active)
      val worst = feed(m, 4000)
      assertTrue("只放出 ${ears.playedFrames} 格", ears.playedFrames > AUDIO_RATE)
      assertTrue("監聽拖慢收音：$worst ms", worst < 200)
      ears.enabled = false
      feed(m, 500)
      val at = ears.playedFrames
      feed(m, 1000)
      assertEquals("關掉後還在放", at, ears.playedFrames)
      ears.enabled = true
      feed(m, 3000)
      assertTrue("重新打開後沒有聲音", ears.playedFrames in (AUDIO_RATE / 2).toLong()..AUDIO_RATE * 4L)
    }
  }
}
