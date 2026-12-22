package android.os
object SystemClock {
  @JvmStatic fun elapsedRealtime(): Long = System.nanoTime() / 1_000_000
  @JvmStatic fun elapsedRealtimeNanos(): Long = System.nanoTime()
}
class Build { object VERSION { @JvmField val SDK_INT = 34 }
  object VERSION_CODES { const val JELLY_BEAN_MR1 = 17; const val LOLLIPOP = 21; const val M = 23; const val N = 24; const val O = 26; const val P = 28; const val Q = 29; const val R = 30; const val S = 31; const val TIRAMISU = 33 } }
