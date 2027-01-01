# Meikou Live Mobile

Meikou Live Mobile 是免費、開源的手機直播 APP（Android），可以直接直播到 YouTube、Facebook、Twitch 或任何 RTMP / SRT 伺服器，也可以把手機當成 **Meikou Live Studio** 導播機的無線攝影機。

## v0.7.1 功能

| 分類 | 功能 |
|---|---|
| 工具列 | 直式右側、橫式左側工具列都能收起成一顆小按鈕，點一下再展開 |
| 直播 | RTMP / RTMPS / SRT 推流；YouTube、Facebook、Twitch 內建伺服器，只要填串流金鑰；自訂伺服器 |
| 多平台 | 同時推到多個平台：畫面只編碼一次；每個平台各自顯示狀態、各自斷線重連；位元率跟著最慢的那一路自動調整 |
| 背景不中斷 | 直播、錄影時通知列會顯示「直播中」，切到別的 APP、關螢幕，相機和麥克風也不會被系統停掉 |
| 狀態列 | 待機、錄影、直播時都顯示：網路（Wi-Fi／行動網路）＋實際 fps、上傳 kbps、電量 %、觀看人數、收音音量條；按 ✕ 關掉，控制面板「直播狀態列」可再打開 |
| 留言與觀看人數 | YouTube（API 金鑰，自動找到頻道的公開直播；不公開直播可貼網址）、Facebook 粉絲專頁（存取權杖）；留言只顯示在手機上 |
| 畫質 | 720p / 1080p / 4K、30 / 60 fps（4K 會先檢查手機的相機和編碼器支不支援；Facebook、Twitch 最高只收 1080p）；輸出方向「自動」（跟著手機拿的方向，開播後鎖定）、固定直式 9:16 或固定橫式 16:9；依網路自動調整位元率 |
| 錄影 | 錄成 MP4，自動存到相簿 `Movies/Meikou Live Mobile` |
| 鏡頭 | 變焦按鈕可收起成一顆；後鏡頭（主鏡頭 1x）／前鏡頭；讀出手機開放的實體鏡頭（超廣角、長焦），變焦按鈕有小圓點的是實體鏡頭、沒有的是數位放大，旁邊顯示「實體／數位」；兩指縮放；超廣角分開列的手機會自動換相機；設定頁「鏡頭檢測」列出手機開放給 APP 的所有相機與等效焦距；變焦旁顯示等效焦距（mm）；廠商把超廣角裁切時另外提供「全幅超廣角」直接用實體鏡頭 |
| 收音 | 手機麥克風、USB-C 無線麥克風接收器（DJI、RØDE、Hollyland、Insta360…）、有線麥克風、藍牙；插上自動切換、拔掉自動換回，直播中也行；長按麥克風按鈕或在設定裡指定 |
| 音量標 | 直播、錄影、導播機模式顯示兩組左右聲道音量標（綠／黃／紅）：麥克風一組、影片音樂一組；沒聲音時變灰，靜音的那組圖示變紅 |
| 美顏與濾鏡 | 美顏按鈕只放「美顏、濾鏡」，圖層按鈕只放「圖層、文字」；磨皮、美白；11 種濾鏡：原圖、清透、鮮豔、柔和、暖陽、冷調、復古、晨光、LOMO、懷舊、黑白（RootEncoder 內建 OpenGL 濾鏡），縮圖用彩色範例圖示意（刻意不做瘦臉、大眼） |
| 控制面板 | 閃光燈、麥克風、相機開關（關掉時畫面變黑、圖層照常）、預覽完整／填滿；自動儲存影片（直播同時錄影）；遙控器／音量鍵（音量＋＝主按鈕、音量－＝靜音） |
| 相機設定 | 前鏡頭左右翻轉（文字不會反）、防手震、AF／MF 手動對焦、相機 Pro（曝光補償、白平衡、鎖定曝光／白平衡、手動 ISO／快門）、綠幕去背（背景換圖片或純色、可調強度） |
| 音訊設定 | 噪音抑制、音訊混音器（麥克風音量 0–200%、每首音樂／影片音量）、變聲器（小精靈、怪獸、機器人、回音、電話） |
| 動畫 | 每個圖層可選出現／消失動畫：淡入、由下滑入、由左滑入、由右滑入、彈出（有回彈）、打字機（文字小工具）；新圖層依種類有預設動畫 |
| 小工具 | 共 42 種。標題（跑馬燈、新聞快訊、簡潔、兩行、優雅、大標題）、螢幕保護（即將開始、稍後回來、中場休息、感謝收看，可加倒數）、時鐘／計時器（時鐘、膠囊時鐘、日期時鐘、指針時鐘、開播計時、大倒數、圓環倒數、倒數計時卡、碼錶）、社交（YouTube、Facebook、Instagram、Twitch、TikTok、Threads、LINE）、字幕（直線、方塊、說明文字、重點標色、逐行白底）、貼紙（訂閱卡、雙色膠囊、斜貼標籤、方塊字）、QR 碼、記分板／比分條／對戰卡（快捷列長按加分）、目標進度（例如訂閱目標，快捷列長按 +1／+10）、正在播放（歌名＋跳動等化器）、聊天室（文字／黑框／氣泡／霓虹四種主題、新留言滑入、可設定平台標誌、名字、靠右、自動消失）；倒數結束自動隱藏、任何圖層可設定顯示幾秒後自動隱藏 |
| 圖層快捷列 | 畫面上一排圖層縮圖：點一下顯示／隱藏、長按後左右拖曳調整上下層、長按放開叫出選單（調整位置／編輯／上下移／刪除）、＋快速新增、一鍵清畫面，可收起；直播中不用打開選單 |
| 圖層 | 不限張數，依順序疊加（上面蓋住下面），可上移下移；右滑顯示／隱藏（0.3 秒淡入淡出）、左滑刪除（可復原）、一鍵全部隱藏；直播中隨時切換；APP 關掉再開還在 |
| 圖層內容 | 相簿圖片（PNG／JPG／WebP／GIF 動畫）、內建貼圖（煙火與彩帶動畫、慶祝、車子、帽子圍巾、表情、256 面國旗可搜尋）、姓名標、Logo、影片（片頭片尾，播完自動隱藏或循環）、音樂（背景音樂，循環或播一次） |
| 擺放 | 在預覽畫面上單指拖曳、兩指縮放；滿版／置中／自動。自動擺放：和畫面同比例的圖（例如 16:9 1080p 直播放 1920×1080）直接滿版，其他以 1080p 為基準照原始像素大小置中；直式、橫式各自記住位置 |
| 姓名標 | 7 種樣式（經典、新聞、品牌綠、極簡、金色、膠囊、純文字）× 12 種顏色，主標、副標可分別選色；可以建立多個（主持人、每位來賓各一個） |
| 聲音 | 影片和音樂的聲音直接混進直播／錄影（手機喇叭不放出聲音，避免回音；接耳機可以監聽，也可以選擇聽自己的聲音），可調音量；麥克風和影片音樂各有靜音開關與音量標，麥克風靜音時影片、音樂照樣送出 |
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

## 隱私與聯絡

- 隱私說明：<https://meikoulive.com/privacy/mobile>
- 有問題請寫信到 <meikou.tw@gmail.com>，或到 [Issues](https://github.com/meikou1688/meikou-live-mobile/issues) 留言。

## 還沒做的

- 直接登入 YouTube／Facebook 建立直播（目前用串流金鑰）
- iOS 版

## 編譯

需要 JDK 21、Android SDK（platform 37.1）。

```bash
bash scripts/build-rootencoder.sh   # 第一次：編譯推流函式庫到本機 Maven
bash scripts/build-tailnet.sh       # 第一次：編譯內建 Tailscale 元件（需要 Go 與 Android NDK）
./gradlew :app:testDebugUnitTest    # 單元測試：導播機搜尋、Tally、YouTube／Facebook 回應解析、圖層擺放、混音
./gradlew :app:assembleRelease      # APK 在 app/build/outputs/apk/release/
```

### Google Play 版

```bash
./gradlew -Pstore=play :app:bundleRelease   # AAB 在 app/build/outputs/bundle/release/
bash scripts/check-play.sh app/build/outputs/bundle/release/app-release.aab
```

程式和 GitHub 版相同，只差兩件事（Google Play 的規定）：不含 APP 自己更新（`src/github` 換成 `src/play`），省電例外改成帶使用者到系統設定。每次建置 Actions 都會產生 `MeikouLiveMobile-google-play`。上架步驟、商店文字、問卷答案在 [docs/play/README.md](docs/play/README.md)。

正式簽章：把金鑰放在 `keystore/`，並建立 `keystore/release.properties`（`storeFile`、`storePassword`、`keyAlias`、`keyPassword`）。沒有的話會用 debug 金鑰簽章。`keystore/` 已列在 `.gitignore`，**不要上傳**。

## 使用的開源專案

- [RootEncoder](https://github.com/pedroSG94/RootEncoder)（Apache 2.0）：相機、編碼、RTMP / SRT 推流
- [Tailscale tsnet](https://github.com/tailscale/tailscale)（BSD-3-Clause）：內建 Tailscale（`tailnet/`，用 gomobile 編成 .aar）
- Jetpack Compose（Apache 2.0）：介面
- Google 程式碼掃描器（play-services-code-scanner）：掃描導播機的 QR Code
- [思源黑體 Noto Sans TC Bold](https://github.com/notofonts/noto-cjk)（SIL OFL 1.1）：所有標題、姓名標、時鐘、小工具的字體
- [ZXing](https://github.com/zxing/zxing)（Apache 2.0）：產生 QR 碼
- [Noto Emoji](https://github.com/googlefonts/noto-emoji)（Apache 2.0）：內建貼圖（3D 版本）
- [region-flags](https://github.com/behdad/region-flags)（公有領域）：國旗圖檔
- 煙火、彩帶動畫：本專案自己產生（`tools/make_stickers.py`）
