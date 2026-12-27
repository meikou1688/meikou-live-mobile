package com.meikou.live

/**
 * 決定遠端（4G／5G、Tailscale）SRT 緩衝要多長。
 *
 * 緩衝就是固定的延遲，掉的封包要在這段時間內重送補回來。來回 0.11 秒的線路，0.7 秒夠重送好幾次：
 * 電腦模擬掉包 5%、斷 0.4 秒都接得住；連掉 60 包時 8 次有 3 次漏了 0.07 秒（1 秒的緩衝都沒漏），見 tools/srt-sim/README.md。
 * 第一次連一台導播機不知道線路好不好，用 1 秒；連線中量 [MIN_SECONDS] 秒以上，下次再決定。線路變差，下次連線就改回 1 秒。
 */
class RemoteLatency {
  private val rtts = ArrayDeque<Int>()
  private val losses = ArrayDeque<Float>()

  /** 每秒呼叫一次；回傳下次連線該用的毫秒數，量得還不夠時回傳 null */
  fun onSecond(rttMs: Int, lossPercent: Float): Int? {
    if (rttMs <= 0) return null
    rtts.addLast(rttMs); losses.addLast(lossPercent)
    if (rtts.size > WINDOW) { rtts.removeFirst(); losses.removeFirst() }
    if (rtts.size < MIN_SECONDS) return null
    val slow = rtts.sorted()[rtts.size * 9 / 10] // 十次裡有九次比這個快
    return if (slow <= GOOD_RTT_MS && losses.average() < GOOD_LOSS) SRT_GOOD_LATENCY_MS else SRT_REMOTE_LATENCY_MS
  }

  companion object {
    const val MIN_SECONDS = 30
    const val WINDOW = 300
    const val GOOD_RTT_MS = 160
    const val GOOD_LOSS = 3.0
  }
}
