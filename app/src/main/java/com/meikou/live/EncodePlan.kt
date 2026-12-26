package com.meikou.live

import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build

/** 使用者選的影像編碼 */
enum class CodecChoice(val label: String) { AUTO("自動"), H264("H.264"), H265("H.265") }

/** 收音、混音、編碼都用這個取樣率：手機和導播機原生都是 48 kHz，不用來回轉換 */
const val AUDIO_RATE = 48_000

/**
 * 這一場要用的影像格式。只有一個編碼器同時送給所有目的地，所以要選每個目的地都收得下的。
 *
 * - 導播機（SRT）：電腦版用 FFmpeg 解碼，H.264、H.265 都收。同樣流量 H.265 比較清楚，「自動」就用它。
 * - YouTube：官方說明寫 RTMP 可以用 H.265，但還沒有用真的直播驗證過，所以要使用者自己選 H.265 才用。
 * - Facebook、Twitch、自訂伺服器：只送 H.264。
 */
data class EncodePlan(
  val h265: Boolean = false,
  /** H.264 用 Main（Facebook 的建議設定），否則用壓縮效率更好的 High */
  val main: Boolean = false,
  /**
   * 聲音的位元率。傳到導播機的聲音推流前還會再壓一次，要留多一點細節；
   * Facebook 最多收 128 kbps（依 OBS 的平台設定），YouTube 最多 160 kbps。
   */
  val audioBitrate: Int = 160_000,
) {
  companion object {
    fun forCamera(choice: CodecChoice, url: String, canH265: Boolean) =
      EncodePlan(h265 = canH265 && choice != CodecChoice.H264 && url.trim().startsWith("srt://", ignoreCase = true),
        audioBitrate = 192_000)

    fun forPlatforms(choice: CodecChoice, platforms: Collection<Platform>, canH265: Boolean) = EncodePlan(
      h265 = canH265 && choice == CodecChoice.H265 && platforms.isNotEmpty() && platforms.all { it == Platform.YOUTUBE },
      main = Platform.FACEBOOK in platforms,
      audioBitrate = if (Platform.FACEBOOK in platforms) 128_000 else 160_000,
    )
  }
}

/** 查這支手機的編碼器能做什麼 */
object EncoderCaps {
  /** 有沒有硬體 H.265 編碼器能編這個大小（軟體編碼太慢又耗電，不用） */
  fun supportsH265(width: Int, height: Int, fps: Int): Boolean = runCatching {
    encoders(MediaFormat.MIMETYPE_VIDEO_HEVC).any { info ->
      isHardware(info) && info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).videoCapabilities
        ?.areSizeAndRateSupported(width, height, fps.toDouble()) == true
    }
  }.getOrDefault(false)

  /**
   * H.264 要指定的等級；-1 = 交給手機決定。
   * 不指定時有些手機會用 Baseline（最老的壓縮方式），同樣流量畫質比較差。
   */
  fun avcProfile(main: Boolean): Int = runCatching {
    val all = encoders(MediaFormat.MIMETYPE_VIDEO_AVC)
    // RootEncoder 會優先用硬體編碼器，要看的是它的能力
    val used = all.filter { isHardware(it) }.ifEmpty { all }
    pickProfile(main, used.map { info ->
      info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).profileLevels.map { it.profile }.toSet()
    })
  }.getOrDefault(-1)

  /** 每一個可能被選到的編碼器都支援才指定 */
  internal fun pickProfile(main: Boolean, supported: List<Set<Int>>): Int {
    if (supported.isEmpty()) return -1
    val wanted = if (main) listOf(CodecProfileLevel.AVCProfileMain)
      else listOf(CodecProfileLevel.AVCProfileHigh, CodecProfileLevel.AVCProfileMain)
    return wanted.firstOrNull { p -> supported.all { p in it } } ?: -1
  }

  private fun encoders(mime: String) = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
    .filter { info -> info.isEncoder && info.supportedTypes.any { it.equals(mime, true) } }

  private fun isHardware(info: MediaCodecInfo): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.isHardwareAccelerated
    else !info.name.startsWith("OMX.google.", true) && !info.name.startsWith("c2.android.", true)
}
