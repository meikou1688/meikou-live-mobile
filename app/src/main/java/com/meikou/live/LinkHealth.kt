package com.meikou.live

/**
 * 導播機攝影機模式走 4G／5G（內建 Tailscale 或外網）時，依 SRT 的掉包回報調整畫質。
 *
 * 經內建 Tailscale 時，手機的 SRT 是送到手機自己的轉送埠（127.0.0.1），送出去永遠不會塞住，
 * RootEncoder 原本「看送出佇列有沒有變長」的自動降畫質完全感覺不到網路太慢。
 * 這裡改看導播機回報的掉包（SRT NAK）：每秒算一次掉包率，掉太多就降、穩定一陣子再慢慢升。
 */
class LossRateController(
  private val maxBitrate: Int,
  startBitrate: Int,
  private val floor: Int = 400_000,
) {
  var bitrate: Int = startBitrate.coerceIn(floor, maxBitrate)
    private set
  /** 最近一秒的掉包率（0–100） */
  var lossPercent: Float = 0f
    private set
  private var lastSent = -1L
  private var lastLost = -1L
  private var goodSeconds = 0
  private var holdSeconds = 0
  private val window = ArrayDeque<Pair<Long, Long>>()

  /**
   * 每秒呼叫一次。sentPackets／lostPackets 是累計值（重新連線歸零也可以）。
   * 回傳新的位元率；不用改時回傳 null。
   */
  fun onSecond(sentPackets: Long, lostPackets: Long): Int? {
    if (lastSent < 0 || sentPackets < lastSent || lostPackets < lastLost) {
      lastSent = sentPackets; lastLost = lostPackets
      window.clear()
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
    // 剛降完畫質的這幾秒，編碼器還在調整：這段的掉包不留到之後再算一次
    if (holdSeconds > 0) { holdSeconds--; window.clear() }
    return when {
      lossPercent >= BAD_LOSS && lost >= MIN_LOST && holdSeconds == 0 -> {
        goodSeconds = 0
        holdSeconds = HOLD
        window.clear()
        // 掉越多降越多：掉 3% 降到 85%，掉 30% 以上直接減半
        val factor = (1f - lossPercent / 60f).coerceIn(0.5f, 0.85f)
        change((bitrate * factor).toInt())
      }
      lossPercent < GOOD_LOSS -> {
        goodSeconds++
        if (goodSeconds >= GOOD_FOR && holdSeconds == 0 && bitrate < maxBitrate) {
          goodSeconds = 0
          change((bitrate * 1.1f).toInt())
        } else null
      }
      else -> { goodSeconds = 0; null }
    }
  }

  private fun change(b: Int): Int? {
    val n = b.coerceIn(floor, maxBitrate)
    if (n == bitrate) return null
    bitrate = n
    return n
  }

  companion object {
    const val BAD_LOSS = 3f
    const val GOOD_LOSS = 0.5f
    const val GOOD_FOR = 5
    const val HOLD = 3
    /** 掉包率看最近幾秒 */
    const val WINDOW = 3
    /** 最近幾秒至少要真的掉這麼多個才降（避免封包少時一兩個就誤判） */
    const val MIN_LOST = 4

    /** 遠端連線一開始用的畫質：不超過 2.5 Mbps，網路好再慢慢升 */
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
