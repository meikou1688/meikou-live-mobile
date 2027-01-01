# Google Play 上架資料

給人看的步驟和可以直接貼上的文字在這份文件：https://claude.ai/artifact/8piqPigagY4gLMvMDsd2QU
這裡只記和程式有關的部分。

## 建置

- `./gradlew :app:bundleRelease -Pstore=play` 產生 AAB；CI 的 `MeikouLiveMobile-google-play` 就是它，由 GitHub Actions 用正式金鑰簽名。
- Google Play 用的應用程式簽署金鑰和 GitHub APK 是同一把，所以兩邊的版本可以互相更新。
- 送進 Google Play 的每個 AAB，`versionCode` 都要比上一個大。

## 權限和對應的聲明（改了權限，Play Console 也要一起改）

| 程式 | Play Console 填的內容 |
| --- | --- |
| 前景服務 `camera`、`microphone` | 直播、錄影、導播機攝影機；要附示範影片 |
| `ANSWER_PHONE_CALLS`／`READ_PHONE_STATE` 這類來電權限 | 直播中自動拒接，預設關閉，不讀號碼 |
| 勿擾權限 | 使用者自己允許後，直播中暫停通知，結束後還原 |
| 沒有 `AD_ID` | 廣告 ID：否 |
| 沒有 `REQUEST_INSTALL_PACKAGES`、`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 只有 GitHub 版有，放在 `src/github` |

## 資料安全表單

- 收集：影片、錄音（APP 功能，可選）；診斷資料（分析，可選）；裝置 ID（功能和分析，可選）。後兩項來自 ML Kit 掃描 QR 碼。
- 不分享、沒有帳號。
- 傳輸加密填「否」：YouTube 和 Twitch 預設是 `rtmp://`。以後預設全部改成 `rtmps://`，而且 SRT 也一定加密，才能改成「是」。
