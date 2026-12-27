package com.meikou.live

import android.media.AudioDeviceInfo
import android.media.MediaRecorder
import com.pedro.encoder.Frame
import com.pedro.encoder.input.audio.CustomAudioEffect
import com.pedro.encoder.input.audio.GetMicrophoneData
import com.pedro.encoder.input.audio.MicrophoneManager
import com.pedro.encoder.input.sources.audio.AudioSource

/**
 * 麥克風來源。和 RootEncoder 的 MicrophoneSource 一樣，多了 routedDevice：
 * 指定收音裝置只是「請求」，系統實際用哪一支要問正在錄音的 AudioRecord 才知道。
 */
class MicSource : AudioSource(), GetMicrophoneData {
  private class Mic(out: GetMicrophoneData) : MicrophoneManager(out) {
    val routed: AudioDeviceInfo? get() = if (running) audioRecord?.routedDevice else null
  }

  private val mic = Mic(this)
  private var preferred: AudioDeviceInfo? = null

  /** 系統現在實際收音的裝置；沒在收音時是 null */
  val routedDevice: AudioDeviceInfo? get() = runCatching { mic.routed }.getOrNull()

  fun setPreferredDevice(d: AudioDeviceInfo?): Boolean {
    preferred = d
    return mic.setPreferredDevice(d)
  }

  fun setAudioEffect(effect: CustomAudioEffect) = mic.setCustomAudioEffect(effect)

  private fun open(rate: Int, stereo: Boolean, echo: Boolean, noise: Boolean) =
    mic.createMicrophone(MediaRecorder.AudioSource.DEFAULT, rate, stereo, echo, noise)

  override fun create(sampleRate: Int, isStereo: Boolean, echoCanceler: Boolean, noiseSuppressor: Boolean): Boolean {
    require(open(sampleRate, isStereo, echoCanceler, noiseSuppressor)) { "麥克風不支援這個格式" }
    return true
  }

  override fun start(getMicrophoneData: GetMicrophoneData) {
    this.getMicrophoneData = getMicrophoneData
    if (isRunning()) return
    require(open(sampleRate, isStereo, echoCanceler, noiseSuppressor)) { "麥克風打不開" }
    mic.setPreferredDevice(preferred)
    mic.start()
  }

  override fun stop() {
    getMicrophoneData = null
    mic.stop()
  }

  override fun isRunning(): Boolean = mic.isRunning
  override fun release() {}
  override fun inputPCMData(frame: Frame) { getMicrophoneData?.inputPCMData(frame) }
}
