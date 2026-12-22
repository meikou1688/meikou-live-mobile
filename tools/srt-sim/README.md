# 4G／Tailscale 手機畫面模擬（電腦上重現花屏）

用 APP 真正的 SRT 送出程式（RootEncoder，和 APP 同一版）＋ APP 的 `SrtPacer`、`LossRateController`，
經過 `netem`（模擬 4G：延遲、掉包、連續掉包、限速、大封包掉包），送到 ffmpeg 的 SRT 接收端（和電腦版一樣的設定），
再數電腦收到幾格畫面、截圖比對。

```
./prepare.sh                                  # 抓 RootEncoder 原始碼並編譯（WORK=/tmp/srt-sim）
# 測試影片：拿任何一張直式照片做出 6 種位元率的 1080x1920 H.264（每 2 秒一個關鍵畫面）
for b in 400 700 1000 1500 2000 2500; do
  ffmpeg -loop 1 -i photo.jpg -t 40 -r 30 -vf "scale=1440:-2,crop=1080:1920,noise=alls=30:allf=t,format=yuv420p" \
    -c:v libx264 -preset veryfast -b:v ${b}k -maxrate ${b}k -bufsize $((b*2))k -g 60 -bf 0 -x264-params aud=1 -f h264 br$b.h264
done
./appsim.sh R0 1 30 -delay 60ms -bigdrop 1280 -bigloss 0.5   # 超過 1280 位元組的封包有一半送不到
./shot.sh R0                                                 # 收到幾格＋第 10、20 秒截圖
```

注意：ffmpeg 的「解碼錯誤」行數很少，不代表畫面正常；整格畫面被 SRT 丟掉不會算錯誤，要看收到幾格、看截圖。

## 2026-12-22 結果（30 秒、900 格）

| 狀況 | 結果 |
|---|---|
| 1%／3% 掉包、延遲 60–150 ms、Tailscale 分片（每片各自掉）、限速 1.2–4 Mbps、連續掉 30 包 | 都補得回來，畫面正常 |
| 平均 20% 掉包 | 897–899 格（自動降畫質到 400 kbps） |
| **超過 1280 位元組的封包 50% 送不到（v0.8.5，每包 1360）** | **766 格，畫面和使用者截圖一樣：上面一條正常、下面直條紋** |
| 同上，v0.8.6（握手 MTU 改 1200，每包 1172） | 900 格全部正常 |
| v0.8.5 的掉包計算（重複算），實際 1% 掉包 | 畫質一路降到 0.9 Mbps |
| v0.8.6（不重複、看 3 秒） | 維持 2.5 Mbps |
