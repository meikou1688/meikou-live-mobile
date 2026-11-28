package com.meikou.live

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaCodecList
import android.media.MediaFormat

/** 檢查這支手機能不能拍、能不能編碼 4K */
object Capabilities {
  private val cache = HashMap<Int, Boolean>()

  fun supports4K(context: Context, fps: Int): Boolean = cache.getOrPut(fps) { encoder4K(fps) && camera4K(context) }

  private fun encoder4K(fps: Int): Boolean = runCatching {
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
      info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) } &&
        info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
          ?.areSizeAndRateSupported(3840, 2160, fps.toDouble()) == true
    }
  }.getOrDefault(false)

  private fun camera4K(context: Context): Boolean = runCatching {
    val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    cm.cameraIdList.any { id ->
      val ch = cm.getCameraCharacteristics(id)
      ch.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK &&
        ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(SurfaceTexture::class.java)
          ?.any { it.width >= 3840 && it.height >= 2160 } == true
    }
  }.getOrDefault(false)
}
