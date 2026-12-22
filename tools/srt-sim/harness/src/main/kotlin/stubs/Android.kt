@file:Suppress("unused")
package android.util
object Log {
  @JvmStatic fun i(t: String, m: String) = 0.also { if (System.getenv("RE_LOG") != null) System.err.println("I/$t: $m") }
  @JvmStatic fun d(t: String, m: String) = 0.also { if (System.getenv("RE_LOG") != null) System.err.println("D/$t: $m") }
  @JvmStatic fun w(t: String, m: String) = 0.also { System.err.println("W/$t: $m") }
  @JvmStatic fun w(t: String, m: String, e: Throwable) = 0.also { System.err.println("W/$t: $m $e") }
  @JvmStatic fun e(t: String, m: String) = 0.also { System.err.println("E/$t: $m") }
  @JvmStatic fun e(t: String, m: String, e: Throwable?) = 0.also { System.err.println("E/$t: $m $e") }
}
