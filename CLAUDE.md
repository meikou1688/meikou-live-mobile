# Meikou Live Mobile 開發規則

- 公開倉庫：https://github.com/meikou1688/meikou-live-mobile（main 分支）。
- **每一次更新**：跑測試（`./gradlew :app:testDebugUnitTest`）、lint、`assembleRelease`，提交後推到 origin main，再用 `git ls-remote origin main` 核對遠端提交碼和本機一致才回報。
- **發版給別人下載**：改 `versionCode`／`versionName` 後推 `v<versionName>` 標籤（例如 `git tag v0.6.7 && git push origin v0.6.7`）。GitHub Actions 會用 Secrets 裡的正式金鑰（KEYSTORE_BASE64、KEYSTORE_PASSWORD）簽名並發佈到 Releases；不是正式金鑰簽的或標籤和版本不一致都會停止發佈。用公開 API 確認 Actions 成功、Release 有 APK 才回報。
- 簽章金鑰（keystore/、*.jks、release.properties）、串流金鑰、API 金鑰、權杖絕對不能提交；`.gitignore` 已排除。
- 和 meikou1688/Meikou-Live-Studio-Mobile 是不同的專案（那邊是 tw.meikou.live），不要混在一起。
- 介面文字、文件一律台灣繁體中文。
- 小工具、姓名標改動後，`RenderCheckTest` 會在電腦上把它們畫出來檢查（圖在 app/build/renders/）。
