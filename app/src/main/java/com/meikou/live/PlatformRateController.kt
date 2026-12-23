package com.meikou.live

/**
 * 手機直接推平台（YouTube、Facebook…，RTMP 走 TCP）時依網路狀況調整畫質。
 *
 * TCP 不會掉資料，網路變慢時只會越積越多，觀眾看到的畫面就越來越晚，所以看「還沒送出去的資料要幾秒才送得完」：
 * - 超過 [SLOW_SECONDS] 秒就算塞住：畫質降到實際送得出去的 80%，讓積著的資料消化掉，並記住這時的上限。
 * - 沒塞住：每 [GOOD_FOR] 秒升一級，很快回到上限的 90%。要超過上限就先隔 10 秒再試一級，
 *   撐過 [PROBE_JUDGE] 秒代表網路真的變好了，忘掉上限繼續升；又塞住就隔更久再試（20、40、最久 60 秒），
 *   避免一下清楚一下糊。
 *
 * 手機系統的 TCP 緩衝也要一起縮小（見 rootencoder-patches/0002），不然資料會先積在系統裡，這裡看不到。
 */
class PlatformRateController(private val userMax: Int) {
  private val floor = minOf(FLOOR, userMax)
  /** 現在最多可以用到多少（手機過熱時比設定的低，見 [heatLimit]） */
  private var maxBitrate = userMax
  /** 目前的影像位元率 */
  var bitrate = userMax
    private set
  private val sent = ArrayDeque<Long>()
  private var good = 0
  private var hold = 0
  /** 上次塞住時實際送得出去的位元率（0 = 沒塞過，或網路已經變好） */
  private var limit = 0
  private var probeWait = FIRST_PROBE_WAIT
  /** 試著超過上限後過了幾秒（-1 = 沒在試） */
  private var probing = -1
  /**
   * 積著的資料要 [STALE_SECONDS] 秒以上才送得完：再等下去觀眾只會越看越晚，佇列滿了還會一格一格亂丟、畫面破掉。
   * 這時把舊的丟掉、從新的關鍵畫面接著播（OBS 也是這樣）。每次 [onSecond] 之後看這個值。
   */
  var stale = false
    private set

  /**
   * 每秒呼叫一次。queueBytes 是還沒交給系統的資料量，bytesOut 是這一秒送出的資料量。
   * 回傳新的位元率；不用改時回傳 null。
   */
  fun onSecond(queueBytes: Long, bytesOut: Long): Int? {
    sent.addLast(bytesOut)
    if (sent.size > WINDOW) sent.removeFirst()
    stale = false
    if (sent.size < WINDOW) return null // 剛連上的前兩秒數字不準
    if (hold > 0) hold--
    val perSecond = sent.average()
    val waiting = if (queueBytes < MIN_QUEUE) 0.0 else queueBytes / perSecond.coerceAtLeast(MIN_RATE)
    stale = waiting > STALE_SECONDS
    if (waiting > SLOW_SECONDS) {
      good = 0
      if (hold > 0) return null
      if (probing >= 0) probeWait = (probeWait * 2).coerceAtMost(MAX_PROBE_WAIT)
      probing = -1
      hold = HOLD
      limit = (perSecond * 8).toInt().coerceIn(floor, maxBitrate)
      // 一次最多降到三成：一兩秒完全送不出去時，不要直接掉到底
      return change(minOf(limit * 0.8, bitrate * 0.8).coerceAtLeast(bitrate * 0.3).toInt())
    }
    if (waiting > 0.0) { good = 0; return null }
    if (probing >= 0 && ++probing > PROBE_JUDGE) { probing = -1; limit = 0; probeWait = FIRST_PROBE_WAIT }
    if (probing >= 0 || bitrate >= maxBitrate) return null
    val next = maxOf((bitrate * 1.25).toInt(), bitrate + 200_000)
    val cap = if (limit > 0) (limit * 0.9).toInt() else maxBitrate
    good++
    if (bitrate < cap) {
      if (good < GOOD_FOR) return null
      good = 0
      return change(minOf(next, cap))
    }
    if (good < probeWait) return null
    good = 0
    probing = 0
    return change(next)
  }

  /** 手機過熱時把上限壓低（1 = 不限制）。回傳新的位元率；不用改時回傳 null */
  fun heatLimit(factor: Float): Int? {
    maxBitrate = (userMax * factor).toInt().coerceIn(floor, userMax)
    return if (bitrate > maxBitrate) change(maxBitrate) else null
  }

  /** 重新連線後從目前的畫質繼續，只把量測清掉 */
  fun onReconnected() { sent.clear(); good = 0; hold = 0; probing = -1 }

  private fun change(b: Int): Int? {
    val n = b.coerceIn(floor, maxBitrate)
    if (n == bitrate) return null
    bitrate = n
    return n
  }

  companion object {
    const val FLOOR = 400_000
    const val SLOW_SECONDS = 0.7
    const val STALE_SECONDS = 3.0
    /** 積著的資料少於這麼多位元組不算（一個大的關鍵畫面本來就會佔一下） */
    const val MIN_QUEUE = 24_000L
    /** 算「幾秒送得完」時，送出速度最少當作這麼快（位元組／秒） */
    const val MIN_RATE = 12_500.0
    const val GOOD_FOR = 3
    const val HOLD = 2
    const val WINDOW = 3
    const val PROBE_JUDGE = 12
    const val FIRST_PROBE_WAIT = 10
    const val MAX_PROBE_WAIT = 60
  }
}
