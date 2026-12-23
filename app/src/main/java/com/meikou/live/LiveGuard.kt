package com.meikou.live

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat

/** 手機溫度狀態 → 直播要降多少負擔。太熱時系統會自己關相機或降速，先主動降一點，直播才撐得住 */
data class HeatPlan(val bitrateFactor: Float, val maxFps: Int, val message: String?) {
  companion object {
    val NORMAL = HeatPlan(1f, Int.MAX_VALUE, null)

    /** status 是 PowerManager.THERMAL_STATUS_*（0 正常 … 3 嚴重、4 危急、5 緊急、6 關機） */
    fun of(status: Int): HeatPlan = when {
      status >= 4 -> HeatPlan(0.4f, 20, "手機非常燙，已降低畫質和格數讓直播撐住。請離開日曬、拆掉手機殼，或先停止充電")
      status == 3 -> HeatPlan(0.65f, 30, "手機很燙，已先降低畫質。按「螢幕變暗省電」可以幫手機降溫")
      else -> NORMAL
    }
  }
}

/**
 * 直播中自動勿擾：來電、簡訊、通知不出聲也不跳出來，結束後恢復原本的設定。
 * 需要使用者在系統設定允許一次「勿擾模式存取權」。
 *
 * Android 15 起 APP 只能加上自己的勿擾規則，關掉時不會動到使用者的設定；
 * 更早的版本改的是整支手機的設定，所以先把原本的記到檔案，APP 中途被關掉也能在下次開啟時還原。
 */
class QuietMode(private val app: Context) {
  private val nm = app.getSystemService(NotificationManager::class.java)
  private val prefs = app.getSharedPreferences("meikou_quiet", Context.MODE_PRIVATE)

  val allowed: Boolean get() = runCatching { nm.isNotificationPolicyAccessGranted }.getOrDefault(false)

  fun start() {
    if (!allowed || prefs.getBoolean(ON, false)) return
    runCatching {
      // 使用者自己已經開了勿擾：不要動它
      if (nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) return
      val old = nm.notificationPolicy
      prefs.edit().putBoolean(ON, true)
        .putInt(CATEGORIES, old.priorityCategories).putInt(CALLS, old.priorityCallSenders)
        .putInt(MESSAGES, old.priorityMessageSenders)
        .putInt(EFFECTS, if (Build.VERSION.SDK_INT >= 28) old.suppressedVisualEffects else 0)
        .putInt(CONVERSATIONS, if (Build.VERSION.SDK_INT >= 30) old.priorityConversationSenders else 0).commit()
      nm.notificationPolicy = livePolicy()
      nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
    }
  }

  /** 直播結束時呼叫；開 APP 時也呼叫一次，把上次沒還原的還原回來 */
  fun stop() {
    if (!prefs.getBoolean(ON, false)) return
    runCatching {
      nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
      val c = prefs.getInt(CATEGORIES, 0); val k = prefs.getInt(CALLS, 0); val m = prefs.getInt(MESSAGES, 0)
      val effects = prefs.getInt(EFFECTS, 0)
      nm.notificationPolicy = when {
        Build.VERSION.SDK_INT >= 30 -> NotificationManager.Policy(c, k, m, effects, prefs.getInt(CONVERSATIONS, 0))
        Build.VERSION.SDK_INT >= 28 -> NotificationManager.Policy(c, k, m, effects)
        else -> NotificationManager.Policy(c, k, m)
      }
    }.onSuccess { prefs.edit().clear().apply() }
  }

  /** 只留鬧鐘和媒體聲音；其他的不出聲、不跳出橫幅、不蓋住畫面，通知還是會留在通知列 */
  private fun livePolicy(): NotificationManager.Policy =
    if (Build.VERSION.SDK_INT >= 28) NotificationManager.Policy(
      NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS or NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA,
      NotificationManager.Policy.PRIORITY_SENDERS_ANY, NotificationManager.Policy.PRIORITY_SENDERS_ANY,
      NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK or NotificationManager.Policy.SUPPRESSED_EFFECT_FULL_SCREEN_INTENT,
    ) else NotificationManager.Policy(0, NotificationManager.Policy.PRIORITY_SENDERS_ANY, NotificationManager.Policy.PRIORITY_SENDERS_ANY)

  private companion object {
    const val ON = "on"; const val CATEGORIES = "categories"; const val CALLS = "calls"
    const val MESSAGES = "messages"; const val EFFECTS = "effects"; const val CONVERSATIONS = "conversations"
  }
}

/** 直播中自動拒接一般電話（使用者自己打開才會做）。LINE 等 APP 的通話系統不讓別的 APP 拒接，只能靠勿擾蓋掉 */
class CallDecliner(private val app: Context) {
  private val tm = app.getSystemService(TelephonyManager::class.java)
  private var callback: Any? = null

  val allowed: Boolean get() = PERMISSIONS.all { ContextCompat.checkSelfPermission(app, it) == PackageManager.PERMISSION_GRANTED }

  @Suppress("DEPRECATION")
  @SuppressLint("MissingPermission")
  fun start(onDeclined: () -> Unit) {
    if (callback != null || !allowed) return
    val ringing = { if (decline()) onDeclined() }
    runCatching {
      if (Build.VERSION.SDK_INT >= 31) {
        val cb = Listener31(ringing)
        tm.registerTelephonyCallback(ContextCompat.getMainExecutor(app), cb)
        callback = cb
      } else {
        val cb = object : PhoneStateListener() {
          @Deprecated("Android 12 以前用")
          override fun onCallStateChanged(state: Int, phoneNumber: String?) {
            if (state == TelephonyManager.CALL_STATE_RINGING) ringing()
          }
        }
        tm.listen(cb, PhoneStateListener.LISTEN_CALL_STATE)
        callback = cb
      }
    }
  }

  @Suppress("DEPRECATION")
  fun stop() {
    val cb = callback ?: return
    callback = null
    runCatching {
      if (Build.VERSION.SDK_INT >= 31) tm.unregisterTelephonyCallback(cb as TelephonyCallback)
      else tm.listen(cb as PhoneStateListener, PhoneStateListener.LISTEN_NONE)
    }
  }

  @Suppress("DEPRECATION")
  @SuppressLint("MissingPermission")
  private fun decline(): Boolean = Build.VERSION.SDK_INT >= 28 &&
    runCatching { app.getSystemService(TelecomManager::class.java).endCall() }.getOrDefault(false)

  @RequiresApi(31)
  private class Listener31(private val onRinging: () -> Unit) : TelephonyCallback(), TelephonyCallback.CallStateListener {
    override fun onCallStateChanged(state: Int) { if (state == TelephonyManager.CALL_STATE_RINGING) onRinging() }
  }

  companion object {
    /** 拒接電話的系統功能從 Android 9 開始才有 */
    val supported get() = Build.VERSION.SDK_INT >= 28
    val PERMISSIONS = arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS)
  }
}

/** 直播中監看手機溫度（Android 10 以上） */
class HeatWatch(app: Context, private val onChange: (Int) -> Unit) {
  private val pm = app.getSystemService(PowerManager::class.java)
  private val executor = ContextCompat.getMainExecutor(app)
  private var listener: Any? = null

  fun start() {
    if (Build.VERSION.SDK_INT < 29 || listener != null) return
    val l = PowerManager.OnThermalStatusChangedListener { onChange(it) }
    runCatching { pm.addThermalStatusListener(executor, l); listener = l }
  }

  fun stop() {
    if (Build.VERSION.SDK_INT < 29) return
    (listener as? PowerManager.OnThermalStatusChangedListener)?.let { l -> runCatching { pm.removeThermalStatusListener(l) } }
    listener = null
  }
}
