package com.meikou.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 軟體更新：版本比較、解析 GitHub 發佈資料、雜湊檔 */
class UpdaterTest {
  @Test fun versionCompare() {
    assertTrue(Updater.isNewer("v0.7.1", "0.7.0"))
    assertTrue(Updater.isNewer("0.10.0", "0.9.9"))
    assertTrue(Updater.isNewer("1.0", "0.9.12"))
    assertFalse(Updater.isNewer("0.7.0", "0.7.0"))
    assertFalse(Updater.isNewer("0.6.9", "0.7.0"))
    assertFalse(Updater.isNewer("v0.7.0-beta", "0.7.0"))
  }

  private val sample = """
    {"tag_name":"v0.7.1","draft":false,"prerelease":false,"html_url":"https://github.com/meikou1688/meikou-live-mobile/releases/tag/v0.7.1",
     "body":"## 下載安裝\n1. 下載\n\n## 這一版更新\n- **軟體更新**：設定裡可以檢查新版\n- 右側工具列變窄，請看 [README](https://x)\n\n## 回報問題\n到 Issues",
     "assets":[
       {"name":"MeikouLiveMobile-v0.7.1.apk","size":25000000,"browser_download_url":"https://github.com/meikou1688/meikou-live-mobile/releases/download/v0.7.1/MeikouLiveMobile-v0.7.1.apk"},
       {"name":"SHA256.txt","size":90,"browser_download_url":"https://github.com/meikou1688/meikou-live-mobile/releases/download/v0.7.1/SHA256.txt"}]}
  """.trimIndent()

  @Test fun parsesLatestRelease() {
    val r = Updater.parseRelease(sample)!!
    assertEquals("0.7.1", r.version)
    assertEquals(25000000L, r.apkSize)
    assertTrue(r.shaUrl!!.endsWith("SHA256.txt"))
    assertEquals("軟體更新：設定裡可以檢查新版\n右側工具列變窄，請看 README", r.notes)
  }

  @Test fun rejectsApkFromOtherPlaces() {
    // 只接受本倉庫發佈頁的 APK，別的網址一律不下載
    assertNull(Updater.parseRelease(sample.replace("https://github.com/meikou1688/meikou-live-mobile/releases/download/v0.7.1/MeikouLiveMobile", "https://evil.example/MeikouLiveMobile")))
    assertNull(Updater.parseRelease(sample.replace("\"draft\":false", "\"draft\":true")))
  }

  @Test fun readsShaFile() {
    val txt = "abc123  MeikouLiveMobile-v0.7.1.apk\n"
    assertEquals("abc123", Updater.parseSha(txt, "MeikouLiveMobile-v0.7.1.apk"))
    assertNull(Updater.parseSha(txt, "MeikouLiveMobile-v0.7.2.apk"))
    val f = java.io.File.createTempFile("mlm-sha", ".bin").apply { writeText("hello") }
    assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", Updater.sha256(f))
    f.delete()
  }
}
