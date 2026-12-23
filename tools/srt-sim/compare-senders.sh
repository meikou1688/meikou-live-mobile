#!/bin/bash
# 同一段影片、同樣的網路狀況，比較三種送出程式：app（RootEncoder，APP 用的）、srt（官方 libsrt）、rist。
# 用法：[OVERHEAD=100] ./compare-senders.sh <名稱> <app|srt|rist> <埠號> <影片.h264，至少 30 秒> [netem 參數…]
# OVERHEAD：app 的補送上限（影像流量的 %，0 = 不限）。同時跑好幾個時，埠號要間隔 2 以上。
# 三種程式開頭收到的格數本來就不同，要和自己「沒有掉包」那次比，再看解碼錯誤行數。
W=${WORK:-/tmp/srt-sim}
N=$1; KIND=$2; P=$3; VIDEO=$4; shift 4
L=$((P+1)); SECS=30; KEY="passphrase=meikoutest123&pbkeylen=16"
$W/netem -listen 127.0.0.1:$P -to 127.0.0.1:$L "$@" 2>$N.netem &
NP=$!
if [ "$KIND" = rist ]; then IN="rist://@127.0.0.1:$L?rist_profile=main&buffer_size=1000"
else IN="srt://127.0.0.1:$L?mode=listener&latency=200000&$KEY"; fi
rm -f $N.ts
timeout 48 ffmpeg -hide_banner -loglevel error -i "$IN" -c copy -f mpegts $N.ts 2>$N.listen &
RP=$!
sleep 1
SEND="ffmpeg -hide_banner -loglevel error -re -fflags +genpts -r 30 -i $VIDEO -t $SECS -c copy -f mpegts -flush_packets 1"
case $KIND in
  app) timeout 45 $W/harness/build/install/rehar/bin/rehar app 127.0.0.1 $P "streamid=CAM1&passphrase=meikoutest123&latency=1000" $SECS 1 $VIDEO:2000 ;;
  srt) timeout 45 $SEND "srt://127.0.0.1:$P?mode=caller&latency=1000000&pkt_size=1128&$KEY" ;;
  rist) timeout 45 $SEND "rist://127.0.0.1:$P?rist_profile=main&buffer_size=1000" ;;
esac >$N.send 2>&1
sleep 3
kill -INT $RP 2>/dev/null; sleep 1; kill $NP 2>/dev/null
F=$(ffprobe -v error -count_packets -select_streams v -show_entries stream=nb_read_packets -of csv=p=0 $N.ts | head -1)
E=$(ffmpeg -hide_banner -v error -i $N.ts -f null - 2>&1 | grep -ciE 'error|conceal|corrupt')
echo "$N: frames=$F/$((SECS*30)) decode_err=$E | $(tail -1 $N.netem)"
