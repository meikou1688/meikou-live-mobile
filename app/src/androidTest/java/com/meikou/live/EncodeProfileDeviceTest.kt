package com.meikou.live

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 在真的 Android（模擬器）上確認：我們挑的 H.264 等級，編碼器真的收（直式 1080p、和 RootEncoder 一樣的設定） */
@RunWith(AndroidJUnit4::class)
class EncodeProfileDeviceTest {
  @Test fun encoderAcceptsThePickedProfile() {
    for (main in listOf(false, true)) {
      val profile = EncoderCaps.avcProfile(main)
      val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 1080, 1920).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, 4_500_000)
        setInteger(MediaFormat.KEY_FRAME_RATE, 30)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        if (profile > 0) setInteger("profile", profile)
      }
      val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
      try {
        val ok = runCatching { codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) }.isSuccess
        assertTrue("編碼器 ${codec.name} 不收 profile=$profile（main=$main）", ok)
      } finally {
        codec.release()
      }
    }
  }
}
