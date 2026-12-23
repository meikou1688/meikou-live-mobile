package com.meikou.live

import android.app.NotificationManager
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 在真的 Android 上確認：直播中開勿擾、結束後還原，使用者自己開的勿擾不會被動到 */
@RunWith(AndroidJUnit4::class)
class QuietModeDeviceTest {
  private val inst = InstrumentationRegistry.getInstrumentation()
  private val app = inst.targetContext
  private val nm = app.getSystemService(NotificationManager::class.java)

  private fun shell(cmd: String) =
    ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(cmd)).use { it.readBytes().decodeToString() }

  /** SCREEN_ON／SCREEN_OFF 已被 Android 9 的 PEEK 等新項目取代，系統會自己依新項目重算，不是使用者的設定 */
  @Suppress("DEPRECATION")
  private fun effects(p: NotificationManager.Policy) = p.suppressedVisualEffects and
    (NotificationManager.Policy.SUPPRESSED_EFFECT_SCREEN_ON or NotificationManager.Policy.SUPPRESSED_EFFECT_SCREEN_OFF).inv()

  private fun waitFilter(want: Int) {
    val end = System.currentTimeMillis() + 5000
    while (nm.currentInterruptionFilter != want && System.currentTimeMillis() < end) Thread.sleep(50)
    assertEquals(want, nm.currentInterruptionFilter)
  }

  @Before fun allow() {
    shell("cmd notification allow_dnd ${app.packageName}")
    shell("cmd notification set_dnd off")
    val end = System.currentTimeMillis() + 5000
    while (!nm.isNotificationPolicyAccessGranted && System.currentTimeMillis() < end) Thread.sleep(50)
    assertTrue("勿擾權限沒有給成功", QuietMode(app).allowed)
    waitFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
  }

  @After fun restore() { QuietMode(app).stop(); shell("cmd notification set_dnd off") }

  @Test fun quietWhileLiveThenRestored() {
    val before = nm.notificationPolicy
    QuietMode(app).start()
    waitFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
    // 新的物件：等於 APP 被關掉後重開，也要能還原
    QuietMode(app).stop()
    waitFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
    val after = nm.notificationPolicy
    assertEquals(before.priorityCategories, after.priorityCategories)
    assertEquals(before.priorityCallSenders, after.priorityCallSenders)
    assertEquals(before.priorityMessageSenders, after.priorityMessageSenders)
    assertEquals(before.priorityConversationSenders, after.priorityConversationSenders)
    assertEquals(effects(before), effects(after))
  }

  @Test fun usersOwnQuietModeIsLeftAlone() {
    shell("cmd notification set_dnd priority")
    waitFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
    QuietMode(app).start(); QuietMode(app).stop()
    waitFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
  }
}
