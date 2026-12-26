#!/bin/bash
# 聲音檢測：用 APP 的送出程式把 1000 Hz 測試音＋影像傳到 ffmpeg 接收端，檢查收到的取樣率、長度、音高、解碼錯誤。
# 先跑 prepare.sh。用法：./audio-check.sh
W=${WORK:-/tmp/srt-sim}; R=$W/harness/build/install/rehar/bin/rehar
D=$(mktemp -d); cd "$D" || exit 1
ffmpeg -v error -f lavfi -i testsrc2=s=640x360:r=30 -t 11 -c:v libx264 -preset veryfast -bf 0 -g 60 -x264-params aud=1 -f h264 v.h264
one() { # 名稱 協定 位元率 取樣率 埠
  ffmpeg -v error -f lavfi -i "sine=1000:r=$4" -t 10 -ac 2 -c:a aac -b:a "$3" -f adts "$1.aac"
  if [ "$2" = srt ]; then IN="srt://127.0.0.1:$5?mode=listener"; OUT="srt://127.0.0.1:$5?streamid=CAM1"; F=; else IN="rtmp://127.0.0.1:$5/live/x"; OUT=$IN; F="-listen 1"; fi
  timeout 40 ffmpeg -v error $F -i "$IN" -c copy "$1.mkv" 2>"$1.err" & L=$!
  sleep 1
  timeout 35 "$R" audio "$OUT" v.h264 "$1.aac" "$4" >"$1.log" 2>&1
  wait $L
  ffmpeg -v error -i "$1.mkv" -vn -ac 1 -f s16le "$1.pcm" 2>"$1.dec"
  python3 -I - "$1" "$4" "$(ffprobe -v error -select_streams a -show_entries stream=codec_name,sample_rate,channels -of csv=p=0 "$1.mkv")" "$(wc -l <"$1.dec")" <<'PY'
import array, sys
n, rate, info, errs = sys.argv[1], int(sys.argv[2]), sys.argv[3], int(sys.argv[4])
a = array.array('h', open(n + '.pcm', 'rb').read())
m = a[rate // 2:-rate // 2]
hz = sum(1 for x, y in zip(m, m[1:]) if x < 0 <= y) * rate / max(1, len(m))
good = info == f'aac,{rate},2' and errs == 0 and abs(hz - 1000) < 3 and len(a) / rate > 7
print(f'{"通過" if good else "失敗"} {n}: {info} 長度 {len(a)/rate:.2f}s 音高 {hz:.1f}Hz 解碼錯誤 {errs}')
PY
}
one srt-192k srt 192k 48000 9711 &
one rtmp-160k rtmp 160k 48000 9712 &
one rtmp-128k rtmp 128k 48000 9713 &
wait
echo "檔案在 $D"
