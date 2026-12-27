package com.meikou.live

import android.content.Context
import android.opengl.Matrix
import com.pedro.encoder.input.gl.render.filters.NoFilterRender
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/** 變聲器 */
enum class Voice(val label: String) {
  NONE("原音"), CHIPMUNK("小精靈"), MONSTER("怪獸"), ROBOT("機器人"), ECHO("回音"), PHONE("電話"),
}

/** 白平衡（對應 CameraMetadata.CONTROL_AWB_MODE_*） */
enum class WhiteBalance(val label: String, val mode: Int) {
  AUTO("自動", 1), DAYLIGHT("日光", 5), CLOUDY("陰天", 6), INCANDESCENT("白熾燈", 2), FLUORESCENT("螢光燈", 3),
}

/** 相機、音訊、直播的各種開關（會記住） */
data class Controls(
  val torch: Boolean = false,
  /** 關閉相機畫面：鏡頭的畫面變黑，圖層照樣顯示 */
  val cameraOff: Boolean = false,
  /** 預覽填滿螢幕（只影響手機上看到的，不影響直播畫面） */
  val fill: Boolean = false,
  /** 前鏡頭左右翻轉（像照鏡子；文字圖層不會跟著反） */
  val mirrorFront: Boolean = false,
  val stabilization: Boolean = true,
  val manualFocus: Boolean = false,
  /** 手動對焦：0＝最遠（無限遠），1＝最近 */
  val focus: Float = 0f,
  /** 曝光補償（相機的 EV 刻度） */
  val exposure: Int = 0,
  val whiteBalance: WhiteBalance = WhiteBalance.AUTO,
  val aeLock: Boolean = false,
  val awbLock: Boolean = false,
  val manualExposure: Boolean = false,
  val iso: Int = 400,
  /** 快門（分之一秒，例如 60＝1/60 秒） */
  val shutter: Int = 60,
  /** 綠幕去背 */
  val chroma: Boolean = false,
  /** 綠幕背景：檔案路徑，或 "color:#RRGGBB" */
  val chromaBg: String = "color:#101114",
  val chromaSensitive: Float = 2.5f,
  val noiseSuppress: Boolean = true,
  /** 麥克風音量 0–2（1＝原本） */
  val micGain: Float = 1f,
  val voice: Voice = Voice.NONE,
  /** 直播時同時在手機錄一份 */
  val autoSave: Boolean = false,
  /** 音量鍵／藍牙遙控器控制 */
  val remote: Boolean = false,
  /** 直播狀態列（fps、位元率、電量、觀看人數、收音） */
  val showStats: Boolean = true,
  /** 開 APP 時自動檢查新版 */
  val autoUpdate: Boolean = true,
  /** 有新版時，在 Wi‑Fi 下自動先下載好（安裝還是要自己按） */
  val autoUpdateDownload: Boolean = false,
  /** 直播中自動開勿擾（要先在系統設定允許） */
  val quietLive: Boolean = true,
  /** 直播中自動拒接一般電話 */
  val declineCalls: Boolean = false,
  /** 直播中相機中斷太久時自動播的影片或音樂 */
  val backup: BackupMedia = BackupMedia(),
  /** 接耳機時監聽影片、音樂 */
  val monitor: Boolean = true,
  /** 監聽時也聽自己的麥克風 */
  val monitorSelf: Boolean = false,
) {
  fun toJson(): String = JSONObject().apply {
    put("torch", torch); put("fill", fill); put("mirror", mirrorFront); put("stab", stabilization)
    put("mf", manualFocus); put("focus", focus.toDouble()); put("ev", exposure); put("wb", whiteBalance.name)
    put("aeLock", aeLock); put("awbLock", awbLock); put("me", manualExposure); put("iso", iso); put("shutter", shutter)
    put("chroma", chroma); put("chromaBg", chromaBg); put("chromaS", chromaSensitive.toDouble())
    put("ns", noiseSuppress); put("gain", micGain.toDouble()); put("voice", voice.name)
    put("autoSave", autoSave); put("remote", remote); put("stats", showStats)
    put("upd", autoUpdate); put("updDl", autoUpdateDownload)
    put("quiet", quietLive); put("decline", declineCalls)
    put("backup", backup.toJson())
    put("mon", monitor); put("monSelf", monitorSelf)
  }.toString()

  companion object {
    fun fromJson(s: String?): Controls = runCatching {
      val o = JSONObject(s ?: return Controls())
      Controls(
        torch = false, // 閃光燈每次都從關閉開始
        cameraOff = false,
        fill = o.optBoolean("fill"), mirrorFront = o.optBoolean("mirror"), stabilization = o.optBoolean("stab", true),
        manualFocus = o.optBoolean("mf"), focus = o.optDouble("focus", 0.0).toFloat(), exposure = o.optInt("ev"),
        whiteBalance = runCatching { WhiteBalance.valueOf(o.optString("wb")) }.getOrDefault(WhiteBalance.AUTO),
        aeLock = o.optBoolean("aeLock"), awbLock = o.optBoolean("awbLock"), manualExposure = o.optBoolean("me"),
        iso = o.optInt("iso", 400), shutter = o.optInt("shutter", 60),
        chroma = o.optBoolean("chroma"), chromaBg = o.optString("chromaBg", "color:#101114"),
        chromaSensitive = o.optDouble("chromaS", 2.5).toFloat(),
        noiseSuppress = o.optBoolean("ns", true), micGain = o.optDouble("gain", 1.0).toFloat(),
        voice = runCatching { Voice.valueOf(o.optString("voice")) }.getOrDefault(Voice.NONE),
        autoSave = o.optBoolean("autoSave"), remote = o.optBoolean("remote"), showStats = o.optBoolean("stats", true),
        autoUpdate = o.optBoolean("upd", true), autoUpdateDownload = o.optBoolean("updDl", false),
        quietLive = o.optBoolean("quiet", true), declineCalls = o.optBoolean("decline", false),
        backup = BackupMedia.fromJson(o.optJSONObject("backup")),
        monitor = o.optBoolean("mon", true), monitorSelf = o.optBoolean("monSelf"),
      )
    }.getOrDefault(Controls())
  }
}

/** 目前相機的能力 */
data class CamInfo(
  val evMin: Int = 0, val evMax: Int = 0, val evStep: Float = 1f,
  val isoMin: Int = 100, val isoMax: Int = 3200,
  /** 最近對焦距離（屈光度；0＝定焦，不能手動對焦） */
  val minFocus: Float = 0f,
  val hasFlash: Boolean = false,
  val manualSensor: Boolean = false,
)

class ControlsStore(context: Context) {
  private val prefs = context.getSharedPreferences("meikou_controls", Context.MODE_PRIVATE)
  fun load() = Controls.fromJson(prefs.getString("controls", null))
  fun save(c: Controls) = prefs.edit().putString("controls", c.toJson()).apply()
}

/** 左右翻轉相機畫面的濾鏡（放在圖層之前，所以文字不會反過來） */
class MirrorFilterRender : NoFilterRender() {
  init {
    Matrix.setIdentityM(STMatrix, 0)
    Matrix.translateM(STMatrix, 0, 1f, 0f, 0f)
    Matrix.scaleM(STMatrix, 0, -1f, 1f, 1f)
  }
}

/**
 * 麥克風的聲音處理：音量、變聲。輸入輸出都是 16-bit 立體聲交錯樣本，先混成單聲道處理再寫回兩聲道。
 */
class VoiceFx(private val rate: Int = 44_100) {
  @Volatile var voice: Voice = Voice.NONE
  @Volatile var gain: Float = 1f

  // 變調用的延遲線
  private val n = 2048
  private val buf = FloatArray(n * 2)
  private var w = 0
  private var phase = 0.0
  // 回音
  private val echo = FloatArray((rate * 0.30).toInt())
  private var ep = 0
  // 機器人
  private var rp = 0.0
  // 電話（簡單的高通＋低通）
  private var hpPrevIn = 0f; private var hpPrevOut = 0f; private var lp = 0f

  fun process(pcm: ByteArray) {
    val v = voice; val g = gain
    if (v == Voice.NONE && abs(g - 1f) < 0.01f) return
    val frames = pcm.size / 4
    if (v == Voice.NONE) {
      for (i in 0 until pcm.size / 2) put(pcm, i, (sample(pcm, i) * g * 32767f).roundToInt().coerceIn(-32768, 32767))
      return
    }
    for (i in 0 until frames) {
      val l = sample(pcm, 2 * i); val r = sample(pcm, 2 * i + 1)
      var x = (l + r) * 0.5f * g
      x = when (v) {
        Voice.NONE -> x
        Voice.CHIPMUNK -> pitch(x, 1.5)
        Voice.MONSTER -> pitch(x, 0.68)
        Voice.ROBOT -> { rp += 2 * PI * 60 / rate; if (rp > 2 * PI) rp -= 2 * PI; x * (0.35f + 0.65f * sin(rp).toFloat()) * 1.4f }
        Voice.ECHO -> { val d = echo[ep]; val y = x + d * 0.55f; echo[ep] = x + d * 0.38f; ep = (ep + 1) % echo.size; y }
        Voice.PHONE -> {
          val hp = 0.94f * (hpPrevOut + x - hpPrevIn); hpPrevIn = x; hpPrevOut = hp
          lp += 0.42f * (hp - lp); (lp * 1.8f).coerceIn(-0.6f, 0.6f)
        }
      }
      val o = (x * 32767f).roundToInt().coerceIn(-32768, 32767)
      put(pcm, 2 * i, o); put(pcm, 2 * i + 1, o)
    }
  }

  /** 延遲線變調：兩個讀取點輪流淡入淡出，速度不變、音高改變 */
  private fun pitch(x: Float, ratio: Double): Float {
    buf[w] = x; buf[w + n] = x
    phase += (1.0 - ratio) / n
    if (phase >= 1.0) phase -= 1.0
    if (phase < 0.0) phase += 1.0
    val p2 = (phase + 0.5) % 1.0
    val y = tap(phase * n) * win(phase) + tap(p2 * n) * win(p2)
    w = (w + 1) % n
    return y.toFloat()
  }

  private fun tap(delay: Double): Double {
    var pos = w - delay
    while (pos < 0) pos += n
    val i = floor(pos).toInt() % n
    val f = pos - floor(pos)
    return buf[i] * (1 - f) + buf[i + 1] * f
  }

  private fun win(p: Double) = sin(PI * p).let { it * it }

  companion object {
    fun sample(b: ByteArray, i: Int): Float = (((b[2 * i + 1].toInt()) shl 8) or (b[2 * i].toInt() and 0xFF)) / 32768f
    fun put(b: ByteArray, i: Int, v: Int) { b[2 * i] = (v and 0xFF).toByte(); b[2 * i + 1] = (v shr 8).toByte() }
  }
}
