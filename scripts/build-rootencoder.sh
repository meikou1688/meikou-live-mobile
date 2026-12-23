#!/usr/bin/env bash
# 下載 RootEncoder（開源直播推流函式庫，Apache 2.0）並編譯到本機 Maven（~/.m2）。
# 第一次編譯 Meikou Live 之前跑一次就好。
set -euo pipefail

VERSION="${ROOTENCODER_VERSION:-2.8.2}"
WORK="${1:-$HOME/.cache/rootencoder}"
PATCHES="$(cd "$(dirname "$0")" && pwd)/rootencoder-patches"
REPO="$HOME/.m2/repository/com/github/pedroSG94"
# 記住這次用的是哪一組修改；修改有變就要重新編譯
STAMP="$REPO/.meikou-patches-$VERSION"
PATCH_ID="$(cat "$PATCHES"/*.patch | sha256sum | cut -d' ' -f1)"

if [ -d "$REPO/library/$VERSION" ] && [ "$(cat "$STAMP" 2>/dev/null)" = "$PATCH_ID" ]; then
  echo "RootEncoder $VERSION（含 Meikou 的修改）已經在本機 Maven，略過。"
  exit 0
fi

rm -rf "$WORK"
git clone --depth 1 --branch "$VERSION" https://github.com/pedroSG94/RootEncoder.git "$WORK"
cd "$WORK"

# Meikou 的修改（省電）：見 scripts/rootencoder-patches/。套不上去就停止，不要默默用沒改過的版本
git apply --verbose "$PATCHES"/*.patch

# 只編譯需要的模組：拿掉範例 app、USB 攝影機模組和自動下載 JDK 的外掛
python3 - <<'EOF'
import re
s = open('settings.gradle.kts').read()
s = re.sub(r'plugins \{\s*id\("org.gradle.toolchains.foojay-resolver-convention"\)[^\n]*\n\}\n', '', s)
s = s.replace(', ":app"', '').replace('":app", ', '').replace(', ":extra-sources"', '')
open('settings.gradle.kts', 'w').write(s)
b = open('build.gradle.kts').read()
b = b.replace('      jvmToolchain(17)\n', '      compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }\n')
b = b.replace('  dokka(project(":extra-sources"))\n', '')
open('build.gradle.kts', 'w').write(b)
EOF

./gradlew --no-daemon -q publishReleasePublicationToMavenLocal -x dokkaGenerate
echo "$PATCH_ID" > "$STAMP"
echo "RootEncoder $VERSION 編譯完成。"
