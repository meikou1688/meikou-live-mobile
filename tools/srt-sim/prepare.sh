#!/bin/bash
# 準備模擬環境：抓 RootEncoder（和 APP 同一版）的 SRT 原始碼、換掉 Android 專用的部分，編出可以在電腦上跑的送出程式。
# 需要：git、JDK 21、gradle、go、ffmpeg（含 libsrt）。
set -e
cd "$(dirname "$0")"
HERE=$PWD
VER=$(grep -o 'pedroSG94:library:[0-9.]*' ../../app/build.gradle.kts | cut -d: -f3)
W=${WORK:-/tmp/srt-sim}
mkdir -p "$W"
[ -d "$W/rootencoder" ] || git clone -q --depth 1 --branch "$VER" https://github.com/pedroSG94/RootEncoder "$W/rootencoder"
# 和 APP 一樣套上 Meikou 的修改
git -C "$W/rootencoder" checkout -q . && git -C "$W/rootencoder" apply "$HERE"/../../scripts/rootencoder-patches/*.patch
rm -rf "$W/harness" && cp -r harness "$W/harness"
K="$W/harness/src/main/kotlin"
cp -r "$W/rootencoder/srt/src/main/java/com" "$K/"
cp -r "$W/rootencoder/rtmp/src/main/java/com/pedro/rtmp" "$K/com/pedro/"
cp -r "$W/rootencoder/common/src/main/java/com/pedro/common" "$K/com/pedro/"
mkdir -p "$W/harness/src/main/java/com/pedro/common"
mv "$K"/com/pedro/common/*.java "$W/harness/src/main/java/com/pedro/common/"
rm "$K/com/pedro/common/FpsUtils.kt"
# APP 自己的 SrtPacer、LossRateController、ReconnectPolicy 直接用 APP 的原始碼
mkdir -p "$K/app" && cp ../../app/src/main/java/com/meikou/live/{SrtPacer.kt,LinkHealth.kt,ReconnectPolicy.kt,PlatformRateController.kt} "$K/app/"
mkdir -p "$K/com/pedro/library/util" && cp "$W"/rootencoder/library/src/main/java/com/pedro/library/util/QueueAwareBitrateAdapter.kt "$K/com/pedro/library/util/"
python3 - "$K/com/pedro/common/Extensions.kt" <<'PY'
import re, sys
p = sys.argv[1]; s = open(p).read()
for pat in [r'@RequiresApi\(Build.VERSION_CODES.LOLLIPOP\)\nfun <T> CameraCharacteristics.*?\n}\n',
            r'@RequiresApi\(Build.VERSION_CODES.LOLLIPOP\)\nfun <T> CaptureRequest.*?\n}\n',
            r'fun SurfaceTexture.tryClear\(\) \{.*?\n}\n']:
    s = re.sub(pat, '', s, flags=re.S)
s = s.replace("  withContext(Dispatchers.Main) {\n    code()\n  }", "  code()")
s = s.replace("  val looper = Looper.getMainLooper()\n  if (looper == null) code() else Handler(looper).post(code)", "  code()")
for imp in ['android.graphics.Color', 'android.graphics.PorterDuff', 'android.graphics.SurfaceTexture',
            'android.hardware.camera2.CameraCharacteristics', 'android.hardware.camera2.CaptureRequest',
            'android.os.Handler', 'android.os.Looper', 'android.view.Surface']:
    s = s.replace('import ' + imp + '\n', '')
open(p, 'w').write(s)
PY
(cd "$W/harness" && gradle -q --no-daemon installDist)
(cd netem && go build -o "$W/netem" .)
echo "好了：$W/harness/build/install/rehar/bin/rehar、$W/netem"
