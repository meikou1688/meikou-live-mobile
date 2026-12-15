package com.meikou.live

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Process
import java.io.File

/**
 * 內建 Tailscale 的獨立程序（AndroidManifest：android:process=":tailnet"）。
 * Tailscale 核心（Go）在這裡執行；就算它當掉，也只有這個程序結束，Meikou Live Mobile 不受影響。
 * 主程序用 bindService 連進來（綁定期間這個程序跟著主程序的優先權，直播時不會被系統收掉），
 * 解除綁定就結束整個程序，下次重新開始。
 */
class TailnetService : Service() {
  private val binder = Binder()

  override fun onBind(intent: Intent): IBinder {
    val dir = intent.getStringExtra(EXTRA_DIR) ?: File(filesDir, "tailnet").absolutePath
    val host = intent.getStringExtra(EXTRA_HOST) ?: "meikou-phone"
    val server = intent.getStringExtra(EXTRA_SERVER) ?: ""
    val key = intent.getStringExtra(EXTRA_KEY) ?: ""
    Thread({
      runCatching { tailnet.Tailnet.runService(dir, host, server, key) }.onFailure { e ->
        runCatching { File(dir, "crash.txt").writeText("啟動失敗：${e}\n${e.stackTraceToString().take(4000)}") }
        Process.killProcess(Process.myPid())
      }
    }, "tailnet-service").start()
    return binder
  }

  override fun onUnbind(intent: Intent): Boolean {
    runCatching { tailnet.Tailnet.stopService() }
    stopSelf()
    // 整個程序結束，下次重新啟動（登入資料保留在檔案裡）
    Process.killProcess(Process.myPid())
    return false
  }

  companion object {
    const val EXTRA_DIR = "dir"
    const val EXTRA_HOST = "host"
    const val EXTRA_SERVER = "server"
    const val EXTRA_KEY = "key"
  }
}
