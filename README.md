# Meikou Live Mobile

Meikou Live Mobile 是免費、開源的手機直播 APP（Android），可以直接直播到 YouTube、Facebook、Twitch 或任何 RTMP / SRT 伺服器，也可以把手機當成 **Meikou Live Studio** 導播機的無線攝影機。

## v0.3.3 功能

| 分類 | 功能 |
|---|---|
| 直播 | RTMP / RTMPS / SRT 推流；YouTube、Facebook、Twitch 內建伺服器，只要填串流金鑰；自訂伺服器 |
| 多平台 | 同時推到多個平台：畫面只編碼一次；每個平台各自顯示狀態、各自斷線重連；位元率跟著最慢的那一路自動調整 |
| 留言與觀看人數 | YouTube（API 金鑰，自動找到頻道的公開直播；不公開直播可貼網址）、Facebook 粉絲專頁（存取權杖）；留言只顯示在手機上 |
| 畫質 | 720p / 1080p、30 / 60 fps；輸出方向「自動」（跟著手機拿的方向，開播後鎖定）、固定直式 9:16 或固定橫式 16:9；依網路自動調整位元率 |
| 錄影 | 錄成 MP4，自動存到相簿 `Movies/Meikou Live Mobile` |
| 美顏與濾鏡 | 磨皮、美白；原圖、清透、暖陽、冷調、黑白（刻意不做瘦臉、大眼） |
| 疊加 | 下標（主標題＋副標題）、Logo 浮水印、自訂圖片，可選四個角落 |
| 導播機攝影機模式 | 搭配 Meikou Live Studio：區網自動搜尋、掃 QR Code 連線、SRT 加密傳輸（AES-128）；Tally 燈號（播出紅框、預覽綠框）；AE/AF 鎖定、暗螢幕省電 |
| 外網連線 | 手機在外面用 4G／5G 也能連回導播機：Studio 自動請路由器開埠（UPnP），或兩邊都裝 Tailscale；QR Code 裡的位址同時試連，在家在外都掃同一張 |
| 其他 | 翻轉鏡頭、靜音、點畫面對焦、全螢幕（狀態列、導覽列自動隱藏，從螢幕邊緣滑一下會出現）；控制面板半透明、貼齊螢幕邊緣，可滑動收起只留一個小按鈕（直式往下滑、橫式往右滑）；橫式左側工具列是細長半透明的一條；小螢幕或大字體時自動只顯示圖示 |

## 和 Meikou Live Studio 的連線協定（v1）

| 用途 | 傳輸 | 內容 |
|---|---|---|
| 搜尋導播機 | UDP 47800 廣播（只限同一個網路） | 手機送 `{"t":"discover","v":1}`，導播機回 `{"t":"studio","name","ctl","cams":[{"id","name","port","key","busy"}]}` |
| 畫面 | SRT（導播機監聽，每台手機一個埠，從 9001 開始；`streamid`＋`passphrase`，AES-128） | MPEG-TS（H.264＋AAC） |
| Tally | TCP 47801，一行一個 JSON | 手機送 `{"t":"hello","id","key","name","device"}`（密碼不符會被拒絕），導播機推 `{"t":"tally","state":"pgm"|"pvw"|"off"}`，每 5 秒 `{"t":"ping"}` |
| QR Code | | `meikoulive://cam?v=1&h=區網IP,Tailscale IP,外網IP&p=SRT埠&c=47801&id=訊號源ID&k=密碼&n=名稱`，手機同時試連 `h` 裡的位址 |

## 還沒做的

- 直接登入 YouTube／Facebook 建立直播（目前用串流金鑰）
- iOS 版

## 編譯

需要 JDK 21、Android SDK（platform 37.1）。

```bash
bash scripts/build-rootencoder.sh   # 第一次：編譯推流函式庫到本機 Maven
./gradlew :app:testDebugUnitTest    # 單元測試：導播機搜尋、Tally、YouTube／Facebook 回應解析
./gradlew :app:assembleRelease      # APK 在 app/build/outputs/apk/release/
```

正式簽章：把金鑰放在 `keystore/`，並建立 `keystore/release.properties`（`storeFile`、`storePassword`、`keyAlias`、`keyPassword`）。沒有的話會用 debug 金鑰簽章。`keystore/` 已列在 `.gitignore`，**不要上傳**。

## 使用的開源專案

- [RootEncoder](https://github.com/pedroSG94/RootEncoder)（Apache 2.0）：相機、編碼、RTMP / SRT 推流
- Jetpack Compose（Apache 2.0）：介面
- Google 程式碼掃描器（play-services-code-scanner）：掃描導播機的 QR Code
