# Meikou Live Mobile 開發規則

- 公開倉庫：https://github.com/meikou1688/meikou-live-mobile（main 分支）。
- **每一次更新**：跑測試（`./gradlew :app:testDebugUnitTest`）、lint、`assembleRelease`，提交後推到 origin main，再用 `git ls-remote origin main` 核對遠端提交碼和本機一致才回報。
- **發版給別人下載**：改 `versionCode`／`versionName` 推到 main 就會自動發佈。GitHub Actions 發現 `v<versionName>` 還沒發佈過，就用 Secrets 裡的正式金鑰（KEYSTORE_BASE64、KEYSTORE_PASSWORD）簽名、建立標籤並發佈到 Releases；不是正式金鑰簽的會停止發佈。版本號沒變只建置不發佈。用公開 API 確認 Actions 成功、Release 有 APK 才回報。
- 每一版在 `docs/release-notes.md` 最上面加 `## v<版本>` 一段（給使用者看的白話更新內容）：GitHub Releases 的「這一版更新」和 APP 的「設定 → 軟體更新」都會顯示它。
- 簽章金鑰（keystore/、*.jks、release.properties）、串流金鑰、API 金鑰、權杖絕對不能提交；`.gitignore` 已排除。
- 和 meikou1688/Meikou-Live-Studio-Mobile 是不同的專案（那邊是 tw.meikou.live），不要混在一起。
- **手機喇叭絕對不能放出節目的聲音**：錄影、導播機、直播中，任何情況都一樣（使用者的硬性規定）。聲音只能送進直播／錄影，或經 `EarMonitor` 從耳機監聽。`MediaPlayer` 音量一律 0，不要在別處新增會出聲的元件。耳機斷線時手機不出聲，送出的聲音不能中斷或改變。
- 介面文字、文件一律台灣繁體中文。
- 小工具、姓名標改動後，`RenderCheckTest` 會在電腦上把它們畫出來檢查（圖在 app/build/renders/）。
- **Google Play 版**用 `-Pstore=play` 建置（AAB）。Google Play 不准 APP 自己更新，也不准直接要求省電例外：這兩樣只能放在 `src/github`，不要放回 `src/main`。`scripts/check-play.sh` 會檢查權限、16 KB 對齊和 targetSdk。上架資料在 `docs/play/README.md`，權限或資料用法有改就要一起改，Play Console 的資料安全表單和 https://meikoulive.com/privacy/mobile 也要跟著改。
