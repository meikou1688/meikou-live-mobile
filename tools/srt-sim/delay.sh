#!/bin/bash
# 量「手機編好的畫面 → 電腦版播出來」晚多少：APP 的送出程式 → SrtPacer → netem → OBS 真正的媒體來源程式（media.c）。
# 先跑 prepare.sh；需要 libobs-dev、libavformat-dev、libavdevice-dev、libswscale-dev。
# 用法：STUDIO=<meikou-live-studio 資料夾> ./delay.sh <緩衝毫秒> <秒數> <netem 參數…>
#   PATCH=0：用沒改過的 OBS；SKIP=10：連上時還沒輪到關鍵畫面
set -e
HERE=$(cd "$(dirname "$0")" && pwd); W=${WORK:-/tmp/srt-sim}; D=$W/delay; STUDIO=${STUDIO:?請指定 meikou-live-studio 資料夾}
LAT=$1; S=$2; shift 2
V=$(tr -d ' \r\n' <"$STUDIO/obs-version.txt"); T=$D/$V-${PATCH:-1}; M=$T/obs-studio/shared/media-playback/media-playback
RAW=https://raw.githubusercontent.com/obsproject/obs-studio/$V
if [ ! -x "$T/rx" ]; then
  mkdir -p "$M" "$T/obs-studio/libobs" "$T/inc/util"
  for f in media.c media.h decode.c decode.h media-playback.h closest-format.h; do curl -sfL "$RAW/shared/media-playback/media-playback/$f" -o "$M/$f"; done
  curl -sfL "$RAW/libobs/obs-output.c" -o "$T/obs-studio/libobs/obs-output.c"
  curl -sfL "$RAW/libobs/util/deque.h" -o "$T/inc/util/deque.h"
  [ "${PATCH:-1}" = 0 ] || (cd "$T" && python3 "$STUDIO/tools/patch-obs.py" >/dev/null)
  gcc -O2 -w -I"$T/inc" -I/usr/include/obs/util -I/usr/include/obs -I"$M" "$HERE/delay/rx.c" "$M/media.c" "$M/decode.c" \
    -o "$T/rx" -lobs -lavformat -lavcodec -lavutil -lavdevice -lswscale -lpthread -lm
fi
cd "$D"
[ -f v.h264 ] || ffmpeg -v error -f lavfi -i "testsrc2=s=1920x1080:r=30,noise=alls=12:allf=t" -t 25 -c:v libx264 -preset ultrafast \
  -b:v 3500k -maxrate 3500k -bufsize 3500k -bf 0 -g 60 -keyint_min 60 -sc_threshold 0 -x264-params aud=1 -f h264 v.h264
[ -f a.aac ] || ffmpeg -v error -f lavfi -i "sine=1000:r=48000" -t 25 -ac 2 -c:a aac -b:a 192k -f adts a.aac
P=$((20000 + RANDOM % 9000)); L=$((P + 10000)); N=$(mktemp -d)
"$W/netem" -listen 127.0.0.1:$P -to 127.0.0.1:$L "$@" 2>"$N/netem" & NP=$!
"$T/rx" "srt://127.0.0.1:$L?mode=listener&latency=200000" $((S + 4)) >"$N/out" 2>"$N/err" & R=$!
sleep 1.5
PACE=1 timeout "$S" "$W/harness/build/install/rehar/bin/rehar" audio "srt://127.0.0.1:$P?streamid=CAM1&latency=$LAT" v.h264 a.aac 48000 >"$N/log" 2>&1 || true
wait $R; kill $NP
python3 -I - "$N" <<'PY'
import re, sys
n = sys.argv[1]; s = float(re.search(r'START (\d+)', open(n + '/log').read()).group(1))
for k, name in (('V', '影像'), ('A', '聲音')):
  r = [tuple(map(float, l.split()[1:])) for l in open(n + '/out') if l[0] == k]
  if not r: print(name, '沒有收到'); continue
  q = sorted(w - s - p for w, p in r)
  gaps = sum(b[1] - a[1] > 50 for a, b in zip(r, r[1:]))
  print(f'{name} 晚 {q[len(q)//2]:.0f} ms（{q[0]:.0f}–{q[-1]:.0f}），{len(r)} 格，漏 {gaps} 次，最長停頓 {max(b[0]-a[0] for a, b in zip(r, r[1:])):.0f} ms')
PY
