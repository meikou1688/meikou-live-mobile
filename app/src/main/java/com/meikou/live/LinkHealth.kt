package com.meikou.live

/**
 * 導播機攝影機模式走 4G／5G（內建 Tailscale 或外網）時，依導播機的回報調整畫質。
 *
 * 經內建 Tailscale 時，手機的 SRT 是送到手機自己的轉送埠（127.0.0.1），送出去永遠不會塞住，
 * RootEncoder 原本「看送出佇列有沒有變長」的自動降畫質完全感覺不到網路太慢。
 *
 * v0.8.8 起分兩種情況：
 * - 網路塞住（延遲比這次連線最低的延遲多出 [RTT_RISE_MS]，最近 3 秒有 2 秒這樣，或一次多出兩倍）：一定是送太多，降到 75%。
 * - 單純掉包：4G 本來就會零星掉包，SRT 有 1 秒緩衝可以重送補回來，掉 3% 就降畫質只會讓畫面一直糊。
 *   現在要最近 3 秒掉到 [BAD_LOSS]（10%）以上才降。
 * 網路順就每 [GOOD_FOR] 秒升 15%，2.5 Mbps 約 15 秒回到 4.5 Mbps；
 * 剛塞過就先停在塞住時的 85%，[LIMIT_FORGET] 秒沒再塞才往上試，避免一直衝上去又塞住。
 */
class LossRateController(
  private val maxBitrate: Int,
  startBitrate: Int,
  private val floor: Int = 400_000,
) {
  var bitrate: Int = startBitrate.coerceIn(floor, maxBitrate)
    private set
  /** 最近 3 秒的掉包率（0–100） */
  var lossPercent: Float = 0f
    private set
  /** 這次連線量到最低的延遲（毫秒，0 = 還沒量到） */
  var baseRttMs: Int = 0
    private set
  private var lastSent = -1L
  private var lastLost = -1L
  private var goodSeconds = 0
  private var holdSeconds = 0
  private val highRtt = ArrayDeque<Boolean>()
  /** 上次塞住時的畫質，和距離那次幾秒 */
  private var limit = 0
  private var sinceLimit = 0
  private val window = ArrayDeque<Pair<Long, Long>>()
  private val rtts = ArrayDeque<Int>()

  /**
   * 每秒呼叫一次。sentPackets／lostPackets 是累計值（重新連線歸零也可以）；rttMs 是 SRT 量到的來回延遲（0 = 不知道）。
   * 回傳新的位元率；不用改時回傳 null。
   */
  fun onSecond(sentPackets: Long, lostPackets: Long, rttMs: Int = 0): Int? {
    if (lastSent < 0 || sentPackets < lastSent || lostPackets < lastLost) {
      lastSent = sentPackets; lastLost = lostPackets
      window.clear(); rtts.clear(); baseRttMs = 0; highRtt.clear()
      return null
    }
    val sentNow = sentPackets - lastSent
    val lostNow = lostPackets - lastLost
    lastSent = sentPackets; lastLost = lostPackets
    if (sentNow <= 0) return null
    // 看最近 3 秒：畫質低時一秒才幾十個封包，掉 1、2 個就變成好幾 %，只看一秒會一直誤降
    window.addLast(sentNow to lostNow)
    if (window.size > WINDOW) window.removeFirst()
    val sent = window.sumOf { it.first }
    val lost = window.sumOf { it.second }
    lossPercent = (lost * 100f / sent).coerceIn(0f, 100f)
    // 延遲：記最近 30 秒最低的當作「網路沒塞時的延遲」
    if (rttMs > 0) {
      rtts.addLast(rttMs)
      if (rtts.size > RTT_WINDOW) rtts.removeFirst()
      baseRttMs = rtts.min()
    }
    val queued = if (rttMs > 0 && baseRttMs > 0) rttMs - baseRttMs else 0
    // 最近 3 秒有 2 秒延遲偏高就算塞住；延遲多出兩倍以上，一秒就算
    highRtt.addLast(queued > RTT_RISE_MS)
    if (highRtt.size > WINDOW) highRtt.removeFirst()
    val congested = queued > RTT_RISE_MS * 2 || highRtt.count { it } >= 2
    if (limit > 0 && ++sinceLimit > LIMIT_FORGET) limit = 0
    // 剛降完畫質的這幾秒，編碼器還在調整：這段的掉包、延遲不留到之後再算一次
    if (holdSeconds > 0) { holdSeconds--; window.clear(); highRtt.clear(); return null }
    return when {
      congested -> {
        drop(); limit = bitrate; sinceLimit = 0
        change((bitrate * 0.75f).toInt())
      }
      lossPercent >= BAD_LOSS && lost >= MIN_LOST -> {
        drop()
        // 掉越多降越多：掉 10% 降到 85%，掉 30% 以上直接減半
        val factor = (1f - lossPercent / 60f).coerceIn(0.5f, 0.85f)
        change((bitrate * factor).toInt())
      }
      lossPercent < GOOD_LOSS && queued < RTT_GOOD_MS -> {
        goodSeconds++
        // 剛塞過：最多升到塞住時的 85%，60 秒沒再塞才再往上試
        val cap = if (limit > 0) maxOf((limit * 0.85f).toInt(), floor) else maxBitrate
        if (goodSeconds >= GOOD_FOR && bitrate < cap) {
          goodSeconds = 0
          change(minOf((bitrate * 1.15f).toInt(), cap))
        } else null
      }
      else -> { goodSeconds = 0; null }
    }
  }

  private fun drop() {
    goodSeconds = 0
    holdSeconds = HOLD
    highRtt.clear()
    window.clear()
  }

  private fun change(b: Int): Int? {
    val n = b.coerceIn(floor, maxBitrate)
    if (n == bitrate) return null
    bitrate = n
    return n
  }

  companion object {
    /** 最近 3 秒掉包超過這個 % 才降畫質（零星掉包交給 SRT 重送） */
    const val BAD_LOSS = 10f
    /** 掉包低於這個 % 才算網路順 */
    const val GOOD_LOSS = 6f
    const val GOOD_FOR = 3
    /** 塞過的畫質記多久（秒） */
    const val LIMIT_FORGET = 60
    const val HOLD = 3
    /** 掉包率看最近幾秒 */
    const val WINDOW = 3
    /** 最近幾秒至少要真的掉這麼多個才降（避免封包少時一兩個就誤判） */
    const val MIN_LOST = 4
    /** 延遲比最低多出這麼多毫秒，就是網路塞住了 */
    const val RTT_RISE_MS = 150
    /** 延遲比最低多不到這麼多毫秒，才可以升畫質 */
    const val RTT_GOOD_MS = 100
    const val RTT_WINDOW = 30

    /** 遠端連線一開始用的畫質：不超過 2.5 Mbps，網路好再升 */
    fun remoteStart(maxBitrate: Int) = minOf(maxBitrate, 2_500_000)
  }
}

/** 畫面上顯示的連線狀況 */
data class LinkHealth(
  val rttMs: Int,
  val lossPercent: Float,
  val kbps: Long,
  val targetKbps: Int,
  val path: String?,
) {
  val text: String
    get() = buildList {
      path?.let { add(it) }
      add("延遲 ${rttMs} ms")
      add("掉包 " + "%.1f".format(lossPercent) + "%")
      add("送出 ${kbps} kbps（目標 ${targetKbps}）")
    }.joinToString(" · ")

  /** 拍攝畫面上一直顯示的簡短版 */
  val short: String
    get() = buildList {
      path?.let { add(it) }
      add("掉包 " + "%.1f".format(lossPercent) + "%")
      add("延遲 ${rttMs} ms")
    }.joinToString(" · ")
}
