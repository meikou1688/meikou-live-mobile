package com.meikou.live

import android.media.MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline
import android.media.MediaCodecInfo.CodecProfileLevel.AVCProfileHigh
import android.media.MediaCodecInfo.CodecProfileLevel.AVCProfileMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EncodePlanTest {
  private val srt = "srt://192.168.1.20:9001"

  @Test fun studioLinkUsesH265WhenThePhoneCan() {
    assertTrue(EncodePlan.forCamera(CodecChoice.AUTO, srt, true).h265)
    assertTrue(EncodePlan.forCamera(CodecChoice.H265, srt, true).h265)
    assertFalse(EncodePlan.forCamera(CodecChoice.H264, srt, true).h265)
    assertFalse(EncodePlan.forCamera(CodecChoice.H265, srt, false).h265)
    assertFalse(EncodePlan.forCamera(CodecChoice.AUTO, "rtmp://192.168.1.20/live", true).h265)
  }

  @Test fun platformsGetH265OnlyWhenChosenAndOnlyYouTube() {
    fun h265(c: CodecChoice, vararg p: Platform, can: Boolean = true) = EncodePlan.forPlatforms(c, p.toList(), can).h265
    assertTrue(h265(CodecChoice.H265, Platform.YOUTUBE))
    assertFalse(h265(CodecChoice.AUTO, Platform.YOUTUBE))
    assertFalse(h265(CodecChoice.H265, Platform.YOUTUBE, can = false))
    assertFalse(h265(CodecChoice.H265, Platform.YOUTUBE, Platform.FACEBOOK))
    assertFalse(h265(CodecChoice.H265, Platform.TWITCH))
    assertFalse(h265(CodecChoice.H265))
  }

  @Test fun facebookGetsMainProfile() {
    assertTrue(EncodePlan.forPlatforms(CodecChoice.AUTO, listOf(Platform.YOUTUBE, Platform.FACEBOOK), true).main)
    assertFalse(EncodePlan.forPlatforms(CodecChoice.AUTO, listOf(Platform.YOUTUBE), true).main)
  }

  @Test fun audioBitrateFitsEachDestination() {
    assertEquals(192_000, EncodePlan.forCamera(CodecChoice.AUTO, srt, true).audioBitrate)
    assertEquals(160_000, EncodePlan.forPlatforms(CodecChoice.AUTO, listOf(Platform.YOUTUBE), true).audioBitrate)
    assertEquals(128_000, EncodePlan.forPlatforms(CodecChoice.AUTO, listOf(Platform.YOUTUBE, Platform.FACEBOOK), true).audioBitrate)
  }

  @Test fun picksBestProfileEveryEncoderSupports() {
    val full = setOf(AVCProfileBaseline, AVCProfileMain, AVCProfileHigh)
    val old = setOf(AVCProfileBaseline, AVCProfileMain)
    assertEquals(AVCProfileHigh, EncoderCaps.pickProfile(false, listOf(full)))
    assertEquals(AVCProfileMain, EncoderCaps.pickProfile(true, listOf(full)))
    assertEquals(AVCProfileMain, EncoderCaps.pickProfile(false, listOf(full, old)))
    assertEquals(-1, EncoderCaps.pickProfile(false, listOf(setOf(AVCProfileBaseline))))
    assertEquals(-1, EncoderCaps.pickProfile(false, emptyList()))
  }
}
