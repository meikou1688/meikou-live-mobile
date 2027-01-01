#!/usr/bin/env bash
# 編譯內建 Tailscale 元件（tailnet/，Tailscale 官方 tsnet，BSD-3-Clause）成 app/libs/tailnet.aar。
# 需要 Go（版本看 tailnet/go.mod，GOTOOLCHAIN=auto 會自動下載）與 Android NDK（ANDROID_NDK_HOME）。
# 第一次編譯 Meikou Live 之前跑一次；tailnet/ 有改才需要重跑。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/app/libs/tailnet.aar"
export GOTOOLCHAIN="${GOTOOLCHAIN:-auto}"

if [ -z "${ANDROID_NDK_HOME:-}" ]; then
  for d in "${ANDROID_NDK_LATEST_HOME:-}" "${ANDROID_HOME:-}/ndk-bundle" $(ls -d "${ANDROID_HOME:-/nonexistent}"/ndk/* 2>/dev/null | sort -V | tail -1); do
    if [ -n "$d" ] && [ -d "$d" ]; then export ANDROID_NDK_HOME="$d"; break; fi
  done
fi
[ -n "${ANDROID_NDK_HOME:-}" ] || { echo "找不到 Android NDK，請設定 ANDROID_NDK_HOME"; exit 1; }
echo "NDK：$ANDROID_NDK_HOME"

cd "$ROOT/tailnet"
# gomobile 版本跟著 go.mod 裡的 golang.org/x/mobile
go install golang.org/x/mobile/cmd/gomobile golang.org/x/mobile/cmd/gobind
export PATH="$(go env GOPATH)/bin:$PATH"
gomobile init
mkdir -p "$(dirname "$OUT")"
# 只編 ARM（幾乎所有 Android 手機）；-androidapi 24 對應 minSdk
# ts_omit_logtail：不把除錯記錄上傳到 Tailscale（tsnet 預設會上傳）
# max-page-size=16384：Android 15 起有些手機用 16 KB 記憶體分頁，沒對齊的話內建 Tailscale 在那些手機載不進來，Google Play 也不收
gomobile bind -target=android/arm64,android/arm -androidapi 24 -tags ts_omit_logtail \
  -trimpath -ldflags="-s -w -extldflags=-Wl,-z,max-page-size=16384" -o "$OUT" .

# 確認真的對齊了（arm64 每個 LOAD 區段都要是 0x4000 以上）
CHECK="$(mktemp -d)"
unzip -q "$OUT" 'jni/arm64-v8a/*.so' -d "$CHECK"
READELF="$(ls "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-readelf | head -1)"
for so in "$CHECK"/jni/arm64-v8a/*.so; do
  for a in $("$READELF" -lW "$so" | awk '/LOAD/{print $NF}'); do
    [ $((a)) -ge 16384 ] || { echo "$(basename "$so") 沒有對齊 16 KB（$a）"; exit 1; }
  done
done
rm -rf "$CHECK"
echo "16 KB 分頁對齊：通過"
rm -f "$ROOT/app/libs/tailnet-sources.jar"
ls -la "$OUT"
