package com.meikou.live

/**
 * 直播中斷線後怎麼重新連線。
 *
 * 斷線有兩種，以前都會讓直播停掉：
 * - SRT 走 UDP，網路整個不通（進隧道、電梯、換基地台）時手機不會收到任何錯誤。導播機 5 秒收不到就關掉這條連線，
 *   通知在斷訊時送不到手機，手機以為還連著、一直往舊連線送，網路恢復後畫面也不會回來。
 *   所以超過 [SRT_SILENCE_MS] 沒收到導播機任何回應，就當作斷線、重新連線。
 * - 只重試 10 次，大約一分多鐘沒網路就整場結束。現在只要這場曾經連上過，就一直重試約一小時。
 *   從來沒連上過（位址或金鑰填錯）維持 [RETRIES_BEFORE_LIVE] 次，才看得到失敗原因。
 */
object ReconnectPolicy {
  /**
   * 正常連線時導播機每秒會回很多次確認，不會有好幾秒完全沒有回應。
   * RootEncoder 每 5 秒檢查一次，設 4.5 秒就是第一次檢查（約 5 秒）就發現，和導播機放棄舊連線的時間差不多。
   */
  const val SRT_SILENCE_MS = 4_500L
  const val RETRIES_BEFORE_LIVE = 10
  /** SRT 每次嘗試最多等 5 秒＋間隔 3 秒，450 次約一小時 */
  const val RETRIES_AFTER_LIVE = 450

  /** 連續第幾次重試（從 0 起算）→ 等幾毫秒再連：剛斷先快點試，一直連不上再放慢省電 */
  fun delayMs(attempt: Int): Long = when {
    attempt < 3 -> 1_000L
    attempt < 20 -> 3_000L
    else -> 5_000L
  }
}

/**
 * 一條線路的重試狀態。RootEncoder 斷一次線常會回報兩次失敗（「沒有回應」加上「送出失敗」），
 * 每次都去重連會變成兩條連線互相搶，連上又斷（電腦模擬重現），所以一次斷線只排一次重連。
 */
class RetryGate {
  private var pending = false
  private var attempt = 0

  /** 開始連線（第一次或重試） */
  fun onStarted() { pending = false }

  /** 連上了：下次斷線從最快的間隔重新算 */
  fun onConnected() { attempt = 0 }

  /** 連線失敗：回傳等幾毫秒再連；這次斷線已經排過重連時回傳 null */
  fun onFailed(): Long? {
    if (pending) return null
    pending = true
    return ReconnectPolicy.delayMs(attempt++)
  }
}

/**
 * 推平台（RTMP，走 TCP）時偵測「連著但送不出去」：網路整個不通時，TCP 會默默重試好幾分鐘，不會回報斷線，
 * 網路恢復後也要再等一段時間才會重送。連續 [LIMIT_SECONDS] 秒一個位元組都送不出去，就主動重新連線。
 * 只是網路慢（還有送出一些）不算，那由自動降畫質處理。
 */
class StallDetector {
  private var last = -1L
  private var still = 0

  /** 每秒呼叫一次，totalBytes 是累計送出量。回傳 true＝該重新連線了（只會回一次，連上後重新算） */
  fun onSecond(totalBytes: Long): Boolean {
    if (totalBytes != last) { last = totalBytes; still = 0; return false }
    still++
    return still == LIMIT_SECONDS
  }

  fun reset() { last = -1L; still = 0 }

  companion object { const val LIMIT_SECONDS = 8 }
}
