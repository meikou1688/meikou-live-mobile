package com.meikou.live

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * 直播／錄影中的前景服務：通知列顯示「直播中」，讓 APP 切到背景（看留言、回訊息、關螢幕）時，
 * 系統不會停掉相機和麥克風。本身不做事，推流還是在 StreamController 裡。
 */
class LiveService : Service() {

  override fun onBind(intent: Intent?): IBinder? = null

  /** 關螢幕後讓處理器繼續運作，送出、重新連線的計時才不會被系統暫停；服務結束就放掉 */
  private var wake: PowerManager.WakeLock? = null

  override fun onCreate() {
    super.onCreate()
    wake = runCatching {
      getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MeikouLive:stream")
        .apply { setReferenceCounted(false); acquire(MAX_LIVE_MS) }
    }.getOrNull()
  }

  override fun onDestroy() {
    runCatching { wake?.release() }
    wake = null
    super.onDestroy()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val text = intent?.getStringExtra(EXTRA_TEXT) ?: "直播中"
    val ok = runCatching {
      val type = if (Build.VERSION.SDK_INT >= 30)
        ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
      ServiceCompat.startForeground(this, NOTIFY_ID, notification(this, text), type)
    }.isSuccess
    if (!ok) stopSelf()
    return START_NOT_STICKY
  }

  companion object {
    private const val CHANNEL = "live"
    private const val NOTIFY_ID = 1688
    private const val EXTRA_TEXT = "text"
    /** 保險上限：一場最長 12 小時，萬一沒正常結束也不會一直耗電 */
    private const val MAX_LIVE_MS = 12 * 60 * 60 * 1000L

    fun start(context: Context, text: String) {
      runCatching {
        ContextCompat.startForegroundService(context, Intent(context, LiveService::class.java).putExtra(EXTRA_TEXT, text))
      }
    }

    /** 換通知文字（例如直播中又開始錄影） */
    fun update(context: Context, text: String) {
      runCatching {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFY_ID, notification(context, text))
      }
    }

    fun stop(context: Context) {
      runCatching { context.stopService(Intent(context, LiveService::class.java)) }
    }

    private fun notification(context: Context, text: String): android.app.Notification {
      val nm = context.getSystemService(NotificationManager::class.java)
      if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "直播與錄影", NotificationManager.IMPORTANCE_LOW).apply {
          description = "直播或錄影進行中時顯示"
          setShowBadge(false)
        })
      }
      // 點通知回到 APP（帶回原本的畫面，不會開第二個）
      val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
        ?.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
      val pi = open?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
      return NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_notify)
        .setContentTitle("Meikou Live Mobile")
        .setContentText(text)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .apply { if (pi != null) setContentIntent(pi) }
        .build()
    }
  }
}
