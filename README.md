# Meikou Live（手機版）

免費、開源的手機直播 APP，可以直接直播到 YouTube、Facebook、Twitch 或任何 RTMP / SRT 伺服器，也可以把手機當成 **Meikou Live Studio** 導播機的無線攝影機。

## v0.1.0 功能

| 分類 | 功能 |
|---|---|
| 直播 | RTMP / RTMPS / SRT 推流；YouTube、Facebook、Twitch 內建伺服器，只要填串流金鑰；自訂伺服器 |
| 畫質 | 720p / 1080p、30 / 60 fps、直式 9:16 或橫式 16:9 輸出；依網路自動調整位元率；斷線自動重連 |
| 錄影 | 錄成 MP4，自動存到相簿 `Movies/Meikou Live` |
| 美顏與濾鏡 | 磨皮、美白；原圖、清透、暖陽、冷調、黑白 |
| 疊加 | 下標（主標題＋副標題）、Logo 浮水印、自訂圖片，可選四個角落 |
| 導播機攝影機模式 | 用 SRT 把畫面送進 Meikou Live Studio；AE/AF 鎖定、暗螢幕省電 |
| 其他 | 翻轉鏡頭、靜音、點畫面對焦、直式與橫式介面 |

## 還沒做的（之後版本）

- 同時推到多個平台（需要中繼伺服器）
- 直接登入 YouTube / Facebook 開播、顯示留言與觀看人數（需要平台 API）
- 瘦臉、大眼（需要臉部追蹤）
- 自動搜尋區網導播機、掃 QR Code 連線、Tally 燈號（需要 Meikou Live Studio 端配合）
- iOS 版

## 編譯

需要 JDK 21、Android SDK（platform 37.1）。

```bash
bash scripts/build-rootencoder.sh   # 第一次：編譯推流函式庫到本機 Maven
./gradlew :app:assembleRelease      # APK 在 app/build/outputs/apk/release/
```

正式簽章：把金鑰放在 `keystore/`，並建立 `keystore/release.properties`（`storeFile`、`storePassword`、`keyAlias`、`keyPassword`）。沒有的話會用 debug 金鑰簽章。`keystore/` 已列在 `.gitignore`，**不要上傳**。

## 使用的開源專案

- [RootEncoder](https://github.com/pedroSG94/RootEncoder)（Apache 2.0）：相機、編碼、RTMP / SRT 推流
- Jetpack Compose（Apache 2.0）：介面
