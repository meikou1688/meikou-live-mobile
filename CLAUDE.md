# Meikou Live Mobile 開發規則

- 公開倉庫：https://github.com/meikou1688/meikou-live-mobile（main 分支）。
- **每一次更新**：跑測試（`./gradlew :app:testDebugUnitTest`）、lint、`assembleRelease`，提交後推到 origin main，再用 `git ls-remote origin main` 核對遠端提交碼和本機一致才回報。
- 簽章金鑰（keystore/、*.jks、release.properties）、串流金鑰、API 金鑰、權杖絕對不能提交；`.gitignore` 已排除。
- 和 meikou1688/Meikou-Live-Studio-Mobile 是不同的專案（那邊是 tw.meikou.live），不要混在一起。
- 介面文字、文件一律台灣繁體中文。
- 小工具、姓名標改動後，`RenderCheckTest` 會在電腦上把它們畫出來檢查（圖在 app/build/renders/）。
