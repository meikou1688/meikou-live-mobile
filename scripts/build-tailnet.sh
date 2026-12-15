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
gomobile bind -target=android/arm64,android/arm -androidapi 24 -tags ts_omit_logtail \
  -trimpath -ldflags="-s -w" -o "$OUT" .
rm -f "$ROOT/app/libs/tailnet-sources.jar"
ls -la "$OUT"
