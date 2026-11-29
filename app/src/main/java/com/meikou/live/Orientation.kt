package com.meikou.live

/**
 * 推流畫面的鏡頭旋轉角度。
 *
 * 不用推流函式庫的「自動跟著感測器轉」：它在我們的 APP 不在前景時（例如打開系統相簿選圖片，
 * 相簿是直式）也會跟著手機轉，把正在輸出 16:9 的畫面改成直式畫法，畫面被擠成 9:16、圖層被拉長變形。
 * 改成只看螢幕實際的旋轉，而且螢幕方向和輸出方向一致時才調整（只處理正反方向，例如橫式倒過來拿）。
 */
object OrientationMath {
  /** 螢幕旋轉（0/90/180/270，Surface.ROTATION_* 換成角度）→ GL 鏡頭角度；和函式庫內部換算一致 */
  fun glCameraOrientation(displayRotationDeg: Int): Int = (360 - displayRotationDeg.mod(360)) % 360

  fun isPortraitRotation(displayRotationDeg: Int): Boolean = displayRotationDeg.mod(180) == 0

  /** 螢幕是直的、輸出是橫的（或相反）時不動：那是別的 APP 在前景，或還在換方向的途中 */
  fun shouldApply(displayRotationDeg: Int, outputPortrait: Boolean): Boolean =
    isPortraitRotation(displayRotationDeg) == outputPortrait
}
