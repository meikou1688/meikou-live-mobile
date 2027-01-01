#!/usr/bin/env bash
# 檢查 Google Play 上架檔（AAB）：不能有 Google Play 不准的權限，原生程式庫要對齊 16 KB，目標版本要夠新。
# 用法：bash scripts/check-play.sh <檔案.aab>
set -euo pipefail

AAB="$(realpath "$1")"
VERSION="${BUNDLETOOL_VERSION:-1.18.3}"
SHA="${BUNDLETOOL_SHA256:-a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29}"
TOOL="$HOME/.cache/bundletool-$VERSION.jar"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
if [ ! -f "$TOOL" ]; then
  mkdir -p "$(dirname "$TOOL")"
  curl -fsSL --retry 5 -o "$TMP/bt.jar" "https://github.com/google/bundletool/releases/download/$VERSION/bundletool-all-$VERSION.jar"
  echo "$SHA  $TMP/bt.jar" | sha256sum -c - > /dev/null || { echo "bundletool 下載的檔案不對"; exit 1; }
  mv "$TMP/bt.jar" "$TOOL"
fi

fail=0
java -jar "$TOOL" validate --bundle "$AAB" > /dev/null 2>"$TMP/err" || { cat "$TMP/err"; echo "✗ AAB 格式不對"; fail=1; }
java -jar "$TOOL" dump manifest --bundle "$AAB" > "$TMP/manifest.xml" 2>/dev/null

for p in REQUEST_INSTALL_PACKAGES REQUEST_IGNORE_BATTERY_OPTIMIZATIONS READ_CALL_LOG READ_SMS QUERY_ALL_PACKAGES MANAGE_EXTERNAL_STORAGE READ_MEDIA_IMAGES READ_MEDIA_VIDEO USE_FULL_SCREEN_INTENT; do
  if grep -q "android.permission.$p\"" "$TMP/manifest.xml"; then echo "✗ 有 Google Play 不准或要另外審查的權限：$p"; fail=1; fi
done
TARGET="$(grep -o 'targetSdkVersion="[0-9]*"' "$TMP/manifest.xml" | tr -dc 0-9)"
[ "${TARGET:-0}" -ge 36 ] || { echo "✗ targetSdk 是 $TARGET，Google Play 要 36 以上"; fail=1; }

unzip -q "$AAB" 'base/lib/*' -d "$TMP/x"
for so in "$TMP"/x/base/lib/arm64-v8a/*.so "$TMP"/x/base/lib/x86_64/*.so; do
  [ -f "$so" ] || continue
  for a in $(readelf -lW "$so" | awk '/LOAD/{print $NF}'); do
    [ $((a)) -ge 16384 ] || { echo "✗ $(basename "$so") 沒有對齊 16 KB（$a）"; fail=1; break; }
  done
done

[ "$fail" = 0 ] || exit 1
echo "Google Play 檢查通過：targetSdk $TARGET，16 KB 對齊，沒有不准的權限"
grep -o 'uses-permission android:[^/]*' "$TMP/manifest.xml" | sed 's/^/  /'
