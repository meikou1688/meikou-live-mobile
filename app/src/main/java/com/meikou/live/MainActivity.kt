package com.meikou.live

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.AndroidViewModel
import com.meikou.live.ui.C
import com.meikou.live.ui.MeikouApp
import com.meikou.live.ui.MeikouTheme
import com.meikou.live.ui.PrimaryButton

class MainViewModel(app: Application) : AndroidViewModel(app) {
  val controller = StreamController(app)
  override fun onCleared() = controller.release()
}

class MainActivity : ComponentActivity() {

  private val vm: MainViewModel by viewModels()
  private var granted by mutableStateOf(false)

  private val requiredPermissions: Array<String>
    get() = buildList {
      add(Manifest.permission.CAMERA)
      add(Manifest.permission.RECORD_AUDIO)
      if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }.toTypedArray()

  private fun hasPermissions() = requiredPermissions.all {
    ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
  }

  /** 音量鍵、藍牙自拍遙控器（要在控制面板打開「遙控器／音量鍵」） */
  override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
    if (event?.repeatCount == 0 && vm.controller.onRemoteKey(keyCode)) return true
    if (vm.controller.controls.remote && (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)) return true
    return super.onKeyDown(keyCode, event)
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
    )
    super.onCreate(savedInstanceState)
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    hideSystemBars()
    granted = hasPermissions()

    setContent {
      MeikouTheme {
        var asked by remember { mutableStateOf(false) }
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
          asked = true
          granted = hasPermissions()
        }
        LaunchedEffect(Unit) { if (!granted) launcher.launch(requiredPermissions) }
        // 通知權限（Android 13 以上）：直播中通知列會顯示「直播中」；不給也能直播
        val notifyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
        LaunchedEffect(granted) {
          if (granted && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            val prefs = getSharedPreferences("meikou_live", MODE_PRIVATE)
            if (!prefs.getBoolean("asked_notify", false)) {
              prefs.edit().putBoolean("asked_notify", true).apply()
              notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
          }
        }

        if (granted) {
          MeikouApp(vm.controller, onOpenGallery = ::openGallery, onDim = ::setDim,
            onRequestOrientation = { if (requestedOrientation != it) requestedOrientation = it })
        } else {
          PermissionScreen(
            denied = asked,
            onRequest = { launcher.launch(requiredPermissions) },
            onOpenSettings = {
              startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            },
          )
        }
      }
    }
  }

  override fun onResume() {
    super.onResume()
    // 從系統設定回來時重新檢查權限
    granted = hasPermissions()
    vm.controller.resumes++
  }

  // 全螢幕：隱藏狀態列和導覽列，從螢幕邊緣滑一下會暫時出現
  private fun hideSystemBars() {
    WindowCompat.getInsetsController(window, window.decorView).apply {
      systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      hide(WindowInsetsCompat.Type.systemBars())
    }
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (hasFocus) hideSystemBars()
  }

  private fun setDim(dim: Boolean) {
    window.attributes = window.attributes.apply {
      screenBrightness = if (dim) 0.01f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
  }

  /**
   * 打開剛錄好的影片（沒有就打開相簿的影片列表）。
   * 以前用「相簿類別」和沒有網址的影片類型，有些手機（例如 vivo）會被系統解析成「安裝套件」，
   * 畫面跳出 APP、顯示沒有套件可以安裝；改成指定內容網址，並略過安裝程式。
   */
  private fun openGallery() {
    val last = vm.controller.lastVideoUri
    val intents = listOfNotNull(
      last?.let { Intent(Intent.ACTION_VIEW).setDataAndType(it, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) },
      Intent(Intent.ACTION_VIEW, android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI),
    )
    for (i in intents) {
      val target = runCatching { packageManager.resolveActivity(i, 0)?.activityInfo?.packageName }.getOrNull()
      // 查不到（Android 11 以上看不到別的 APP）照樣試；只有會開到「安裝程式」的才跳過
      if (target?.contains("packageinstaller", ignoreCase = true) == true) continue
      try { startActivity(i); return } catch (_: Exception) {}
    }
    vm.controller.message = "找不到可以看影片的 APP，影片在相簿的 Movies/Meikou Live Mobile"
  }
}

@Composable
private fun PermissionScreen(denied: Boolean, onRequest: () -> Unit, onOpenSettings: () -> Unit) {
  Box(Modifier.fillMaxSize().background(C.Bg).padding(32.dp), contentAlignment = Alignment.Center) {
    Column(
      Modifier.widthIn(max = 420.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Image(painterResource(R.drawable.logo_round), "Meikou Live Studio", Modifier.size(96.dp))
      Text("需要相機和麥克風權限", color = C.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
      Text(
        "Meikou Live Mobile 要用相機拍攝畫面、用麥克風收音，才能直播和錄影。",
        color = C.Muted, fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 21.sp,
      )
      PrimaryButton(if (denied) "到系統設定開啟權限" else "允許權限", if (denied) onOpenSettings else onRequest, Modifier.fillMaxWidth())
      if (denied) {
        PrimaryButton("重新要求權限", onRequest, Modifier.fillMaxWidth(), bg = C.Surface2, fg = C.Text)
      }
    }
  }
}
