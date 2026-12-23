#!/bin/bash
# 模擬手機直接推平台（RTMP）時網路變慢再恢復，看畫面晚幾秒、畫質多久回來。
# 用法：SINK=<meikou-live-studio>/tools/rtmp_sink.py [OLD_RATE=1] ./weak-uplink.sh <名稱> <埠號> "<秒:kbps,…>" <總秒數>
# 例：./weak-uplink.sh step 11001 "0:5500,10:1000,35:5500" 60
# 目前資料夾要有 w300 w600 w1000 w1500 w2200 w3000 w4500.h264（同一段影片、每 2 秒一個關鍵畫面、-x264-params aud=1）
W=${WORK:-/tmp/srt-sim}; HERE=$(cd "$(dirname "$0")" && pwd)
N=$1; P=$2
python3 "$HERE/weak-sink.py" $P $N.log "$3" & S=$!
sleep .5
V=""; for b in 300 600 1000 1500 2200 3000 4500; do V="$V w$b.h264:$b"; done
timeout $(($4+15)) $W/harness/build/install/rehar/bin/rehar weak rtmp://127.0.0.1:$P/live/key $4 4500000 $V 2>&1 | grep '^\[' > $N.out
kill $S
python3 "$HERE/weak-report.py" $N
